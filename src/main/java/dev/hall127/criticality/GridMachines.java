package dev.hall127.criticality;

import com.mojang.logging.LogUtils;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.createmod.catnip.animation.LerpedFloat;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.patryk3211.powergrid.collections.ModdedSoundEvents;
import org.patryk3211.powergrid.electricity.base.ElectricBehaviour;
import org.patryk3211.powergrid.electricity.base.IElectricEntity;
import org.patryk3211.powergrid.electricity.battery.BatteryBlockEntity;
import org.patryk3211.powergrid.electricity.contactor.ContactorBlockEntity;
import org.patryk3211.powergrid.electricity.electricswitch.HvBreakerBlockEntity;
import org.patryk3211.powergrid.electricity.electricswitch.HvSwitchBlockEntity;
import org.patryk3211.powergrid.electricity.gauge.GaugeBlockEntity;
import org.patryk3211.powergrid.electricity.sim.SwitchedWire;
import org.patryk3211.powergrid.electricity.transformer.TransformerBlockEntity;
import org.patryk3211.powergrid.electricity.transformer.TransformerCoilParameters;
import org.patryk3211.powergrid.kinetics.generator.inductionrotor.CommutatorBlockEntity;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Create: Power Grid's machines as the control room reads them: generators, transformers,
 * batteries, breakers, switches and meters. Like {@link ElectricMotors} it names Power Grid's own
 * classes: use it only with {@link MotorSupply#AVAILABLE}, as {@link Metered#of} does.
 */
final class GridMachines {

    private GridMachines() {}

    /** Full scale of a dial: what the biggest coils and wires carry in an ordinary plant. */
    private static final float TOP_VOLTS = 1000f, TOP_AMPS = 50f, TOP_WATTS = 20_000f;
    /** Less than this across its terminals counts as dead. */
    private static final double DEAD = 1.0;

    /** A machine of the grid, read when asked. */
    private record Machine(BlockEntity be, BooleanSupplier on, Supplier<List<Metered.Meter>> read) implements Metered {
        @Override
        public boolean running() {
            return on.getAsBoolean();
        }

        @Override
        public List<Meter> meters() {
            return read.get();
        }

        @Override
        public Component meteredName() {
            return be.getBlockState().getBlock().getName();
        }

        @Override
        public Collection<BlockPos> signalPoints() {
            return List.of(be.getBlockPos());
        }
    }

    /** The machine this block entity is, or null if it is none the control room reads. */
    static Metered of(BlockEntity be) {
        return switch (be) {
            case CommutatorBlockEntity generator -> new Machine(be, () -> Math.abs(volts(generator)) > DEAD, () -> List.of(
                    volts("grid_volts", "VOLTS", volts(generator)), amps(generator.getCurrent()), watts(generator.getPower())));
            case HvBreakerBlockEntity breaker -> new Machine(be, () -> breaker.getSignal() == 15, () -> List.of(
                    state(breaker.getSignal() == 15 ? "CLOSED" : breaker.getSignal() > 0 ? "READY" : "OPEN", breaker.getSignal() == 15),
                    amps(breaker.getSignal() == 15 ? through(breaker) : 0)));
            case HvSwitchBlockEntity line -> new Machine(be, line::isClosed, () -> List.of(state(line.isClosed() ? "CLOSED" : "OPEN", line.isClosed()),
                    amps(line.isClosed() ? across(line, 0, 1) / line.getResistance() : 0)));
            case ContactorBlockEntity contactor -> new Machine(be, () -> contactor.getSignal() > 0,
                    () -> List.of(state(contactor.getSignal() > 0 ? "CLOSED" : "OPEN", contactor.getSignal() > 0)));
            case BatteryBlockEntity battery -> new Machine(be, () -> battery.getEnergy() > 0 && Math.abs(across(battery, 0, 1)) > DEAD, () -> List.of(
                    volts("grid_volts", "VOLTS", across(battery, 0, 1)),
                    Metered.percent("grid_charge", "CHARGE", battery.getCapacity() <= 0 ? 0f : (float) (100 * battery.getEnergy() / battery.getCapacity()),
                            Metered.Scale.SUPPLY)));
            case TransformerBlockEntity transformer -> new Machine(be, () -> coil(transformer, transformer.getPrimary()) > DEAD, () -> {
                List<Metered.Meter> all = new ArrayList<>();
                all.add(volts("grid_primary", "PRIM", coil(transformer, transformer.getPrimary())));
                all.add(volts("grid_secondary", "SEC", coil(transformer, transformer.getSecondary())));
                return all;
            });
            case GaugeBlockEntity gauge -> new Machine(be, () -> Math.abs(gauge.getValue()) > 0.01f, () -> List.of(new Metered.Meter("grid_gauge",
                    gauge.getUnit().getName().getString(), gauge.getUnit().format(Math.abs(gauge.getValue()) < 0.005f ? 0 : gauge.getValue()).getString(),
                    Math.min(1f, Math.abs(gauge.getValue()) / Math.max(0.001f, gauge.getMaxValue())), Metered.Scale.PLAIN)));
            case null, default -> null;
        };
    }

    private static Metered.Meter volts(String id, String label, double v) {
        return new Metered.Meter(id, label, MotorSupply.volts((float) Math.abs(v)), (float) Math.min(1, Math.abs(v) / TOP_VOLTS), Metered.Scale.PLAIN);
    }

    private static Metered.Meter amps(double a) {
        return new Metered.Meter("grid_amps", "AMPS", MotorSupply.amps((float) Math.abs(a)), (float) Math.min(1, Math.abs(a) / TOP_AMPS), Metered.Scale.LOAD);
    }

    private static Metered.Meter watts(double w) {
        return new Metered.Meter("grid_watts", "POWER", MotorSupply.watts((float) Math.abs(w)), (float) Math.min(1, Math.abs(w) / TOP_WATTS), Metered.Scale.LOAD);
    }

    private static Metered.Meter state(String word, boolean closed) {
        return new Metered.Meter("grid_state", "STATE", word, closed ? 1f : 0f, Metered.Scale.PLAIN);
    }

    private static double volts(CommutatorBlockEntity generator) {
        var source = generator.getAssemblySource();
        return source == null ? 0 : source.getVoltage();
    }

    /** The voltage between two terminals; 0 where there is no such terminal or it is in no circuit yet. */
    private static double across(BlockEntity be, int a, int b) {
        ElectricBehaviour circuit = BlockEntityBehaviour.get(be, ElectricBehaviour.TYPE);
        if (circuit == null || !circuit.hasTerminal(a) || !circuit.hasTerminal(b)) return 0;
        var from = circuit.getTerminal(a);
        var to = circuit.getTerminal(b);
        double v = from == null || to == null ? 0 : from.getVoltage() - to.getVoltage();
        return Double.isFinite(v) ? v : 0;
    }

    private static double coil(TransformerBlockEntity transformer, TransformerCoilParameters coil) {
        return coil == null || !coil.isDefined() ? 0 : Math.abs(across(transformer, coil.getTerminal1(), coil.getTerminal2()));
    }

    private static <T extends BlockEntity & IElectricEntity> double through(T be) {
        return across(be, 0, 1) / Math.max(1e-6, be.resistance());
    }

    // ── Working a breaker from the control room ──────────────────────────────

    /*
     * Power Grid's breaker is worked by a redstone pulse only, and offers no method for it: these
     * are the fields its own trigger() changes. Should a later version rename them, breakers are
     * still read, and worked by redstone as before.
     */
    private static final Field STATE = field("state"), CHARGE = field("charge"), WIRE = field("wire"), CIRCUIT = field("electricBehaviour");

    private static Field field(String name) {
        for (Class<?> c = HvBreakerBlockEntity.class; c != null && c != BlockEntity.class; c = c.getSuperclass())
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException above) {
                // Declared by a class it extends
            } catch (RuntimeException closed) {
                break;
            }
        LogUtils.getLogger().warn("Create: Power Grid's breaker has no field {}: Mimic Boards cannot open or close breakers", name);
        return null;
    }

    /** Whether this is a breaker that {@link #work} can open and close. */
    static boolean isBreaker(BlockEntity be) {
        return be instanceof HvBreakerBlockEntity && STATE != null && CHARGE != null && WIRE != null && CIRCUIT != null;
    }

    /** Opens a closed breaker, or closes a charged one; false if it is open and not charged. */
    static boolean work(BlockEntity be) {
        if (!isBreaker(be) || be.getLevel() == null) return false;
        HvBreakerBlockEntity breaker = (HvBreakerBlockEntity) be;
        if (breaker.getSignal() == 0) return false;
        boolean close = breaker.getSignal() != 15;
        try {
            STATE.setBoolean(breaker, close);
            if (WIRE.get(breaker) instanceof SwitchedWire wire) wire.setState(close);
            else ((ElectricBehaviour) CIRCUIT.get(breaker)).rebuildCircuit(false);
            ((LerpedFloat) CHARGE.get(breaker)).setValueNoUpdate(close ? 1 : 0);
        } catch (IllegalAccessException impossible) {
            return false;
        }
        (close ? ModdedSoundEvents.BREAKER_ON : ModdedSoundEvents.BREAKER_OFF).playOnServer(be.getLevel(), be.getBlockPos());
        breaker.notifyUpdate();
        return true;
    }

    /** An open high voltage breaker. */
    static boolean openBreaker(BlockEntity be) {
        return be instanceof HvBreakerBlockEntity breaker && breaker.getSignal() != 15;
    }
}
