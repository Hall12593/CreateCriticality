package com.createnuclearindustrys;

import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Part of a reactor wall that takes water in and lets steam out. */
public class ReactorPortBlock extends Block implements IBE<ReactorPortBlockEntity> {

    public ReactorPortBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<ReactorPortBlockEntity> getBlockEntityClass() {
        return ReactorPortBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends ReactorPortBlockEntity> getBlockEntityType() {
        return CreateNuclearIndustrys.REACTOR_PORT_BE.get();
    }
}
