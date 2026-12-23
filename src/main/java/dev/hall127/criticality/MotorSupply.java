package dev.hall127.criticality;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.util.List;
import java.util.Locale;

/**
 * The electric side of a machine's motor, with Create: Power Grid installed: what its two terminals get
 * and how fast that turns it. Holds no Power Grid class, so it is safe to load without that mod;
 * {@link ElectricMotors} does the wiring.
 *
 * <p>From a little under {@link #RATED_VOLTS} the motor runs at full speed and draws what the same work
 * costs a Power Grid motor on the shaft, the current falling as the voltage rises. Below it, speed
 * and power fall with the square of the voltage. Above {@link #MAX_VOLTS} its protection trips.
 */
final class MotorSupply {

    /** The only Power Grid versions whose classes this was built and tested against. */
    private static final String FROM = "0.6.2", UNTIL = "0.7";
    static final boolean AVAILABLE = available();

    static final float RATED_VOLTS = 240f, MAX_VOLTS = 480f;
    /** Below this share of the rated voltage it loses speed, and the goggles call it low. */
    private static final float LOW = 0.95f;
    /** Ticks from rest to full speed, and from full speed to rest once the power is gone. */
    private static final float RUN_UP = 60f, COAST_DOWN = 100f;
    /** The resistance across the terminals of a motor that is not running. */
    private static final double IDLE_OHMS = 100_000;
    /** How long a motor just loaded holds its speed while its wires come back. */
    private static final int LOAD_GRACE = 60;

    /** A machine whose motor can be wired as well as turned by a shaft. */
    interface Wired {
        /** Its terminals; null without Create: Power Grid. */
        MotorSupply supply();

        /** What the shaft gives, in RPM: nothing where the server wants electricity. */
        default float shaftRpm() {
            KineticBlockEntity be = (KineticBlockEntity) this;
            return be.isOverStressed() || supply() != null && !supply().shaftAllowed ? 0f : Math.abs(be.getSpeed());
        }

        /** How fast it turns, by shaft or by wire. */
        default float motorRpm() {
            return supply() == null ? shaftRpm() : Math.max(shaftRpm(), supply().share * supply().fullRpm);
        }
    }

    private float stressPerRpm, fullRpm;
    /** Its speed, as a share of full. */
    float share;
    float volts, amps, watts;
    boolean tripped;
    /** Whether wires reach both its terminals. */
    private boolean wired;
    /** Whether its shaft may turn it too: the server's setting, sent to the client for the goggles. */
    boolean shaftAllowed = true;
    private double ohms = IDLE_OHMS;
    private int age;
    // What the client was last sent
    private float sentShare, sentVolts, sentWatts;
    private boolean sentTripped, sentShaft = true;
    // Client side: how far the drawn shaft has turned, in degrees
    private float angle, lastAngle;

    MotorSupply(float stressPerRpm, float fullRpm) {
        load(stressPerRpm, fullRpm);
    }

    /** For a motor of this stress and speed; null without Power Grid. */
    static MotorSupply of(float stressPerRpm, float fullRpm) {
        return AVAILABLE ? new MotorSupply(stressPerRpm, fullRpm) : null;
    }

    static MotorSupply of(float stressPerRpm) {
        return of(stressPerRpm, LargePump.FULL_SPEED);
    }

    /** What it has to turn, and how fast at full voltage. */
    void load(float stressPerRpm, float fullRpm) {
        this.stressPerRpm = stressPerRpm;
        this.fullRpm = fullRpm;
    }

    private static boolean available() {
        return ModList.get().getModContainerById("powergrid").map(mod -> {
            var version = mod.getModInfo().getVersion();
            boolean ok = version.compareTo(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(FROM)) >= 0
                    && version.compareTo(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(UNTIL)) < 0;
            if (!ok) com.mojang.logging.LogUtils.getLogger().warn(
                    "Create: Power Grid {} is not a version Criticality knows ({} up to {}): its machines run from shafts only", version, FROM, UNTIL);
            return ok;
        }).orElse(false);
    }

    /** What it draws at full speed and full throttle. */
    float ratedWatts() {
        return ratedWatts(stressPerRpm, fullRpm);
    }

