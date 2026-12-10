package com.createnuclearindustrys;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Part of a reactor wall: a main circulation pump that drives water through the core. */
public class ReactorPumpBlock extends DirectionalKineticBlock implements IBE<ReactorPumpBlockEntity> {

    public ReactorPumpBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        return face == state.getValue(FACING);
    }

    @Override
    public Class<ReactorPumpBlockEntity> getBlockEntityClass() {
        return ReactorPumpBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends ReactorPumpBlockEntity> getBlockEntityType() {
        return CreateNuclearIndustrys.REACTOR_PUMP_BE.get();
    }
}
