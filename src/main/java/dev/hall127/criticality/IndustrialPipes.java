package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Finds what an industrial pipe network reaches, and moves fluid into it. */
@net.neoforged.fml.common.EventBusSubscriber(modid = Criticality.MODID)
public final class IndustrialPipes {

    /** The most pipes one network may hold; more than that and the rest is not searched. */
    private static final int MAX_PIPES = 4096;

    /** A face of a block the network can hand fluid to. */
    record Outlet(BlockPos pos, Direction side) {}

    /** A network searched from {@code pos}: through one side only, or every side when null. */
    private record Key(BlockPos pos, Direction side) {}

    private static final java.util.concurrent.atomic.AtomicInteger VERSION = new java.util.concurrent.atomic.AtomicInteger();
    /** Some network was searched only up to an unloaded chunk: search again when chunks load. */
    private static volatile boolean cutShort;
    private static final Map<Level, Cache> CACHES = new WeakHashMap<>();

    private static final class Cache {
        int version = -1;
        final Map<Key, List<Outlet>> outlets = new HashMap<>();
    }

    private IndustrialPipes() {}

    /** Any pipe placed, removed or reconnected anywhere: every network is searched again. */
    static void changed() {
        VERSION.incrementAndGet();
    }

    /** Goes up with every change to any pipe. */
    static int version() {
        return VERSION.get();
    }

