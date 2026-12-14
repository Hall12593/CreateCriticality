package com.createnuclearindustrys;

import com.simibubi.create.content.kinetics.base.DirectionalAxisKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A heavy inline pump for industrial pipes. Fluid comes in at the back and leaves at the front
 * (the way the arrows point); the shaft goes in at the sides.
 */
public class IndustrialPumpBlock extends DirectionalAxisKineticBlock implements IBE<IndustrialPumpBlockEntity> {

    public IndustrialPumpBlock(Properties properties) {
        super(properties);
    }

    /** Pumps away from the player, or towards them when sneaking. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // In line with the pipe, flowing the way the player looks along it
        Direction.Axis axis = IndustrialPipeBlock.placementAxis(context);
        Direction flow = Direction.NORTH;
        for (Direction look : context.getNearestLookingDirections())
            if (look.getAxis() == axis) {
                flow = look;
                break;
            }
        if (context.getPlayer() != null && context.getPlayer().isShiftKeyDown()) flow = flow.getOpposite();
        BlockState state = super.getStateForPlacement(context);
        if (state == null) state = defaultBlockState();
        return state.setValue(FACING, flow);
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
    public Class<IndustrialPumpBlockEntity> getBlockEntityClass() {
        return IndustrialPumpBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends IndustrialPumpBlockEntity> getBlockEntityType() {
        return CreateNuclearIndustrys.INDUSTRIAL_PUMP_BE.get();
    }
}
