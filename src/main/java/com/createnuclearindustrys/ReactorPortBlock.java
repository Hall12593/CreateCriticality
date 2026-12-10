package com.createnuclearindustrys;

import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Part of a reactor wall that takes water in and lets steam out. The high-flow kind also pushes
 * its steam out by itself, into the industrial pipes on it.
 */
public class ReactorPortBlock extends Block implements IBE<ReactorPortBlockEntity> {

    final boolean highFlow;

    public ReactorPortBlock(Properties properties, boolean highFlow) {
        super(properties);
        this.highFlow = highFlow;
    }

    @Override
    public <S extends BlockEntity> BlockEntityTicker<S> getTicker(Level level, BlockState state, BlockEntityType<S> type) {
        if (!highFlow || level.isClientSide()) return null;
        return (l, p, s, be) -> {
            if (be instanceof ReactorPortBlockEntity port) port.tick();
        };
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
