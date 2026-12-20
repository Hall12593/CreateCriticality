package dev.hall127.criticality;

import net.minecraft.util.Mth;

import java.util.function.IntSupplier;

/**
 * How hard fluid is pushed, as a share of a reactor's full pressure (1 is the 100 percent its panel
 * shows). Whatever moves fluid says so for as long as it pushes, and whatever holds pressure asks:
 * that way a push keeps its force through every valve on its way.
 *
 * <p>The server thread moves all fluid, so one field is enough.
 */
final class Pressure {

    private Pressure() {}

    /** Flow through one pipe for a difference of a full reactor's pressure; it goes with the square root, as through a nozzle. */
    static final float FULL_FLOW = IndustrialPumpBlockEntity.FULL_FLOW;

    /**
     * One push. A pump gives all it has up to {@code head - fade} and nothing from {@code head} on. A
     * vessel ({@code fade} 0) pushes by the difference in pressure, and {@code stiff} is how much its
     * own pressure drops for each mB it gives.
     */
    static final class Drive {
        final float head, fade, stiff;
        /** What it gave to vessels already in this push. */
        private int moved;

        private Drive(float head, float fade, float stiff) {
            this.head = head;
            this.fade = fade;
            this.stiff = stiff;
        }
    }

    /** Create's pumps and pipes, buckets, and whatever else does not say. */
    private static final Drive COPPER = new Drive(0.5f, 0.1f, 0f);
    /** Industrial Pumps and Circulating Water Pumps: past any reactor, and past what a tank can bear. */
    private static final Drive PUMP = new Drive(2.2f, 0.7f, 0f);

    /** A Nitrogen Generator: each bit more pressure slows it, down to nothing below where a Relief Valve opens. */
    private static final Drive COMPRESSOR = new Drive(1.6f, 1.6f, 0f);

    private static Drive now = COPPER;

    private static int with(Drive drive, IntSupplier push) {
        Drive was = now;
        now = drive;
        try {
            return push.getAsInt();
        } finally {
            now = was;
        }
    }

    static int byPump(IntSupplier push) {
        return with(PUMP, push);
    }

    static int byCompressor(IntSupplier push) {
        return with(COMPRESSOR, push);
    }

    static int byVessel(float pressure, float stiff, IntSupplier push) {
        return with(new Drive(pressure, 0f, stiff), push);
    }

    /** The highest pressure the push at hand can reach. */
    static float head() {
        return now.head;
    }

    /** Whether the push at hand comes from a pump too weak for this pressure. */
    static boolean tooWeak(float against) {
        return now.fade > 0f && now.head <= against;
    }

    /** What went through one connection this tick. */
    static final class Gate {
        private long tick = Long.MIN_VALUE;
        private int passed;

        private int passed(long at) {
            return tick == at ? passed : 0;
        }

        void pass(long at, int amount) {
            passed = passed(at) + amount;
            tick = at;
            now.moved += now.fade > 0f ? 0 : amount;
        }
    }

    /**
     * How much of {@code amount} the push at hand gets in against a pressure. Between vessels never
     * more than half of what would make them equal, so they settle instead of swinging.
     */
    static int against(float pressure, float stiff, Gate gate, long at, int amount) {
        float more = now.head - pressure;
        if (more <= 0f || amount <= 0) return 0;
        if (now.fade > 0f) return Math.min(amount, Mth.ceil(amount * Math.min(1f, more / now.fade)));
        return Math.max(0, Math.min(amount, Math.min((int) flow(more) - gate.passed(at), (int) settle(more, now.stiff + stiff) - now.moved)));
    }

    /** Flow through one pipe for a difference in pressure. */
    static float flow(float difference) {
        return FULL_FLOW * Mth.sqrt(Math.min(1f, Math.max(0f, difference)));
    }

    /** Half of what would make two vessels equal, where each mB changes the difference by {@code stiff}. */
    static float settle(float difference, float stiff) {
        return stiff <= 0f ? FULL_FLOW : Math.min(1e6f, 0.5f * difference / stiff);
    }
}
