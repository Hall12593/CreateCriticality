package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a reactor has on its ports besides pipes to turbines: a Pressurizer, which makes it a
 * pressurised water reactor, and the Steam Generators its water runs through. The water is not
 * moved about mB by mB: a loop of pipes from a port to a generator's bottom and back to a port
 * counts as full, and the pump in it says how much runs round.
 *
 * <p>Pressures here are shares of what the vessel is built for, 172 bar in this mode. It runs at 90
 * percent, 155 bar, where water boils at 345 degrees, so what is in the core stays liquid.
 */
final class PrimaryLoop {

    /** Steam in one mB of room at full pressure. Denser than in a boiling water reactor, so the pressure moves slower. */
    static final float STEAM_ROOM = 0.5f;
    /** Room water takes up more for each degree. */
    private static final float SWELL = 0.0001f;
    /** 172 bar against the 70 of the steam side. */
    static final float TO_STEAM_SIDE = 2.45f;
    /** Coolant that moves by itself through a loop whose pump stands: warm water rises. Enough for decay heat. */
    static final float NATURAL = 200f;
    /** How many times its own warmth a mB of coolant carries: the pumps would have to be five times as big otherwise. */
    private static final float CARRIES = 5f;
    private static final int LOOK_TICKS = 20, MOST_PARTS = 6;
    /** The least a Pressurizer should hold, as a share of the reactor's water. */
    static final float SMALL = 0.08f;

    static float swell(float temp) {
        return 1f + SWELL * Math.max(0f, temp - 20f);
    }

    /** Where water boils at a pressure: 100 degrees at none, 345 at the 90 percent it runs at. */
    static float boilingPoint(float pressure) {
        return 100f + 255f * (float) Math.pow(Mth.clamp(pressure, 0f, 1.5f), 0.4);
    }

    /** How fast that rises with the pressure. */
    static float boilingSlope(float pressure) {
        return pressure >= 1.5f ? 0f : 255f * 0.4f * (float) Math.pow(Math.max(0.03f, pressure), -0.6);
    }

    private final ReactorControllerBlockEntity reactor;
    BlockPos pressurizer;
    /** Its generators, and the coolant through each in mB per tick. */
    final Map<BlockPos, Float> generators = new LinkedHashMap<>();
    float pressure;
    /** Heat the generators took last tick, and the steam they made, for the panel. */
    float taken, made;
    /** The highest steam pressure and the lowest feed water level of its generators, and whether any leaks. */
    float steamPressure, lowest = 1f;
    boolean leaking;
    /** Below this a running reactor trips, and below the other its generators' water does it: well before anything boils or cracks. */
    static final float TRIP = 0.7f, LOW = 0.8f, DRY_TRIP = 0.2f;
    /** For the client. */
    int size, volume;
    float level;

    PrimaryLoop(ReactorControllerBlockEntity reactor) {
        this.reactor = reactor;
    }

    boolean pressurised() {
        return pressurizer != null;
    }

    Pressurizer.PressurizerBlockEntity vessel() {
        Level l = reactor.getLevel();
        return pressurizer != null && l != null && l.isLoaded(pressurizer) && l.getBlockEntity(pressurizer) instanceof Pressurizer.PressurizerBlockEntity be ? be.core() : null;
    }

    private SteamGenerator.GeneratorBlockEntity generator(BlockPos pos) {
        Level l = reactor.getLevel();
        return l.isLoaded(pos) && l.getBlockEntity(pos) instanceof SteamGenerator.GeneratorBlockEntity be ? (SteamGenerator.GeneratorBlockEntity) be.main() : null;
    }