    static float ratedWatts(float stressPerRpm, float fullRpm) {
        return stressPerRpm * fullRpm * ElectricMotors.wattsPerStress();
    }

    // ── Running ──────────────────────────────────────────────────────────────

    /**
     * One server tick.
     *
     * @param measured the voltage across its terminals, or NaN while no wire reaches them
     * @param current  the current through it
     * @param wanted   whether it has something to drive and no shaft is turning it
     * @param throttle its throttle, 0 to 1
     * @return the resistance to show the circuit until the next tick
     */
    double tick(double measured, double current, boolean wanted, float throttle) {
        shaftAllowed = !Realism.electricityRequired();
        wired = !Double.isNaN(measured);
        if (age < LOAD_GRACE && !wired) {
            age++;
            return ohms;
        }
        if (wired) age = LOAD_GRACE;
        volts = wired ? (float) Math.abs(measured) : 0f;
        amps = wired ? (float) Math.abs(current) : 0f;
        watts = volts * amps;
        tripped = volts > (tripped ? MAX_VOLTS * 0.95f : MAX_VOLTS);
        boolean run = wired && wanted && !tripped && throttle > 0f;
        // A little lost in the wires costs no speed
        float supplied = volts / (RATED_VOLTS * LOW);
        float target = run ? Math.min(1f, supplied * supplied) : 0f;
        share = share < target ? Math.min(target, share + 1f / RUN_UP) : Math.max(target, share - 1f / COAST_DOWN);
        if (!run) return ohms = IDLE_OHMS;
        double v = Math.max(volts, RATED_VOLTS * LOW), wants = v * v / (ratedWatts() * throttle);
        // Eased towards it: current that answers the voltage at once would make a weak supply hunt
        ohms = ohms >= IDLE_OHMS ? wants : ohms + (wants - ohms) * 0.2;
        return ohms;
    }

    /** On the server: wired to the grid, but not getting the voltage it is made for. */
    boolean undervoltage() {
        return wired && age >= LOAD_GRACE && volts < RATED_VOLTS * LOW;
    }

    /** Whether the client should hear of a change. */
    boolean changed() {
        boolean now = Math.abs(share - sentShare) > 0.01f || share == 0f != (sentShare == 0f) || Math.abs(volts - sentVolts) > 0.5f
                || Math.abs(watts - sentWatts) > ratedWatts() * 0.005f || tripped != sentTripped || shaftAllowed != sentShaft;
        if (now) {
            sentShare = share;
            sentVolts = volts;
            sentWatts = watts;
            sentTripped = tripped;
            sentShaft = shaftAllowed;
        }
        return now;
    }

    void write(CompoundTag tag, boolean clientPacket) {
        tag.putFloat("MotorShare", share);
        if (!clientPacket) return;
        tag.putFloat("MotorVolts", volts);
        tag.putFloat("MotorAmps", amps);
        tag.putBoolean("MotorTripped", tripped);
        tag.putBoolean("MotorShaft", shaftAllowed);
    }

    void read(CompoundTag tag, boolean clientPacket) {
        share = tag.getFloat("MotorShare");
        if (!clientPacket) return;
        volts = tag.getFloat("MotorVolts");
        amps = tag.getFloat("MotorAmps");
        watts = volts * amps;
        tripped = tag.getBoolean("MotorTripped");
        shaftAllowed = !tag.contains("MotorShaft") || tag.getBoolean("MotorShaft");
    }

    // ── What the player sees ─────────────────────────────────────────────────

    /** Client side: turns the drawn shaft. */
    void spin() {
        lastAngle = angle;
        angle += share * fullRpm * 0.3f;
        if (angle >= 360f) {
            angle -= 360f;
            lastAngle -= 360f;
        }
    }

    /** The drawn shaft's angle, in radians. */
    float angle(float partialTick) {
        return (float) Math.toRadians(lastAngle + (angle - lastAngle) * partialTick);
    }

