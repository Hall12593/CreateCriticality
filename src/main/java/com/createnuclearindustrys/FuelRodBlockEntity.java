package com.createnuclearindustrys;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * What a fuel rod has been through: how much of its uranium it has burnt, and the decay heat of
 * the fission products it holds.
 *
 * Burnup counts the energy the rod has made, in rated lives: 1 is a rod's whole rated life at
 * full power (Config fuelLifeDays). It only grows while a reactor runs, faster the more power the
 * rod itself makes, so a server that is off, or a reactor held at half power, burns nothing or
 * half as fast. Past 1 the rod is spent: it still fissions, ever more weakly.
 *
 * Decay heat is 1 for a rod that has run at full power for a long while. It builds up while the
 * rod makes power and dies away on its own afterwards, wherever the rod is: it is kept as a level
 * at a game time, so a rod in a chest or an unloaded chunk cools as well as one in sight.
 */
public class FuelRodBlockEntity extends BlockEntity implements IHaveGoggleInformation {

    /** Game ticks for decay heat to fall to 1/e: about half an hour of play. */
    static final float DECAY_TAU = 36000f;
    /** Game ticks of running at a power for decay heat to reach most (1 - 1/e) of it. */
    static final float DECAY_BUILD = 24000f;
    /** Below this decay heat a spent rod is cool enough to leave the pool. */
    static final float COOLED = 0.15f;

