package dev.hall127.criticality;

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
 * The electric side of a pump motor, with Create: Power Grid installed: what its two terminals get
 * and how fast that turns it. Holds no Power Grid class, so it is safe to load without that mod;
 * {@link ElectricMotors} does the wiring.
 *
 * <p>At {@link #RATED_VOLTS} and above the motor runs at full speed and draws what the same work
 * costs a Power Grid motor on the shaft, the current falling as the voltage rises. Below it, speed
 * and power fall with the square of the voltage. Above {@link #MAX_VOLTS} its protection trips.
 */
final class MotorSupply {

    /** The only Power Grid versions whose classes this was built and tested against. */
    private static final String FROM = "0.6.2", UNTIL = "0.7";
    static final boolean AVAILABLE = available();

    static final float RATED_VOLTS = 240f, MAX_VOLTS = 480f;
    /** Below this share of the rated voltage the goggles call it low. */
    private static final float LOW = 0.95f;
    /** Ticks from rest to full speed, and from full speed to rest once the power is gone. */
    private static final float RUN_UP = 60f, COAST_DOWN = 100f;
    /** The resistance across the terminals of a motor that is not running. */
    private static final double IDLE_OHMS = 100_000;
    /** How long a motor just loaded holds its speed while its wires come back. */
    private static final int LOAD_GRACE = 60;

    private final float stressPerRpm;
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

    MotorSupply(float stressPerRpm) {
        this.stressPerRpm = stressPerRpm;
    }

    /** For a motor of this stress; null without Power Grid. */
    static MotorSupply of(float stressPerRpm) {
        return AVAILABLE ? new MotorSupply(stressPerRpm) : null;
    }

    private static boolean available() {
        return ModList.get().getModContainerById("powergrid").map(mod -> {
            var version = mod.getModInfo().getVersion();
            boolean ok = version.compareTo(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(FROM)) >= 0
                    && version.compareTo(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(UNTIL)) < 0;
            if (!ok) com.mojang.logging.LogUtils.getLogger().warn(
                    "Create: Power Grid {} is not a version Criticality knows ({} up to {}): its pumps run from shafts only", version, FROM, UNTIL);
            return ok;
        }).orElse(false);
    }

    /** What it draws at full speed and full throttle. */
    float ratedWatts() {
        return ratedWatts(stressPerRpm);
    }

    static float ratedWatts(float stressPerRpm) {
        return stressPerRpm * LargePump.FULL_SPEED * ElectricMotors.wattsPerStress();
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
        shaftAllowed = !Config.ELECTRICITY_REQUIRED.get();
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
        float supplied = volts / RATED_VOLTS;
        float target = run ? Math.min(1f, supplied * supplied) : 0f;
        share = share < target ? Math.min(target, share + 1f / RUN_UP) : Math.max(target, share - 1f / COAST_DOWN);
        if (!run) return ohms = IDLE_OHMS;
        double v = Math.max(volts, RATED_VOLTS), wants = v * v / (ratedWatts() * throttle);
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
        angle += share * LargePump.FULL_SPEED * 0.3f;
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

    /** The face the terminals stand on: a drive's shaft face, or the free side of an Industrial Pump. */
    static Direction terminalFace(BlockState state) {
        if (state.getBlock() instanceof LargePump.DriveBlock) return state.getValue(LargePump.DriveBlock.FACING);
        Direction.Axis flow = state.getValue(IndustrialPumpBlock.FACING).getAxis();
        Direction.Axis shaft = ((IndustrialPumpBlock) state.getBlock()).getRotationAxis(state);
        for (Direction.Axis axis : Direction.Axis.values())
            if (axis != flow && axis != shaft) return Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        return Direction.UP;
    }

    /** How far, in pixels, the surface they stand on lies under the block's face. */
    static int terminalDepth(BlockState state) {
        return state.getBlock() instanceof LargePump.DriveBlock ? 0 : 2;
    }

    /** Where terminal 0 (red) or 1 (blue) sits on that face, from the middle of the block, in blocks. */
    static Vec3 terminalOffset(BlockState state, int index) {
        float side = index == 0 ? -1f : 1f;
        if (state.getBlock() instanceof LargePump.DriveBlock) {
            Direction face = terminalFace(state);
            // In the corners, clear of the shaft
            Vec3 up = Vec3.atLowerCornerOf((face.getAxis() == Direction.Axis.Y ? Direction.NORTH : Direction.UP).getNormal());
            Vec3 across = Vec3.atLowerCornerOf((face.getAxis() == Direction.Axis.Y ? Direction.EAST : face.getClockWise()).getNormal());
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

    static IndustrialPumpBlockEntity pump(BlockPos pos, BlockState state) {
        return AVAILABLE ? ElectricMotors.pump(pos, state)
                : new IndustrialPumpBlockEntity(Criticality.INDUSTRIAL_PUMP_BE.get(), pos, state);
    }
}
