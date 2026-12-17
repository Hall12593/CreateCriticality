package dev.hall127.criticality;

import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;

/**
 * Client side: spaces out the restarts of a looping sound the game dropped or refused, as it does
 * with the volume at zero or too many sounds playing. Started again every tick, such a loop
 * stutters on its first moment.
 */
final class LoopRetry {

    private static final int WAIT_TICKS = 40;
    private static final Map<Object, Long> DROPPED = new HashMap<>();

    private LoopRetry() {}

    /** The loop under this key stopped without being told to. */
    static void dropped(Object key) {
        DROPPED.put(key, now());
    }

    /** Whether the loop under this key may start: not within two seconds of being dropped. */
    static boolean mayStart(Object key) {
        Long at = DROPPED.get(key);
        if (at == null) return true;
        long since = now() - at;
        if (since >= 0 && since < WAIT_TICKS) return false;
        DROPPED.remove(key);
        return true;
    }

    private static long now() {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime();
    }
}