    /** A rod's history, as it rides on the item. Fresh rods carry none. */
    public record Fuel(float burnup, float decay, long decayAt) {
        public static final Codec<Fuel> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.fieldOf("burnup").forGetter(Fuel::burnup),
                Codec.FLOAT.fieldOf("decay").forGetter(Fuel::decay),
                Codec.LONG.fieldOf("decay_at").forGetter(Fuel::decayAt)).apply(i, Fuel::new));
        public static final StreamCodec<ByteBuf, Fuel> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Fuel::burnup, ByteBufCodecs.FLOAT, Fuel::decay, ByteBufCodecs.VAR_LONG, Fuel::decayAt, Fuel::new);

        /** Decay heat at game time now. */
        public float decayAt(long now) {
            return decayNow(decay, decayAt, now);
        }

        static Fuel of(ItemStack stack) {
            Fuel fuel = stack.get(CreateNuclearIndustrys.FUEL.get());
            return fuel == null ? new Fuel(0f, 0f, 0L) : fuel;
        }
    }

    float burnup, decay;
    long decayAt;
    /** What the client was last sent, so a rod is synced only when the goggles would show a change. */
    private int sentBurnup = -1, sentDecay = -1;

    public FuelRodBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    static float decayNow(float decay, long at, long now) {
        if (decay <= 0f) return 0f;
        return decay * (float) Math.exp(-Math.max(0L, now - at) / DECAY_TAU);
    }

    float decayNow() {
        return level == null ? decay : decayNow(decay, decayAt, level.getGameTime());
    }

    static long lifeTicks() {
        return Math.max(1L, Config.FUEL_LIFE_DAYS.get() * 24000L);
    }

    /**
     * How strongly this rod still fissions, as a share of a fresh rod's: a slow fall over its
     * rated life (the rods come out a little to make up for it), then a faster one once it is
     * spent, which the rods can no longer make up: the power sags, the rods burn slower for it,
     * and a reactor left on spent fuel coasts down over about another half life rather than
     * stopping.
     */
    static float reactivity(float burnup) {
        if (burnup <= 1f) return 1f - 0.03f * burnup;
        return Math.max(0.45f, 0.97f - 0.15f * (burnup - 1f));
    }

    /** The rod made this share of full power for the last {@code ticks} ticks, in a reactor. */
    void burn(float load, int ticks) {
        if (level == null) return;
        long now = level.getGameTime();
        boolean wasSpent = burnup >= 1f;
        burnup += Math.max(0f, load) * ticks / lifeTicks();
        float d = decayNow(decay, decayAt, now);
        if (load > d) d += (load - d) * Math.min(1f, ticks / DECAY_BUILD);
        decay = d;
        decayAt = now;
        setChanged();
        if (wasSpent != burnup >= 1f) markSpent();
        int b = Math.round(burnup * 100f), h = Math.round(d * 20f);
        if (b != sentBurnup || h != sentDecay) {
            sentBurnup = b;
            sentDecay = h;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** Shows the spent look once the rod is past its rated life. */
    void markSpent() {
        if (level == null || level.isClientSide()) return;
        BlockState state = getBlockState();
        if (state.hasProperty(UraniumFuelRod.SPENT) && state.getValue(UraniumFuelRod.SPENT) != burnup >= 1f)
            level.setBlock(worldPosition, state.setValue(UraniumFuelRod.SPENT, burnup >= 1f), Block.UPDATE_CLIENTS);
    }

    Fuel fuel() {
        return new Fuel(burnup, decay, decayAt);
    }

    // ── Saving, syncing and the item ─────────────────────────────────────────

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("Burnup", burnup);
        tag.putFloat("Decay", decay);
        tag.putLong("DecayAt", decayAt);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        burnup = tag.getFloat("Burnup");
        decay = tag.getFloat("Decay");
        decayAt = tag.getLong("DecayAt");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput input) {
        super.applyImplicitComponents(input);
        Fuel fuel = input.get(CreateNuclearIndustrys.FUEL.get());
        if (fuel == null) return;
        burnup = fuel.burnup();
        decay = fuel.decay();
        decayAt = fuel.decayAt();
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (burnup > 0f || decay > 0f) components.set(CreateNuclearIndustrys.FUEL.get(), fuel());
    }

    @Override
    public void removeComponentsFromTag(CompoundTag tag) {
        tag.remove("Burnup");
        tag.remove("Decay");
        tag.remove("DecayAt");
    }

    // ── Reading it ───────────────────────────────────────────────────────────

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.fuel.goggles.title")));
        describe(tooltip, fuel(), level == null ? 0L : level.getGameTime(), "    ");
        return true;
    }

    /** Burnup, what is left and decay heat, for the goggles and the item's tooltip. */
    static void describe(List<Component> lines, Fuel fuel, long now, String indent) {
        int percent = Math.round(fuel.burnup() * 100f);
        ChatFormatting colour = fuel.burnup() >= 1f ? ChatFormatting.RED : fuel.burnup() >= 0.85f ? ChatFormatting.GOLD : ChatFormatting.GREEN;
        lines.add(Component.literal(indent).append(Component.translatable("createnuclearindustrys.fuel.burnup", percent).withStyle(colour)));
        if (fuel.burnup() < 1f) {
            float days = (1f - fuel.burnup()) * Config.FUEL_LIFE_DAYS.get();
            lines.add(Component.literal(indent).append(Component.translatable("createnuclearindustrys.fuel.left",
                    String.format("%.0f", days), String.format("%.1f", days / 3f)).withStyle(ChatFormatting.GRAY)));
        } else {
            lines.add(Component.literal(indent).append(Component.translatable("createnuclearindustrys.fuel.spent").withStyle(ChatFormatting.RED)));
        }
        float heat = fuel.decayAt(now);
        if (heat >= 0.01f) {
            String key = heat >= 0.6f ? "very_hot" : heat >= COOLED ? "hot" : "warm";
            ChatFormatting c = heat >= 0.6f ? ChatFormatting.RED : heat >= COOLED ? ChatFormatting.GOLD : ChatFormatting.YELLOW;
            lines.add(Component.literal(indent).append(Component.translatable("createnuclearindustrys.fuel.decay." + key,
                    Math.round(heat * 100f)).withStyle(c)));
        }
    }

    static boolean isHot(ItemStack stack, Level level) {
        Fuel fuel = stack.get(CreateNuclearIndustrys.FUEL.get());
        return fuel != null && level != null && fuel.decayAt(level.getGameTime()) >= COOLED;
    }
}
