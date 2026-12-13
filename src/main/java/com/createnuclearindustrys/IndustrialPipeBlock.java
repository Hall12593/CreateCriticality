package com.createnuclearindustrys;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.neoforged.neoforge.capabilities.Capabilities;

/**
 * A wide steel pipe for the plant's big flows. It has no pump of its own: the blocks that make a
 * fluid push it through, into anything on the network that takes it: a High-Flow Reactor Port
 * under pressure, or an Industrial Pump. It joins other industrial pipes and any block that holds fluid.
 */
public class IndustrialPipeBlock extends PipeBlock {

    public static final MapCodec<IndustrialPipeBlock> CODEC = simpleCodec(IndustrialPipeBlock::new);

    public IndustrialPipeBlock(Properties properties) {
        super(0.3125f, properties);
        BlockState state = stateDefinition.any();
        for (Direction d : Direction.values()) state = state.setValue(PROPERTY_BY_DIRECTION.get(d), false);
        registerDefaultState(state);
    }

    @Override
    protected MapCodec<? extends PipeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState();
        for (Direction d : Direction.values())
            state = state.setValue(PROPERTY_BY_DIRECTION.get(d), connects(context.getLevel(), context.getClickedPos(), d));
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbour, LevelAccessor level,
                                     BlockPos pos, BlockPos neighbourPos) {
        return state.setValue(PROPERTY_BY_DIRECTION.get(direction), connects(level, pos, direction));
    }

    static boolean connects(BlockGetter level, BlockPos pos, Direction direction) {
        BlockPos other = pos.relative(direction);
        BlockState state = level.getBlockState(other);
        if (state.getBlock() instanceof IndustrialPipeBlock) return true;
        // A pump takes pipes at its front and back only
        if (state.getBlock() instanceof IndustrialPumpBlock)
            return state.getValue(IndustrialPumpBlock.FACING).getAxis() == direction.getAxis();
        // A big pump's nozzle takes a pipe on its open face only
        if (state.getBlock() instanceof LargePump.NozzleBlock)
            return state.getValue(LargePump.NozzleBlock.FACING) == direction.getOpposite();
        // A valve takes pipes at its two ends only
        if (state.getBlock() instanceof IndustrialValve.ValveBlock)
            return state.getValue(IndustrialValve.AXIS) == direction.getAxis();
        return level instanceof Level l && l.getCapability(Capabilities.FluidHandler.BLOCK, other, direction.getOpposite()) != null;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        IndustrialPipes.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        super.onRemove(state, level, pos, newState, moving);
        IndustrialPipes.changed();
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
