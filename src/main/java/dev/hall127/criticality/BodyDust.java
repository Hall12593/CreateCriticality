package dev.hall127.criticality;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;

import java.util.List;

/**
 * Radioactive dust on the outside of players, for each part of the body, in mSv/h. It settles on the
 * armour over that part, or on the skin where there is none; armour keeps what is on it when taken off.
 * Dirty boots leave some on clean floors. Water washes it off.
 */
@EventBusSubscriber(modid = Criticality.MODID)
final class BodyDust {
    static final int HEAD = 0, BODY = 1, LEGS = 2, FEET = 3;
    static final int PARTS = 4;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** Each part is this much of what lies around the body: all of them alike give the figure of one. */
    static final float SHARE = 1f / PARTS;
    /** Dust wears off to half in a Minecraft day. */
    private static final float HALF_LIFE = 24000f;
    private static final float CLEAN = 0.05f;

    /** Dust on a part, as of a game time, so that nothing has to be written while it fades. */
    record Dust(float amount, long since) {
        static final Dust NONE = new Dust(0f, 0L);
        static final Codec<Dust> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.fieldOf("amount").forGetter(Dust::amount),
                Codec.LONG.fieldOf("since").forGetter(Dust::since)
        ).apply(i, Dust::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Dust> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Dust::amount, ByteBufCodecs.VAR_LONG, Dust::since, Dust::new);

