package com.createnuclearindustrys;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The middle of one end of a big turbine. The rotor shaft runs from its back into the turbine
 * and its front turns whatever is attached there.
 */
public class TurbineBearingBlock extends DirectionalKineticBlock implements IBE<TurbineBearingBlockEntity> {

    public TurbineBearingBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // Facing the player, who places it from outside the turbine
        return defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        return face == state.getValue(FACING);
    }

    @Override
    public void onRemove(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof TurbineBearingBlockEntity bearing)
            bearing.showBlades();
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    public Class<TurbineBearingBlockEntity> getBlockEntityClass() {
        return TurbineBearingBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends TurbineBearingBlockEntity> getBlockEntityType() {
        return CreateNuclearIndustrys.TURBINE_BEARING_BE.get();
    }
}
