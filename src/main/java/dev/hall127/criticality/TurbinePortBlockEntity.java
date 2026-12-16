package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** Hands steam to the turbine bearing, or spent steam from it, depending on the block. */
public class TurbinePortBlockEntity extends BlockEntity {

    /** Set by the bearing each time it checks the structure. */
    BlockPos bearing;

    public TurbinePortBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    private TurbineBearingBlockEntity turbine() {
        if (bearing == null || level == null || !level.isLoaded(bearing)) return null;
        return level.getBlockEntity(bearing) instanceof TurbineBearingBlockEntity be && be.hasPort(worldPosition) ? be : null;
    }

    private boolean isExhaust() {
        return getBlockState().getBlock() instanceof TurbinePortBlock port && port.exhaust;
    }

    private final IFluidHandler handler = new IFluidHandler() {
        @Override public int getTanks() { return 1; }

        @Override
        public FluidStack getFluidInTank(int tank) {
            TurbineBearingBlockEntity be = turbine();
            // The inlet shows nothing, so pipes never treat it as a source to pull from
            return be == null || !isExhaust() ? FluidStack.EMPTY : be.exhaustTank.getFluid();
        }

        @Override
        public int getTankCapacity(int tank) {
            TurbineBearingBlockEntity be = turbine();
            return be == null ? 0 : isExhaust() ? be.exhaustTank.getCapacity() : be.steamTank.getCapacity();
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return !isExhaust() && stack.getFluid() == Criticality.STEAM_STILL.get();
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            TurbineBearingBlockEntity be = turbine();
            if (be == null || isExhaust()) return 0;
            return be.steamTank.fill(resource, action);
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            TurbineBearingBlockEntity be = turbine();
            if (be == null || !isExhaust()) return FluidStack.EMPTY;
            return be.exhaustTank.drain(resource, action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            TurbineBearingBlockEntity be = turbine();
            if (be == null || !isExhaust()) return FluidStack.EMPTY;
            return be.exhaustTank.drain(maxDrain, action);
        }
    };

    IFluidHandler getFluidHandler() {
        return handler;
    }
}
