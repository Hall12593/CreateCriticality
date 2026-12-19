package dev.hall127.criticality;

import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;
import java.util.Locale;

/**
 * A plant machine a Machine Gauge can read: a condenser, a pump, a turbine, a cooling tower and the
 * like. Sneak-right-click it with the gauge to link it; the gauge then reads it over the Signal
 * Cables, the machine strung to a Cable Hub like any instrument, on the reactor's network or one
 * of its own. Right-click the dial to step through what it shows.
 */
interface Metered {

    /** How a dial's scale is coloured. */
    enum Scale {
        /** A rate against the most it can do: green, amber near the limit. */
        LOAD,
        /** A supply that must not run dry: blue, amber when low. */
        SUPPLY,
        /** Something that must not fill up: green, amber, then red when nearly full. */
        BUILDUP,
        /** A setting or a speed: plain green. */
        PLAIN;

        int colour(float fraction) {
            return switch (this) {
                case LOAD -> fraction < 0.05f ? 0xFF6FC3DF : fraction < 0.9f ? 0xFF5CBF3A : 0xFFF0B429;
                case SUPPLY -> fraction < 0.2f ? 0xFFE0A030 : 0xFF3F76E4;
                case BUILDUP -> fraction > 0.9f ? 0xFFD83A2A : fraction > 0.7f ? 0xFFF0B429 : 0xFF5CBF3A;
                case PLAIN -> 0xFF5CBF3A;
            };
        }

        static Scale of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }
    }

    /**
     * One thing a machine shows: its id (for the lang key), a few letters for the dial, the value
     * as it reads, how far round the dial (0 to 1, or -1 for none) and how the scale is coloured.
     */
    record Meter(String id, String label, String value, float fraction, Scale scale) {
        String key() {
            return "criticality.meter." + id;
        }
    }

    /** The machine at pos, if it is loaded and can be read: one of this mod's, a gauge or pump of Create's, or one of Create: Power Grid's. */
    static Metered at(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) return null;
        var be = level.getBlockEntity(pos);
        if (be instanceof Metered m) return m;
        Metered gauge = KineticGauge.at(be);
        if (gauge == null) gauge = CreatePump.at(be);
        return gauge != null ? gauge : MotorSupply.AVAILABLE ? GridMachines.at(level, pos) : null;
    }

    /** Whether it runs, or for a valve or breaker lets anything through: a Mimic Board's traces light by it. */
    boolean running();

    /** Whether a machine that runs also moves anything: a pump may turn with nothing to pump. */
    default boolean moving() {
        return true;
    }

    /** What a Machine Gauge can show of it, in the order a click steps through them. */
    List<Meter> meters();

    /** Machines of equal kind can share a Mimic Board symbol; null for one that stands alone. */
    default Object kind() {
        return getClass();
    }

    /** How much it counts in the average of a bank: a big battery more than a small one. */
    default double weight() {
        return 1;
    }

    /** The machine's name, as in "Linked to {name}". */
    Component meteredName();

    /**
     * The blocks a Signal Cable (or a touching hub) may join it at: the block itself, or every
     * block of a machine made of several, so a gauge reads the group whichever block was clicked.
     */
    default java.util.Collection<net.minecraft.core.BlockPos> signalPoints() {
        return List.of(((net.minecraft.world.level.block.entity.BlockEntity) this).getBlockPos());
    }

    // ── Helpers for the machines ─────────────────────────────────────────────

    static Meter rate(String id, String label, float now, float most, Scale scale) {
        return new Meter(id, label, Math.round(now) + " mB/t", most <= 0 ? 0f : Mth.clamp(now / most, 0f, 1f), scale);
    }

    static Meter percent(String id, String label, float percent, Scale scale) {
        return new Meter(id, label, Math.round(percent) + "%", Mth.clamp(percent / 100f, 0f, 1f), scale);
    }

    static Meter rpm(float rpm, float top) {
        return new Meter("speed", "RPM", Math.round(Math.abs(rpm)) + " RPM", Mth.clamp(Math.abs(rpm) / top, 0f, 1f), Scale.PLAIN);
    }

    /** How full one tank of a handler is. */
    static Meter tank(String id, String label, IFluidHandler handler, int tank, Scale scale) {
        int capacity = handler.getTankCapacity(tank), amount = handler.getFluidInTank(tank).getAmount();
        float fraction = capacity <= 0 ? 0f : amount / (float) capacity;
        return new Meter(id, label, String.format(Locale.ROOT, "%d%%", Math.round(fraction * 100)), fraction, scale);
    }
}