    List<Metered.Meter> meters() {
        float rated = ratedWatts(), full = rated / RATED_VOLTS;
        return List.of(new Metered.Meter("motor_volts", "VOLTS", volts(volts), Math.min(1f, volts / MAX_VOLTS), Metered.Scale.PLAIN),
                new Metered.Meter("motor_amps", "AMPS", amps(amps), Math.min(1f, amps / full), Metered.Scale.LOAD),
                new Metered.Meter("motor_watts", "POWER", watts(watts), Math.min(1f, watts / rated), Metered.Scale.LOAD));
    }

    void addToGoggles(List<Component> tooltip, boolean shaftTurning) {
        tooltip.add(line(rating(ratedWatts()), ChatFormatting.GRAY));
        if (volts >= 1f)
            tooltip.add(line(Component.translatable("criticality.motor.supply", volts(volts), amps(amps), watts(watts)), ChatFormatting.AQUA));
        if (tripped) tooltip.add(line(Component.translatable("criticality.motor.tripped", volts(MAX_VOLTS)), ChatFormatting.RED));
        else if (shaftTurning) {
            if (volts >= 1f) tooltip.add(line(Component.translatable("criticality.motor.standby"), ChatFormatting.DARK_GRAY));
        } else if (volts < 1f)
            tooltip.add(line(Component.translatable(shaftAllowed ? "criticality.motor.no_supply" : "criticality.motor.required"),
                    shaftAllowed ? ChatFormatting.DARK_GRAY : ChatFormatting.RED));
        else if (volts < RATED_VOLTS * LOW)
            tooltip.add(line(Component.translatable("criticality.motor.low"), ChatFormatting.GOLD));
    }

    private static Component line(Component text, ChatFormatting colour) {
        return Component.literal("    ").append(text.copy().withStyle(colour));
    }

    /** "Motor: 240 V, 6.3 A, 1.52 kW at full speed". */
    static MutableComponent rating(float watts) {
        return Component.translatable("criticality.motor.rating", volts(RATED_VOLTS), amps(watts / RATED_VOLTS), watts(watts));
    }

    static String volts(float v) {
        return Math.round(v) + " V";
    }

    static String amps(float a) {
        return String.format(Locale.ROOT, "%.1f A", a);
    }

    static String watts(float w) {
        return w < 1000f ? Math.round(w) + " W" : String.format(Locale.ROOT, "%.2f kW", w / 1000f);
    }

    // ── Where the terminals are ──────────────────────────────────────────────

    /** The face the terminals stand on: the one the shaft goes in at, unless that is out of reach or has no room. */
    static Direction terminalFace(BlockState state) {
        if (state.getBlock() instanceof NitrogenGenerator.GeneratorBlock) return Direction.UP;
        // On the cabinet at its back
        if (state.getBlock() instanceof Pressurizer.HeaterBlock) return state.getValue(Pressurizer.HeaterBlock.HORIZONTAL_FACING).getOpposite();
        // Gas at its two ends, shafts above and below: a side is all that is left
        if (state.getBlock() instanceof GasCentrifuge.CentrifugeBlock) return state.getValue(GasCentrifuge.CentrifugeBlock.HORIZONTAL_FACING).getClockWise();
        if (!(state.getBlock() instanceof IndustrialPumpBlock)) {
            // A Control Rod Drive has no facing: its shaft always goes in on top
            Direction shaft = state.getOptionalValue(DirectionalKineticBlock.FACING).orElse(Direction.UP);
            if (shaft != Direction.DOWN) return shaft;
            // Over a shaft from below: the top, or a side where a radio mast stands on it
            return state.getBlock() instanceof Radio.BaseBlock ? Direction.NORTH
                    : state.getBlock() instanceof PlantAnchor.AnchorBlock ? Direction.UP : shaft;
        }
        Direction.Axis flow = state.getValue(IndustrialPumpBlock.FACING).getAxis();
        Direction.Axis shaft = ((IndustrialPumpBlock) state.getBlock()).getRotationAxis(state);
        for (Direction.Axis axis : Direction.Axis.values())
            if (axis != flow && axis != shaft) return Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        return Direction.UP;
    }

    /** How far, in pixels, the surface they stand on lies under the block's face. */
    static int terminalDepth(BlockState state) {
        return state.getBlock() instanceof NitrogenGenerator.GeneratorBlock ? 4 : state.getBlock() instanceof Pressurizer.HeaterBlock ? 1 : state.getBlock() instanceof GasCentrifuge.CentrifugeBlock ? 3 : state.getBlock() instanceof IndustrialPumpBlock ? 2 : 0;
    }

