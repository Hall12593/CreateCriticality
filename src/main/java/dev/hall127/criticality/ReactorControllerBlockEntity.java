package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;

/**
 * Runs a boiling water reactor. Water piped in through a port moderates the fuel and carries
 * its heat away; it boils, and the steam leaves through a port.
 *
 * <p>Heat units (HU): one boils 1 mB of steam. Boiling water moderates less (fewer and
 * lighter bubbles of liquid between the fuel), which lowers k: the core settles where k is 1.
 * Without water there is no moderation, so no fission, but also no cooling.
 */
public class ReactorControllerBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation {

    static final float MELTDOWN_TEMP = 1200f;
    /**
     * The point of no return: past this the cladding has failed and the fuel is slumping, and no
     * rod or water will save it. Meltdown follows at MELTDOWN_TEMP, or DOOM_TICKS later at most.
     */
    static final float DOOM_TEMP = 1100f;
    private static final int DOOM_TICKS = 300;
    /** Steam past this share of what the vessel holds forces its way out at the lid's seams. */
    private static final float SEAMS = 1.1f;
    private static final float AMBIENT = 20f, BOILING = 100f, PRESSURISED_BOILING = 285f;
    private static final float FUEL_HEAT_CAPACITY = 0.5f;   // HU per °C per fuel block
    static final float WATER_HEAT_CAPACITY = 0.0185f; // HU per °C per mB
    private static final float TRANSFER = 0.015f;           // HU per tick per °C per wet fuel block
    private static final float WALL_LOSS = 0.0005f;          // HU per tick per °C per face of wall
    private static final float PUMP_FUEL = 256f;              // wet fuel blocks one pump serves at full speed
    private static final float BUBBLES = 15f;                // steam rate per wet fuel block giving half void
    private static final float DOPPLER = 0.00004f;           // k lost per °C of fuel
    private static final float DELAYED_GAIN = 0.15f, PROMPT_GAIN = 0.1f, PROMPT_CRITICAL = 0.0065f;
    /**
     * Delayed neutrons from plutonium: about a third of uranium's 0.0065. A core's share follows
     * the power its MOX makes: the fewer there are, the faster the power answers k and the closer
     * above 1 the prompt-critical jump.
     */
    static final float PROMPT_CRITICAL_MOX = 0.0042f;
    /** MOX takes neutrons from xenon as it does from the rods: xenon is worth a third less in it. */
    private static final float MOX_XENON = 0.3f;
    /** Share of the core's power made in MOX fuel, 0 to 1 (synced). */
    float moxShare;
    private static final float DECAY_SHARE = 0.06f, DECAY_TICKS = 1200f;
    private static final float STEAM_PER_CELL = 100f, RUPTURE = 1.25f;
    /*
     * Xenon-135, the strongest neutron absorber there is. Fission makes iodine, which decays into
     * xenon; xenon decays away slowly and is burnt off by the neutrons themselves. Running, the two
     * settle; cut the power and the burning stops while the iodine keeps turning into xenon, so the
     * core is poisoned for most of a day: the xenon pit. Pull the rods to climb out and the xenon
     * burns off as power comes back, so k keeps climbing after the rods stop.
     * Amounts are in units of the xenon a core holds at full power, settled.
     */
    private static final float FULL_POWER_PER_FUEL = 60f;          // HU/t per fuel block counted as full power
    static final float IODINE_DECAY = (float) (Math.log(2) / 3000);  // half-life 3000 ticks
    static final float XENON_DECAY = (float) (Math.log(2) / 4200);   // half-life 4200 ticks
    // Burn-off at full power. Burning, not decay, is what keeps xenon down while running (about
    // 7 to 1 here): cut the power and that sink is gone while the iodine keeps coming, so the
    // xenon climbs to about twice its running worth within a few minutes, then takes most of a
    // day to clear.
    static final float XENON_BURN = 7f * XENON_DECAY;
    static final float IODINE_MADE = 0.95f * 8f * XENON_DECAY, XENON_MADE = 0.05f * 8f * XENON_DECAY;
    private static final float XENON_WORTH = 0.03f;                // k lost at the full-power amount

    /** The Pressurizer and Steam Generators on its ports, if it has any. */
    final PrimaryLoop loop = new PrimaryLoop(this);
    /** Steam bubbles made in the core each tick, smoothed: what steamRate is while it boils its own steam. */
    private float bubbles;
    /** It lost its Pressurizer while too hot for a boiling water reactor: the steam blows out until it is not. */
    private boolean blowdown;

    /** Where water boils in a boiling water reactor, and in a Steam Generator: 285 degrees at full pressure. */
    static float boilingPoint(float pressure) {
        return BOILING + (PRESSURISED_BOILING - BOILING) * Mth.clamp(pressure, 0f, 1f);
    }

    private String problem = "unchecked";
    private BlockPos where = BlockPos.ZERO;
    private BlockPos min = BlockPos.ZERO, max = BlockPos.ZERO;
    /**
     * Null for a box. For a shaped (round) vessel, which columns of the min-max box are inside,
     * indexed (x - min x) * depth + (z - min z). Everything that differs between the two asks
     * {@link #shaped()} and leaves the box's own sums as they were.
     */
    boolean[] footprint;
    /** For a shaped vessel: inside cells per layer, and side faces per layer, for volume and heat loss. */
    private int footprintArea, footprintEdges;
    private int boronBlocks, movingBoron, drives;
    int fuelBlocks;
    private List<BlockPos> ports = List.of(), pumps = List.of();
    /** Share of the core the pumps can push water through, 0 (natural circulation) to 1. */
    float flow;
    int pumpCount, pumpsRunning;
    /** Map columns (x * depth + z) marked on the panel for a Fuel Handling Machine to load with fuel. */
    final Set<Integer> fuelPlan = new LinkedHashSet<>();
    /** Rods a Fuel Handling Machine stacks in a marked column, where set; the rest take autoFuelHeight. */
    final java.util.Map<Integer, Integer> fuelHeight = new java.util.HashMap<>();
    /**
     * Rods per column when not set: as long as the control rods, so that fully in they cover the
     * whole fuel; with no rods, as high as the fuel already in; with neither, one short of the lid.
     */
    int autoFuelHeight = 1;
    static final int FUEL_HEIGHT_ACTION = 20000;
    /** Map columns (x * depth + z) whose drives the computer moves to hold k at 1. */
    final Set<Integer> autoRods = new LinkedHashSet<>();
    /** Rod columns chosen on a Rod Select Panel, and the way its knobs are moving them until when. Not saved. */
    final Set<Integer> selectedRods = new LinkedHashSet<>();
    private int manualCommand;
    private long manualUntil;
    int computers, autoCommand;
    /** Drives whose rods dropped with no SCRAM standing: their hold signal lost. */
    int rodsDropped;
    /** Ticks since the core passed the point of no return, or -1 while it can still be saved. */
    int doomed = -1;
    /**
     * Each Trip Breaker reaching this reactor: whether it last said it stood closed, and when. A
     * breaker in chunks that are not running (the player has walked away from the control room)
     * keeps its last word, saved with the reactor, so the rods stay held as they were; one that is
     * running and has gone quiet (broken, or its cable cut) no longer counts.
     */
    private final java.util.Map<BlockPos, long[]> breakerReports = new java.util.HashMap<>();
    /** How long a breaker's word counts: they report every few ticks. */
    static final int BREAKER_TICKS = 20;

    void breakerReport(BlockPos pos, boolean closed) {
        if (level != null) breakerReports.put(pos.immutable(), new long[]{closed ? 1 : 0, level.getGameTime()});
    }

    /** 0 with no Trip Breaker on this reactor, 1 while they are all closed, 2 while any stands open. */
    int breakers() {
        if (level == null) return 0;
        long now = level.getGameTime();
        boolean any = false, open = false;
        for (var it = breakerReports.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (now - e.getValue()[1] > BREAKER_TICKS && level.shouldTickBlocksAt(e.getKey())) {
                it.remove();
                continue;
            }
            any = true;
            if (e.getValue()[0] == 0) open = true;
        }
        return !any ? 0 : open ? 2 : 1;
    }
    boolean autoStuck;
    /** Whether the steam line stands open to the sky: through open valves to a Steam Vent with its damper open. */
    boolean reliefOpen;
    private List<BlockPos> computerBlocks = List.of();
    /** Per drive column: {command, ticks left}, planned every k update by the computer. */
    private final Map<Integer, int[]> rodPlan = new HashMap<>();

    // What the computer is told to do, set on the panel
    static final int MODE_SHUTDOWN = 0, MODE_STARTUP = 1, MODE_RUNNING = 2;
    int mode = MODE_SHUTDOWN;
    // Its settings, set on the computer itself
    boolean autoControl = true, autoScram = true, tripPrompt = true, tripFuel = true, tripWater = true, tripPressure = true;
    /** Seconds the automatic rods have held the steam on target. */
    int steadyFor;
    int fuelLimit = 900, waterLimit = 50, pressureLimit = 100;
    /** Steam made per tick the auto rods steer for in Running; 0 holds the power where it is. */
    int powerTarget;
    /**
     * How close the steam must come to the target, in mB/t; 0 for one percent of it. Inside it the
     * auto rods leave the power alone. The closest takes TARGET_BANDS' last step.
     */
    int targetBand;
    /** Extra k the auto rods aim off 1, built up slowly while the steam stays outside the band. */
    private float targetTrim;
    private float trimSteam = -1f;
    /** Why the computer tripped a SCRAM, or empty while it has not. */
    String scram = "";
    private static final int SHUTDOWN_AUTO_TARGET = 50;
    private static final float AUTO_DEADBAND = 0.0001f;   // k this close to 1 is left alone
    private static final float AUTO_GAIN = 2000f;         // ticks of rod travel per unit of k off
    private static final float AUTO_LOOKAHEAD = 3f;       // k updates ahead the computer steers for
    // Power target: how far above or below 1 the computer lets k sit to move the power, per unit of
    // the steam gap (as a share of the target), and at most; slow enough to stay clear of PERIOD SHORT
    private static final float TARGET_GAIN = 0.01f, TARGET_K_MAX = 0.0015f;
    static final int TARGET_STEP = 1000, TARGET_MAX = 100000;
    /** The tolerances the computer steps through, in mB/t; 0 is one percent of the target. */
    static final int[] TARGET_BANDS = {0, 500, 250, 100, 50, 25, 10};
    /** How fast the trim builds, in k per half second, and how soon an approach counts as arriving. */
    private static final float TRIM_STEP = 0.00001f, TRIM_ARRIVE_STEPS = 20f;
    private float lastAutoK = 1f;

    private final List<BlockPos> fuel = new ArrayList<>();
    private float[] share = new float[0];
    /** Burnup of the fuel, in rated lives: the average and the most burnt rod (synced). */
    float burnupAverage, burnupMost;
    /** The fuel's rated life on average, in lives of 3 percent rods (Enrichment.life). */
    private float ratedLife = 1f;
    /** Average burnup past which the FUEL BURNUP window lights: time to plan a refuel. */
    static final float BURNUP_WARN = 0.9f;
    private float[] solvedStrength;
    private boolean[] solvedMox;
    private float kDense, kLight;
    /** The last core solved, and its answers: reused while the core is unchanged. */
    private byte[] solvedCells;
    private float[] solvedBoron;
    private ReactorCore.Solution solvedDense;
    private float solvedKLight;
    private int wetFuel;
    private int waterCapacity;

