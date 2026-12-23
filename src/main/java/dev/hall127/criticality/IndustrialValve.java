package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * Industrial Valve: a motor-operated gate valve for Industrial Pipes. Fluid pushed into one end
 * comes out of the other, up to its opening's share of the pipe's full flow. Its motor strokes it
 * from shut to open in five seconds. Panel controls set it (a lever how far, a switch open or
 * shut, a knob a tenth at a time, a button toggles), the handwheel turns it by hand, and a
 * redstone signal opens it at least that far.
 */
public final class IndustrialValve {

    private IndustrialValve() {}

    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    /** Which way the handwheel points on an upright valve, towards whoever placed it. */
    public static final EnumProperty<Direction> WHEEL = EnumProperty.create("wheel", Direction.class, Direction.Plane.HORIZONTAL);

    /** Flow at full opening, as an Industrial Pump's. */
    static final int FULL_FLOW = IndustrialPumpBlockEntity.FULL_FLOW;
    /** Percent the motor moves it each tick: shut to open in 100 ticks. */
    static final float STROKE = 1f;
    static final int STEP = 10;

    public static class ValveBlock extends Block implements IBE<ValveBlockEntity> {
        // X, Z, then upright with the wheel north, east, south, west
        private static final VoxelShape[] SHAPES = new VoxelShape[6];

        static {
            VoxelShape body = Block.box(3, 3, 3, 13, 13, 13);
            VoxelShape top = Block.box(6, 13, 6, 10, 16, 10);
            SHAPES[0] = Shapes.or(Block.box(0, 5, 5, 16, 11, 11), body, top);
            SHAPES[1] = Shapes.or(Block.box(5, 5, 0, 11, 11, 16), body, top);
            VoxelShape upright = Shapes.or(Block.box(5, 0, 5, 11, 16, 11), body);
            SHAPES[2] = Shapes.or(upright, Block.box(6, 6, 0, 10, 10, 3));
            SHAPES[3] = Shapes.or(upright, Block.box(13, 6, 6, 16, 10, 10));
            SHAPES[4] = Shapes.or(upright, Block.box(6, 6, 13, 10, 10, 16));
            SHAPES[5] = Shapes.or(upright, Block.box(0, 6, 6, 3, 10, 10));
        }

