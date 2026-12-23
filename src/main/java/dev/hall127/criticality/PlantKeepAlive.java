package dev.hall127.criticality;

import com.simibubi.create.content.fluids.tank.FluidTankBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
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
 * <li>NETWORK_AND_PIPES: that, and the whole steam and cooling circuit on its ports: pipes, pumps,
 * turbines, condensers and cooling towers.</li>
 * </ul>
 *
 * It lets them go once the reactor is shut down, broken or no longer formed; with
 * NETWORK_AND_PIPES a shut down reactor holds on while pumps still move something round its
 * circuit. The chunks stay held across a restart while the reactor stands.
 */
final class PlantKeepAlive {

    private PlantKeepAlive() {}

    enum Mode { OFF, REACTOR, NETWORK, NETWORK_AND_PIPES }

    /** Ticks between looks at what to hold. */
    static final int CHECK_TICKS = 100;
    /** Blocks walked from one reactor at most. */
    private static final int MAX_BLOCKS = 32768;
    /** Ticks after which a plant whose pipes have not changed is walked again. */
    private static final int WALK_TICKS = 1200;
    /** Ticks a shut down reactor goes on holding its plant after the last pump stopped moving anything. */
    static final int IDLE_TICKS = 600;

    static final TicketController TICKETS = new TicketController(
            ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "reactor_keep_alive"),
            (level, helper) -> {
                for (BlockPos pos : List.copyOf(helper.getBlockTickets().keySet()))
                    if (!(level.getBlockState(pos).getBlock() instanceof ReactorControllerBlock)) helper.removeAllTickets(pos);
            });

    static Mode mode() {
        return Config.REACTOR_KEEP_LOADED.get();
    }

    /**
     * The chunks this reactor wants running, its own first, then its circuit, then the rest; at most the
     * configured number. Empty when it should hold none.
     */
    static List<Long> wanted(ServerLevel level, ReactorControllerBlockEntity reactor, BlockPos min, BlockPos max, int reach,
                             Circuit circuit, boolean inUse) {
        Mode mode = mode();
        if (mode == Mode.OFF || !reactor.formed() || !inUse) return List.of();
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
                    if (Metered.at(level, p) instanceof Metered m)
                        for (BlockPos q : m.signalPoints()) more.add(ChunkPos.asLong(q));
                }
            }
        // What cools it comes before what only watches it, the nearest of each first
        int ox = reactor.getBlockPos().getX() >> 4, oz = reactor.getBlockPos().getZ() >> 4;
        java.util.Comparator<Long> nearest = java.util.Comparator.comparingLong(c -> {
            long dx = ChunkPos.getX(c) - ox, dz = ChunkPos.getZ(c) - oz;
            return dx * dx + dz * dz;
        });
        LinkedHashSet<Long> found = new LinkedHashSet<>(own);
        if (circuit != null) circuit.chunks().stream().sorted(nearest).forEach(found::add);
        more.stream().sorted(nearest).forEach(found::add);
        List<Long> all = new ArrayList<>(found);
        int cap = Config.REACTOR_KEEP_LOADED_MAX.get();
        return all.size() > cap ? all.subList(0, cap) : all;
    }

    /**
     * What a reactor's steam and cooling water run through, found by walking it from the reactor's ports.
     *
     * @param chunks   every chunk with a part of it
     * @param pumps    the pumps on it
     * @param complete whether all of it was loaded; if not, the rest is found on a later walk
     * @param version  the pipes' version it was walked at
     * @param at       the game time it was walked at
     */
    record Circuit(Set<Long> chunks, List<BlockPos> pumps, boolean complete, int version, long at) {

        /** Walked again when pipes change, while part of it was not loaded, and now and then for the rest. */
        boolean stale(long now) {
            return !complete || version != IndustrialPipes.version() || now - at >= WALK_TICKS;
        }

        /** Whether any of its pumps moved something in the last second. */
        boolean moving(ServerLevel level) {
            for (BlockPos pos : pumps) {
                if (!level.isLoaded(pos)) continue;
                BlockEntity be = level.getBlockEntity(pos);
                if (be instanceof IndustrialPumpBlockEntity pump && pump.flow > 0
                        || be instanceof LargePump.DriveBlockEntity drive && drive.flow > 0) return true;
            }
            return false;
        }
    }

    /** The blocks that carry the circuit on to others of their kind they touch. */
    private enum Part {
        NONE, PIPE, INLINE, CONDENSER, PUMP, TANK, BASIN, SPRAYER, TURBINE, PRESSURIZER, GENERATOR;

        static Part of(BlockState state) {
            Block block = state.getBlock();
            if (block instanceof IndustrialPipeBlock) return PIPE;
            if (IndustrialPipeBlock.pipeLike(state)) return INLINE;
            if (block instanceof CondenserBlock || block instanceof CondenserPortBlock) return CONDENSER;
            if (block instanceof LargePump.NozzleBlock || block instanceof LargePump.MotorCasingBlock
                    || block instanceof LargePump.DriveBlock || state.is(Criticality.PUMP_CASING.get())) return PUMP;
            if (block instanceof FluidTankBlock) return TANK;
            if (block instanceof CoolingTower.BasinBlock) return BASIN;
            if (block instanceof CoolingTower.SprayerBlock) return SPRAYER;
            if (block instanceof TurbinePortBlock) return TURBINE;
            if (block instanceof Pressurizer.PressurizerBlock) return PRESSURIZER;
            if (block instanceof SteamGenerator.GeneratorBlock) return GENERATOR;
            return NONE;
        }
    }

    /**
     * Walks the circuit from the reactor's ports: along Industrial Pipes, pumps and valves, through
     * turbines, condensers, Circulating Water Pumps and fluid tanks, and down cooling towers to their
     * basins. Only loaded chunks are walked: the rest is found once they are, and then held.
     */
    static Circuit circuit(ServerLevel level, Collection<BlockPos> ports) {
        Set<Long> chunks = new HashSet<>();
        List<BlockPos> pumps = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>(ports);
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(ports);
        boolean complete = true;
        while (!queue.isEmpty() && seen.size() < MAX_BLOCKS) {
            BlockPos at = queue.poll();
            BlockState state = level.getBlockState(at);
            Part part = Part.of(state);
            switch (part) {
                case INLINE -> {
                    if (state.getBlock() instanceof IndustrialPumpBlock) pumps.add(at);
                }
                case PUMP -> {
                    // The motor looks at its build only with everything round it running
                    if (state.getBlock() instanceof LargePump.DriveBlock) {
                        pumps.add(at);
                        around(chunks, at, LargePump.REACH);
                    }
                }
                case CONDENSER -> around(chunks, at, CondenserBlockEntity.FAN_REACH + 1);
                // Its heaters stand beside it
                case PRESSURIZER -> around(chunks, at, 1);
                case SPRAYER -> {
                    BlockPos basin = CoolingTower.scan(level, at).basin();
                    if (basin != null && seen.add(basin)) queue.add(basin);
                }
                case TURBINE -> {
                    if (level.getBlockEntity(at) instanceof TurbinePortBlockEntity port && port.bearing != null
                            && level.isLoaded(port.bearing)
                            && level.getBlockEntity(port.bearing) instanceof TurbineBearingBlockEntity turbine) {
                        turbine.addChunks(chunks);
                        for (BlockPos p : turbine.portPositions()) if (seen.add(p)) queue.add(p);
                    } else complete = false;
                }
                default -> {}
            }
            for (Direction d : Direction.values()) {
                if (part == Part.PIPE && !state.getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d))) continue;
                BlockPos next = at.relative(d);
                if (seen.contains(next)) continue;
                if (!level.isLoaded(next)) {
                    // Only a pipe is sure to go on over there
                    if (part == Part.PIPE) {
                        chunks.add(ChunkPos.asLong(next));
                        complete = false;
                    }
                    continue;
                }
                BlockState beyond = level.getBlockState(next);
                Part to = Part.of(beyond);
                // A pipe leads into whatever it is joined to; anything else into pipes joined to it,
                // pumps and valves, and more of its own kind
                boolean joined = switch (to) {
                    case PIPE -> beyond.getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d.getOpposite()));
                    case INLINE -> true;
                    default -> part == Part.PIPE || part == Part.INLINE && to != Part.NONE || part == to && to != Part.NONE;
                };
                if (!joined) continue;
                seen.add(next);
                chunks.add(ChunkPos.asLong(next));
                if (to != Part.NONE) queue.add(next);
            }
        }
        return new Circuit(chunks, pumps, complete, IndustrialPipes.version(), level.getGameTime());
    }

    /** Adds the chunks within reach blocks of pos. */
    static void around(Set<Long> chunks, BlockPos pos, int reach) {
        for (int cx = (pos.getX() - reach) >> 4; cx <= (pos.getX() + reach) >> 4; cx++)
            for (int cz = (pos.getZ() - reach) >> 4; cz <= (pos.getZ() + reach) >> 4; cz++)
                chunks.add(ChunkPos.asLong(cx, cz));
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
