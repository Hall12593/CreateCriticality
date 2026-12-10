package com.createnuclearindustrys;

import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Part of a big turbine's casing: steam goes in at the inlet and leaves, spent, at the exhaust. */
public class TurbinePortBlock extends Block implements IBE<TurbinePortBlockEntity> {

    final boolean exhaust;

    public TurbinePortBlock(Properties properties, boolean exhaust) {
        super(properties);
        this.exhaust = exhaust;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<TurbinePortBlockEntity> getBlockEntityClass() {
        return TurbinePortBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends TurbinePortBlockEntity> getBlockEntityType() {
        return CreateNuclearIndustrys.TURBINE_PORT_BE.get();
    }
}
