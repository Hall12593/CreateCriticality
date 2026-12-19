package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * A level transmitter: an instrument bolted to a tank that tells the control room how full it is,
 * since a plain tank has no signals of its own. It works on anything that holds fluid, of any mod,
 * and reads only when asked to, so it costs nothing while nobody looks.
 */
final class LevelTransmitter {

    private LevelTransmitter() {}

    static class TransmitterBlock extends DirectionalBlock implements EntityBlock {
        static final MapCodec<TransmitterBlock> CODEC = simpleCodec(TransmitterBlock::new);
        private static final VoxelShape[] SHAPES = new VoxelShape[6];

        static {
            for (Direction d : Direction.values()) SHAPES[d.ordinal()] = shape(d);
        }

        TransmitterBlock(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
        }

        /** Eight wide and ten tall, five deep from the tank it is bolted to. */
        private static VoxelShape shape(Direction facing) {
            return switch (facing) {
                case NORTH -> box(4, 3, 11, 12, 13, 16);
                case SOUTH -> box(4, 3, 0, 12, 13, 5);
                case WEST -> box(11, 3, 4, 16, 13, 12);
                case EAST -> box(0, 3, 4, 5, 13, 12);
                case UP -> box(4, 0, 3, 12, 5, 13);
                case DOWN -> box(4, 11, 3, 12, 16, 13);
            };
        }

        @Override
        protected MapCodec<? extends DirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getClickedFace());
        }

        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return !level.getBlockState(pos.relative(state.getValue(FACING).getOpposite())).canBeReplaced();
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos from) {
            return side == state.getValue(FACING).getOpposite() && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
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
            return SHAPES[state.getValue(FACING).ordinal()];
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new TransmitterBlockEntity(pos, state);
        }
    }

    static class TransmitterBlockEntity extends BlockEntity implements Metered {

        TransmitterBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.LEVEL_TRANSMITTER_BE.get(), pos, state);
        }

        /** What holds the fluid it measures, or null when it is bolted to something else. */
        private IFluidHandler tank() {
            if (level == null) return null;
            Direction out = getBlockState().getValue(DirectionalBlock.FACING);
            BlockPos at = worldPosition.relative(out.getOpposite());
            return level.isLoaded(at) ? level.getCapability(Capabilities.FluidHandler.BLOCK, at, out) : null;
        }

        private static long held(IFluidHandler tank) {
            long all = 0;
            for (int i = 0; tank != null && i < tank.getTanks(); i++) all += tank.getFluidInTank(i).getAmount();
            return all;
        }

        @Override
        public boolean running() {
            return held(tank()) > 0;
        }

        @Override
        public List<Meter> meters() {
            IFluidHandler tank = tank();
            if (tank == null) return List.of(new Meter("tank_level", "LEVEL", "NO TANK", 0f, Scale.SUPPLY));
            long held = held(tank), most = 0;
            FluidStack fluid = FluidStack.EMPTY;
            for (int i = 0; i < tank.getTanks(); i++) {
                most += tank.getTankCapacity(i);
                if (fluid.isEmpty()) fluid = tank.getFluidInTank(i);
            }
            float full = most <= 0 ? 0f : Mth.clamp(held / (float) most, 0f, 1f);
            return List.of(new Meter("tank_level", "LEVEL", Math.round(full * 100) + "%", full, Scale.SUPPLY),
                    new Meter("tank_amount", "HOLDS", held + " mB", full, Scale.SUPPLY),
                    new Meter("tank_fluid", "FLUID", fluid.isEmpty() ? "EMPTY" : fluid.getHoverName().getString(), -1f, Scale.PLAIN));
        }

        @Override
        public Component meteredName() {
            return getBlockState().getBlock().getName();
        }
    }
}
