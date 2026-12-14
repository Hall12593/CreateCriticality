package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Dose rate around each player and the dose their body has taken. Rates are in mSv/h and
 * doses in mSv. One real second of exposure counts as a minute, so danger is felt quickly.
 */
@EventBusSubscriber(modid = CreateNuclearIndustrys.MODID)
public final class RadiationDose {

    private static final int INTERVAL = 5;
    private static final double RANGE = 4.0;
    private static final float MSV_PER_HOUR_PER_PARTICLE = 100f;
    private static final float GAME_SECONDS_PER_SECOND = 60f;

    // Body dose thresholds in mSv
    private static final float MILD = 1000f;
    private static final float SEVERE = 2500f;
    private static final float CRITICAL = 4000f;
    /** Past this the body no longer recovers. */
    private static final float FATAL = 6000f;
    private static final float RECOVERY_PER_SECOND = 5f;
    private static final float MILK_RELIEF = 1000f;
    /** Rate reaching the body that causes nausea straight away. */
    private static final float NAUSEA_RATE = 1000f;
    /** Dose a hazmat suit soaks up per point of durability. */
    private static final float MSV_PER_DURABILITY = 25f;

    private static final Block[] VOMIT_COLORS = {
            Blocks.LIME_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE,
            Blocks.MAGENTA_CONCRETE, Blocks.ORANGE_CONCRETE};

    private static final class Reading {
        float particles; // mSv/h from particles, smoothed
        float field;    // mSv/h around the player
        float received; // mSv/h reaching the body, after the suit
        float soaked;   // mSv the suit has stopped and not yet paid for in durability
        int vomiting;   // ticks left in the current bout of vomiting
        float items = -1f; // mSv/h from radioactive things around, refreshed each second
    }

    private static final Map<UUID, Reading> READINGS = new HashMap<>();

    private RadiationDose() {}

    static float fieldRate(ServerPlayer player) {
        Reading r = READINGS.get(player.getUUID());
        return r == null ? 0f : r.field;
    }

    /** Dose taken over the given real time at the given rate. */
    static float doseOver(float rate, float seconds) {
        return rate * seconds * GAME_SECONDS_PER_SECOND / 3600f;
    }

    /** Natural background in mSv/h: about 0.1 µSv/h at sea level, rising gently with height. */
    static float background(double y) {
        return 0.0001f * (1f + (float) Math.max(0, y - 63) / 256f);
    }

    static String formatRate(float msvPerHour) {
        if (msvPerHour >= 1000f) return String.format("%.2f Sv/h", msvPerHour / 1000f);
        if (msvPerHour >= 1f) return String.format("%.1f mSv/h", msvPerHour);
        float micro = msvPerHour * 1000f;
        return String.format(micro < 10f ? "%.2f \u00b5Sv/h" : "%.0f \u00b5Sv/h", micro);
    }

    static String formatDose(float msv) {
        return msv >= 1000f ? String.format("%.2f Sv", msv / 1000f) : String.format("%.1f mSv", msv);
    }

    // One block of liquid corium: Sv/h by distance in blocks (1 = touching), joined smoothly
    private static final double[] CORIUM_DISTANCE = {1, 5, 10, 20, 50, 100, 160};
    private static final double[] CORIUM_SV       = {900, 250, 150, 50, 15, 3, 0.5};
    private static final int CORIUM_RANGE = 160;
    private static final float CORIUM_SUBMERGED = 15_000_000f; // mSv/h
    private static final int SUBMERGED_WEAR_PER_SECOND = 50;

    private static boolean submerged(ServerPlayer player) {
        return player.isInFluidType(CreateNuclearIndustrys.CORIUM_FLUID_TYPE.get());
    }

    private static double coriumSieverts(double distance) {
        if (distance >= CORIUM_RANGE) return 0;
        int i = 1;
        while (distance > CORIUM_DISTANCE[i]) i++;
        double t = Math.log(distance / CORIUM_DISTANCE[i - 1]) / Math.log(CORIUM_DISTANCE[i] / CORIUM_DISTANCE[i - 1]);
        return CORIUM_SV[i - 1] * Math.pow(CORIUM_SV[i] / CORIUM_SV[i - 1], t);
    }

