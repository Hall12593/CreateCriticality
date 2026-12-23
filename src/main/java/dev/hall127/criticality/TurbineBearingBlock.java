package dev.hall127.criticality;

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

    /** By hand: a click resets a tripped turbine, sneaking trips a running one. */
    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                                                                   net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof TurbineBearingBlockEntity be) || !player.mayBuild()) return net.minecraft.world.InteractionResult.PASS;
        boolean tripped = be.trip.tripped();
        if (tripped == player.isShiftKeyDown()) return net.minecraft.world.InteractionResult.PASS;
        if (!level.isClientSide()) {
            String said = "trip_done";
            if (!tripped || be.trip.mended()) LogRecorder.action(level, java.util.List.of(pos), player, LogRecorder.named(level, pos), null,
                    net.minecraft.network.chat.Component.translatable(tripped ? "criticality.log.reset" : "criticality.log.tripped"), null);
            if (!tripped) be.trip.trip(TurbineTrip.Cause.HAND);
            else said = be.trip.reset() ? "trip_was_reset" : "trip_repair";
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("criticality.turbine." + said), true);
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public Class<TurbineBearingBlockEntity> getBlockEntityClass() {
        return TurbineBearingBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends TurbineBearingBlockEntity> getBlockEntityType() {
        return Criticality.TURBINE_BEARING_BE.get();
    }
}
