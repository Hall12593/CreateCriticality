package dev.hall127.criticality;

import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * Makes nitrogen out of the air, as plants do: a compressor drives air through two towers of carbon
 * that hold the oxygen back. What comes out goes into the pipe at its front, or the tank there.
 */
final class NitrogenGenerator {

    private NitrogenGenerator() {}

    /** Nitrogen at full speed and against no pressure, in mB per tick. */
    static final int FULL_FLOW = 200;
    static final float STRESS = 8f, FULL_SPEED = 256f;

    public static class GeneratorBlock extends HorizontalKineticBlock implements IBE<GeneratorBlockEntity> {
        private static final VoxelShape SHAPE = Shapes.or(box(0, 0, 0, 16, 3, 16), box(3, 3, 0, 13, 13, 4),
                box(2, 3, 4, 14, 12, 11), box(0, 4, 4, 16, 12, 12), box(1, 3, 11, 15, 16, 16));

        public GeneratorBlock(Properties properties) {
            super(properties);
        }

        /** Its pipe end away from the player, or towards them when sneaking. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            Direction way = context.getHorizontalDirection();
            boolean back = context.getPlayer() != null && context.getPlayer().isShiftKeyDown();
            return defaultBlockState().setValue(HORIZONTAL_FACING, back ? way.getOpposite() : way);
        }

        @Override
        public Direction.Axis getRotationAxis(BlockState state) {
            return state.getValue(HORIZONTAL_FACING).getClockWise().getAxis();
        }

        @Override
        public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
            return face.getAxis() == getRotationAxis(state);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }

        @Override
        public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            IndustrialPipes.changed();
        }

        @Override
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            IBE.onRemove(state, level, pos, newState);
            IndustrialPipes.changed();
        }

        @Override
        public Class<GeneratorBlockEntity> getBlockEntityClass() {
            return GeneratorBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends GeneratorBlockEntity> getBlockEntityType() {
            return Criticality.NITROGEN_GENERATOR_BE.get();
        }
    }

    public static class GeneratorBlockEntity extends KineticBlockEntity implements Metered, MotorSupply.Wired {
        private int madeThisSecond;
        /** Made per tick over the last second. */
        int flow;
        private long tick = Long.MIN_VALUE;
        private int given;

        final MotorSupply supply = MotorSupply.of(STRESS);

        @Override
        public MotorSupply supply() {
            return supply;
        }

        public GeneratorBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.NITROGEN_GENERATOR_BE.get(), pos, state);
        }

        private Direction front() {
            return getBlockState().getValue(HorizontalKineticBlock.HORIZONTAL_FACING);
        }

        int capacity() {
            return Math.round(FULL_FLOW * Math.min(1f, motorRpm() / FULL_SPEED));
        }

        /** What it can still make this tick. */
        private int left() {
            return Math.max(0, capacity() - (tick == level.getGameTime() ? given : 0));
        }

        private void give(int amount) {
            given = (tick == level.getGameTime() ? given : 0) + amount;
            tick = level.getGameTime();
            madeThisSecond += amount;
        }

        @Override
        public void tick() {
            super.tick();
            if (supply != null && level != null && level.isClientSide()) supply.spin();
            if (level == null || level.isClientSide()) return;
            int now = left();
            if (now > 0) give(Pressure.byCompressor(() -> IndustrialPipes.push(level, IndustrialPipes.outlets(level, worldPosition, front()),
                    new IndustrialValve.Held(new FluidStack(Criticality.NITROGEN_STILL.get(), now)), now)));
            if (level.getGameTime() % 20 != 0) return;
            int mean = Math.round(madeThisSecond / 20f);
            madeThisSecond = 0;
            if (mean == flow) return;
            flow = mean;
            sendData();
        }

        /** For pipes that draw from it themselves, such as Create's. */
        IFluidHandler handler(Direction side) {
            return side == null || side == front() ? outlet : null;
        }

        private final IFluidHandler outlet = new IFluidHandler() {
            @Override public int getTanks() { return 1; }
            @Override public int getTankCapacity(int tank) { return FULL_FLOW; }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return false; }
            @Override public int fill(FluidStack resource, FluidAction action) { return 0; }

            @Override
            public FluidStack getFluidInTank(int tank) {
                return level == null || level.isClientSide() ? FluidStack.EMPTY : drain(FULL_FLOW, FluidAction.SIMULATE);
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                return resource.getFluid() == Criticality.NITROGEN_STILL.get() ? drain(resource.getAmount(), action) : FluidStack.EMPTY;
            }

            @Override
            public FluidStack drain(int most, FluidAction action) {
                int out = level == null || level.isClientSide() ? 0 : Math.min(most, left());
                if (out <= 0) return FluidStack.EMPTY;
                if (action.execute()) give(out);
                return new FluidStack(Criticality.NITROGEN_STILL.get(), out);
            }
        };

        @Override
        public boolean running() {
            return capacity() > 0;
        }

        @Override
        public boolean moving() {
            return flow > 0;
        }

        @Override
        public List<Meter> meters() {
            List<Meter> all = new java.util.ArrayList<>(List.of(Metered.rate("pump_flow", "FLOW", flow, FULL_FLOW, Scale.LOAD), Metered.rpm(motorRpm(), FULL_SPEED)));
            if (supply != null) all.addAll(supply.meters());
            return all;
        }

        @Override
        public Component meteredName() {
            return getBlockState().getBlock().getName();
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.nitrogen_generator.flow", flow, capacity()).withStyle(ChatFormatting.GRAY)));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (supply != null) supply.write(tag, clientPacket);
            if (clientPacket) tag.putInt("Flow", flow);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            if (supply != null) supply.read(tag, clientPacket);
            if (clientPacket) flow = tag.getInt("Flow");
        }
    }
}