    /**
     * Corium around the player in mSv/h. Blocks add as a root of squares, so a pool is worse
     * than one block without growing without limit. Solid corium gives a fifth.
     */
    private static float measureCorium(ServerPlayer player) {
        if (submerged(player)) return CORIUM_SUBMERGED;
        Vec3 body = body(player);
        AABB box = player.getBoundingBox();
        // Neighbouring blocks share one shielding ray, which keeps big pools cheap
        Map<Long, Double> shielding = new HashMap<>();
        double squares = 0;
        for (BlockPos pos : RadiationManager.get(player.serverLevel())
                .coriumNear(player.serverLevel(), body, CORIUM_RANGE)) {
            // Gap between the player and the block, so touching counts as touching from any side
            double dx = Math.max(0, Math.max(pos.getX() - box.maxX, box.minX - pos.getX() - 1));
            double dy = Math.max(0, Math.max(pos.getY() - box.maxY, box.minY - pos.getY() - 1));
            double dz = Math.max(0, Math.max(pos.getZ() - box.maxZ, box.minZ - pos.getZ() - 1));
            double rate = coriumSieverts(1 + Math.sqrt(dx * dx + dy * dy + dz * dz));
            if (player.level().getBlockState(pos).getBlock() instanceof SolidCoriumBlock) rate /= 5;
            long cell = BlockPos.asLong(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
            rate *= shielding.computeIfAbsent(cell, c -> shielding(player.level(), Vec3.atCenterOf(pos), body));
            squares += rate * rate;
        }
        return (float) Math.min(CORIUM_SUBMERGED, Math.sqrt(squares) * 1000);
    }

    /** Standing in steam, exhaust or contaminated water from the reactor, in mSv/h. */
    private static final float REACTOR_FLUID_SUBMERGED = 600f;
    /** Each block of it touching the player, in mSv/h, up to the submerged rate. */
    private static final float REACTOR_FLUID_NEARBY = 150f;

    static boolean isReactorFluid(net.minecraft.world.level.material.FluidState fluid) {
        net.minecraft.world.level.material.Fluid type = fluid.getType();
        return !fluid.isEmpty() && (type.isSame(CreateNuclearIndustrys.STEAM_STILL.get())
                || type.isSame(CreateNuclearIndustrys.EXHAUST_STEAM_STILL.get())
                || type.isSame(CreateNuclearIndustrys.CONTAMINATED_WATER_STILL.get())
                || Reprocessing.isDissolvedFuel(type));
    }

    /**
     * Fluids that have been through the reactor carry a little of its radiation: about as much as
     * standing beside uranium. Kept in tanks and pipes they are harmless; let out, they are not.
     */
    private static float measureReactorFluids(ServerPlayer player) {
        Level level = player.level();
        AABB box = player.getBoundingBox();
        BlockPos min = BlockPos.containing(box.minX - 1, box.minY - 1, box.minZ - 1);
        BlockPos max = BlockPos.containing(box.maxX + 1, box.maxY + 1, box.maxZ + 1);
        boolean inside = false;
        int touching = 0;
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (!isReactorFluid(level.getFluidState(pos))) continue;
            if (box.intersects(new AABB(pos))) inside = true;
            else touching++;
        }
        return inside ? REACTOR_FLUID_SUBMERGED : Math.min(REACTOR_FLUID_SUBMERGED, touching * REACTOR_FLUID_NEARBY);
    }

    /** Fraction getting through: every solid block in the way halves it. */
    static double shieldingOf(Level level, Vec3 from, Vec3 to) {
        return shielding(level, from, to);
    }

