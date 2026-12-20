package dev.hall127.criticality;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * A check valve: a flap in the pipe that lets fluid through one way and falls shut the other. With
 * one behind a pressure tank, the reactor cannot push its water back into the tank.
 */
final class CheckValve {

    private CheckValve() {}

    /** Faces the way the fluid goes. */
    static class CheckBlock extends DirectionalBlock implements EntityBlock, IWrenchable {
        static final MapCodec<CheckBlock> CODEC = simpleCodec(CheckBlock::new);
        private static final VoxelShape X = Shapes.or(Block.box(0, 3, 3, 16, 13, 13)), Y = Block.box(3, 0, 3, 13, 16, 13), Z = Block.box(3, 3, 0, 13, 13, 16);

        CheckBlock(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
        }

        @Override
        protected MapCodec<? extends DirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        /** In line with the pipes, the way the player looks; sneaking turns it round. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            Direction.Axis axis = IndustrialPipeBlock.placementAxis(context);
            Direction way = Direction.NORTH;
            for (Direction d : context.getNearestLookingDirections()) if (d.getAxis() == axis) {
                way = d;
                break;
            }
            if (way.getAxis() != axis) way = Direction.get(Direction.AxisDirection.POSITIVE, axis);
            return defaultBlockState().setValue(FACING, context.getPlayer() != null && context.getPlayer().isShiftKeyDown() ? way.getOpposite() : way);
        }

        @Override
        public InteractionResult onWrenched(BlockState state, UseOnContext context) {
            Level level = context.getLevel();
            if (!level.isClientSide()) {
                level.setBlockAndUpdate(context.getClickedPos(), state.setValue(FACING, state.getValue(FACING).getOpposite()));
                IndustrialPipes.changed();
            }
            IWrenchable.playRotateSound(level, context.getClickedPos());
            return InteractionResult.SUCCESS;
        }

        @Override
        protected BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }

        @Override
        protected BlockState mirror(BlockState state, Mirror mirror) {
            return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return switch (state.getValue(FACING).getAxis()) {
                case X -> X;
                case Y -> Y;
                case Z -> Z;
            };
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (!old.is(this)) IndustrialPipes.changed();
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            super.onRemove(state, level, pos, newState, moving);
            if (!newState.is(this)) IndustrialPipes.changed();
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new CheckBlockEntity(pos, state);
        }
    }

    static class CheckBlockEntity extends BlockEntity {
        private long tick = -1;
        private int passed;
        private boolean forwarding;

        CheckBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.CHECK_VALVE_BE.get(), pos, state);
        }

        /** Both ends join pipes, but only the back one takes anything. */
        IFluidHandler handler(Direction side) {
            Direction way = getBlockState().getValue(DirectionalBlock.FACING);
            return side == null || side.getAxis() != way.getAxis() ? null : new End(side != way);
        }

        /** Whether fluid may go in at this end. */
        boolean takes(Direction side) {
            return side == getBlockState().getValue(DirectionalBlock.FACING).getOpposite();
        }

        private int pass(FluidStack resource, IFluidHandler.FluidAction action) {
            if (level == null || level.isClientSide() || resource.isEmpty() || forwarding) return 0;
            long now = level.getGameTime();
            if (now != tick) {
                tick = now;
                passed = 0;
            }
            int amount = Math.min(IndustrialValve.FULL_FLOW - passed, resource.getAmount());
            if (amount <= 0) return 0;
            List<IndustrialPipes.Outlet> out = IndustrialPipes.outlets(level, worldPosition, getBlockState().getValue(DirectionalBlock.FACING));
            forwarding = true;
            try {
                int moved = IndustrialPipes.through(level, out, resource.copyWithAmount(amount), action);
                if (action.execute()) passed += moved;
                return moved;
            } finally {
                forwarding = false;
            }
        }

        private final class End implements IFluidHandler {
            private final boolean in;

            End(boolean in) {
                this.in = in;
            }

            @Override public int getTanks() { return 1; }
            @Override public FluidStack getFluidInTank(int tank) { return FluidStack.EMPTY; }
            @Override public int getTankCapacity(int tank) { return IndustrialValve.FULL_FLOW; }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return in; }
            @Override public int fill(FluidStack resource, FluidAction action) { return in ? pass(resource, action) : 0; }
            @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
            @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
        }
    }
}
