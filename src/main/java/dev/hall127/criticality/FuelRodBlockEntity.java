package dev.hall127.criticality;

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

    /**
     * A rod's history, as it rides on the item. Fresh rods carry none. Iodine and xenon are as
     * they stood at decayAt, and decay on from there.
     */
    public record Fuel(float burnup, float decay, long decayAt, float iodine, float xenon, boolean mox, int grade) {
        public Fuel {
            grade = Math.clamp(grade, Enrichment.LOWEST, Enrichment.HIGHEST);
        }

        public Fuel(float burnup, float decay, long decayAt) {
            this(burnup, decay, decayAt, 0f, 0f, false, Enrichment.LOWEST);
        }

        /** An unused rod of a grade: always the same, so such rods stack. */
        static Fuel fresh(int grade) {
            return new Fuel(0f, 0f, 0L, 0f, 0f, false, grade);
        }

        public static final Codec<Fuel> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.fieldOf("burnup").forGetter(Fuel::burnup),
                Codec.FLOAT.fieldOf("decay").forGetter(Fuel::decay),
                Codec.LONG.fieldOf("decay_at").forGetter(Fuel::decayAt),
                Codec.FLOAT.optionalFieldOf("iodine", 0f).forGetter(Fuel::iodine),
                Codec.FLOAT.optionalFieldOf("xenon", 0f).forGetter(Fuel::xenon),
                Codec.BOOL.optionalFieldOf("mox", false).forGetter(Fuel::mox),
                // Rods from before there were grades have none written, and are of the lowest
                Codec.INT.optionalFieldOf("grade", Enrichment.LOWEST).forGetter(Fuel::grade)).apply(i, Fuel::new));
        // By hand: composite takes six fields at most
        public static final StreamCodec<ByteBuf, Fuel> STREAM_CODEC = StreamCodec.of((buf, fuel) -> {
            buf.writeFloat(fuel.burnup).writeFloat(fuel.decay);
            ByteBufCodecs.VAR_LONG.encode(buf, fuel.decayAt);
            buf.writeFloat(fuel.iodine).writeFloat(fuel.xenon).writeBoolean(fuel.mox).writeByte(fuel.grade);
        }, buf -> new Fuel(buf.readFloat(), buf.readFloat(), ByteBufCodecs.VAR_LONG.decode(buf),
                buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readByte()));

        /** Decay heat at game time now. */
        public float decayAt(long now) {
            return decayNow(decay, decayAt, now, mox);
        }

        static Fuel of(ItemStack stack) {
            Fuel fuel = stack.get(Criticality.FUEL.get());
            return fuel == null ? new Fuel(0f, 0f, 0L) : fuel;
        }
    }

    float burnup, decay;
    long decayAt;
    /**
     * Iodine and xenon in this rod, in units of what a rod settles at running at full power. A
     * rod's own, so a poisoned rod takes its poison out of the core with it, and a fresh one
     * comes in clean. False only for a rod saved before rods kept their own: the reactor fills it in.
     */
    float iodine, xenon;
    boolean poisonKnown = true;
    /**
     * MOX fuel: plutonium in uranium. It keeps its reactivity longer as it burns, but gives fewer
     * delayed neutrons (the reactor answers faster, and goes prompt critical sooner), takes
     * neutrons from the control rods and the xenon, and is hotter and more radioactive spent.
     */
    boolean mox;
    /** How far its uranium is enriched, in percent: 3, 4 or 5 (Enrichment). MOX has no grades. */
    int grade = Enrichment.LOWEST;
    /** What the client was last sent, so a rod is synced only when the goggles would show a change. */
    private int sentBurnup = -1, sentDecay = -1;

    public FuelRodBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** MOX's americium and curium keep it warm for longer: it stays half as long again in the pool. */
    static final float MOX_DECAY_TAU = 1.5f * DECAY_TAU;

    static float decayNow(float decay, long at, long now, boolean mox) {
        if (decay <= 0f) return 0f;
        return decay * (float) Math.exp(-Math.max(0L, now - at) / (mox ? MOX_DECAY_TAU : DECAY_TAU));
    }

    float decayNow() {
        return level == null ? decay : decayNow(decay, decayAt, level.getGameTime(), mox);
    }

    static long lifeTicks() {
        return Math.max(1L, Realism.fuelLifeDays() * 24000L);
    }

    /**
     * How strongly this rod still fissions, as a share of a fresh rod's: a slow fall over its
     * rated life (the rods come out a little to make up for it), then a faster one once it is
     * spent, which the rods can no longer make up: the power sags, the rods burn slower for it,
     * and a reactor left on spent fuel coasts down over about another half life rather than
     * stopping.
     */
    static float reactivity(float burnup) {
        return reactivity(burnup, false);
    }

    /** MOX loses less as it burns: the uranium in it breeds new plutonium as the old burns away. */
    static float reactivity(float burnup, boolean mox) {
        return reactivity(burnup, mox, Enrichment.LOWEST);
    }

    /**
     * Fuel of a higher grade starts out stronger, and has burnt down to the same as any other by the
     * end of its longer life. The control rods have to hold what it has more until then.
     */
    static float reactivity(float burnup, boolean mox, int grade) {
        float slope = mox ? 0.02f : 0.03f, extra = Enrichment.extra(grade);
        if (burnup <= 1f) return 1f + extra - (slope + extra) * burnup;
        return Math.max(0.45f, 1f - slope - 0.15f * (burnup - 1f));
    }

    /** The rod made this share of full power for the last {@code ticks} ticks, in a reactor. */
    void burn(float load, int ticks) {
        if (level == null) return;
        long now = level.getGameTime();
        boolean wasSpent = burnup >= 1f;
        // Out of a reactor, or one that was not running, the poison only decayed meanwhile
        if (decayAt > 0L && now - decayAt > ticks) decayPoison(now - decayAt - ticks);
        // Then the ticks just run, in steps short enough to stay steady
        for (int step = 0; step < ticks; step += 5) {
            int dt = Math.min(5, ticks - step);
            float l = Math.max(0f, load);
            float i = iodine, x = xenon;
            iodine = i + dt * (ReactorControllerBlockEntity.IODINE_MADE * l - ReactorControllerBlockEntity.IODINE_DECAY * i);
            xenon = Math.max(0f, x + dt * (ReactorControllerBlockEntity.XENON_MADE * l + ReactorControllerBlockEntity.IODINE_DECAY * i
                    - (ReactorControllerBlockEntity.XENON_DECAY + ReactorControllerBlockEntity.XENON_BURN * l) * x));
        }
        burnup += Math.max(0f, load) * ticks / (lifeTicks() * Enrichment.life(grade));
        float d = decayNow(decay, decayAt, now, mox);
        if (load > d) d += (load - d) * Math.min(1f, ticks / DECAY_BUILD);
        decay = d;
        decayAt = now;
        // Not setChanged: a whole core does this at once, and no comparator reads a rod
        level.blockEntityChanged(worldPosition);
        if (wasSpent != burnup >= 1f) markSpent();
        int b = Math.round(burnup * 100f), h = Math.round(d * 20f);
        if (b != sentBurnup || h != sentDecay) {
            sentBurnup = b;
            sentDecay = h;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** Shows the spent look once the rod is past its rated life, and the MOX look for MOX. */
    void markSpent() {
        if (level == null || level.isClientSide()) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(UraniumFuelRod.SPENT)) return;
        BlockState look = state.setValue(UraniumFuelRod.SPENT, burnup >= 1f).setValue(UraniumFuelRod.MOX, mox);
        if (look != state) level.setBlock(worldPosition, look, Block.UPDATE_CLIENTS);
    }

    /** Takes a rod item's history, and its kind, as it goes into the world. */
    void fromItem(ItemStack stack) {
        applyComponentsFromItemStack(stack);
        if (stack.is(Criticality.MOX_FUEL_ROD_ITEM.get())) mox = true;
        if (stack.is(Criticality.SPENT_FUEL_ROD.get()) && burnup < 1f) burnup = 1f;
        setChanged();
        markSpent();
    }

    /** Iodine decays into xenon and xenon decays away, over this many ticks with no neutrons. */
    void decayPoison(long ticks) {
        if (ticks <= 0L || iodine <= 0f && xenon <= 0f) return;
        double li = ReactorControllerBlockEntity.IODINE_DECAY, lx = ReactorControllerBlockEntity.XENON_DECAY;
        double ei = Math.exp(-li * ticks), ex = Math.exp(-lx * ticks);
        float i0 = iodine;
        iodine = (float) (i0 * ei);
        xenon = (float) (xenon * ex + i0 * li / (lx - li) * (ei - ex));
    }

    Fuel fuel() {
        return new Fuel(burnup, decay, decayAt, iodine, xenon, mox, grade);
    }

    // ── Saving, syncing and the item ─────────────────────────────────────────

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("Burnup", burnup);
        tag.putFloat("Decay", decay);
        tag.putLong("DecayAt", decayAt);
        tag.putFloat("Iodine", iodine);
        tag.putFloat("Xenon", xenon);
        if (mox) tag.putBoolean("Mox", true);
        if (grade != Enrichment.LOWEST) tag.putInt("Grade", grade);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        burnup = tag.getFloat("Burnup");
        decay = tag.getFloat("Decay");
        decayAt = tag.getLong("DecayAt");
        iodine = tag.getFloat("Iodine");
        xenon = tag.getFloat("Xenon");
        poisonKnown = tag.contains("Xenon");
        mox = tag.getBoolean("Mox");
        grade = tag.contains("Grade") ? Math.clamp(tag.getInt("Grade"), Enrichment.LOWEST, Enrichment.HIGHEST) : Enrichment.LOWEST;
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
        Fuel fuel = input.get(Criticality.FUEL.get());
        if (fuel == null) return;
        burnup = fuel.burnup();
        decay = fuel.decay();
        decayAt = fuel.decayAt();
        iodine = fuel.iodine();
        xenon = fuel.xenon();
        mox = fuel.mox();
        grade = fuel.grade();
        poisonKnown = true;
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (irradiated()) components.set(Criticality.FUEL.get(), fuel());
        else if (grade != Enrichment.LOWEST) components.set(Criticality.FUEL.get(), Fuel.fresh(grade));
    }

    /**
     * Whether the rod has seen enough neutrons to tell from a fresh one. A rod that sat in a core
     * that never really ran (shut down, or still being loaded) picks up only a trace of burnup and
     * poison: it comes out as a plain fresh rod, so such rods stack again.
     */
    boolean irradiated() {
        return burnup >= 1e-5f || decayNow() >= 1e-3f || xenon >= 0.01f || iodine >= 0.01f;
    }

    @Override
    public void removeComponentsFromTag(CompoundTag tag) {
        tag.remove("Burnup");
        tag.remove("Decay");
        tag.remove("DecayAt");
        tag.remove("Iodine");
        tag.remove("Xenon");
        tag.remove("Mox");
        tag.remove("Grade");
    }

    // ── Reading it ───────────────────────────────────────────────────────────

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        tooltip.add(Component.literal("    ").append(Component.translatable("criticality.fuel.goggles.title")));
        describe(tooltip, fuel(), level == null ? 0L : level.getGameTime(), "    ");
        return GoggleText.wrap(tooltip);
    }

    /** Burnup, what is left and decay heat, for the goggles and the item's tooltip. */
    static void describe(List<Component> lines, Fuel fuel, long now, String indent) {
        if (fuel.mox()) lines.add(Component.literal(indent).append(Component.translatable("criticality.fuel.mox").withStyle(ChatFormatting.GOLD)));
        else lines.add(Component.literal(indent).append(Component.translatable("criticality.fuel.grade", fuel.grade()).withStyle(ChatFormatting.AQUA)));
        int percent = Math.round(fuel.burnup() * 100f);
        ChatFormatting colour = fuel.burnup() >= 1f ? ChatFormatting.RED : fuel.burnup() >= 0.85f ? ChatFormatting.GOLD : ChatFormatting.GREEN;
        lines.add(Component.literal(indent).append(Component.translatable("criticality.fuel.burnup", percent).withStyle(colour)));
        if (fuel.burnup() < 1f) {
            float days = (1f - fuel.burnup()) * Realism.shownFuelLife() * Enrichment.life(fuel.grade());
            lines.add(Component.literal(indent).append(Component.translatable("criticality.fuel.left",
                    String.format("%.0f", days), String.format("%.1f", days / 3f)).withStyle(ChatFormatting.GRAY)));
        } else {
            lines.add(Component.literal(indent).append(Component.translatable("criticality.fuel.spent").withStyle(ChatFormatting.RED)));
        }
        float heat = fuel.decayAt(now);
        if (heat >= 0.01f) {
            String key = heat >= 0.6f ? "very_hot" : heat >= COOLED ? "hot" : "warm";
            ChatFormatting c = heat >= 0.6f ? ChatFormatting.RED : heat >= COOLED ? ChatFormatting.GOLD : ChatFormatting.YELLOW;
            lines.add(Component.literal(indent).append(Component.translatable("criticality.fuel.decay." + key,
                    Math.round(heat * 100f)).withStyle(c)));
        }
    }

    static boolean isHot(ItemStack stack, Level level) {
        Fuel fuel = stack.get(Criticality.FUEL.get());
        return fuel != null && level != null && fuel.decayAt(level.getGameTime()) >= COOLED;
    }
}