        public ValveBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Z).setValue(OPEN, true)
                    .setValue(WHEEL, Direction.NORTH));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(AXIS, OPEN, WHEEL);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(AXIS, IndustrialPipeBlock.placementAxis(context))
                    .setValue(WHEEL, context.getHorizontalDirection().getOpposite());
        }

        @Override
        protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
            Direction.Axis axis = state.getValue(AXIS);
            if (axis != Direction.Axis.Y && (rotation == net.minecraft.world.level.block.Rotation.CLOCKWISE_90
                    || rotation == net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90))
                axis = axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
            return state.setValue(AXIS, axis).setValue(WHEEL, rotation.rotate(state.getValue(WHEEL)));
        }

        @Override
        protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
            return state.setValue(WHEEL, mirror.mirror(state.getValue(WHEEL)));
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return switch (state.getValue(AXIS)) {
                case X -> SHAPES[0];
                case Z -> SHAPES[1];
                case Y -> SHAPES[switch (state.getValue(WHEEL)) {
                    case EAST -> 3;
                    case SOUTH -> 4;
                    case WEST -> 5;
                    default -> 2;
                }];
            };
        }

        /**
         * The handwheel: right-click opens it a tenth, sneaking shuts it a tenth. The wheel drives
         * the stem straight, so the valve moves at once and the motor stays still.
         */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            withBlockEntityDo(level, pos, be -> {
                int was = be.setting;
                be.step(player.isShiftKeyDown() ? -1 : 1);
                be.byHand();
                if (be.setting != was) LogRecorder.action(level, java.util.List.of(pos), player, LogRecorder.named(level, pos), Component.literal(was + "%"), Component.literal(be.setting + "%"), "valve" + pos.asLong());
                player.displayClientMessage(Component.translatable("criticality.valve.set", be.setting), true);
                level.playSound(null, pos, Criticality.VALVE_HANDWHEEL_SOUND.get(), SoundSource.BLOCKS, 0.8f,
                        0.94f + 0.12f * level.random.nextFloat());
            });
            return InteractionResult.SUCCESS;
        }

        @Override
        protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
            super.neighborChanged(state, level, pos, block, from, moving);
            if (!level.isClientSide()) withBlockEntityDo(level, pos, be -> be.redstone(level.getBestNeighborSignal(pos)));
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (!old.is(this)) IndustrialPipes.changed();
            if (!level.isClientSide()) withBlockEntityDo(level, pos, be -> be.redstone(level.getBestNeighborSignal(pos)));
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            IBE.onRemove(state, level, pos, newState);
            if (!newState.is(this)) IndustrialPipes.changed();
        }

        @Override
        public Class<ValveBlockEntity> getBlockEntityClass() {
            return ValveBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends ValveBlockEntity> getBlockEntityType() {
            return Criticality.INDUSTRIAL_VALVE_BE.get();
        }
    }

    public static class ValveBlockEntity extends SmartBlockEntity implements PanelControls.Target, IHaveGoggleInformation, Metered {
        /** Where the controls (or the handwheel) set it, and where it stands, in percent. */
        int setting = 100;
        float opening = 100;
        int redstone;
        private long tick = -1;
        private int passed, movedThisSecond, flow;
        private boolean forwarding;

        private void redstone(int signal) {
            if (signal == redstone) return;
            redstone = signal;
            setChanged();
        }
        /** The level when the motor last sounded, so it whirrs on while it runs. */
        private long motorAt = -100;

        public ValveBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        int target() {
            return Math.max(setting, Math.round(redstone * 100 / 15f));
        }

        /** The handler on one of its ends; none on its sides. */
        IFluidHandler handler(Direction side) {
            if (side == null || side.getAxis() != getBlockState().getValue(AXIS)) return null;
            return new Side(side);
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null || level.isClientSide()) return;
            long now = level.getGameTime();
            int target = target();
            if (opening != target) {
                opening = opening < target ? Math.min(target, opening + STROKE) : Math.max(target, opening - STROKE);
                if (now - motorAt >= 20) {
                    motorAt = now;
                    level.playSound(null, worldPosition, Criticality.VALVE_MOTOR_SOUND.get(), SoundSource.BLOCKS, 0.8f, 1f);
                }
                boolean open = opening > 0;
                if (getBlockState().getValue(OPEN) != open) level.setBlock(worldPosition, getBlockState().setValue(OPEN, open), Block.UPDATE_ALL);
                if (now % 5 == 0 || opening == target) sendData();
                setChanged();
            }
            if (now % 20 == 0) {
                int f = Math.round(movedThisSecond / 20f);
                movedThisSecond = 0;
                if (f != flow) {
                    flow = f;
                    sendData();
                }
            }
        }

        /** Turned at the wheel: the stem goes where it is set straight away. */
        void byHand() {
            opening = target();
            boolean open = opening > 0;
            if (getBlockState().getValue(OPEN) != open) level.setBlock(worldPosition, getBlockState().setValue(OPEN, open), Block.UPDATE_ALL);
            setChanged();
            sendData();
        }

        @Override
        public void set(int percent) {
            setting = Math.max(0, Math.min(100, percent));
            setChanged();
            sendData();
        }

        @Override
        public void step(int direction) {
            set((Math.round(setting / (float) STEP) + direction) * STEP);
        }

        @Override
        public void press() {
            set(setting > 0 ? 0 : 100);
        }

        @Override
        public boolean working() {
            return running();
        }

        @Override
        public boolean on() {
            return setting > 0;
        }

        @Override
        public Component targetName() {
            return Component.translatable("block.criticality.industrial_valve");
        }

        @Override
        public boolean running() {
            return opening > 0;
        }

        @Override
        public List<Meter> meters() {
            return List.of(Metered.percent("valve_open", "OPEN", opening, Metered.Scale.PLAIN),
                    Metered.rate("valve_flow", "FLOW", flow, FULL_FLOW, Metered.Scale.LOAD));
        }

        @Override
        public Component meteredName() {
            return targetName();
        }

        /** Fluid pushed in at {@code in} leaves by the other end, as far as the opening lets it this tick. */
        int pass(Direction in, FluidStack resource, IFluidHandler.FluidAction action) {
            if (level == null || level.isClientSide() || resource.isEmpty() || forwarding) return 0;
            long now = level.getGameTime();
            if (now != tick) {
                tick = now;
                passed = 0;
            }
            int room = Math.round(FULL_FLOW * opening / 100f) - passed;
            if (room <= 0) return 0;
            int amount = Math.min(room, resource.getAmount());
            List<IndustrialPipes.Outlet> out = IndustrialPipes.outlets(level, worldPosition, in.getOpposite());
            forwarding = true;
            try {
                int moved = IndustrialPipes.through(level, out, resource.copyWithAmount(amount), action);
                if (action.simulate()) return moved;
                passed += moved;
                movedThisSecond += moved;
                return moved;
            } finally {
                forwarding = false;
            }
        }

        /** Fluid pushed back through it by what stands at its other end: counted as flow, and held to what the opening lets by. */
        int back(int amount) {
            long now = level.getGameTime();
            if (now != tick) {
                tick = now;
                passed = 0;
            }
            int through = Math.max(0, Math.min(amount, Math.round(FULL_FLOW * opening / 100f) - passed));
            passed += through;
            movedThisSecond += through;
            return through;
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.industrial_valve")));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.valve.opening",
                    Math.round(opening), target())).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.valve.flow",
                    flow, Math.round(FULL_FLOW * opening / 100f))).withStyle(ChatFormatting.GRAY));
            if (redstone > 0)
                tooltip.add(Component.literal("    ").append(Component.translatable("criticality.valve.redstone",
                        Math.round(redstone * 100 / 15f))).withStyle(ChatFormatting.RED));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            tag.putInt("Setting", setting);
            tag.putFloat("Opening", opening);
            tag.putInt("Redstone", redstone);
            if (clientPacket) tag.putInt("Flow", flow);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            setting = tag.contains("Setting") ? tag.getInt("Setting") : 100;
            opening = tag.contains("Opening") ? tag.getFloat("Opening") : setting;
            redstone = tag.getInt("Redstone");
            if (clientPacket) flow = tag.getInt("Flow");
        }

        /** One end of the valve as pipes see it: takes fluid in, holds none. */
        private final class Side implements IFluidHandler {
            final Direction in;

            Side(Direction in) {
                this.in = in;
            }

            @Override
            public int getTanks() {
                return 1;
            }

            @Override
            public FluidStack getFluidInTank(int tank) {
                return FluidStack.EMPTY;
            }

            @Override
            public int getTankCapacity(int tank) {
                return FULL_FLOW;
            }

            @Override
            public boolean isFluidValid(int tank, FluidStack stack) {
                return true;
            }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                return pass(in, resource, action);
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                return FluidStack.EMPTY;
            }

            @Override
            public FluidStack drain(int maxDrain, FluidAction action) {
                return FluidStack.EMPTY;
            }
        }
    }

    /** Fluid in hand for a moment, for {@link IndustrialPipes#push} to share out. */
    static final class Held implements IFluidHandler {
        private FluidStack stack;

        Held(FluidStack stack) {
            this.stack = stack;
        }

        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return stack;
        }

        @Override
        public int getTankCapacity(int tank) {
            return stack.getAmount();
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack s) {
            return false;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return FluidStack.isSameFluidSameComponents(resource, stack) ? drain(resource.getAmount(), action) : FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            FluidStack out = stack.copyWithAmount(Math.min(maxDrain, stack.getAmount()));
            if (action.execute()) stack = stack.copyWithAmount(stack.getAmount() - out.getAmount());
            return out;
        }
    }
}
