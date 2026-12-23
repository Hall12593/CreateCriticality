package dev.hall127.criticality;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.patryk3211.powergrid.collections.ModdedConfigs;
import org.patryk3211.powergrid.electricity.base.ElectricBehaviour;
import org.patryk3211.powergrid.electricity.base.IDecoratedTerminal;
import org.patryk3211.powergrid.electricity.base.IElectric;
import org.patryk3211.powergrid.electricity.base.IElectricEntity;
import org.patryk3211.powergrid.electricity.base.ITerminalPlacement;
import org.patryk3211.powergrid.electricity.base.TerminalBoundingBox;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;

import java.util.List;

/**
 * Motors with terminals for Create: Power Grid's wires. The only class here that names Power
 * Grid's own: load it through {@link MotorSupply}, which checks that the mod is there.
 */
final class ElectricMotors {

    private ElectricMotors() {}

    /** Power Grid's own price of stress, so wiring a pump costs what a motor on its shaft would. */
    static float wattsPerStress() {
        float torque = 15f;
        try {
            torque = ModdedConfigs.server().kinetics.torqueForStress.getF();
        } catch (IllegalStateException notLoadedYet) {
            // Item tooltips before a world is open: its default
        }
        float perRpm = (float) (Math.PI / 30);
        return torque * perRpm * perRpm;
    }

    static LargePump.DriveBlockEntity drive(BlockPos pos, BlockState state) {
        return new Drive(pos, state);
    }

    static IndustrialPumpBlockEntity pump(BlockPos pos, BlockState state) {
        return new Pump(pos, state);
    }

    static ControlRodDriveBlockEntity rodDrive(BlockPos pos, BlockState state) {
        return new RodDrive(pos, state);
    }

    static FuelHandling.MachineBlockEntity fuelMachine(BlockPos pos, BlockState state) {
        return new FuelMachine(pos, state);
    }

    static PoolCrane.CraneBlockEntity crane(BlockPos pos, BlockState state) {
        return new Crane(pos, state);
    }

    static PlantAnchor.AnchorBlockEntity anchor(BlockPos pos, BlockState state) {
        return new Anchor(pos, state);
    }

    static Radio.BaseBlockEntity radio(BlockPos pos, BlockState state) {
        return new RadioBase(pos, state);
    }

    static NitrogenGenerator.GeneratorBlockEntity nitrogen(BlockPos pos, BlockState state) {
        return new Nitrogen(pos, state);
    }

    static Pressurizer.HeaterBlockEntity heater(BlockPos pos, BlockState state) {
        return new Heater(pos, state);
    }

    static GasCentrifuge.CentrifugeBlockEntity centrifuge(BlockPos pos, BlockState state) {
        return new Centrifuge(pos, state);
    }

    private static ElectricWire coil(IElectricEntity.CircuitBuilder builder) {
        builder.setTerminalCount(2);
        return builder.connect(100_000f, builder.terminalNode(0), builder.terminalNode(1));
    }

    private static void run(SmartBlockEntity be, ElectricWire coil, MotorSupply supply, boolean wanted, float throttle) {
        boolean wired = coil.getNetwork() != null;
        double ohms = supply.tick(wired ? coil.potentialDifference() : Double.NaN, wired ? coil.current() : 0, wanted, throttle);
        if (Math.abs(ohms - coil.getResistance()) > coil.getResistance() * 0.001) coil.setResistance(ohms);
        if (be.getLevel().getGameTime() % 5 == 0 && supply.changed()) be.sendData();
    }

    private static ITerminalPlacement terminal(BlockState state, int index) {
        Vec3 out = Vec3.atLowerCornerOf(MotorSupply.terminalFace(state).getNormal());
        Vec3 foot = new Vec3(0.5, 0.5, 0.5).add(MotorSupply.terminalOffset(state, index))
                .add(out.scale(0.5 - MotorSupply.terminalDepth(state) / 16.0));
        double half = 2 / 16.0;
        // From a little inside the block to the tip, so a click on the block's face finds it too
        AABB box = new AABB(foot.subtract(out.scale(1 / 16.0)), foot.add(out.scale(MotorSupply.terminalDepth(state) / 16.0 + 2.5 / 16.0)));
        Direction.Axis axis = MotorSupply.terminalFace(state).getAxis();
        box = box.inflate(axis == Direction.Axis.X ? 0 : half, axis == Direction.Axis.Y ? 0 : half, axis == Direction.Axis.Z ? 0 : half);
        // Wires end just clear of the block's face, where those laid along it can reach
        Vec3 tip = foot.add(out.scale((MotorSupply.terminalDepth(state) + 0.5) / 16.0)).scale(16);
        return new TerminalBoundingBox(index == 0 ? IDecoratedTerminal.POSITIVE : IDecoratedTerminal.NEGATIVE, box)
                .withOrigin(tip).withColor(index == 0 ? IDecoratedTerminal.RED : IDecoratedTerminal.BLUE);
    }

    /** What one machine's terminals are joined to. */
    private static final class Wiring {
        private ElectricBehaviour electric;
        private ElectricWire coil;

        private static <T extends SmartBlockEntity & IElectricEntity> void of(T be, java.util.function.Consumer<Wiring> keep, List<BlockEntityBehaviour> behaviours) {
            Wiring wiring = new Wiring();
            keep.accept(wiring);
            behaviours.add(wiring.electric = new ElectricBehaviour(be));
        }
    }