    /** Whether all it runs through is loaded and running, and the ground between: a reactor must not go on without half its loop. */
    boolean awake(ServerLevel level) {
        if (pressurizer == null && generators.isEmpty()) return true;
        BlockPos lo = reactor.min(), hi = reactor.max();
        int x0 = lo.getX(), z0 = lo.getZ(), x1 = hi.getX(), z1 = hi.getZ();
        List<BlockPos> all = new ArrayList<>(generators.keySet());
        if (pressurizer != null) all.add(pressurizer);
        for (BlockPos p : all) {
            x0 = Math.min(x0, p.getX() - 1); z0 = Math.min(z0, p.getZ() - 1);
            x1 = Math.max(x1, p.getX() + BoxVessel.MOST_WIDE); z1 = Math.max(z1, p.getZ() + BoxVessel.MOST_WIDE);
        }
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++)
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++)
                if (!level.shouldTickBlocksAt(net.minecraft.world.level.ChunkPos.asLong(cx, cz))) return false;
        return true;
    }

    // ── What is joined to what ───────────────────────────────────────────────

    /**
     * One way through pipes, valves and pumps, walked from its start: the pumps that push along it
     * and against it, whether water can go either way, and how far its valves stand open.
     */
    private record Way(BlockPos to, float along, float against, boolean out, boolean back, float open, List<IndustrialPumpBlockEntity> pumps) {}

    private static void walk(Level level, List<IndustrialPipes.Outlet> outlets, Way so, List<Way> found, int depth) {
        for (IndustrialPipes.Outlet o : outlets) {
            if (!level.isLoaded(o.pos())) continue;
            BlockEntity be = level.getBlockEntity(o.pos());
            Way next = null;
            if (be instanceof ReactorPortBlockEntity || be instanceof BoxVessel.VesselBlockEntity vessel && vessel.part() == BoxVessel.Part.BOTTOM) {
                found.add(new Way(o.pos(), so.along, so.against, so.out, so.back, so.open, so.pumps));
            } else if (depth >= MOST_PARTS) {
                continue;
            } else if (be instanceof IndustrialValve.ValveBlockEntity valve) {
                if (valve.opening > 0 && o.side().getAxis() == valve.getBlockState().getValue(IndustrialValve.AXIS))
                    next = new Way(null, so.along, so.against, so.out, so.back, Math.min(so.open, valve.opening / 100f), so.pumps);
            } else if (be instanceof CheckValve.CheckBlockEntity check && o.side().getAxis() == check.getBlockState().getValue(DirectionalBlock.FACING).getAxis()) {
                boolean with = check.takes(o.side());
                next = new Way(null, so.along, so.against, so.out && with, so.back && !with, so.open, so.pumps);
            } else if (be instanceof IndustrialPumpBlockEntity pump) {
                Direction front = pump.getBlockState().getValue(BlockStateProperties.FACING);
                if (o.side().getAxis() != front.getAxis()) continue;
                boolean with = o.side() == front.getOpposite();
                float runs = pump.capacity();
                List<IndustrialPumpBlockEntity> pumps = new ArrayList<>(so.pumps);
                pumps.add(pump);
                // One that stands still lets water through either way
                next = new Way(null, with ? Math.max(so.along, runs) : so.along, with ? so.against : Math.max(so.against, runs),
                        so.out && (with || runs <= 0f), so.back && (!with || runs <= 0f), so.open, pumps);
            }
            if (next != null && (next.out || next.back))
                walk(level, IndustrialPipes.outlets(level, o.pos(), o.side().getOpposite()), next, found, depth + 1);
        }
    }

    private static List<Way> walk(Level level, List<IndustrialPipes.Outlet> outlets) {
        List<Way> found = new ArrayList<>();
        walk(level, outlets, new Way(null, 0f, 0f, true, true, 1f, List.of()), found, 0);
        return found;
    }

    /** Server, now and then: looks for the Pressurizer and the generators on the reactor's ports, and at what the pumps between them do. */
    void look(boolean now) {
        Level level = reactor.getLevel();
        if (!now && level.getGameTime() % LOOK_TICKS != 7) return;
        BlockPos vessel = null;
        java.util.Set<BlockPos> tubes = new java.util.LinkedHashSet<>();
        for (BlockPos port : reactor.portPositions())
            for (Direction d : Direction.values()) {
                if (!level.isLoaded(port.relative(d)) || reactor.isWallBlock(port.relative(d))) continue;
                for (Way way : walk(level, IndustrialPipes.outlets(level, port, d))) {
                    if (!(level.getBlockEntity(way.to) instanceof BoxVessel.VesselBlockEntity be) || be.main() == null) continue;
                    if (be instanceof SteamGenerator.GeneratorBlockEntity) tubes.add(be.lo);
                    // The one it had stays its Pressurizer when a second is joined
                    else if (vessel == null || be.lo.equals(pressurizer)) vessel = be.lo;
                }
            }
        pressurizer = vessel;
        generators.clear();
        for (BlockPos pos : tubes) {
            SteamGenerator.GeneratorBlockEntity be = generator(pos);
            if (be != null) generators.put(pos, round(level, be));
        }
        if (vessel == null) pressure = 0f;
        if (generators.isEmpty()) {
            leaking = false;
            lowest = 1f;
            steamPressure = 0f;
        }
    }

    /** Coolant round the loop from a port through this generator and back, 0 with only one pipe to it. */
    private float round(Level level, SteamGenerator.GeneratorBlockEntity be) {
        List<List<Way>> all = new ArrayList<>();
        for (List<IndustrialPipes.Outlet> outlets : be.networks(BoxVessel.Part.BOTTOM))
            all.add(walk(level, outlets).stream().filter(w -> reactor.hasPort(w.to)).toList());
        float best = 0f;
        List<IndustrialPumpBlockEntity> pumps = List.of();
        for (int a = 0; a < all.size(); a++)
            for (int b = 0; b < all.size(); b++) {
                if (a == b) continue;
                for (Way in : all.get(a)) {
                    if (!in.back) continue;
                    for (Way out : all.get(b)) {
                        if (!out.out) continue;
                        float driven = Math.max(NATURAL, Math.max(in.against, out.along)) * Math.min(in.open, out.open);
                        if (driven <= best) continue;
                        best = driven;
                        pumps = new ArrayList<>(in.pumps);
                        pumps.addAll(out.pumps);
                    }
                }
            }
        for (IndustrialPumpBlockEntity pump : pumps) if (pump.capacity() > 0) pump.circulates(Math.round(best), LOOK_TICKS);
        return best;
    }

    float worstLevel() {
        return generators.isEmpty() ? 1f : lowest;
    }

    // ── Heat and pressure ────────────────────────────────────────────────────

    /** The heat the generators take out of water this warm in one tick; cracked tubes take some of the water too. */
    float cool(float temp) {
        float heat = 0f, steam = 0f, lost = 0f, press = 0f, low = 1f;
        boolean leak = false;
        for (var e : generators.entrySet()) {
            SteamGenerator.GeneratorBlockEntity be = generator(e.getKey());
            if (be == null || e.getValue() <= 0f) continue;
            heat += be.take(temp, e.getValue(), e.getValue() * ReactorControllerBlockEntity.WATER_HEAT_CAPACITY * CARRIES);
            lost += be.seep(pressurised() ? pressure : reactor.pressure() / TO_STEAM_SIDE);
            steam += be.made;
            press = Math.max(press, be.pressure());
            low = Math.min(low, be.level());
            leak |= be.leaking();
        }
        if (lost > 0f) reactor.water = Math.max(0f, reactor.water - lost);
        steamPressure = press;
        lowest = low;
        leaking = leak;
        taken = heat;
        made = steam;
        return heat;
    }

    /** Room for steam in the whole reactor and its Pressurizer, in mB; never quite none. */
    float space(Pressurizer.PressurizerBlockEntity vessel) {
        return Math.max(0.01f * vessel.room(), left(vessel));
    }

    private float left(Pressurizer.PressurizerBlockEntity vessel) {
        return vessel.room() + reactor.waterCapacity() - reactor.water * swell(reactor.waterTemp) - vessel.water * swell(vessel.temp);
    }

    float measure(Pressurizer.PressurizerBlockEntity vessel) {
        float space = space(vessel);
        // Water hardly gives: filled right up, each bit more drives the pressure up steeply
        float squeezed = Math.max(0f, space - left(vessel)) / (0.05f * vessel.room());
        return (reactor.steam + vessel.steam) / (space * STEAM_ROOM) + squeezed;
    }

    /** Water the vessel holds when full, less the room a steam bubble in it takes. */
    float fullOf(Pressurizer.PressurizerBlockEntity vessel) {
        float all = reactor.steam + vessel.steam;
        float bubble = all <= 0f ? 0f : Math.min(reactor.waterCapacity(), space(vessel) * reactor.steam / all);
        return (reactor.waterCapacity() - bubble) / swell(reactor.waterTemp);
    }

    /** Level the feed water fills the Pressurizer to: low while cold, as the water swells on its way up. */
    static float wantedLevel(float temp) {
        return Mth.clampedLerp(0.25f, 0.55f, (temp - 20f) / 290f);
    }

    /** How much more feed water it takes. */
    int room() {
        Pressurizer.PressurizerBlockEntity vessel = vessel();
        if (vessel == null) return 0;
        return (int) Math.max(0f, Math.max(0f, fullOf(vessel) - reactor.water) + Math.max(0f, wantedLevel(reactor.waterTemp) * vessel.room() - vessel.water));
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    void write(CompoundTag tag, boolean client) {
        if (pressurizer == null && generators.isEmpty()) return;
        CompoundTag in = new CompoundTag();
        if (pressurizer != null) in.putLong("Pressurizer", pressurizer.asLong());
        in.putFloat("Pressure", pressure);
        in.putFloat("Made", made);
        in.putFloat("Taken", taken);
        in.putLongArray("Generators", generators.keySet().stream().mapToLong(BlockPos::asLong).toArray());
        in.putIntArray("Coolant", generators.values().stream().mapToInt(Math::round).toArray());
        Pressurizer.PressurizerBlockEntity vessel = client ? vessel() : null;
        if (vessel != null) {
            in.putInt("Volume", vessel.volume());
            in.putFloat("Level", vessel.level());
        }
        tag.put("Loop", in);
    }

    void read(CompoundTag tag) {
        CompoundTag in = tag.getCompound("Loop");
        pressurizer = in.contains("Pressurizer") ? BlockPos.of(in.getLong("Pressurizer")) : null;
        pressure = in.getFloat("Pressure");
        made = in.getFloat("Made");
        taken = in.getFloat("Taken");
        generators.clear();
        long[] at = in.getLongArray("Generators");
        int[] coolant = in.getIntArray("Coolant");
        for (int i = 0; i < at.length; i++) generators.put(BlockPos.of(at[i]), i < coolant.length ? (float) coolant[i] : 0f);
        size = at.length;
        volume = in.getInt("Volume");
        level = in.getFloat("Level");
    }
}
