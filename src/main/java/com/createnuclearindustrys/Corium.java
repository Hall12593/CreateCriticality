package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.InteractionResult;

/** What happens when water meets corium. */
@EventBusSubscriber(modid = CreateNuclearIndustrys.MODID)
public final class Corium {

    // This many buckets poured on corium within the window burst into a steam explosion
    private static final int EXPLOSION_POURS = 4;
    private static final int WINDOW_TICKS = 200;
    private static final double SPOT_RADIUS_SQR = 36;
    /** A bucket poured this close to liquid corium flashes to steam. */
    private static final int FLASH_RANGE = 3;
    /** A steam explosion boils off water and clears corium this far out. */
    private static final int BLAST_RADIUS = 6;
    private static final float SOURCE_SCATTERED = 0.75f;
    // Setting a source solid takes this many soakings, at most one a second, without a long break
    private static final int SOAKINGS_TO_SOLIDIFY = 20;
    private static final int SOAKING_INTERVAL = 20;
    private static final int SOAKING_MEMORY = 100;

    private record Pour(ServerLevel level, BlockPos pos, long time) {}
    private record Soaking(int count, long time) {}
    private static final List<Pour> POURS = new ArrayList<>();
    private static final Map<GlobalPos, Soaking> SOAKINGS = new HashMap<>();

    private Corium() {}

    /**
     * Water is touching the corium here and boils off. A thin flow of corium goes with it;
     * a source only sets solid after water keeps coming back for a while.
     */
    static void waterContact(ServerLevel level, BlockPos pos, boolean source) {
        evaporate(level, pos);
        level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.6f, 0.8f);
        steam(level, pos.above(), 10);
        if (!source) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            return;
        }

        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        long now = level.getGameTime();
        Soaking last = SOAKINGS.get(key);
        if (last != null && now >= last.time && now - last.time < SOAKING_INTERVAL) return;
        int count = last != null && now >= last.time && now - last.time <= SOAKING_MEMORY ? last.count + 1 : 1;
        if (count < SOAKINGS_TO_SOLIDIFY) {
            SOAKINGS.put(key, new Soaking(count, now));
            return;
        }
        SOAKINGS.remove(key);
        level.setBlock(pos, CreateNuclearIndustrys.SOLID_CORIUM.get().defaultBlockState(), 3);
    }

    /** Boils off the flowing water around a point. Distant sources survive and keep feeding it. */
    private static void evaporate(ServerLevel level, BlockPos centre) {
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-2, -2, -2), centre.offset(2, 2, 2))) {
            if (!level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof LiquidBlock && state.getFluidState().is(FluidTags.WATER)
                    && !state.getFluidState().isSource()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    private static void pour(ServerLevel level, BlockPos pos) {
        steam(level, pos, 40);
        level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 1f, 0.8f);
        evaporate(level, pos);

        long now = level.getGameTime();
        POURS.removeIf(p -> p.level == level && (now - p.time > WINDOW_TICKS || now < p.time));
        POURS.add(new Pour(level, pos.immutable(), now));
        if (POURS.stream().filter(p -> p.level == level && p.pos.distSqr(pos) <= SPOT_RADIUS_SQR).count()
                < EXPLOSION_POURS) return;

        POURS.removeIf(p -> p.level == level && p.pos.distSqr(pos) <= SPOT_RADIUS_SQR);
        steamExplosion(level, pos);
    }

    /** Soaks up the water and liquid corium around it, then blows a hole. */
    private static void steamExplosion(ServerLevel level, BlockPos centre) {
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-BLAST_RADIUS, -BLAST_RADIUS, -BLAST_RADIUS),
                centre.offset(BLAST_RADIUS, BLAST_RADIUS, BLAST_RADIUS))) {
            if (pos.distSqr(centre) > BLAST_RADIUS * BLAST_RADIUS || !level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof CoriumBlock) {
                if (!state.getFluidState().isSource() || level.random.nextFloat() < SOURCE_SCATTERED)
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            } else if (state.getBlock() instanceof LiquidBlock && state.getFluidState().is(FluidTags.WATER)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                if (level.random.nextInt(4) == 0) steam(level, pos, 4);
            }
        }
        RadiationManager.get(level).burst(centre, 150);
        if (Config.MELTDOWN_EXPLOSIONS.get()) {
            level.explode(null, centre.getX() + 0.5, centre.getY() + 0.5, centre.getZ() + 0.5,
                    Math.min(6f, Config.MELTDOWN_MAX_POWER.get()), false, Level.ExplosionInteraction.TNT);
        }
    }

    private static void steam(ServerLevel level, BlockPos pos, int count) {
        level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5,
                count, 0.3, 0.5, 0.3, 0.05);
    }

    /** Nothing of a world left behind once it closes: the next one opened starts clean. */
    @SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        POURS.clear();
        SOAKINGS.clear();
    }

    /** A water bucket emptied on or near liquid corium flashes to steam. */
    @SubscribeEvent
    public static void onUseWaterBucket(PlayerInteractEvent.RightClickItem event) {
        if (!event.getItemStack().is(Items.WATER_BUCKET)) return;
        Player player = event.getEntity();
        Level level = event.getLevel();
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(player.blockInteractionRange()));
        BlockHitResult hit = level.clip(new ClipContext(from, to,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos target = level.getBlockState(hit.getBlockPos()).getBlock() instanceof CoriumBlock
                ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
        if (!coriumWithin(level, target, FLASH_RANGE)) return;

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide()));
        if (!(level instanceof ServerLevel serverLevel)) return;
        player.setItemInHand(event.getHand(),
                ItemUtils.createFilledResult(event.getItemStack(), player, new ItemStack(Items.BUCKET)));
        pour(serverLevel, target);
    }

    private static boolean coriumWithin(Level level, BlockPos centre, int range) {
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-range, -range, -range),
                centre.offset(range, range, range))) {
            if (level.getBlockState(pos).getBlock() instanceof CoriumBlock) return true;
        }
        return false;
    }
}
