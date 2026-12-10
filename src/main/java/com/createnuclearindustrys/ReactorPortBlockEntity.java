package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** Water goes in, steam comes out, both through the reactor's controller. */
public class ReactorPortBlockEntity extends BlockEntity {

    /** Set by the controller each time it checks the structure. */
    BlockPos controller;

    public ReactorPortBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    private ReactorControllerBlockEntity reactor() {
        if (controller == null || level == null) return null;
        return level.getBlockEntity(controller) instanceof ReactorControllerBlockEntity be && be.hasPort(worldPosition)
                ? be : null;
    }

    private final IFluidHandler handler = new IFluidHandler() {
        @Override public int getTanks() { return 2; }

        @Override
        public FluidStack getFluidInTank(int tank) {
            ReactorControllerBlockEntity be = reactor();
            if (be == null) return FluidStack.EMPTY;
            return tank == 0 ? new FluidStack(Fluids.WATER, (int) be.water)
                    : new FluidStack(CreateNuclearIndustrys.STEAM_STILL.get(), (int) be.steam);
        }

        @Override
        public int getTankCapacity(int tank) {
            ReactorControllerBlockEntity be = reactor();
            return be == null ? 0 : tank == 0 ? be.waterCapacity() : Integer.MAX_VALUE;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return tank == 0 && stack.getFluid() == Fluids.WATER;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            ReactorControllerBlockEntity be = reactor();
            if (be == null || resource.getFluid() != Fluids.WATER) return 0;
            return be.fillWater(resource.getAmount(), action.simulate());
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource.getFluid() != CreateNuclearIndustrys.STEAM_STILL.get()) return FluidStack.EMPTY;
            return drain(resource.getAmount(), action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            ReactorControllerBlockEntity be = reactor();
            if (be == null) return FluidStack.EMPTY;
            int taken = be.drainSteam(maxDrain, action.simulate());
            return taken == 0 ? FluidStack.EMPTY : new FluidStack(CreateNuclearIndustrys.STEAM_STILL.get(), taken);
        }
    };

    IFluidHandler getFluidHandler() {
        return handler;
    }
}
