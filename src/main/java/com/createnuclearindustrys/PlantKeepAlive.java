package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.world.chunk.TicketController;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps a running reactor's plant running with no player near. Minecraft runs nothing in a chunk
 * that is not loaded, and a reactor with any chunk round it stopped waits, paused; so while a
 * reactor is out of Shutdown it holds chunks itself, as far as the config says:
 *
 * <ul>
 * <li>OFF: none; it pauses whenever the player walks away (a Plant Anchor still works).</li>
 * <li>REACTOR: its own vessel and the few blocks round it.</li>
 * <li>NETWORK: that, and every chunk with something on a Signal Cable network wired to it: the
 * control room, hubs, cable ends and every machine on it (wired for a Machine Gauge, say).</li>
 * <li>NETWORK_AND_PIPES: that, and the Industrial Pipe lines from its ports, through pumps and
 * valves, to what they reach.</li>
 * </ul>
 *
 * It lets them go once the reactor is shut down, broken or no longer formed. The chunks stay
 * held across a restart while the reactor stands.
 */
final class PlantKeepAlive {

    private PlantKeepAlive() {}

    enum Mode { OFF, REACTOR, NETWORK, NETWORK_AND_PIPES }

    /** Ticks between looks at what to hold. */
    static final int CHECK_TICKS = 100;
    /** Pipes walked from one reactor at most. */
    private static final int MAX_PIPES = 16384;

    static final TicketController TICKETS = new TicketController(
            ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "reactor_keep_alive"),
            (level, helper) -> {
                for (BlockPos pos : List.copyOf(helper.getBlockTickets().keySet()))
                    if (!(level.getBlockState(pos).getBlock() instanceof ReactorControllerBlock)) helper.removeAllTickets(pos);
            });

    static Mode mode() {
        return Config.REACTOR_KEEP_LOADED.get();
    }

    /**
     * The chunks this reactor wants running, its own first, then the nearest; at most the
     * configured number. Empty when it should hold none.
     */
    static List<Long> wanted(ServerLevel level, ReactorControllerBlockEntity reactor, BlockPos min, BlockPos max, int reach) {
        Mode mode = mode();
        if (mode == Mode.OFF || !reactor.formed() || reactor.mode == ReactorControllerBlockEntity.MODE_SHUTDOWN) return List.of();
        LinkedHashSet<Long> own = new LinkedHashSet<>();
        for (int cx = (min.getX() - reach) >> 4; cx <= (max.getX() + reach) >> 4; cx++)
            for (int cz = (min.getZ() - reach) >> 4; cz <= (max.getZ() + reach) >> 4; cz++)
                own.add(ChunkPos.asLong(cx, cz));
        Set<Long> more = new HashSet<>();
        if (mode.ordinal() >= Mode.NETWORK.ordinal() && SignalNetwork.required())
            for (List<BlockPos> group : SignalNetwork.groups(level)) {
                boolean ours = false;
                for (BlockPos p : group) if (reactor.isWallBlock(p)) { ours = true; break; }
                if (!ours) continue;
                for (BlockPos p : group) {
                    more.add(ChunkPos.asLong(p));
                    // A machine of several blocks (a condenser group) runs as one: all of it
                    if (level.isLoaded(p) && level.getBlockEntity(p) instanceof Metered m)
                        for (BlockPos q : m.signalPoints()) more.add(ChunkPos.asLong(q));
                }
            }
        if (mode == Mode.NETWORK_AND_PIPES)
            for (BlockPos port : reactor.portPositions()) more.addAll(pipeChunks(level, port));
        more.removeAll(own);
        List<Long> sorted = new ArrayList<>(more);
        int ox = reactor.getBlockPos().getX() >> 4, oz = reactor.getBlockPos().getZ() >> 4;
        sorted.sort(java.util.Comparator.comparingLong(c -> {
            long dx = ChunkPos.getX(c) - ox, dz = ChunkPos.getZ(c) - oz;
            return dx * dx + dz * dz;
        }));
        List<Long> all = new ArrayList<>(own);
        all.addAll(sorted);
        int cap = Config.REACTOR_KEEP_LOADED_MAX.get();
        return all.size() > cap ? all.subList(0, cap) : all;
    }

    /**
     * The chunks an Industrial Pipe line from source runs through, on through pumps and valves,
     * with what it ends at. Only loaded chunks are walked: the rest is found once they are, and
     * then held.
     */
    static Set<Long> pipeChunks(ServerLevel level, BlockPos source) {
        Set<Long> chunks = new HashSet<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(source);
        queue.add(source);
        while (!queue.isEmpty() && seen.size() < MAX_PIPES) {
            BlockPos at = queue.poll();
            boolean isPipe = level.getBlockState(at).getBlock() instanceof IndustrialPipeBlock;
            for (Direction d : Direction.values()) {
                if (isPipe && !level.getBlockState(at).getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d))) continue;
                BlockPos next = at.relative(d);
                if (!level.isLoaded(next) || !seen.add(next)) continue;
                var state = level.getBlockState(next);
                if (!isPipe && !(state.getBlock() instanceof IndustrialPipeBlock)) continue;
                chunks.add(ChunkPos.asLong(next));
                // Along pipes, and through the pumps and valves on them; anything else is where it ends
                if (IndustrialPipeBlock.pipeLike(state)) queue.add(next);
            }
        }
        return chunks;
    }

    /** Holds the chunks in want and lets go of the rest of held; returns what is held now. */
    static Set<Long> hold(ServerLevel level, BlockPos owner, Collection<Long> held, Collection<Long> want) {
        Set<Long> now = new LinkedHashSet<>(want);
        for (long c : held)
            if (!now.contains(c)) TICKETS.forceChunk(level, owner, ChunkPos.getX(c), ChunkPos.getZ(c), false, true);
        for (long c : now)
            if (!held.contains(c)) TICKETS.forceChunk(level, owner, ChunkPos.getX(c), ChunkPos.getZ(c), true, true);
        return now;
    }
}