    /** A wired machine: all that goes the same way for each of them. */
    private interface Motor extends IElectricEntity, IElectric, MotorSupply.Wired {
        Wiring wiring();

        @Override
        default void buildCircuit(CircuitBuilder builder) {
            wiring().coil = coil(builder);
        }

        default void turn() {
            SmartBlockEntity be = (SmartBlockEntity) this;
            if (be.getLevel() != null && !be.getLevel().isClientSide()) run(be, wiring().coil, supply(), shaftRpm() == 0f, 1f);
        }

        default void turned() {
            SmartBlockEntity be = (SmartBlockEntity) this;
            if (be.getLevel() != null && !be.getLevel().isClientSide()) wiring().electric.refreshConnectionEntities();
        }

        @Override
        default int terminalCount() {
            return 2;
        }

        @Override
        default ITerminalPlacement terminal(BlockState state, int index) {
            return ElectricMotors.terminal(state, index);
        }
    }

    // Fields the parent's constructor fills, through addBehaviours, must not be set again here: no initialisers

    private static final class Drive extends LargePump.DriveBlockEntity implements IElectricEntity, IElectric {
        private ElectricBehaviour electric;
        private ElectricWire coil;

        Drive(BlockPos pos, BlockState state) {
            super(Criticality.PUMP_MOTOR_DRIVE_BE.get(), pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            behaviours.add(electric = new ElectricBehaviour(this));
        }

        @Override
        public void buildCircuit(CircuitBuilder builder) {
            coil = coil(builder);
        }

        @Override
        public void tick() {
            if (level != null && !level.isClientSide())
                run(this, coil, supply, kind != LargePump.Kind.NONE && shaftShare() == 0f, throttle / 100f);
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            if (level != null && !level.isClientSide()) electric.refreshConnectionEntities();
        }

        @Override
        public int terminalCount() {
            return 2;
        }

        @Override
        public ITerminalPlacement terminal(BlockState state, int index) {
            return ElectricMotors.terminal(state, index);
        }

        /** A big motor takes Power Grid's heavy wires as well as its light ones. */
        @Override
        public boolean accepts(ItemStack wire) {
            return true;
        }
    }

    private static final class Pump extends IndustrialPumpBlockEntity implements IElectricEntity, IElectric {
        private ElectricBehaviour electric;
        private ElectricWire coil;

        Pump(BlockPos pos, BlockState state) {
            super(Criticality.INDUSTRIAL_PUMP_BE.get(), pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            behaviours.add(electric = new ElectricBehaviour(this));
        }

        @Override
        public void buildCircuit(CircuitBuilder builder) {
            coil = coil(builder);
        }

        @Override
        public void tick() {
            if (level != null && !level.isClientSide())
                run(this, coil, supply, shaftShare() == 0f, throttle / 100f);
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            if (level != null && !level.isClientSide()) electric.refreshConnectionEntities();
        }

        @Override
        public int terminalCount() {
            return 2;
        }

        @Override
        public ITerminalPlacement terminal(BlockState state, int index) {
            return ElectricMotors.terminal(state, index);
        }
    }

    private static final class RodDrive extends ControlRodDriveBlockEntity implements Motor {
        private Wiring wiring;

        RodDrive(BlockPos pos, BlockState state) {
            super(Criticality.CONTROL_ROD_DRIVE_BE.get(), pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }

    private static final class FuelMachine extends FuelHandling.MachineBlockEntity implements Motor {
        private Wiring wiring;

        FuelMachine(BlockPos pos, BlockState state) {
            super(Criticality.FUEL_MACHINE_BE.get(), pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }

    private static final class Crane extends PoolCrane.CraneBlockEntity implements Motor {
        private Wiring wiring;

        Crane(BlockPos pos, BlockState state) {
            super(Criticality.POOL_CRANE_BE.get(), pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }

    private static final class Anchor extends PlantAnchor.AnchorBlockEntity implements Motor {
        private Wiring wiring;

        Anchor(BlockPos pos, BlockState state) {
            super(Criticality.PLANT_ANCHOR_BE.get(), pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }

    private static final class RadioBase extends Radio.BaseBlockEntity implements Motor {
        private Wiring wiring;

        RadioBase(BlockPos pos, BlockState state) {
            super(Criticality.RADIO_BASE_BE.get(), pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }

    private static final class Nitrogen extends NitrogenGenerator.GeneratorBlockEntity implements Motor {
        private Wiring wiring;

        Nitrogen(BlockPos pos, BlockState state) {
            super(pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }

    private static final class Heater extends Pressurizer.HeaterBlockEntity implements Motor {
        private Wiring wiring;

        Heater(BlockPos pos, BlockState state) {
            super(pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }

    private static final class Centrifuge extends GasCentrifuge.CentrifugeBlockEntity implements Motor {
        private Wiring wiring;

        Centrifuge(BlockPos pos, BlockState state) {
            super(pos, state);
        }

        @Override
        public Wiring wiring() {
            return wiring;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            Wiring.of(this, w -> wiring = w, behaviours);
        }

        @Override
        public void tick() {
            turn();
            super.tick();
        }

        @Override
        public void remove() {
            super.remove();
            wiring.electric.remove();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            turned();
        }
    }
}