    @net.neoforged.bus.api.SubscribeEvent
    static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (event.getLevel().isClientSide()) return;
        chunkLoaded();
        CondenserBlockEntity.chunkLoaded();
        PressureTank.chunkLoaded();
        BoxVessel.chunkLoaded();
    }

    /** A chunk loaded: a network that ended at the edge of the loaded world may go on further now. */
    static void chunkLoaded() {
        if (cutShort) {
            cutShort = false;
            changed();
        }
    }

    /**
     * How many of these outlets lie outside the simulation distance: loaded, so fluid still goes
     * in, but not running, so a sprayer there never sprays and a pump there never pumps.
     */
    static int asleep(Level level, java.util.Collection<Outlet> outlets) {
        int count = 0;
        for (Outlet o : outlets) if (!level.shouldTickBlocksAt(o.pos())) count++;
        return count;
    }

    /** For a face that takes a pipe but gives and takes nothing through it: the reactor's water runs there without being counted. */
    static final IFluidHandler NOTHING = new IFluidHandler() {
        @Override public int getTanks() { return 0; }
        @Override public FluidStack getFluidInTank(int tank) { return FluidStack.EMPTY; }
        @Override public int getTankCapacity(int tank) { return 0; }
        @Override public boolean isFluidValid(int tank, FluidStack stack) { return false; }
        @Override public int fill(FluidStack resource, FluidAction action) { return 0; }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
        @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
    };

    /** Every pipe joined to this one, itself included. */
    static Set<BlockPos> network(Level level, BlockPos pipe) {
        Set<BlockPos> seen = new LinkedHashSet<>(Set.of(pipe.immutable()));
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(seen);
        while (!queue.isEmpty() && seen.size() <= MAX_PIPES) {
            BlockPos at = queue.poll();
            BlockState state = level.getBlockState(at);
            for (Direction d : Direction.values()) {
                BlockPos next = at.relative(d);
                if (state.getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d)) && level.isLoaded(next)
                        && level.getBlockState(next).getBlock() instanceof IndustrialPipeBlock && seen.add(next)) queue.add(next);
            }
        }
        return seen;
    }

    /** True when an industrial pipe touches this block. */
    static boolean attached(Level level, BlockPos pos) {
        for (Direction d : Direction.values())
            if (level.getBlockState(pos.relative(d)).getBlock() instanceof IndustrialPipeBlock) return true;
        return false;
    }

    /** Every outlet the pipes around {@code source} reach, the source itself left out. */
    static List<Outlet> outlets(Level level, BlockPos source) {
        return cached(level, new Key(source.immutable(), null));
    }

    /**
     * What {@code source} reaches through one side: the pipe network there, or the block itself
     * when it is no pipe.
     */
    static List<Outlet> outlets(Level level, BlockPos source, Direction side) {
        BlockPos next = source.relative(side);
        if (!(level.getBlockState(next).getBlock() instanceof IndustrialPipeBlock))
            return List.of(new Outlet(next, side.getOpposite()));
        return cached(level, new Key(source.immutable(), side));
    }

    private static List<Outlet> cached(Level level, Key key) {
        Cache cache = CACHES.computeIfAbsent(level, l -> new Cache());
        int version = VERSION.get();
        if (cache.version != version) {
            cache.outlets.clear();
            cache.version = version;
        }
        return cache.outlets.computeIfAbsent(key, k -> search(level, k));
    }

    private static List<Outlet> search(Level level, Key key) {
        BlockPos source = key.pos();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        for (Direction d : Direction.values()) {
            if (key.side() != null && d != key.side()) continue;
            BlockPos p = source.relative(d);
            if (level.getBlockState(p).getBlock() instanceof IndustrialPipeBlock && seen.add(p)) queue.add(p);
        }
        Set<Outlet> found = new LinkedHashSet<>();
        while (!queue.isEmpty() && seen.size() <= MAX_PIPES) {
            BlockPos pipe = queue.poll();
            BlockState state = level.getBlockState(pipe);
            if (!(state.getBlock() instanceof IndustrialPipeBlock)) continue;
            for (Direction d : Direction.values()) {
                BlockPos next = pipe.relative(d);
                // Never into an unloaded chunk: reading a block there would load it. The network
                // ends there for now, and is searched again when chunks load
                if (!level.isLoaded(next)) {
                    if (state.getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d))) cutShort = true;
                    continue;
                }
                if (level.getBlockState(next).getBlock() instanceof IndustrialPipeBlock) {
                    // Only along a joint: pipes painted apart lie side by side without sharing
                    if (state.getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d)) && seen.add(next)) queue.add(next);
                } else if (!next.equals(source) && state.getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d))) {
                    found.add(new Outlet(next, d.getOpposite()));
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Drains up to {@code max} from {@code from} and shares it out evenly over the outlets that take
     * it; what none of them takes stays where it was. Returns how much moved.
     */
    static int push(Level level, BlockPos source, IFluidHandler from, int max) {
        return push(level, outlets(level, source), from, max);
    }

    /**
     * As above, into the given outlets. A source holding several fluids (a condenser's water and
     * warm water) has each tried in turn, so one nobody takes doesn't hold up the others.
     */
    static int push(Level level, List<Outlet> outlets, IFluidHandler from, int max) {
        if (max <= 0) return 0;
        List<FluidStack> held = new ArrayList<>();
        for (int t = 0; t < from.getTanks(); t++) {
            FluidStack in = from.getFluidInTank(t);
            if (!in.isEmpty() && held.stream().noneMatch(f -> FluidStack.isSameFluidSameComponents(f, in))) held.add(in);
        }
        if (held.isEmpty()) return pushOne(level, outlets, from, from.drain(max, IFluidHandler.FluidAction.SIMULATE));
        int moved = 0;
        for (FluidStack fluid : held) {
            if (moved >= max) break;
            moved += pushOne(level, outlets, from,
                    from.drain(fluid.copyWithAmount(max - moved), IFluidHandler.FluidAction.SIMULATE));
        }
        return moved;
    }

    /**
     * What a pump does each tick: draws from every source and pushes into the outlets, up to
     * {@code max}. A tower's basins are drained as one tank, since sharing each one's few mB out over a
     * whole plant on its own made the work the number of basins times the number of outlets.
     */
    static int pump(Level level, java.util.Collection<Outlet> sources, List<Outlet> outlets, int max) {
        if (max <= 0 || outlets.isEmpty()) return 0;
        Set<IFluidHandler> basins = new LinkedHashSet<>();
        List<IFluidHandler> order = new ArrayList<>();
        IFluidHandler together = null;
        for (Outlet src : sources) {
            if (!level.isLoaded(src.pos())) continue;
            if (level.getBlockEntity(src.pos()) instanceof CoolingTower.BasinBlockEntity basin) {
                if (basin.isEmpty()) continue;
                basins.add(basin.getFluidHandler());
                if (together == null) order.add(together = new Basins(basins));
                continue;
            }
            IFluidHandler from = level.getCapability(Capabilities.FluidHandler.BLOCK, src.pos(), src.side());
            if (from != null) order.add(from);
        }
        int moved = 0;
        for (IFluidHandler from : order) {
            moved += push(level, outlets, from, max - moved);
            if (moved >= max) break;
        }
        return moved;
    }

    /** Several cooling tower basins drained as one, the first in line first. Each is a tank of its own, of plain water. */
    private record Basins(java.util.Collection<IFluidHandler> all) implements IFluidHandler {
        @Override public int getTanks() { return 1; }
        @Override public int getTankCapacity(int tank) { return Integer.MAX_VALUE; }
        @Override public boolean isFluidValid(int tank, FluidStack stack) { return false; }
        @Override public int fill(FluidStack resource, FluidAction action) { return 0; }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return drain(Integer.MAX_VALUE, FluidAction.SIMULATE);
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return resource.is(net.minecraft.world.level.material.Fluids.WATER) ? drain(resource.getAmount(), action) : FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            int got = 0;
            for (IFluidHandler basin : all) {
                if (got >= maxDrain) break;
                got += basin.drain(maxDrain - got, action).getAmount();
            }
            return got == 0 ? FluidStack.EMPTY : new FluidStack(net.minecraft.world.level.material.Fluids.WATER, got);
        }
    }

    /** What a valve does with fluid pushed into it: hands it on to the outlets behind it and keeps none. Returns how much they took, or would take. */
    static int through(Level level, List<Outlet> outlets, FluidStack fluid, IFluidHandler.FluidAction action) {
        if (action.execute()) return push(level, outlets, new IndustrialValve.Held(fluid), fluid.getAmount());
        int took = 0;
        for (Outlet o : outlets) {
            if (took >= fluid.getAmount()) break;
            if (!level.isLoaded(o.pos())) continue;
            IFluidHandler h = level.getCapability(Capabilities.FluidHandler.BLOCK, o.pos(), o.side());
            if (h != null) took += h.fill(fluid.copyWithAmount(fluid.getAmount() - took), IFluidHandler.FluidAction.SIMULATE);
        }
        return Math.min(took, fluid.getAmount());
    }

    private static int pushOne(Level level, List<Outlet> outlets, IFluidHandler from, FluidStack offer) {
        if (offer.isEmpty()) return 0;
        List<IFluidHandler> targets = new ArrayList<>();
        for (Outlet o : outlets) {
            // Looking into an unloaded chunk would load it, every tick
            if (!level.isLoaded(o.pos())) continue;
            IFluidHandler h = level.getCapability(Capabilities.FluidHandler.BLOCK, o.pos(), o.side());
            if (h != null && h != from && h.fill(offer.copyWithAmount(1), IFluidHandler.FluidAction.SIMULATE) > 0)
                targets.add(h);
        }
        if (targets.isEmpty()) return 0;
        int left = offer.getAmount();
        // Start somewhere else each tick, so a remainder doesn't always land on the same outlet
        int start = (int) (level.getGameTime() % targets.size());
        // Two rounds: what a full outlet turns down goes to the others
        for (int round = 0; round < 2 && left > 0; round++) {
            for (int i = 0; i < targets.size() && left > 0; i++) {
                int share = Math.max(1, Math.ceilDiv(left, targets.size() - i));
                left -= targets.get((start + i) % targets.size())
                        .fill(offer.copyWithAmount(Math.min(share, left)), IFluidHandler.FluidAction.EXECUTE);
            }
        }
        int moved = offer.getAmount() - left;
        if (moved > 0) from.drain(offer.copyWithAmount(moved), IFluidHandler.FluidAction.EXECUTE);
        return moved;
    }
}