    float water, steam, power, decay, steamRate, k;
    /**
     * Shell blocks missing from a formed vessel. It stays formed and leaks through them: steam
     * above the water, water below it, faster the deeper the hole and the higher the pressure.
     */
    private List<BlockPos> breaches = List.of();
    int breachCount;
    BlockPos firstBreach = BlockPos.ZERO;
    /** What left through the breaches last tick, mB/t. */
    float leakWater, leakSteam;
    // Litres per tick through a hole one block under the surface; how many blocks of water full
    // pressure counts as; the share of the steam a hole above the water lets out each tick, and
    // how much more at full pressure
    private static final float LEAK_WATER = 400f, LEAK_PRESSURE_HEAD = 20f;
    private static final float LEAK_STEAM = 0.002f, LEAK_STEAM_PRESSURE = 0.006f;

    // Seen from above, for the panel
    static final byte MAP_WATER = 0, MAP_FUEL = 1, MAP_ROD = 2, MAP_OUTSIDE = 3;
    int mapWidth, mapDepth;
    byte[] mapKind = new byte[0], mapRod = new byte[0];
    int[] mapTemp = new int[0];

    // Client side only: the last two minutes, one sample per update
    static final int HISTORY = 240;
    final float[] heatHistory = new float[HISTORY], tempHistory = new float[HISTORY],
            pressureHistory = new float[HISTORY], waterHistory = new float[HISTORY], xenonHistory = new float[HISTORY];
    int historyCount;
    float fuelTemp = AMBIENT, waterTemp = AMBIENT;
    float iodine, xenon;
    /** Which way the xenon is heading, for the panel: 1 up, -1 down, 0 steady. */
    int xenonTrend;
    float waterHeight;
    private int lastSignal;

    public ReactorControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        setLazyTickRate(40);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

    @Override
    public void lazyTick() {
        if (level != null && !level.isClientSide() && ready()) check();
    }

    /** Blocks around the vessel that count as part of it: pump motors, rod drive shafts, the lid's drives. */
    private static final int REACH = 3;

    /** The last tick it found itself ready to run, and the tick it began to wait for its plant; -1 for neither. */
    private long readyAt = -1, waitingSince = -1;
    /** Ticks a reactor about to run on waits at most for its rods to come back and its plant to run as well. */
    private static final int PLANT_WAIT = 200;
    /** Ticks they have all been there, and how many it takes: the turbines and pumps look at their builds first. */
    private int settled;
    private static final int SETTLE_TICKS = 5;

    /** Whether it is running, rather than waiting for the chunks round it, as it was saved. */
    boolean ready() {
        return level == null || level.isClientSide() || readyAt >= 0 && level.getGameTime() - readyAt <= 1;
    }

    /**
     * Whether the whole vessel and what is bolted to it is loaded and ticking. While a world or
     * the chunks around a reactor are still loading, part of it is missing: checked then, the
     * fuel, pumps and drives in the unloaded part would count as gone and the physics would run
     * wild for a moment. Rods hanging from a drive are entities, which come back some ticks after
     * the blocks. Once the vessel is there, a reactor that was waiting also waits a while for
     * those rods, and for the plant it holds, so that its pumps and turbines start again along
     * with it.
     */
    private boolean awake() {
        if (!(level instanceof ServerLevel server)) return true;
        BlockPos lo = formed() ? min.offset(-REACH, -REACH, -REACH) : worldPosition.offset(-16, 0, -16);
        BlockPos hi = formed() ? max.offset(REACH, REACH, REACH) : worldPosition.offset(16, 0, 16);
        for (int cx = lo.getX() >> 4; cx <= hi.getX() >> 4; cx++)
            for (int cz = lo.getZ() >> 4; cz <= hi.getZ() >> 4; cz++) {
                long chunk = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
                if (!server.shouldTickBlocksAt(chunk) || !server.areEntitiesLoaded(chunk)) {
                    waitingSince = -1;
                    settled = 0;
                    return false;
                }
            }
        if (!loop.awake(server)) {
            waitingSince = -1;
            settled = 0;
            return false;
        }
        if (ready()) return true;
        if (waitingSince < 0) waitingSince = level.getGameTime();
        if (level.getGameTime() - waitingSince >= PLANT_WAIT) return true;
        settled = rodsBack() && plantAwake(server) ? settled + 1 : 0;
        return settled > SETTLE_TICKS;
    }

    /** Whether no drive on the lid is still waiting for its rods to load: they would count as pulled right out. */
    private boolean rodsBack() {
        if (!formed()) return true;
        for (BlockPos pos : BlockPos.betweenClosed(min.getX(), max.getY() + 1, min.getZ(), max.getX(), max.getY() + 1, max.getZ()))
            if (level.getBlockEntity(pos) instanceof ControlRodDriveBlockEntity drive && drive.awaitingRods()) return false;
        return true;
    }

    private boolean plantAwake(ServerLevel server) {
        for (long chunk : keptChunks) if (!server.shouldTickBlocksAt(chunk)) return false;
        return true;
    }