    /** Blocks that shield as lead does: lead blocks from this mod or any other. */
    static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> LEAD_SHIELDING =
            net.minecraft.tags.BlockTags.create(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "lead_shielding"));
    /** On top of the half every solid block stops, a lead block lets through only this much: 1/16 in all, like four blocks of stone. */
    static final double LEAD_FACTOR = 0.125;

    private static double shielding(Level level, Vec3 from, Vec3 to) {
        Vec3 line = to.subtract(from);
        int steps = (int) Math.ceil(line.length() * 4);
        BlockPos source = BlockPos.containing(from);
        BlockPos last = source;
        int layers = 0, water = 0, lead = 0;
        for (int i = 1; i < steps && layers < 24; i++) {
            BlockPos pos = BlockPos.containing(from.add(line.scale((double) i / steps)));
            if (pos.equals(last)) continue;
            last = pos;
            if (pos.equals(source) || !level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof SolidCoriumBlock) continue;
            if (state.getCollisionShape(level, pos).isEmpty()) {
                // Water shields too, less than a solid block
                if (level.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER)) water++;
                continue;
            }
            layers++;
            if (state.is(LEAD_SHIELDING)) lead++;
        }
        return Math.pow(0.5, layers) * Math.pow(LEAD_FACTOR, lead) * Math.pow(0.7, water);
    }

    private static Vec3 body(ServerPlayer player) {
        return player.position().add(0, player.getBbHeight() * 0.6, 0);
    }

    private static boolean blocked(ServerPlayer player, Vec3 from, Vec3 to) {
        return player.level().clip(new ClipContext(from, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS;
    }

    /** Dose rate of a uranium or solid corium stack in contact, in mSv/h. */
    static float uraniumRate(ItemStack stack) {
        // Burnt fuel is full of fission products: far worse than fresh, and worst straight out of the core
        FuelRodBlockEntity.Fuel fuel = stack.get(CreateNuclearIndustrys.FUEL.get());
        if (fuel != null && stack.getItem() instanceof FuelRodItem)
            return fuelRate(fuel.burnup(), fuel.decayAt(gameTime()), fuel.mox()) * stack.getCount();
        float each = stack.is(CreateNuclearIndustrys.URANIUM_FUEL_ROD_ITEM.get()) ? 20f
                : stack.is(CreateNuclearIndustrys.MOX_FUEL_ROD_ITEM.get()) ? 20f * MOX_RADIATION
                : stack.is(CreateNuclearIndustrys.COOLED_SPENT_FUEL.get()) ? 120f
                : stack.is(CreateNuclearIndustrys.YELLOWCAKE.get()) ? 0.5f
                : stack.is(CreateNuclearIndustrys.CRUSHED_URANIUM.get()) ? 1f
                : stack.is(CreateNuclearIndustrys.DEPLETED_URANIUM.get()) ? 0.5f
                : stack.is(CreateNuclearIndustrys.ENRICHED_URANIUM.get()) ? 18f
                : stack.is(CreateNuclearIndustrys.ENRICHED_URANIUM_NUGGET.get()) ? 2f
                : stack.is(CreateNuclearIndustrys.SOLID_CORIUM_ITEM.get()) ? 50f
                // Reprocessing: a rod's 120 shared out between what it is split into
                : stack.is(CreateNuclearIndustrys.SPENT_FUEL_PELLETS.get()) ? 30f
                : stack.is(CreateNuclearIndustrys.HIGH_LEVEL_WASTE.get()) ? 50f
                : stack.is(CreateNuclearIndustrys.VITRIFIED_WASTE.get()) ? 90f
                : stack.is(CreateNuclearIndustrys.PLUTONIUM_DIOXIDE.get()) ? 3f
                : stack.is(CreateNuclearIndustrys.MOX_FUEL.get()) ? 25f
                : stack.is(CreateNuclearIndustrys.REPROCESSED_URANIUM.get()) ? 0.5f
                : stack.is(CreateNuclearIndustrys.DISSOLVED_FUEL_BUCKET.get()) ? 1000 * Reprocessing.DISSOLVED_RATE_PER_MB
                : stack.is(CreateNuclearIndustrys.URANIUM_ORE.get())
                  || stack.is(CreateNuclearIndustrys.URANIUM_ORE_BLOCK_ITEM.get())
                  || stack.is(CreateNuclearIndustrys.DEEPSLATE_URANIUM_ORE_ITEM.get()) ? 1f : 0f;
        return each * stack.getCount();
    }

    /** One fuel rod at a block's distance, in mSv/h, by burnup and decay heat. */
    static float fuelRate(float burnup, float decay) {
        return fuelRate(burnup, decay, false);
    }

    /** Plutonium and the americium and curium MOX breeds make it more radioactive, fresh or spent. */
    static final float MOX_RADIATION = 1.5f;

    static float fuelRate(float burnup, float decay, boolean mox) {
        return (20f + 120f * Math.min(1.5f, burnup) + 400f * decay) * (mox ? MOX_RADIATION : 1f);
    }

    private static final float CORIUM_BUCKET_RATE = 3000f;

    private static long gameTime() {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? 0L : server.overworld().getGameTime();
    }

    static boolean isRadioactive(ItemStack stack) {
        return uraniumRate(stack) > 0f || stack.is(CreateNuclearIndustrys.CORIUM_BUCKET.get());
    }

    /** Radioactive things around that are not reactor blocks; worked out once a second. */
    private static float measureItems(ServerPlayer player, Reading r) {
        if (player.tickCount % 20 == 0 || r.items < 0f) r.items = RadiationSources.measure(player, body(player));
        return r.items;
    }

    /** Dumped radioactive items do not simply despawn. */
    @SubscribeEvent
    public static void onItemEntityJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof ItemEntity item && isRadioactive(item.getItem()))
            item.setUnlimitedLifetime();
    }

    /** Uranium carried in the inventory. A full suit stops all of it. */
    private static float carriedUranium(ServerPlayer player) {
        float total = 0f;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            total += uraniumRate(player.getInventory().getItem(i));
        return Math.min(600f, total);
    }

    /** Buckets of corium. Even a full suit only stops part of this. */
    private static float carriedCorium(ServerPlayer player) {
        return Math.min(2, player.getInventory().countItem(CreateNuclearIndustrys.CORIUM_BUCKET.get())) * CORIUM_BUCKET_RATE;
    }

    /** Particles around the player's body, nearer ones counting more; walls shield. */
    private static float measure(ServerPlayer player) {
        Vec3 body = player.position().add(0, player.getBbHeight() * 0.6, 0);
        float total = 0f;
        for (RadiationParticle p : RadiationManager.get(player.serverLevel()).getParticles()) {
            double distSqr = p.pos.distanceToSqr(body);
            if (distSqr > RANGE * RANGE) continue;
            HitResult hit = player.level().clip(new ClipContext(p.pos, body,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.MISS) continue;
            total += (float) (1.0 / Math.max(1.0, distSqr / 2.0));
        }
        return total * MSV_PER_HOUR_PER_PARTICLE;
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive()) return;
        Reading current = READINGS.get(player.getUUID());
        if (current != null && current.vomiting > 0) {
            current.vomiting--;
            spew(player);
        }
        if (player.tickCount % INTERVAL != 0) return;

        Reading r = READINGS.computeIfAbsent(player.getUUID(), id -> new Reading());
        float protection = player.isCreative() || player.isSpectator() ? 0f : Hazmat.protection(player);
        // How complete and sound the suit is, 0 to 1
        float suit = Config.HAZMAT_PROTECTION.get() == 0 ? 0f
                : protection / (Config.HAZMAT_PROTECTION.get() / 100f);

        // The particle count is smoothed so the needle and symptoms don't flicker
        r.particles += (measure(player) - r.particles) * 0.2f;
        if (r.particles < 0.001f) r.particles = 0f;

        float outside = r.particles + measureCorium(player) + measureItems(player, r) + measureReactorFluids(player);
        float uranium = carriedUranium(player);
        float bucket = carriedCorium(player);
        r.field = outside + uranium + bucket;
        r.received = outside * (1f - protection) + uranium * (1f - suit) + bucket * (1f - 0.6f * suit);

        // Instruments still read in creative, but the body takes nothing
        if (player.isCreative() || player.isSpectator()) return;

        float seconds = INTERVAL / 20f;
        float scale = Config.RADIATION_DOSE_PERCENT.get() / 100f;

        if (submerged(player)) {
            // Cooking: every piece loses durability fast, whatever the dose
            Hazmat.scorch(player, Math.round(SUBMERGED_WEAR_PER_SECOND * seconds));
        } else {
            r.soaked += doseOver(Math.max(0f, r.field - r.received), seconds) * scale;
        }
        // However fierce the field, dose alone wears off at most a few points a second
        r.soaked = Math.min(r.soaked, MSV_PER_DURABILITY);
        if (r.soaked >= MSV_PER_DURABILITY) {
            int points = (int) (r.soaked / MSV_PER_DURABILITY);
            r.soaked -= points * MSV_PER_DURABILITY;
            Hazmat.wear(player, points);
        }

        float dose = player.getData(CreateNuclearIndustrys.BODY_DOSE);
        float taken = doseOver(r.received, seconds) * scale;
        dose += taken;
        if (dose < FATAL && taken < RECOVERY_PER_SECOND * seconds)
            dose = Math.max(0f, dose - RECOVERY_PER_SECOND * seconds);
        player.setData(CreateNuclearIndustrys.BODY_DOSE, dose);

        applySymptoms(player, r, dose, r.received * scale);
    }

    private static void applySymptoms(ServerPlayer player, Reading r, float dose, float rate) {
        if (rate >= NAUSEA_RATE)
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 120, 0, false, false));
        if (dose < MILD) return;

        int stage = dose >= FATAL ? 3 : dose >= CRITICAL ? 2 : dose >= SEVERE ? 1 : 0;
        MobEffectInstance current = player.getEffect(CreateNuclearIndustrys.RADIATION_SICKNESS);
        // Renewed before it runs out, so the effect never blinks
        if (current == null || current.getAmplifier() != stage || current.getDuration() < 100) {
            if (current != null && current.getAmplifier() > stage)
                player.removeEffect(CreateNuclearIndustrys.RADIATION_SICKNESS);
            player.addEffect(new MobEffectInstance(CreateNuclearIndustrys.RADIATION_SICKNESS, 200, stage, false, true, true));
        }

        // Radiation burns, every 2 seconds, growing with the dose
        float burn = burnDamage(dose);
        if (burn > 0f && player.tickCount % 40 == 0) player.hurt(player.damageSources().magic(), burn);

        // Bouts of vomiting, more often the worse it is
        if (stage > 0 && r.vomiting == 0 && player.getRandom().nextInt(32 / stage) == 0) {
            r.vomiting = 20;
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_BURP,
                    SoundSource.PLAYERS, 1.0f, 0.6f);
        }
    }

    /** Health points lost per burn: half a heart at 2.5 Sv up to four hearts at 6 Sv. */
    private static float burnDamage(float dose) {
        if (dose >= 6000f) return 8f;
        if (dose >= 5000f) return 6f;
        if (dose >= 4000f) return 4f;
        if (dose >= 3250f) return 2f;
        return dose >= 2500f ? 1f : 0f;
    }

    /** One tick of vomit: a stream of falling specks from the mouth. */
    private static void spew(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 mouth = player.getEyePosition().add(look.scale(0.35)).add(0, -0.2, 0);
        for (int i = 0; i < 8; i++) {
            Block block = Config.REALISTIC_BLOOD.get() ? Blocks.REDSTONE_BLOCK
                    : VOMIT_COLORS[player.getRandom().nextInt(VOMIT_COLORS.length)];
            // Count 0 sends the offsets as the particle's velocity; block crumbs then fall
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, block.defaultBlockState()),
                    mouth.x, mouth.y, mouth.z, 0,
                    look.x + player.getRandom().nextGaussian() * 0.12,
                    look.y - 0.2 + player.getRandom().nextGaussian() * 0.12,
                    look.z + player.getRandom().nextGaussian() * 0.12, 1.0);
        }
    }

    /** Milk eases a survivable dose. */
    @SubscribeEvent
    public static void onFinishUsingItem(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !event.getItem().is(Items.MILK_BUCKET)) return;
        float dose = player.getData(CreateNuclearIndustrys.BODY_DOSE);
        if (dose < FATAL) player.setData(CreateNuclearIndustrys.BODY_DOSE, Math.max(0f, dose - MILK_RELIEF));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        READINGS.remove(event.getEntity().getUUID());
    }
}