        float now(long time) {
            float left = amount * (float) Math.pow(0.5, Math.max(0, time - since) / HALF_LIFE);
            return left < CLEAN ? 0f : left;
        }
    }

    /** Dust on the bare skin of each part. */
    record Skin(List<Dust> parts) {
        static final Skin CLEAN = new Skin(List.of(Dust.NONE, Dust.NONE, Dust.NONE, Dust.NONE));
        static final Codec<Skin> CODEC = Dust.CODEC.listOf(PARTS, PARTS).xmap(Skin::new, Skin::parts);

        Skin with(int part, Dust dust) {
            List<Dust> next = new java.util.ArrayList<>(parts);
            next.set(part, dust);
            return new Skin(List.copyOf(next));
        }
    }

    // How each source dirties a part: up to so much, and this share of what is missing each second
    private static final float FROM_GROUND = 0.5f, FROM_GROUND_LEGS = 0.15f, GROUND_PER_SECOND = 0.05f;
    private static final float FROM_FLUID = 60f, FLUID_PER_SECOND = 0.15f;
    private static final float FROM_FUMES = 120f, FUMES_PER_SECOND = 0.05f;
    private static final float FROM_POWDER = 8f, POWDER_PER_SECOND = 0.05f;
    /** Share washed off each second under water and in the rain. */
    private static final float WASHED = 0.08f, WASHED_BY_RAIN = 0.01f;
    /** Share of the dust on a piece of armour that comes onto the skin when it is taken off. */
    private static final float TAKING_OFF = 0.1f;

    // Footprints: boots this dirty leave a share of it on each block, never more than wears off in about a day
    private static final float LEAVES_TRACES = 1f, TRACE_SHARE = 0.02f, TRACE_MOST = 0.5f;

    private BodyDust() {}

    /** Dust on what is outermost on a part. */
    static float on(Player player, int part) {
        ItemStack worn = player.getItemBySlot(SLOTS[part]);
        return worn.isEmpty() ? skin(player, part) : on(worn, player.level().getGameTime());
    }

    static float skin(Player player, int part) {
        return player.getData(Criticality.SKIN_DUST).parts().get(part).now(player.level().getGameTime());
    }

    static float on(ItemStack stack, long time) {
        Dust dust = stack.get(Criticality.DUST.get());
        return dust == null ? 0f : dust.now(time);
    }

    /** Everything on a part: skin and what is worn over it. */
    static float all(Player player, int part) {
        float skin = skin(player, part);
        return player.getItemBySlot(SLOTS[part]).isEmpty() ? skin : skin + on(player, part);
    }

    private static void setSkin(Player player, int part, float amount) {
        player.setData(Criticality.SKIN_DUST, player.getData(Criticality.SKIN_DUST)
                .with(part, amount < CLEAN ? Dust.NONE : new Dust(amount, player.level().getGameTime())));
    }

    private static void setOn(Player player, int part, float amount) {
        ItemStack worn = player.getItemBySlot(SLOTS[part]);
        if (worn.isEmpty()) setSkin(player, part, amount);
        else if (amount < CLEAN) worn.remove(Criticality.DUST.get());
        else worn.set(Criticality.DUST.get(), new Dust(amount, player.level().getGameTime()));
    }

    /** Brings a part nearer to how dirty its surroundings are, by a share of what is missing. */
    static void dirty(Player player, int part, float most, float share) {
        float held = on(player, part), more = (most - held) * share;
        // Small steps are left out: each one is sent to the players around
        if (more > Math.max(CLEAN, held * 0.02f)) setOn(player, part, held + more);
    }

    /** Takes a share of the dust off a part, off the skin only where nothing covers it; returns how much came off. */
    static float wash(Player player, int part, float share) {
        float held = on(player, part);
        if (held <= 0f) return 0f;
        float left = held * (1f - share);
        // The last of it goes at once, not in ever smaller steps
        if (left < 0.5f) left = 0f;
        setOn(player, part, left);
        return held - left;
    }

    /** Once a second: what settles on the player, and what water takes off. */
    static void second(ServerPlayer player, float ground, float fluid, float fumes, float powder) {
        if (Contamination.enabled() && !player.isCreative() && !player.isSpectator()) {
            if (player.onGround()) {
                dirty(player, FEET, ground * FROM_GROUND, GROUND_PER_SECOND);
                dirty(player, LEGS, ground * FROM_GROUND_LEGS, GROUND_PER_SECOND);
            }
            for (int part = 0; part < PARTS; part++) {
                dirty(player, part, fluid * FROM_FLUID, FLUID_PER_SECOND);
                dirty(player, part, fumes * FROM_FUMES, FUMES_PER_SECOND);
            }
            dirty(player, BODY, powder * FROM_POWDER, POWDER_PER_SECOND);
        }
        if (fluid > 0f) return;
        boolean rain = player.level().isRainingAt(BlockPos.containing(player.getX(), player.getBoundingBox().maxY, player.getZ()));
        double[] heights = {player.getBbHeight() * 0.9, player.getBbHeight() * 0.55, player.getBbHeight() * 0.25, 0.1};
        for (int part = 0; part < PARTS; part++) {
            if (inWater(player, heights[part])) wash(player, part, WASHED);
            else if (rain) wash(player, part, WASHED_BY_RAIN);
        }
    }

    private static boolean inWater(Player player, double height) {
        BlockPos at = BlockPos.containing(player.getX(), player.getY() + height, player.getZ());
        FluidState fluid = player.level().getFluidState(at);
        return fluid.is(net.minecraft.tags.FluidTags.WATER) && !RadiationDose.isReactorFluid(fluid)
                && player.getY() + height < at.getY() + fluid.getHeight(player.level(), at);
    }

    /** Beta and gamma together from dust on the bare skin, in mSv/h; what is on armour counts with the inventory. */
    static float skinRate(Player player) {
        float sum = 0f;
        for (int part = 0; part < PARTS; part++) sum += skin(player, part);
        return sum * SHARE;
    }

    /** All the dust on a player that can be breathed in, in mSv/h. */
    static float total(Player player) {
        float sum = 0f;
        for (int part = 0; part < PARTS; part++) sum += all(player, part);
        return sum;
    }

    /** A step onto a new block: dirty boots leave a trace. */
    static void step(ServerPlayer player, BlockPos onto) {
        if (!Config.CONTAMINATED_FOOTPRINTS.get() || !Contamination.enabled()) return;
        float boots = on(player, FEET);
        BlockState floor = player.level().getBlockState(onto);
        if (boots < LEAVES_TRACES || floor.getCollisionShape(player.level(), onto).isEmpty()) return;
        float trace = Math.min(TRACE_MOST, boots * TRACE_SHARE);
        if (Contamination.at(player.serverLevel(), onto) >= trace) return;
        Contamination.add(player.serverLevel(), onto, trace, TRACE_MOST);
        setOn(player, FEET, boots * (1f - TRACE_SHARE));
    }

    /** Dirty armour taken off leaves some of it on the skin. */
    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive() || ItemStack.isSameItem(event.getFrom(), event.getTo())) return;
        float dust = on(event.getFrom(), player.level().getGameTime()) * TAKING_OFF;
        for (int part = 0; part < PARTS; part++)
            if (SLOTS[part] == event.getSlot() && dust > skin(player, part)) setSkin(player, part, dust);
    }
}