    /** Where terminal 0 (red) or 1 (blue) sits on that face, from the middle of the block, in blocks. */
    static Vec3 terminalOffset(BlockState state, int index) {
        float side = index == 0 ? -1f : 1f;
        if (state.getBlock() instanceof NitrogenGenerator.GeneratorBlock) {
            // On the compressor, before the towers
            Direction front = state.getValue(NitrogenGenerator.GeneratorBlock.HORIZONTAL_FACING);
            return Vec3.atLowerCornerOf(front.getClockWise().getNormal()).scale(side * 4 / 16.0)
                    .add(Vec3.atLowerCornerOf(front.getNormal()).scale(1 / 16.0));
        }
        if (!(state.getBlock() instanceof IndustrialPumpBlock)) {
            Direction face = terminalFace(state);
            // In the corners, clear of the shaft
            Vec3 up = Vec3.atLowerCornerOf((face.getAxis() == Direction.Axis.Y ? Direction.NORTH : Direction.UP).getNormal());
            Vec3 across = Vec3.atLowerCornerOf((face.getAxis() == Direction.Axis.Y ? Direction.EAST : face.getClockWise()).getNormal());
            if (state.getBlock() instanceof Pressurizer.HeaterBlock) return up.scale(1.5 / 16.0).add(across.scale(side * 3.5 / 16.0));
            if (state.getBlock() instanceof GasCentrifuge.CentrifugeBlock) return up.scale(3.5 / 16.0).add(across.scale(side * 2 / 16.0));
            return up.scale(5 / 16.0).add(across.scale(side * 5 / 16.0));
        }
        Direction.Axis shaft = ((IndustrialPumpBlock) state.getBlock()).getRotationAxis(state);
        return Vec3.atLowerCornerOf(Direction.fromAxisAndDirection(shaft, Direction.AxisDirection.POSITIVE).getNormal()).scale(side * 4 / 16.0);
    }

    // ── The block entities ───────────────────────────────────────────────────

    static LargePump.DriveBlockEntity drive(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.drive(pos, state)
                : new LargePump.DriveBlockEntity(Criticality.PUMP_MOTOR_DRIVE_BE.get(), pos, state);
    }

    static ControlRodDriveBlockEntity rodDrive(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.rodDrive(pos, state)
                : new ControlRodDriveBlockEntity(Criticality.CONTROL_ROD_DRIVE_BE.get(), pos, state);
    }

    static FuelHandling.MachineBlockEntity fuelMachine(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.fuelMachine(pos, state)
                : new FuelHandling.MachineBlockEntity(Criticality.FUEL_MACHINE_BE.get(), pos, state);
    }

    static PoolCrane.CraneBlockEntity crane(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.crane(pos, state)
                : new PoolCrane.CraneBlockEntity(Criticality.POOL_CRANE_BE.get(), pos, state);
    }

    static PlantAnchor.AnchorBlockEntity anchor(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.anchor(pos, state)
                : new PlantAnchor.AnchorBlockEntity(Criticality.PLANT_ANCHOR_BE.get(), pos, state);
    }

    static Radio.BaseBlockEntity radio(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.radio(pos, state)
                : new Radio.BaseBlockEntity(Criticality.RADIO_BASE_BE.get(), pos, state);
    }

    static NitrogenGenerator.GeneratorBlockEntity nitrogen(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.nitrogen(pos, state) : new NitrogenGenerator.GeneratorBlockEntity(pos, state);
    }

    static Pressurizer.HeaterBlockEntity heater(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.heater(pos, state) : new Pressurizer.HeaterBlockEntity(pos, state);
    }

    static GasCentrifuge.CentrifugeBlockEntity centrifuge(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.centrifuge(pos, state) : new GasCentrifuge.CentrifugeBlockEntity(pos, state);
    }

    static IndustrialPumpBlockEntity pump(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.pump(pos, state)
                : new IndustrialPumpBlockEntity(Criticality.INDUSTRIAL_PUMP_BE.get(), pos, state);
    }
}