    /** Reactors loaded on the server, so a wall block can find the one it belongs to; unloaded ones drop out. */
    private static final java.util.Set<ReactorControllerBlockEntity> LOADED =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) LOADED.add(this);
    }

    /** The formed reactor whose wall, lid or floor this block is part of, or null. */
    static ReactorControllerBlockEntity around(Level level, BlockPos pos) {
        for (ReactorControllerBlockEntity be : LOADED)
            if (be.level == level && !be.isRemoved() && be.formed() && be.isWallBlock(pos))
                return be;
        return null;
    }

    /** How far in the control rods are, on average, in percent. */
    int averageRod() {
        int sum = 0, count = 0;
        for (int i = 0; i < mapKind.length && i < mapRod.length; i++)
            if (mapKind[i] == MAP_ROD) {
                sum += mapRod[i];
                count++;
            }
        return count == 0 ? 0 : Math.round((float) sum / count);
    }

    BlockPos minCorner() {
        return min;
    }

    BlockPos maxCorner() {
        return max;
    }

    boolean formed() {
        return problem.isEmpty();
    }

    boolean shaped() {
        return footprint != null;
    }

    /** Whether a column of the min-max box, in box coordinates, is inside the vessel. */
    boolean insideColumn(int x, int z) {
        int nx = max.getX() - min.getX() + 1, nz = max.getZ() - min.getZ() + 1;
        return footprint == null || x >= 0 && z >= 0 && x < nx && z < nz && x * nz + z < footprint.length && footprint[x * nz + z];
    }

    /** Whether pos is part of this vessel's shell: side walls, floor or lid. */
    boolean isWallBlock(BlockPos pos) {
        if (footprint == null) return ReactorDisplaySource.isWall(pos, min, max);
        int x = pos.getX() - min.getX(), z = pos.getZ() - min.getZ(), y = pos.getY();
        int nx = max.getX() - min.getX() + 1, nz = max.getZ() - min.getZ() + 1;
        if (y < min.getY() - 1 || y > max.getY() + 1 || x < -1 || z < -1 || x > nx || z > nz) return false;
        boolean in = x >= 0 && z >= 0 && x < nx && z < nz && insideColumn(x, z);
        if (y == min.getY() - 1 || y == max.getY() + 1) return in;
        if (in) return false;
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            int ax = x + d.getStepX(), az = z + d.getStepZ();
            if (ax >= 0 && az >= 0 && ax < nx && az < nz && insideColumn(ax, az)) return true;
        }
        return false;
    }

    BlockPos min() { return min; }
    BlockPos max() { return max; }

    void check() {
        boolean was = formed();
        ReactorStructure.Result result = ReactorStructure.check(level, worldPosition,
                getBlockState().getValue(ReactorControllerBlock.FACING).getOpposite());
        // A hole sends the full check out through the gap: a vessel already known is checked as it
        // was, and a few holes leave it standing, breached
        if (!result.problem().isEmpty() && was) {
            ReactorStructure.Result known = ReactorStructure.checkKnown(level, worldPosition, min, max, footprint);
            if (known.problem().isEmpty() || known.problem().equals("wrecked")) result = known;
        }
        breaches = result.breaches();
        breachCount = breaches.size();
        firstBreach = breaches.isEmpty() ? BlockPos.ZERO : breaches.get(0);
        if (breaches.isEmpty()) leakWater = leakSteam = 0;
        problem = result.problem();
        where = result.where();
        fuelBlocks = result.fuel();
        boronBlocks = result.boron();
        drives = result.drives();
        ports = result.ports();
        computerBlocks = result.computers();
        computers = computerBlocks.size();
        pumps = result.pumps();
        pumpCount = pumps.size();
        if (formed()) {
            if (!result.min().equals(min) || !result.max().equals(max) || !java.util.Arrays.equals(result.footprint(), footprint)) {
                waterHeight = 0;
                autoRods.clear();
                selectedRods.clear();
                fuelPlan.clear();
                fuelHeight.clear();
            }
            min = result.min();
            max = result.max();
            setFootprint(result.footprint());
            for (BlockPos port : ports)
                if (level.getBlockEntity(port) instanceof ReactorPortBlockEntity be) be.controller = worldPosition;
            for (BlockPos computer : computerBlocks)
                if (level.getBlockEntity(computer) instanceof ReactorComputerBlockEntity be && !worldPosition.equals(be.controller)) {
                    be.controller = worldPosition;
                    be.setChanged();
                }
            update();
            // The choice of auto rods is kept while the computer is gone (broken, or not loaded yet):
            // it only steers them while there is one
            autoRods.removeIf(column -> !(level.getBlockState(driveAt(column)).getBlock() instanceof ControlRodDriveBlock));
            if (computers > 0) while (autoRods.size() > maxAutoRods()) autoRods.remove(autoRods.iterator().next());
        } else if (was) {
            // The vessel is breached: the water is lost and the fuel is left to itself
            water = steam = power = decay = steamRate = 0;
            waterTemp = AMBIENT;
            chill = 0f;
            waterHeight = 0;
        }
        if (was != formed()) setChanged();
        sendData();
    }

    // ── Automatic control ────────────────────────────────────────────────────

    /** One drive in eight, at least one, and only with a computer in the walls. */
    int maxAutoRods() {
        return computers > 0 ? Math.max(1, drives / 8) : 0;
    }

    private void setFootprint(boolean[] plan) {
        footprint = plan;
        footprintArea = footprintEdges = 0;
        if (plan == null) return;
        int nx = max.getX() - min.getX() + 1, nz = max.getZ() - min.getZ() + 1;
        for (int x = 0; x < nx; x++)
            for (int z = 0; z < nz; z++) {
                if (!insideColumn(x, z)) continue;
                footprintArea++;
                for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                    int ax = x + d.getStepX(), az = z + d.getStepZ();
                    if (ax < 0 || az < 0 || ax >= nx || az >= nz || !insideColumn(ax, az)) footprintEdges++;
                }
            }
    }

    private BlockPos driveAt(int column) {
        int nz = max.getZ() - min.getZ() + 1;
        return new BlockPos(min.getX() + column / nz, max.getY() + 1, min.getZ() + column % nz);
    }

    /** The rod column a drive on the lid works, or -1 if it isn't over a rod. */
    int columnOfDrive(BlockPos drive) {
        if (!formed() || drive.getY() != max.getY() + 1) return -1;
        int nz = max.getZ() - min.getZ() + 1;
        int x = drive.getX() - min.getX(), z = drive.getZ() - min.getZ();
        if (x < 0 || z < 0 || x > max.getX() - min.getX() || z >= nz) return -1;
        int column = x * nz + z;
        return column < mapKind.length && mapKind[column] == MAP_ROD && column < mapRod.length ? column : -1;
    }

    /** A rod's name on the gauges: its row letter west to east, then its number north to south. */
    String rodName(int column) {
        int nz = max.getZ() - min.getZ() + 1;
        int x = column / nz, z = column % nz;
        return "ROD " + (char) ('A' + x) + (z + 1);
    }

    boolean hasComputer(BlockPos pos) {
        return formed() && computerBlocks.contains(pos);
    }

    /**
     * Whether there is a block of water over the top of the fuel (or the vessel is full), to shield
     * fuel handling. Lifting rods out leaves room the water has to fill, so this is a height, not a share.
     */
    boolean fuelCovered() {
        int ny = max.getY() - min.getY() + 1;
        int top = 0;
        for (BlockPos pos : fuel) top = Math.max(top, pos.getY() - min.getY() + 1);
        // With no fuel in, a block of water is enough to start loading; it must rise as the fuel does
        return waterHeight >= Math.min(ny - 0.02f, top + 1f);
    }

    /** Rods in a marked column: 0 for the automatic height. */
    void setFuelHeight(int column, int height) {
        if (!fuelPlan.contains(column)) return;
        int ny = max.getY() - min.getY() + 1;
        if (height <= 0) fuelHeight.remove(column);
        else fuelHeight.put(column, Math.min(height, ny));
        setChanged();
        sendData();
    }

    int fuelHeight(int column) {
        return fuelHeight.getOrDefault(column, autoFuelHeight);
    }

    void computerAction(int action) {
        // A SCRAM from the button stands with or without a computer, so it can always be reset
        if (level == null || !formed() || (computers == 0 && action != 30)) return;
        switch (action) {
            case MODE_SHUTDOWN, MODE_STARTUP, MODE_RUNNING -> {
                // Only shutdown while a SCRAM stands: reset it first
                if (scram.isEmpty() || action == MODE_SHUTDOWN) mode = action;
            }
            case 10 -> autoControl = !autoControl;
            case 11 -> autoScram = !autoScram;
            case 12 -> tripPrompt = !tripPrompt;
            case 13 -> tripFuel = !tripFuel;
            case 14 -> fuelLimit = Math.max(200, fuelLimit - 50);
            case 15 -> fuelLimit = Math.min(1150, fuelLimit + 50);
            case 16 -> tripWater = !tripWater;
            case 17 -> waterLimit = Math.max(10, waterLimit - 10);
            case 18 -> waterLimit = Math.min(90, waterLimit + 10);
            case 19 -> tripPressure = !tripPressure;
            case 20 -> pressureLimit = Math.max(30, pressureLimit - 5);
            case 21 -> pressureLimit = Math.min(120, pressureLimit + 5);
            case 22 -> powerTarget = Math.max(0, powerTarget - TARGET_STEP);
            case 23 -> powerTarget = Math.min(TARGET_MAX, powerTarget + TARGET_STEP);
            // Minus widens the tolerance back toward one percent, plus tightens it toward 10 mB/t
            case 24 -> targetBand = looserBand(targetBand);
            case 25 -> targetBand = tighterBand(targetBand);
            case 30 -> scram = "";
            default -> { return; }
        }
        setChanged();
        sendData();
    }

    /** The next step looser than band (a keypad can set any value between): one percent past 500. */
    static int looserBand(int band) {
        if (band <= 0) return 0;
        for (int i = TARGET_BANDS.length - 1; i > 0; i--) if (TARGET_BANDS[i] > band) return TARGET_BANDS[i];
        return 0;
    }

    static int tighterBand(int band) {
        if (band <= 0) return TARGET_BANDS[1];
        for (int i = 1; i < TARGET_BANDS.length; i++) if (TARGET_BANDS[i] < band) return TARGET_BANDS[i];
        return TARGET_BANDS[TARGET_BANDS.length - 1];
    }

    /** Sets the tolerance from a Setpoint Keypad: 0 for one percent, otherwise 10 to 500 mB/t. */
    void setTargetBand(int band) {
        targetBand = band <= 0 ? 0 : Mth.clamp(band, TARGET_BANDS[TARGET_BANDS.length - 1], TARGET_BANDS[1]);
        setChanged();
        sendData();
    }

    /** The tolerance in mB/t the auto rods hold the steam to now. */
    float targetBandNow() {
        return targetBand > 0 ? targetBand : Math.max(1f, powerTarget * 0.01f);
    }

    /** Sets the steam target from a Setpoint Keypad: 0 holds power where it is. */
    void setPowerTarget(int target) {
        powerTarget = Mth.clamp(target, 0, TARGET_MAX);
        setChanged();
        sendData();
    }

    /** The SCRAM button: every rod in now, until the SCRAM is reset. Works with or without a computer. */
    void manualScram() {
        if (level == null || !formed()) return;
        if (scram.isEmpty()) {
            scram = "manual";
            LogRecorder.scram(this);
            level.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.BELL_BLOCK,
                    net.minecraft.sounds.SoundSource.BLOCKS, 2f, 0.7f);
        }
        mode = MODE_SHUTDOWN;
        setChanged();
        sendData();
    }

    /** The nearest formed reactor within range blocks of pos, or null. */
    static ReactorControllerBlockEntity nearest(Level level, BlockPos pos, int range) {
        ReactorControllerBlockEntity best = null;
        double bestDist = (double) range * range;
        for (ReactorControllerBlockEntity be : LOADED)
            if (be.level == level && !be.isRemoved() && be.formed() && be.worldPosition.distSqr(pos) < bestDist) {
                best = be;
                bestDist = be.worldPosition.distSqr(pos);
            }
        return best;
    }

    /** The reason to trip a SCRAM right now, or null. A reactor already shutting down trips on nothing. */
    private String tripReason() {
        if (mode == MODE_SHUTDOWN) return null;
        if (tripPrompt && k > 1f + promptCritical()) return "prompt";
        if (tripFuel && fuelTemp >= fuelLimit) return "fuel";
        if (tripWater && waterCapacity > 0 && water * 100f / waterCapacity <= waterLimit) return "water";
        if (tripPressure && pressure() * 100f >= pressureLimit) return "pressure";
        if (mode == MODE_RUNNING) {
            if (tripPressure && loop.pressurised() && pressure() < PrimaryLoop.TRIP) return "pressure_low";
            if (tripWater && loop.worstLevel() < PrimaryLoop.DRY_TRIP) return "generator_low";
        }
        return null;
    }

    void toggleAutoRod(int column) {
        if (level == null || !formed() || column < 0 || column >= mapKind.length) return;
        // A water or fuel column is marked for a Fuel Handling Machine to fill to its count instead
        if (mapKind[column] == MAP_WATER || mapKind[column] == MAP_FUEL || fuelPlan.contains(column)) {
            if (!fuelPlan.remove(column)) fuelPlan.add(column);
            else fuelHeight.remove(column);
            setChanged();
            sendData();
            return;
        }
        if (autoRods.remove(column)) {
            setChanged();
            sendData();
            return;
        }
        if (autoRods.size() >= maxAutoRods()) return;
        if (!(level.getBlockState(driveAt(column)).getBlock() instanceof ControlRodDriveBlock)) return;
        autoRods.add(column);
        setChanged();
        sendData();
    }

    // ── Rods moved by hand (see RodSelect) ───────────────────────────────────

    /** Whether the computer is driving this rod by itself. */
    private boolean autoDriven(int column) {
        return autoRods.contains(column) && autoControl && computers > 0;
    }

    /** The columns with a control rod, in order. */
    int[] rodColumns() {
        if (!formed()) return new int[0];
        return java.util.stream.IntStream.range(0, Math.min(mapKind.length, mapRod.length)).filter(c -> mapKind[c] == MAP_ROD).toArray();
    }

    byte rodFlags(int column) {
        byte flags = 0;
        if (autoDriven(column)) flags |= RodSelect.AUTO;
        else if (selectedRods.contains(column)) flags |= RodSelect.SELECTED;
        BlockPos pos = driveAt(column);
        if (!level.isLoaded(pos)) return flags;
        if (!(level.getBlockEntity(pos) instanceof ControlRodDriveBlockEntity drive)) flags |= RodSelect.NO_DRIVE;
        else if (drive.moving()) flags |= RodSelect.MOVING;
        return flags;
    }

    /** Selects a rod, or lets it go again. Returns why not, or null. */
    String selectRod(int column) {
        if (selectedRods.remove(column)) return null;
        if (column < 0 || column >= mapKind.length || mapKind[column] != MAP_ROD) return "gone";
        if (autoDriven(column)) return "auto";
        if (!(level.getBlockState(driveAt(column)).getBlock() instanceof ControlRodDriveBlock)) return "no_drive";
        if (selectedRods.size() >= RodSelect.MAX_SELECTED) return "full";
        selectedRods.add(column);
        return null;
    }

    /**
     * Moves the selected rods up (-1) or down (1). A tap moves them for two ticks; a knob held on, which
     * asks again every four, keeps them moving. Returns why not, or null.
     */
    String moveSelected(int direction, boolean tap) {
        if (computers == 0) return "no_computer";
        if (!scram.isEmpty()) return "scram";
        if (mode == MODE_SHUTDOWN) return "shutdown";
        if (selectedRods.isEmpty()) return "none";
        manualCommand = direction;
        manualUntil = level.getGameTime() + (tap ? 2 : 7);
        return null;
    }

    /**
     * Every k update: lower the rods while k is above 1, raise them while it is below, for a
     * moment as long as k is far off. k answers only at the next update, so the rods move in
     * short steps rather than running past the point where it would be 1.
     */
    private void planAuto() {
        rodPlan.clear();
        autoCommand = 0;
        autoStuck = false;
        if (computers == 0) return;

        if (autoScram && scram.isEmpty()) {
            String reason = tripReason();
            if (reason != null) {
                scram = reason;
                LogRecorder.scram(this);
                mode = MODE_SHUTDOWN;
                level.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.BELL_BLOCK,
                        net.minecraft.sounds.SoundSource.BLOCKS, 2f, 0.7f);
                setChanged();
                sendData();
            }
        }

        if (mode == MODE_SHUTDOWN)
            // Every other rod goes all the way in, slowly, under the drives' own power
            for (int column = 0; column < mapKind.length; column++)
                if (mapKind[column] == MAP_ROD && !autoRods.contains(column)) rodPlan.put(column, new int[]{1, 10});

        if (!autoControl || autoRods.isEmpty()) return;
        if (mode == MODE_RUNNING) {
            // Steer by where k is heading, not only where it is: a k already falling back to 1
            // needs no more rods, or they overshoot and k swings back past 1 the other way
            // With a power target, k is let off 1 a little, the way the steam has to go to reach it
            // Outside the tolerance a trim builds up slowly on top, so even a small gap is closed in
            // the end; it stops growing while the steam is already on its way, and eases off as it
            // nears, so it does not run past the target
            float want = 1f;
            if (powerTarget > 0) {
                float off = powerTarget - steamRate, gap = off / powerTarget;
                float approach = trimSteam < 0 ? 0f : (steamRate - trimSteam) * Math.signum(off);
                trimSteam = steamRate;
                if (Math.abs(off) <= targetBandNow()) targetTrim *= 0.5f;
                else if (approach * TRIM_ARRIVE_STEPS > Math.abs(off)) targetTrim *= 0.8f;
                else if (approach <= 0f || approach * TRIM_ARRIVE_STEPS * 4 < Math.abs(off))
                    targetTrim = Mth.clamp(targetTrim + Math.signum(off) * TRIM_STEP, -TARGET_K_MAX, TARGET_K_MAX);
                // The trim always pushes toward the target, never away from it
                if (targetTrim * off < 0) targetTrim = 0f;
                want = 1f + Mth.clamp(gap * TARGET_GAIN + targetTrim, -TARGET_K_MAX, TARGET_K_MAX);
            } else {
                targetTrim = 0f;
                trimSteam = -1f;
            }
            float error = k - want + (k - lastAutoK) * AUTO_LOOKAHEAD;
            lastAutoK = k;
            if (wetFuel > 0 && Math.abs(error) >= AUTO_DEADBAND) {
                autoCommand = error > 0 ? 1 : -1;
                int pulse = Mth.clamp(Math.round(Math.abs(error) * AUTO_GAIN), 1, 10);
                for (int column : autoRods) rodPlan.put(column, new int[]{autoCommand, pulse});
            }
            // Every rod already as far in or out of the fuel as it goes: the computer can do no
            // more. A rod that cannot quite clear the fuel still counts as out
            boolean stuck = autoCommand != 0;
            for (int column : autoRods)
                if (column >= mapRod.length || (autoCommand > 0 ? mapRod[column] < 98 : mapRod[column] > 5)) stuck = false;
            autoStuck = stuck;
        } else {
            // Shutdown parks the auto rods half in, startup takes them all the way out
            int target = mode == MODE_SHUTDOWN ? SHUTDOWN_AUTO_TARGET : 0;
            for (int column : autoRods) {
                if (column >= mapRod.length) continue;
                int off = target - mapRod[column];
                boolean there = mode == MODE_STARTUP ? mapRod[column] <= 2 : Math.abs(off) <= 3;
                if (there) continue;
                int command = off > 0 ? 1 : -1;
                rodPlan.put(column, new int[]{command, Mth.clamp(Math.abs(off) / 4, 1, 10)});
                autoCommand = command;
            }
        }
    }

    private void countDropped() {
        int n = 0;
        if (scram.isEmpty())
            for (int column = 0; column < mapKind.length; column++) {
                if (mapKind[column] != MAP_ROD) continue;
                BlockPos pos = driveAt(column);
                if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof ControlRodDriveBlockEntity drive && !drive.holding()) n++;
            }
        rodsDropped = n;
    }

    private void driveAuto() {
        long now = level.getGameTime();
        boolean tripped = !scram.isEmpty();
        selectedRods.removeIf(column -> column >= mapKind.length || mapKind[column] != MAP_ROD || autoDriven(column));
        boolean manual = now < manualUntil && !tripped && computers > 0 && mode != MODE_SHUTDOWN;
        // Trip Breakers feed every drive's electromagnet directly, wired in series: all closed holds
        int breakers = breakers();
        for (int column = 0; column < mapKind.length; column++) {
            if (mapKind[column] != MAP_ROD) continue;
            int[] plan = rodPlan.get(column);
            boolean auto = autoDriven(column), byHand = manual && selectedRods.contains(column);
            if (plan == null && !auto && !byHand && !tripped && breakers == 0) continue;
            BlockPos pos = driveAt(column);
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof ControlRodDriveBlockEntity drive)) continue;
            if (breakers != 0) drive.breaker(breakers == 1, now + 5, worldPosition);
            if (tripped) drive.computerScram(now + 5);
            if (plan != null || auto) {
                int command = plan != null && plan[1] > 0 ? plan[0] : 0;
                if (plan != null && plan[1] > 0) plan[1]--;
                drive.autoCommand(command, now + 5);
            } else if (byHand) drive.autoCommand(manualCommand, now + 2);
        }
    }

    boolean hasPort(BlockPos pos) {
        return formed() && ports.contains(pos);
    }

    List<BlockPos> portPositions() {
        return ports;
    }

    // ── Keeping the plant running (see PlantKeepAlive) ───────────────────────

    /** The chunks this reactor holds running; saved, so they are let go even after a restart. */
    private java.util.Set<Long> keptChunks = new java.util.LinkedHashSet<>();
    /** Whether it held as many as the config lets it, so likely not all it wanted (synced). */
    private boolean keptCapped;
    /** Client: how many chunks it holds, for the goggles. */
    private int keptCount;

    /** The steam and cooling circuit on its ports, as last walked. */
    private PlantKeepAlive.Circuit circuit;
    /** When a pump on the circuit was last seen moving something; -1 before the first look. */
    private long movedAt = -1;

    private void keepAlive() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server)) return;
        long now = level.getGameTime();
        // Not yet looked at its build since loading: it does not know its ports, and goes on holding what it held
        if (readyAt < 0) return;
        if (now % PlantKeepAlive.CHECK_TICKS != Math.floorMod(worldPosition.hashCode(), PlantKeepAlive.CHECK_TICKS)) return;
        boolean inUse = mode != MODE_SHUTDOWN;
        if (formed() && PlantKeepAlive.mode() == PlantKeepAlive.Mode.NETWORK_AND_PIPES) {
            if (circuit == null || circuit.stale(now)) circuit = PlantKeepAlive.circuit(server, ports);
            // Just loaded and still holding its plant: give the pumps time to show they are moving
            if (circuit.moving(server) || movedAt < 0 && !keptChunks.isEmpty()) movedAt = now;
            inUse |= movedAt >= 0 && now - movedAt < PlantKeepAlive.IDLE_TICKS;
        } else circuit = null;
        List<Long> want = PlantKeepAlive.wanted(server, this, min, max, REACH, circuit, inUse);
        // With part of what it holds not loaded yet, the walk stopped short there: let nothing go for that
        if (!want.isEmpty() && !plantAwake(server)) {
            java.util.Set<Long> both = new java.util.LinkedHashSet<>(keptChunks);
            both.addAll(want);
            want = both.stream().limit(Config.REACTOR_KEEP_LOADED_MAX.get()).toList();
        }
        keptCapped = want.size() >= Config.REACTOR_KEEP_LOADED_MAX.get();
        if (!want.equals(List.copyOf(keptChunks))) {
            keptChunks = PlantKeepAlive.hold(server, worldPosition, keptChunks, want);
            setChanged();
        }
    }

    /** Lets every chunk go: the controller is broken. */
    void releaseChunks() {
        if (level instanceof net.minecraft.server.level.ServerLevel server && !keptChunks.isEmpty()) {
            PlantKeepAlive.hold(server, worldPosition, keptChunks, List.of());
            keptChunks.clear();
        }
    }

    // ── Simulation ───────────────────────────────────────────────────────────

    @Override
    public void tick() {
        if (level != null && !level.isClientSide() && awake()) {
            boolean resumed = !ready();
            readyAt = level.getGameTime();
            waitingSince = -1;
            settled = 0;
            // Its ports and pumps are not saved: until it has looked, no steam would leave and no pump would count
            if (resumed) {
                check();
                if (formed()) lookAtLoop(true);
            }
        }
        super.tick();
        if (level == null || level.isClientSide()) return;
        // Before waiting on the chunks round it: holding them is what lets it go on
        keepAlive();
        if (!formed() || !ready()) return;
        lookAtLoop(false);
        if (level.getGameTime() % 10 == 0) update();
        if (level.getGameTime() % 10 == 0) burnFuel(10);
        step();
        if (level.getGameTime() % 10 == 0) planAuto();
        driveAuto();
        if (level.getGameTime() % 20 == 0) countDropped();
        if (level.getGameTime() % 20 == 5) reliefOpen = relief();
        if (level.getGameTime() % 20 == 6) Milestones.look(this);
        int signal = Math.min(15, (int) (fuelTemp / MELTDOWN_TEMP * 15));
        if (signal != lastSignal) {
            lastSignal = signal;
            level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
        }
        if (level.getGameTime() % 10 == 0) {
            // sendData only tells the clients. The temperatures, water and poison change every tick, so the
            // chunk has to be marked as well, or a save can keep the reactor as it was hours ago
            level.blockEntityChanged(worldPosition);
            sendData();
        }
    }

    /**
     * Follows the pipes from the high-flow ports through open Industrial Valves and running
     * Industrial Pumps (a few in a row) to the Steam Vents they reach: true when one of those has
     * its damper open.
     */
    private boolean relief() {
        for (BlockPos port : ports) {
            if (!(level.getBlockState(port).getBlock() instanceof ReactorPortBlock p) || !p.highFlow
                    || !IndustrialPipes.attached(level, port)) continue;
            if (vents(IndustrialPipes.outlets(level, port), 0)) return true;
        }
        return false;
    }

    /**
     * Whether these outlets lead to a Steam Vent with its damper open: straight, or on through open
     * Industrial Valves (along their axis) and running Industrial Pumps (back to front), up to four.
     */
    private boolean vents(List<IndustrialPipes.Outlet> outlets, int depth) {
        for (IndustrialPipes.Outlet o : outlets) {
            if (!level.isLoaded(o.pos())) continue;
            net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(o.pos());
            if (be instanceof SteamVent.VentBlockEntity vent && vent.setting > 0) return true;
            if (be instanceof IndustrialValve.ValveBlockEntity valve && depth < 4 && valve.opening > 0
                    && o.side().getAxis() == valve.getBlockState().getValue(IndustrialValve.AXIS)
                    && vents(IndustrialPipes.outlets(level, o.pos(), o.side().getOpposite()), depth + 1)) return true;
            if (be instanceof CheckValve.CheckBlockEntity check && depth < 4 && check.takes(o.side())
                    && vents(IndustrialPipes.outlets(level, o.pos(), o.side().getOpposite()), depth + 1)) return true;
            // A running Industrial Pump drawing from this side carries it on out of its front
            if (be instanceof IndustrialPumpBlockEntity pump && depth < 4 && pump.capacity() > 0) {
                Direction out = pump.getBlockState().getValue(com.simibubi.create.content.kinetics.base.DirectionalKineticBlock.FACING);
                if (o.side() == out.getOpposite() && vents(IndustrialPipes.outlets(level, o.pos(), out), depth + 1)) return true;
            }
        }
        return false;
    }

    int comparatorSignal() {
        return lastSignal;
    }

    /** Reads the layout, floods it to the water level and works out k for dense and light water. */
    private void update() {
        int nx = max.getX() - min.getX() + 1, ny = max.getY() - min.getY() + 1, nz = max.getZ() - min.getZ() + 1;
        byte[] cells = new byte[nx * ny * nz];
        fuel.clear();
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            int i = index(pos, ny, nz);
            if (footprint != null && !insideColumn(pos.getX() - min.getX(), pos.getZ() - min.getZ())) {
                cells[i] = ReactorCore.OUTSIDE;
                continue;
            }
            Block block = level.getBlockState(pos).getBlock();
            if (block instanceof UraniumFuelRod) {
                cells[i] = ReactorCore.FUEL;
                fuel.add(pos.immutable());
            } else if (block instanceof BoronControlRod) {
                cells[i] = ReactorCore.BORON;
            } else {
                cells[i] = ReactorCore.WATER;
            }
        }
        // Burnt fuel fissions less. Rounded, so the core is solved again only when a rod has
        // burnt enough to matter, not on every update
        float[] strength = new float[cells.length];
        boolean[] mox = new boolean[cells.length];
        java.util.Arrays.fill(strength, 1f);
        float burnSum = 0f, burnMost = 0f, lives = 0f;
        for (BlockPos pos : fuel) {
            if (!(level.getBlockEntity(pos) instanceof FuelRodBlockEntity rod)) continue;
            strength[index(pos, ny, nz)] = Math.round(FuelRodBlockEntity.reactivity(rod.burnup, rod.mox, rod.grade) * 1000f) / 1000f;
            mox[index(pos, ny, nz)] = rod.mox;
            burnSum += rod.burnup;
            lives += Enrichment.life(rod.grade);
            burnMost = Math.max(burnMost, rod.burnup);
        }
        burnupAverage = fuel.isEmpty() ? 0f : burnSum / fuel.size();
        ratedLife = lives > 0f ? lives / fuel.size() : 1f;
        if (fuel.isEmpty()) iodine = xenon = 0f;
        burnupMost = burnMost;
        // Rods held or moving by a drive are an entity, not blocks, and can stop between two
        // cells: each cell gets the share of the rod inside it
        float[] boron = new float[cells.length];
        int[] carried = {0};
        AABB inside = new AABB(Vec3.atLowerCornerOf(min), Vec3.atLowerCornerOf(max).add(1, 1, 1));
        for (AbstractContraptionEntity moving : level.getEntitiesOfClass(AbstractContraptionEntity.class, inside.inflate(16))) {
            if (moving.getContraption() == null) continue;
            moving.getContraption().getBlocks().forEach((local, info) -> {
                if (!(info.state().getBlock() instanceof BoronControlRod)) return;
                Vec3 bottom = moving.toGlobalVector(Vec3.atLowerCornerOf(local).add(0.5, 0.01, 0.5), 1f).subtract(0, 0.01, 0);
                int x = Mth.floor(bottom.x), y = Mth.floor(bottom.y), z = Mth.floor(bottom.z);
                float upper = (float) (bottom.y - y);
                boolean counted = false;
                for (int part = 0; part < 2; part++) {
                    BlockPos at = new BlockPos(x, y + part, z);
                    float amount = part == 0 ? 1f - upper : upper;
                    if (amount <= 0f || !inside.contains(Vec3.atCenterOf(at))) continue;
                    int i = index(at, ny, nz);
                    if (cells[i] != ReactorCore.WATER) continue;
                    boron[i] = Math.min(1f, boron[i] + amount);
                    counted = true;
                }
                if (counted) carried[0]++;
            });
        }
        movingBoron = carried[0];
        for (int i = 0; i < cells.length; i++)
            if (boron[i] > 0.99f) {
                cells[i] = ReactorCore.BORON;
                boron[i] = 0f;
            }

        // Fill from the bottom: each layer holds 1000 mB per free cell, less what rods take
        float left = loop.pressurised() ? water * PrimaryLoop.swell(waterTemp) : water;
        float height = 0;
        waterCapacity = 0;
        for (int y = 0; y < ny; y++) {
            float free = 0;
            for (int x = 0; x < nx; x++)
                for (int z = 0; z < nz; z++) {
                    int i = (x * ny + y) * nz + z;
                    if (cells[i] == ReactorCore.WATER) free += 1f - boron[i];
                }
            waterCapacity += (int) (free * 1000);
            float layer = free < 0.01f ? (left > 0 ? 1f : 0f) : Math.min(1f, left / (free * 1000f));
            left -= free * 1000f * layer;
            if (height == y) height += Math.max(0, layer);
        }
        waterHeight = height;
        wetFuel = 0;
        for (int i = 0; i < cells.length; i++) {
            int y = i / nz % ny;
            boolean flooded = y + 0.5f < height;
            if (cells[i] == ReactorCore.WATER && !flooded) cells[i] = ReactorCore.EMPTY;
            if (cells[i] == ReactorCore.FUEL && flooded) wetFuel++;
        }
        water = Math.min(water, waterCapacity);

        // Solving is the costly part, and the core is mostly unchanged between updates: solve again
        // only when the cells differ, with the dense and light water solves side by side
        ReactorCore.Solution dense;
        if (solvedCells != null && java.util.Arrays.equals(cells, solvedCells) && java.util.Arrays.equals(boron, solvedBoron)
                && java.util.Arrays.equals(strength, solvedStrength) && java.util.Arrays.equals(mox, solvedMox)) {
            dense = solvedDense;
        } else {
            java.util.concurrent.CompletableFuture<Float> light = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> ReactorCore.solve(cells, boron, strength, mox, nx, ny, nz, 0.6f).k());
            dense = ReactorCore.solve(cells, boron, strength, mox, nx, ny, nz, 1f);
            solvedKLight = light.join();
            solvedCells = cells;
            solvedBoron = boron;
            solvedStrength = strength;
            solvedMox = mox;
            solvedDense = dense;
        }
        kDense = dense.k();
        kLight = solvedKLight;

        buildMap(cells, boron, nx, ny, nz);

        // How the power splits between the fuel blocks, averaging 1
        share = new float[fuel.size()];
        float total = 0;
        for (int i = 0; i < fuel.size(); i++) total += share[i] = dense.flux()[index(fuel.get(i), ny, nz)];
        for (int i = 0; i < share.length; i++) share[i] = total > 0 ? share[i] * share.length / total : 0;
        float moxPower = 0f;
        for (int i = 0; i < share.length; i++) if (mox[index(fuel.get(i), ny, nz)]) moxPower += share[i];
        moxShare = share.length > 0 ? moxPower / share.length : 0f;

        poison();

        // Rod temperatures drive their glow and the radiation they give off
        if (level instanceof ServerLevel server) {
            RadiationManager radiation = RadiationManager.get(server);
            long until = level.getGameTime() + 40;
            for (int i = 0; i < fuel.size(); i++)
                radiation.manage(fuel.get(i), waterTemp + (fuelTemp - waterTemp) * share[i], powerShare() * share[i], until, worldPosition);
        }
    }

    /**
     * Each rod burns with the power it makes: its share of the core's, which is what the neutron
     * detectors read. Nothing burns while the reactor is shut down or its world is not running.
     */
    private void burnFuel(int ticks) {
        float load = powerShare();
        for (int i = 0; i < fuel.size() && i < share.length; i++)
            if (level.getBlockEntity(fuel.get(i)) instanceof FuelRodBlockEntity rod) rod.burn(share[i] * load, ticks);
    }

    /**
     * The core's iodine and xenon: each rod's own, weighted by the flux through it, since xenon
     * where the neutrons are takes the most. Rods from a save made before each rod kept its own
     * take the core's amount.
     */
    private void poison() {
        float weight = 0f, i = 0f, x = 0f;
        for (int n = 0; n < fuel.size() && n < share.length; n++) {
            if (!(level.getBlockEntity(fuel.get(n)) instanceof FuelRodBlockEntity rod)) continue;
            if (!rod.poisonKnown) {
                rod.iodine = iodine;
                rod.xenon = xenon;
                rod.poisonKnown = true;
                rod.setChanged();
            }
            float w = share[n] > 0f ? share[n] : 1e-3f;
            weight += w;
            i += w * rod.iodine;
            x += w * rod.xenon;
        }
        if (weight <= 0f) return;
        float was = xenon;
        iodine = i / weight;
        xenon = x / weight;
        xenonTrend = Math.abs(xenon - was) < 2e-5f ? 0 : xenon > was ? 1 : -1;
    }

    /** MC days of full power the fuel has left before its average reaches its rated life. */
    float fuelDaysLeft() {
        return Math.max(0f, 1f - burnupAverage) * Realism.shownFuelLife() * ratedLife;
    }

    /** Kind of each column seen from above, and for rod columns how far the rods are in. */
    private void buildMap(byte[] cells, float[] boron, int nx, int ny, int nz) {
        int low = ny, high = -1;
        for (BlockPos pos : fuel) {
            low = Math.min(low, pos.getY() - min.getY());
            high = Math.max(high, pos.getY() - min.getY());
        }
        boolean fuelled = high >= low;
        int fuelTop = high + 1;
        // Insertion is measured along the fuel; with no fuel loaded yet, along the whole vessel
        if (high < low) {
            low = 0;
            high = ny - 1;
        }
        mapWidth = nx;
        mapDepth = nz;
        mapKind = new byte[nx * nz];
        mapRod = new byte[nx * nz];
        int rodLength = 0;
        for (int x = 0; x < nx; x++)
            for (int z = 0; z < nz; z++) {
                int column = x * nz + z;
                if (!insideColumn(x, z)) {
                    mapKind[column] = MAP_OUTSIDE;
                    continue;
                }
                boolean hasFuel = false, hasRod = false;
                float inserted = 0, length = 0;
                for (int y = 0; y < ny; y++) {
                    int i = (x * ny + y) * nz + z;
                    float rod = cells[i] == ReactorCore.BORON ? 1f : boron[i];
                    hasFuel |= cells[i] == ReactorCore.FUEL;
                    hasRod |= rod > 0f;
                    length += rod;
                    if (y >= low && y <= high) inserted += rod;
                }
                rodLength = Math.max(rodLength, Math.round(length));
                BlockState lid = level.getBlockState(new BlockPos(min.getX() + x, max.getY() + 1, min.getZ() + z));
                hasRod |= lid.getBlock() instanceof ControlRodDriveBlock;
                mapKind[column] = (byte) (hasFuel ? MAP_FUEL : hasRod ? MAP_ROD : MAP_WATER);
                mapRod[column] = (byte) (high < low ? 0 : Math.round(100f * inserted / (high - low + 1)));
            }
        autoFuelHeight = Math.max(1, rodLength > 0 ? Math.min(rodLength, ny) : fuelled ? fuelTop : ny - 1);
    }

    /** Fuel temperature of each column, from how the power splits between the blocks. */
    int[] columnTemperatures() {
        int[] sum = new int[mapWidth * mapDepth], count = new int[sum.length];
        for (int i = 0; i < fuel.size() && i < share.length; i++) {
            BlockPos pos = fuel.get(i);
            int column = (pos.getX() - min.getX()) * mapDepth + pos.getZ() - min.getZ();
            if (column < 0 || column >= sum.length) continue;
            sum[column] += Math.round(waterTemp + (fuelTemp - waterTemp) * share[i]);
            count[column]++;
        }
        for (int i = 0; i < sum.length; i++) if (count[i] > 0) sum[i] /= count[i];
        return sum;
    }

    private int index(BlockPos pos, int ny, int nz) {
        return ((pos.getX() - min.getX()) * ny + pos.getY() - min.getY()) * nz + pos.getZ() - min.getZ();
    }

    /**
     * Whether a rod column is all the way in: nearly all along the fuel, or, where that cannot
     * tell (no fuel yet, rods shorter than the vessel), resting as low as its drive takes it.
     */
    boolean rodsIn(int column) {
        if (column < 0 || column >= mapRod.length) return true;
        if (mapRod[column] >= 95) return true;
        BlockPos pos = driveAt(column);
        if (level == null || !level.isLoaded(pos)) return false;
        // Rods with no drive over them cannot be drawn out
        if (!(level.getBlockEntity(pos) instanceof ControlRodDriveBlockEntity drive)) return true;
        return drive.fullyIn();
    }

    /** k of the core as it stands, cold water and rods where they are: the shutdown margin while refuelling. */
    float kShutdown() {
        return kDense;
    }

    /** k the xenon is taking away right now. */
    float xenonWorth() {
        return XENON_WORTH * xenon * (1f - MOX_XENON * moxShare);
    }

    /** How far above 1 k jumps on prompt neutrons alone: the core's delayed neutron share. */
    float promptCritical() {
        return PROMPT_CRITICAL + (PROMPT_CRITICAL_MOX - PROMPT_CRITICAL) * moxShare;
    }

    float pressure() {
        return loop.pressurised() ? loop.pressure : steam / steamCapacity();
    }

    /** Close enough to its limit to warn of: a pressurised reactor runs right under it, and steadier. */
    boolean pressureNearLimit() {
        return pressure() * 100f >= pressureLimit * (loop.pressurised() ? 0.96f : ReactorAlarm.WARN_FRACTION);
    }

    /** Pressure of the steam that goes to the turbines: its own, or its Steam Generators'. */
    float steamPressure() {
        return loop.pressurised() ? loop.steamPressure : pressure();
    }

    /** Fission power as a share of full power, 0 with no fuel. What the neutron detectors see. */
    float powerShare() {
        return fuel.isEmpty() ? 0f : power / (FULL_POWER_PER_FUEL * fuel.size());
    }

    /** Whether the middle of a block of its wall lies under the water's surface. */
    boolean underWater(BlockPos wall) {
        return waterHeight > wall.getY() - min.getY() + 0.5f;
    }

    float steamCapacity() {
        if (footprint != null) return footprintArea * (max.getY() - min.getY() + 1) * STEAM_PER_CELL;
        return (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1) * STEAM_PER_CELL;
    }

    private void step() {
        int fuelCount = fuel.size();
        if (fuelCount == 0) {
            power = decay = 0;
        }
        float density = Math.max(0.5f, 1f - 0.0005f * (waterTemp - AMBIENT) - 0.0012f * Math.max(0f, waterTemp - BOILING));
        // Pumps push water through the core: it takes heat off the fuel faster and sweeps the steam
        // bubbles out before they build up. A pump that loses power coasts down over a few seconds.
        float pumped = 0f;
        int running = 0;
        for (BlockPos pos : pumps) {
            if (!level.isLoaded(pos)) continue;
            // In units of 256 fuel blocks served: a Reactor Internal Pump with its motor serves 512
            float driven = level.getBlockEntity(pos) instanceof LargePump.HousingBlockEntity housing ? housing.circulation() : 0f;
            if (driven > 0f) {
                pumped += driven;
                running++;
            }
        }
        pumpsRunning = running;
        // The pumps of its loops push the water through the core on its way round
        for (float coolant : loop.generators.values()) pumped += coolant / IndustrialPumpBlockEntity.FULL_FLOW;
        float targetFlow = wetFuel > 0 ? Math.min(1f, pumped * PUMP_FUEL / wetFuel) : 0f;
        flow += (targetFlow - flow) * 0.02f;
        float boiling = loop.generators.isEmpty() && !loop.pressurised() ? steamRate : bubbles;
        float voidShare = wetFuel > 0 ? boiling / (boiling + BUBBLES * wetFuel * (1f + 3f * flow)) : 1f;
        float moderator = density * (1f - voidShare);
        float load = fuelCount > 0 ? power / (FULL_POWER_PER_FUEL * fuelCount) : 0f;
        k = wetFuel == 0 ? 0f : Math.max(0f, (kDense + (moderator - 1f) * (kDense - kLight) / 0.4f)
                * (1f - DOPPLER * (fuelTemp - AMBIENT)) - xenonWorth());

        float reactivity = k - 1f;
        // Fewer delayed neutrons: the power follows k faster, in proportion
        float beta = promptCritical();
        float gain = reactivity * DELAYED_GAIN * (PROMPT_CRITICAL / beta) + Math.max(0f, reactivity - beta) * PROMPT_GAIN;
        // Spontaneous fission keeps a trace of neutrons, so a core can always start up again
        power = Math.max(0f, power * (1f + Math.max(-0.5f, gain)) + 1e-6f * fuelCount);
        decay += (DECAY_SHARE * power - decay) / DECAY_TICKS;

        float transfer = TRANSFER * (1f + 1.5f * flow) * wetFuel * (fuelTemp - waterTemp);
        if (fuelCount > 0) fuelTemp += (power + decay - transfer) / (FUEL_HEAT_CAPACITY * fuelCount);

        float made = 0f;
        Pressurizer.PressurizerBlockEntity pressurizer = loop.vessel();
        float drawn = loop.cool(waterTemp);
        // The walls cool the steam held in the vessel, a little at a time
        float wallCondensed = steam * 0.0005f;
        steam -= wallCondensed;
        water += wallCondensed / SteamFluid.STEAM_PER_WATER;
        if (water <= 0f) {
            waterTemp = AMBIENT;
            chill = 0f;
        } else {
            // The feed water's cold spreads through the vessel over a second or two
            float mixed = Math.min(chill * FEED_MIXING, (waterTemp - AMBIENT) * water);
            waterTemp -= mixed / water;
            chill -= mixed;
            int nx = max.getX() - min.getX() + 1, ny = max.getY() - min.getY() + 1, nz = max.getZ() - min.getZ() + 1;
            float walls = footprint != null ? footprintEdges * ny + 2f * footprintArea : 2f * (nx * ny + ny * nz + nx * nz);
            float heatCapacity = Math.max(1f, water * WATER_HEAT_CAPACITY);
            waterTemp += (transfer - drawn - WALL_LOSS * walls * (waterTemp - AMBIENT)) / heatCapacity;
            if (pressurizer != null) made = pressurised(pressurizer, heatCapacity);
            else {
            // Steam held in the vessel raises the pressure, and with it the boiling point. Water and
            // steam settle together in one step: boiling cools the water and raises the boiling
            // point, condensing warms it and lowers the boiling point, until both meet.
            float capacity = steamCapacity();
            float boils = boilingPoint(steam / capacity);
            float slope = steam < capacity ? (PRESSURISED_BOILING - BOILING) / capacity : 0f;
            float change = (waterTemp - boils) / (1f / heatCapacity + slope);
            change = change > 0f ? Math.min(change, water * SteamFluid.STEAM_PER_WATER) : Math.max(change, -steam);
            waterTemp -= change / heatCapacity;
            water -= change / SteamFluid.STEAM_PER_WATER;
            steam += change;
            made = Math.max(0f, change);
            if (blowdown) blowDown(capacity);
            }
        }
        bubbles += (made - bubbles) * 0.2f;
        steamRate += ((loop.pressurised() ? loop.made : made + loop.made) - steamRate) * 0.2f;
        if (!breaches.isEmpty()) leak();

        if (fuelTemp >= DOOM_TEMP && doomed < 0) doomed = 0;
        if (doomed >= 0) doomed++;
        if (fuelTemp >= MELTDOWN_TEMP || doomed >= DOOM_TICKS) meltdown();
        else if (pressure() > RUPTURE) rupture();
        else if (doomed >= 0) seams(0.3f + 0.7f * doomed / (float) DOOM_TICKS);
        else if (pressure() > SEAMS) seams(Math.min(1f, (pressure() - SEAMS) / (RUPTURE - SEAMS)));
    }

    private void lookAtLoop(boolean now) {
        boolean was = loop.pressurised();
        loop.look(now);
        if (was && !loop.pressurised() && waterTemp > PRESSURISED_BOILING - 5f) blowdown = true;
        else if (loop.pressurised()) blowdown = false;
    }

    /**
     * One tick of the water in a pressurised reactor and of the Pressurizer on it, which share one
     * pressure. Below the boiling point of that pressure nothing boils; let the pressure fall, or
     * the water get too hot, and a bubble of steam grows in the core and pushes the water out into
     * the Pressurizer, whose level then rises while the fuel runs dry. Returns the steam made in the core.
     */
    private float pressurised(Pressurizer.PressurizerBlockEntity vessel, float heatCapacity) {
        float made = 0f, p = loop.measure(vessel), boils = PrimaryLoop.boilingPoint(p);
        float slope = PrimaryLoop.boilingSlope(p) / (loop.space(vessel) * PrimaryLoop.STEAM_ROOM);
        float change = (waterTemp - boils) / (1f / heatCapacity + slope);
        // Half of the way each tick, so the two never swing; in water below its boiling point a bubble is gone within a second
        change = change > 0f ? Math.min(change * 0.5f, water * SteamFluid.STEAM_PER_WATER) : steam < 1f ? -steam : Math.max(change, -steam * 0.1f);
        waterTemp -= change / heatCapacity;
        water -= change / SteamFluid.STEAM_PER_WATER;
        steam += change;
        made = Math.max(0f, change);

        // The Pressurizer: heaters, what its walls lose, and the spray, which takes its warmth out of the steam
        float holds = Math.max(1f, vessel.water * WATER_HEAT_CAPACITY);
        vessel.pressure = p;
        float heat = vessel.heat();
        if (vessel.water > 1f) vessel.temp += (heat - 0.001f * vessel.volume() * (vessel.temp - AMBIENT)) / holds;
        if (vessel.spray > 0f) {
            float in = vessel.spray, gone = Math.min(vessel.steam, in * (boils - AMBIENT) * WATER_HEAT_CAPACITY);
            vessel.spray = 0f;
            vessel.temp = (vessel.temp * vessel.water + boils * in) / (vessel.water + in);
            vessel.steam -= gone;
            vessel.water += in + gone / SteamFluid.STEAM_PER_WATER;
        }
        if (vessel.water > 1f) {
            p = loop.measure(vessel);
            holds = Math.max(1f, vessel.water * WATER_HEAT_CAPACITY);
            slope = PrimaryLoop.boilingSlope(p) / (loop.space(vessel) * PrimaryLoop.STEAM_ROOM);
            change = (vessel.temp - PrimaryLoop.boilingPoint(p)) / (1f / holds + slope);
            // Colder water lies still under the steam and takes little of it
            change = change > 0f ? Math.min(change * 0.5f, vessel.water * SteamFluid.STEAM_PER_WATER) : Math.max(change * 0.005f, -vessel.steam);
            vessel.temp -= change / holds;
            vessel.water -= change / SteamFluid.STEAM_PER_WATER;
            vessel.steam += change;
        }

        // Water moves between the two until the vessel is full
        float over = water - loop.fullOf(vessel);
        if (over > 0f) {
            float moved = Math.min(over, Math.max(0f, vessel.room() / PrimaryLoop.swell(vessel.temp) - vessel.water));
            if (moved > 0f) vessel.temp = (vessel.temp * vessel.water + waterTemp * moved) / (vessel.water + moved);
            vessel.water += moved;
            water -= moved;
        } else {
            float moved = Math.min(-over, vessel.water);
            if (moved > 0f) waterTemp = (waterTemp * water + vessel.temp * moved) / (water + moved);
            vessel.water -= moved;
            water += moved;
        }
        loop.pressure = loop.measure(vessel);
        vessel.joined(loop.pressure);
        return made;
    }

    /** Water at 300 degrees and more with nothing to hold it down: it flashes to steam and leaves where the Pressurizer was. */
    private void blowDown(float capacity) {
        float over = steam - 0.95f * capacity;
        if (waterTemp < PRESSURISED_BOILING - 8f && over <= 0f) {
            blowdown = false;
            return;
        }
        if (over <= 0f) return;
        steam -= over;
        if (!(level instanceof ServerLevel server) || ports.isEmpty() || level.getGameTime() % 4 != 0) return;
        BlockPos at = ports.get(0);
        server.sendParticles(Criticality.STEAM_JET_PARTICLE.get(), at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 20, 1, 1, 1, 0.5);
        if (level.getGameTime() % 12 == 0) level.playSound(null, at, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH, net.minecraft.sounds.SoundSource.BLOCKS, 2f, 0.5f);
        if (level.getGameTime() % 40 == 0) Contamination.settleNear(server, at, 6, 0.5f, 80f);
    }

    /**
     * Steam forced out round the lid of a vessel about to go: thin spurts at first, then jets all
     * round it, hissing louder. strength goes from 0 to 1.
     */
    private void seams(float strength) {
        if (!(level instanceof ServerLevel server) || level.getGameTime() % 2 != 0) return;
        double x0 = min.getX() - 1, x1 = max.getX() + 2, z0 = min.getZ() - 1, z1 = max.getZ() + 2, y = max.getY() + 2.05;
        double w = x1 - x0, d = z1 - z0;
        int jets = 1 + (int) (strength * (2 + (w + d) / 4));
        var random = level.random;
        for (int i = 0; i < jets; i++) {
            if (random.nextFloat() > 0.35f + 0.65f * strength) continue;
            // A point round the rim of the lid, and outward from it
            double along = random.nextDouble() * 2 * (w + d), x, z, ox = 0, oz = 0;
            if (along < w) { x = x0 + along; z = z0; oz = -1; }
            else if (along < w + d) { x = x1; z = z0 + along - w; ox = 1; }
            else if (along < 2 * w + d) { x = x1 - (along - w - d); z = z1; oz = 1; }
            else { x = x0; z = z1 - (along - 2 * w - d); ox = -1; }
            double up = 0.25 + strength * (0.4 + random.nextDouble() * 0.5), out = 0.05 + random.nextDouble() * 0.15;
            for (net.minecraft.server.level.ServerPlayer player : server.players())
                if (player.distanceToSqr(x, y, z) < 160 * 160)
                    server.sendParticles(player, Criticality.STEAM_JET_PARTICLE.get(), true, x, y, z, 0,
                            ox * out, up, oz * out, 1.0);
        }
        if (level.getGameTime() % Math.max(6, (int) (30 - 24 * strength)) == 0)
            level.playSound(null, BlockPos.containing((x0 + x1) / 2, y, (z0 + z1) / 2), net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.6f + 1.4f * strength, 0.5f + 0.2f * level.random.nextFloat());
    }

    /** Whether pos is inside the vessel. */
    private boolean inside(BlockPos pos) {
        return pos.getY() >= min.getY() && pos.getY() <= max.getY()
                && pos.getX() >= min.getX() && pos.getX() <= max.getX() && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()
                && insideColumn(pos.getX() - min.getX(), pos.getZ() - min.getZ());
    }

    /**
     * Water and steam out through the breaches. Through a hole under the surface water runs out
     * as from a tank, faster the deeper the hole (Torricelli: with the square root of the water
     * over it) and the higher the pressure, which pushes like that many more blocks of water. A
     * hole in the floor has the whole column over it and is open downwards: twice as fast again.
     * Through a hole above the surface, or in the lid, steam vents, a share of what the vessel
     * holds, more the higher the pressure. A hole at the surface lets out some of both. What
     * leaves a core that has been running is radioactive.
     */
    private void leak() {
        int ny = max.getY() - min.getY() + 1;
        float pressure = pressure();
        int count = breaches.size();
        float[] waterOut = new float[count], steamOut = new float[count];
        Direction[] outwards = new Direction[count];
        float totalWater = 0, totalSteam = 0;
        for (int i = 0; i < count; i++) {
            BlockPos hole = breaches.get(i);
            for (Direction d : Direction.values())
                if (inside(hole.relative(d.getOpposite()))) {
                    outwards[i] = d;
                    break;
                }
            // An edge or corner of a box touches no water or steam
            if (outwards[i] == null) continue;
            int h = hole.getY() - min.getY();
            float head, steamShare, factor = 1f;
            if (h < 0) {
                head = waterHeight;
                steamShare = waterHeight > 0f ? 0f : 1f;
                factor = 2f;
            } else if (h >= ny) {
                // Under a pressurised reactor's lid there is water
                head = loop.pressurised() && waterHeight > ny - 0.05f ? 0.01f : 0f;
                steamShare = 1f;
            } else {
                head = waterHeight - (h + 0.5f);
                steamShare = Mth.clamp(h + 1 - waterHeight, 0f, 1f);
            }
            if (head > 0f) waterOut[i] = LEAK_WATER * factor * Mth.sqrt(head + LEAK_PRESSURE_HEAD * pressure);
            steamOut[i] = steamShare * steam * (LEAK_STEAM + LEAK_STEAM_PRESSURE * pressure);
            totalWater += waterOut[i];
            totalSteam += steamOut[i];
        }
        float waterScale = totalWater > water ? water / totalWater : 1f;
        float steamScale = totalSteam > steam ? steam / totalSteam : 1f;
        leakWater = totalWater * waterScale;
        leakSteam = totalSteam * steamScale;
        water -= leakWater;
        steam -= leakSteam;

        if (!(level instanceof ServerLevel server) || level.getGameTime() % 10 != 0) return;
        boolean hot = power + decay > 1f || fuelTemp > 150f;
        RadiationManager radiation = RadiationManager.get(server);
        for (int i = 0; i < count; i++) {
            if (outwards[i] == null || waterOut[i] * waterScale < 1f && steamOut[i] * steamScale < 1f) continue;
            BlockPos hole = breaches.get(i), out = hole.relative(outwards[i]);
            Vec3 face = Vec3.atCenterOf(hole).add(Vec3.atLowerCornerOf(outwards[i].getNormal()).scale(0.5));
            float wet = waterOut[i] * waterScale, vented = steamOut[i] * steamScale;
            if (wet >= 1f) {
                // Keeps a spring of contaminated water going outside the hole, to be cleaned up after
                BlockState there = level.getBlockState(out);
                if (there.isAir() || there.canBeReplaced() && there.getFluidState().isEmpty())
                    level.setBlockAndUpdate(out, Criticality.CONTAMINATED_WATER_BLOCK.get().defaultBlockState());
                server.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, face.x, face.y, face.z,
                        Math.min(20, 2 + (int) (wet / 100f)), 0.3, 0.3, 0.3, 0.2);
                if (level.getGameTime() % 40 == 0)
                    level.playSound(null, hole, net.minecraft.sounds.SoundEvents.BUCKET_EMPTY,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.6f, 0.7f);
            }
            if (vented >= 1f) {
                if (level.getBlockState(out).isAir())
                    level.setBlockAndUpdate(out, Criticality.STEAM_BLOCK.get().defaultBlockState());
                if (level.getGameTime() % 20 == 0)
                    level.playSound(null, hole, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                            net.minecraft.sounds.SoundSource.BLOCKS, Math.min(1.5f, 0.3f + vented / 1000f), 0.6f);
            }
            if (hot) Contamination.settleNear(server, out, 3, 0.5f, 80f);
            if (hot) radiation.burst(out, Math.min(4, 1 + (int) ((wet + vented / SteamFluid.STEAM_PER_WATER) / 300f)));
        }
    }

    private Vec3 centre() {
        return Vec3.atLowerCornerOf(min).add(Vec3.atLowerCornerOf(max)).add(1, 1, 1).scale(0.5);
    }

    /** The fuel melts into corium and the steam blows the vessel apart. */
    private void meltdown() {
        ServerLevel server = (ServerLevel) level;
        float pressure = pressure();
        List<BlockPos> melted = new ArrayList<>(fuel);
        BlackBox.reactorDestroyed(this, true, pressure);
        resetAfterAccident();
        ReactorExplosion.meltdown(server, min, max, melted, pressure);
    }

    /** Steam with nowhere to go bursts the vessel. */
    private void rupture() {
        ServerLevel server = (ServerLevel) level;
        float pressure = pressure();
        int fuelCount = fuel.size();
        BlackBox.reactorDestroyed(this, false, pressure);
        resetAfterAccident();
        ReactorExplosion.rupture(server, min, max, fuelCount, pressure);
    }

    private void resetAfterAccident() {
        Pressurizer.PressurizerBlockEntity vessel = loop.vessel();
        if (vessel != null) vessel.open();
        loop.pressure = 0f;
        blowdown = false;
        bubbles = 0f;
        water = steam = power = decay = steamRate = 0;
        fuelTemp = waterTemp = AMBIENT;
        chill = 0f;
        waterHeight = 0;
        doomed = -1;
    }

    // ── Ports ────────────────────────────────────────────────────────────────

    int waterCapacity() {
        return waterCapacity;
    }

    /** Heat the water taken in has yet to soak up, in mB times degrees. */
    private float chill;
    /** Share of it soaked up each tick. */
    private static final float FEED_MIXING = 0.05f;
    /** The most water that can be waiting to mix, as a share of what the vessel holds. */
    private static final float FEED_UNMIXED = 0.1f;

    /**
     * Cold water comes in at the ambient temperature and mixes in little by little. All at once, a
     * pump catching up after a stop would collapse the steam bubbles in one tick, and k would jump
     * faster than any computer can trip. A waiting reactor takes none: it would all count as one tick's.
     */
    int fillWater(int amount, boolean simulate) {
        if (!ready()) return 0;
        int added = Math.max(0, Math.min(amount, loop.pressurised() ? loop.room() : waterCapacity - (int) Math.ceil(water)));
        if (!simulate && added > 0) {
            water += added;
            chill += (waterTemp - AMBIENT) * added;
            float most = Math.max(0f, (waterTemp - AMBIENT) * water * FEED_UNMIXED);
            if (chill > most) {
                waterTemp -= (chill - most) / water;
                chill = most;
            }
        }
        return added;
    }

    int drainSteam(int amount, boolean simulate) {
        if (!ready()) return 0;
        int taken = Math.max(0, Math.min(amount, (int) steam));
        if (!simulate) steam -= taken;
        return taken;
    }

    // ── Display ──────────────────────────────────────────────────────────────

    Component status() {
        if (formed() && breachCount > 0)
            return Component.translatable("criticality.reactor.breached", breachCount,
                    firstBreach.getX(), firstBreach.getY(), firstBreach.getZ()).withStyle(ChatFormatting.RED);
        if (formed() && footprint != null)
            return Component.translatable("criticality.reactor.formed_round",
                            max.getX() - min.getX() + 1, max.getZ() - min.getZ() + 1, max.getY() - min.getY() + 1,
                            fuelBlocks, boronBlocks, drives)
                    .withStyle(ChatFormatting.GREEN);
        if (formed())
            return Component.translatable("criticality.reactor.formed",
                            max.getX() - min.getX() + 1, max.getY() - min.getY() + 1, max.getZ() - min.getZ() + 1,
                            fuelBlocks, boronBlocks, drives)
                    .withStyle(ChatFormatting.GREEN);
        // Named, since what is in the way can be invisible (a stuck moving piston, a light block)
        Component found = level != null && level.isLoaded(where) ? level.getBlockState(where).getBlock().getName()
                : Component.literal("?");
        return Component.translatable("criticality.reactor." + problem,
                where.getX(), where.getY(), where.getZ(), found).withStyle(ChatFormatting.RED);
    }

    private static Component line(String key, ChatFormatting color, Object... args) {
        return Component.literal("    ").append(Component.translatable("criticality.reactor." + key, args)
                .withStyle(color));
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        tooltip.add(Component.literal("    ").append(status()));
        if (!formed()) return GoggleText.wrap(tooltip);
        // Some chunk round it is not running: the whole reactor waits, rods and all, as it was
        if (!ready()) tooltip.add(line("paused", ChatFormatting.GOLD));
        if (keptCount > 0) tooltip.add(line(keptCapped ? "kept_capped" : "kept", keptCapped ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY, keptCount));
        if (breachCount > 0)
            tooltip.add(line("leak", ChatFormatting.RED, Math.round(leakWater), Math.round(leakSteam)));
        tooltip.add(line("k", k > 1f + promptCritical() ? ChatFormatting.RED : k >= 0.999f ? ChatFormatting.GOLD : ChatFormatting.GRAY,
                String.format("%.4f", k)));
        tooltip.add(line("power", ChatFormatting.GRAY, String.format("%.1f", power + decay)));
        tooltip.add(line("xenon", xenonWorth() >= 0.04f ? ChatFormatting.RED : xenonWorth() >= 0.02f ? ChatFormatting.GOLD : ChatFormatting.GRAY,
                String.format("%.2f", xenonWorth() * 100f)));
        tooltip.add(line("fuel_temp", fuelTemp > 800 ? ChatFormatting.RED : ChatFormatting.GRAY, Math.round(fuelTemp)));
        if (fuelBlocks > 0) {
            ChatFormatting c = burnupAverage >= 1f ? ChatFormatting.RED : burnupAverage >= BURNUP_WARN ? ChatFormatting.GOLD : ChatFormatting.GRAY;
            tooltip.add(line("burnup", c, String.format("%.2f", burnupAverage * 100f), String.format("%.2f", burnupMost * 100f)));
            tooltip.add(burnupAverage >= 1f ? line("burnup_spent", ChatFormatting.RED)
                    : line("burnup_left", c, Math.round(fuelDaysLeft()), String.format("%.1f", fuelDaysLeft() / 3f)));
            if (moxShare > 0.005f)
                tooltip.add(line("mox", ChatFormatting.GOLD, Math.round(moxShare * 100f), String.format("%.4f", 1f + promptCritical())));
        }
        tooltip.add(line("water", water <= 0 ? ChatFormatting.RED : ChatFormatting.AQUA,
                String.format("%.1f", water / 1000f), waterCapacity / 1000, Math.round(waterTemp)));
        float pressure = pressure();
        if (loop.pressurised()) {
            tooltip.add(line("pwr", ChatFormatting.AQUA, Math.round(loop.level * 100f)));
            if (loop.volume * Pressurizer.ROOM < PrimaryLoop.SMALL * waterCapacity) tooltip.add(line("pwr_small", ChatFormatting.GOLD));
            if (loop.size == 0) tooltip.add(line("pwr_no_generators", ChatFormatting.GOLD));
        }
        if (loop.size > 0) tooltip.add(line("generators", ChatFormatting.GRAY, loop.size, Math.round(loop.generators.values().stream().reduce(0f, Float::sum))));
        tooltip.add(line(loop.pressurised() ? "steam_pwr" : "steam", pressure > 1f ? ChatFormatting.RED : ChatFormatting.GRAY,
                Math.round(steamRate), Math.round(pressure * 100)));
        if (pumpCount > 0)
            tooltip.add(line("flow", pumpsRunning < pumpCount ? ChatFormatting.GOLD : ChatFormatting.GRAY,
                    Math.round(flow * 100), pumpsRunning, pumpCount));
        return GoggleText.wrap(tooltip);
    }

    @Override
    protected AABB createRenderBoundingBox() {
        return formed() ? new AABB(Vec3.atLowerCornerOf(min), Vec3.atLowerCornerOf(max).add(1, 1, 1)).minmax(new AABB(worldPosition))
                : super.createRenderBoundingBox();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putString("Problem", problem);
        tag.putLong("Where", where.asLong());
        tag.putLong("Min", min.asLong());
        tag.putLong("Max", max.asLong());
        if (footprint != null) {
            byte[] plan = new byte[footprint.length];
            for (int i = 0; i < plan.length; i++) plan[i] = (byte) (footprint[i] ? 1 : 0);
            tag.putByteArray("Footprint", plan);
        }
        tag.putIntArray("Counts", new int[]{fuelBlocks, boronBlocks + movingBoron, drives, waterCapacity});
        tag.putFloat("Water", water);
        tag.putFloat("Steam", steam);
        tag.putFloat("Power", power);
        tag.putFloat("Decay", decay);
        tag.putFloat("SteamRate", steamRate);
        loop.write(tag, clientPacket);
        if (!clientPacket) {
            tag.putFloat("Bubbles", bubbles);
            tag.putBoolean("Blowdown", blowdown);
        }
        tag.putFloat("Flow", flow);
        tag.putIntArray("AutoRods", autoRods.stream().mapToInt(Integer::intValue).toArray());
        tag.putIntArray("FuelPlan", fuelPlan.stream().mapToInt(Integer::intValue).toArray());
        tag.putIntArray("FuelHeights", fuelHeight.entrySet().stream().flatMapToInt(e -> java.util.stream.IntStream.of(e.getKey(), e.getValue())).toArray());
        tag.putInt("AutoFuelHeight", autoFuelHeight);
        tag.putInt("Computers", computers);
        tag.putInt("AutoCommand", autoCommand);
        tag.putBoolean("AutoStuck", autoStuck);
        tag.putInt("Mode", mode);
        tag.putString("Scram", scram);
        tag.putIntArray("ComputerSettings", new int[]{autoControl ? 1 : 0, autoScram ? 1 : 0, tripPrompt ? 1 : 0,
                tripFuel ? 1 : 0, tripWater ? 1 : 0, tripPressure ? 1 : 0, fuelLimit, waterLimit, pressureLimit, powerTarget, targetBand});
        tag.putInt("PumpCount", pumpCount);
        tag.putInt("PumpsRunning", pumpsRunning);
        tag.putFloat("K", k);
        if (!clientPacket) tag.putFloat("Chill", chill);
        if (!clientPacket) tag.putLongArray("KeptChunks", keptChunks.stream().mapToLong(Long::longValue).toArray());
        else {
            tag.putInt("KeptCount", keptChunks.size());
            tag.putBoolean("KeptCapped", keptCapped);
        }
        if (!clientPacket && !breakerReports.isEmpty()) {
            long[] at = new long[breakerReports.size() * 3];
            int i = 0;
            for (var e : breakerReports.entrySet()) {
                at[i++] = e.getKey().asLong();
                at[i++] = e.getValue()[0];
                at[i++] = e.getValue()[1];
            }
            tag.putLongArray("Breakers", at);
        }
        tag.putFloat("FuelTemp", fuelTemp);
        tag.putInt("Doomed", doomed);
        tag.putFloat("Iodine", iodine);
        tag.putFloat("Xenon", xenon);
        tag.putInt("XenonTrend", xenonTrend);
        if (clientPacket) {
            tag.putFloat("BurnupAverage", burnupAverage);
            tag.putFloat("BurnupMost", burnupMost);
            tag.putFloat("MoxShare", moxShare);
            tag.putFloat("RatedLife", ratedLife);
        }
        tag.putFloat("WaterTemp", waterTemp);
        tag.putFloat("WaterHeight", waterHeight);
        if (clientPacket) {
            tag.putInt("Breaches", breachCount);
            tag.putLong("FirstBreach", firstBreach.asLong());
            tag.putFloat("LeakWater", leakWater);
            tag.putFloat("LeakSteam", leakSteam);
            tag.putInt("MapWidth", mapWidth);
            tag.putInt("MapDepth", mapDepth);
            tag.putByteArray("MapKind", mapKind);
            tag.putByteArray("MapRod", mapRod);
            tag.putIntArray("MapTemp", columnTemperatures());
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        problem = tag.getString("Problem");
        where = BlockPos.of(tag.getLong("Where"));
        min = BlockPos.of(tag.getLong("Min"));
        max = BlockPos.of(tag.getLong("Max"));
        if (tag.contains("Footprint")) {
            byte[] plan = tag.getByteArray("Footprint");
            boolean[] read = new boolean[plan.length];
            for (int i = 0; i < plan.length; i++) read[i] = plan[i] != 0;
            setFootprint(read);
        } else {
            setFootprint(null);
        }
        int[] n = tag.getIntArray("Counts");
        if (n.length == 4) {
            fuelBlocks = n[0]; boronBlocks = n[1]; drives = n[2]; waterCapacity = n[3];
        }
        water = tag.getFloat("Water");
        steam = tag.getFloat("Steam");
        power = tag.getFloat("Power");
        decay = tag.getFloat("Decay");
        if (clientPacket) {
            breachCount = tag.getInt("Breaches");
            firstBreach = BlockPos.of(tag.getLong("FirstBreach"));
            leakWater = tag.getFloat("LeakWater");
            leakSteam = tag.getFloat("LeakSteam");
        }
        steamRate = tag.getFloat("SteamRate");
        loop.read(tag);
        if (!clientPacket) {
            bubbles = tag.getFloat("Bubbles");
            blowdown = tag.getBoolean("Blowdown");
        }
        flow = tag.getFloat("Flow");
        autoRods.clear();
        for (int column : tag.getIntArray("AutoRods")) autoRods.add(column);
        fuelPlan.clear();
        for (int column : tag.getIntArray("FuelPlan")) fuelPlan.add(column);
        fuelHeight.clear();
        int[] heights = tag.getIntArray("FuelHeights");
        for (int i = 0; i + 1 < heights.length; i += 2) fuelHeight.put(heights[i], heights[i + 1]);
        if (tag.contains("AutoFuelHeight")) autoFuelHeight = tag.getInt("AutoFuelHeight");
        computers = tag.getInt("Computers");
        autoCommand = tag.getInt("AutoCommand");
        autoStuck = tag.getBoolean("AutoStuck");
        mode = tag.contains("Mode") ? tag.getInt("Mode") : MODE_SHUTDOWN;
        scram = tag.getString("Scram");
        int[] settings = tag.getIntArray("ComputerSettings");
        if (settings.length >= 9) {
            autoControl = settings[0] != 0; autoScram = settings[1] != 0; tripPrompt = settings[2] != 0;
            tripFuel = settings[3] != 0; tripWater = settings[4] != 0; tripPressure = settings[5] != 0;
            fuelLimit = settings[6]; waterLimit = settings[7]; pressureLimit = settings[8];
            powerTarget = settings.length >= 10 ? settings[9] : 0;
            targetBand = settings.length >= 11 ? settings[10] : 0;
        }
        pumpCount = tag.getInt("PumpCount");
        pumpsRunning = tag.getInt("PumpsRunning");
        k = tag.getFloat("K");
        if (!clientPacket) {
            keptChunks = new java.util.LinkedHashSet<>();
            for (long c : tag.getLongArray("KeptChunks")) keptChunks.add(c);
        } else {
            keptCount = tag.getInt("KeptCount");
            burnupAverage = tag.getFloat("BurnupAverage");
            burnupMost = tag.getFloat("BurnupMost");
            moxShare = tag.getFloat("MoxShare");
            ratedLife = tag.getFloat("RatedLife");
            keptCapped = tag.getBoolean("KeptCapped");
        }
        if (!clientPacket) {
            breakerReports.clear();
            long[] at = tag.getLongArray("Breakers");
            for (int i = 0; i + 2 < at.length; i += 3) breakerReports.put(BlockPos.of(at[i]), new long[]{at[i + 1], at[i + 2]});
        }
        fuelTemp = tag.contains("FuelTemp") ? tag.getFloat("FuelTemp") : AMBIENT;
        doomed = tag.contains("Doomed") ? tag.getInt("Doomed") : -1;
        iodine = tag.getFloat("Iodine");
        xenon = tag.getFloat("Xenon");
        xenonTrend = tag.getInt("XenonTrend");
        if (!clientPacket) chill = tag.getFloat("Chill");
        waterTemp = tag.contains("WaterTemp") ? tag.getFloat("WaterTemp") : AMBIENT;
        waterHeight = tag.getFloat("WaterHeight");
        if (clientPacket) {
            invalidateRenderBoundingBox();
            mapWidth = tag.getInt("MapWidth");
            mapDepth = tag.getInt("MapDepth");
            mapKind = tag.getByteArray("MapKind");
            mapRod = tag.getByteArray("MapRod");
            mapTemp = tag.getIntArray("MapTemp");
            System.arraycopy(heatHistory, 1, heatHistory, 0, HISTORY - 1);
            System.arraycopy(tempHistory, 1, tempHistory, 0, HISTORY - 1);
            System.arraycopy(pressureHistory, 1, pressureHistory, 0, HISTORY - 1);
            System.arraycopy(waterHistory, 1, waterHistory, 0, HISTORY - 1);
            System.arraycopy(xenonHistory, 1, xenonHistory, 0, HISTORY - 1);
            xenonHistory[HISTORY - 1] = xenonWorth();
            heatHistory[HISTORY - 1] = power + decay;
            tempHistory[HISTORY - 1] = fuelTemp;
            pressureHistory[HISTORY - 1] = pressure();
            waterHistory[HISTORY - 1] = waterCapacity > 0 ? water / waterCapacity : 0f;
            historyCount = Math.min(HISTORY, historyCount + 1);
        }
    }
}
