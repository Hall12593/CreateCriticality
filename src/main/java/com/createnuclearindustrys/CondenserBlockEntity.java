package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

/** Turns steam (live or exhaust) back into exactly the water it was boiled from. */
public class CondenserBlockEntity extends BlockEntity {

    private static final int STEAM_CAPACITY = 8000;
    private static final int WATER_CAPACITY = 4000;
    // Enough for one turbine at full flow
    private static final int MAX_STEAM_PER_TICK = 100;

    private final FluidTank steamTank = new FluidTank(STEAM_CAPACITY, stack -> isSteam(stack.getFluid()));
    private final FluidTank waterTank = new FluidTank(WATER_CAPACITY);

    /** Pipes fill steam and drain water, on any face. */
    private final IFluidHandler handler = new IFluidHandler() {
        @Override public int getTanks() { return 2; }
        @Override public FluidStack getFluidInTank(int tank) {
            return tank == 0 ? steamTank.getFluid() : waterTank.getFluid();
        }
        @Override public int getTankCapacity(int tank) { return tank == 0 ? STEAM_CAPACITY : WATER_CAPACITY; }
        @Override public boolean isFluidValid(int tank, FluidStack stack) {
            return tank == 0 && steamTank.isFluidValid(stack);
        }
        @Override public int fill(FluidStack resource, FluidAction action) {
            int filled = steamTank.fill(resource, action);
            if (filled > 0 && action.execute()) setChanged();
            return filled;
        }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) {
            FluidStack drained = waterTank.drain(resource, action);
            if (!drained.isEmpty() && action.execute()) setChanged();
            return drained;
        }
        @Override public FluidStack drain(int maxDrain, FluidAction action) {
            FluidStack drained = waterTank.drain(maxDrain, action);
            if (!drained.isEmpty() && action.execute()) setChanged();
            return drained;
        }
    };

    public CondenserBlockEntity(BlockPos pos, BlockState state) {
        super(CreateNuclearIndustrys.CONDENSER_BLOCK_ENTITY.get(), pos, state);
    }

    private static boolean isSteam(Fluid fluid) {
        return fluid == CreateNuclearIndustrys.STEAM_STILL.get()
                || fluid == CreateNuclearIndustrys.EXHAUST_STEAM_STILL.get();
    }

    public void tick() {
        // Only whole mB of water are made; leftover steam waits in the tank, so nothing is lost
        int water = Math.min(Math.min(MAX_STEAM_PER_TICK, steamTank.getFluidAmount()) / BoilerBlockEntity.STEAM_PER_WATER,
                WATER_CAPACITY - waterTank.getFluidAmount());
        if (water <= 0) return;
        steamTank.drain(water * BoilerBlockEntity.STEAM_PER_WATER, IFluidHandler.FluidAction.EXECUTE);
        waterTank.fill(new FluidStack(Fluids.WATER, water), IFluidHandler.FluidAction.EXECUTE);
        setChanged();
    }

    public IFluidHandler getFluidHandler() { return handler; }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("steamTank", steamTank.writeToNBT(registries, new CompoundTag()));
        tag.put("waterTank", waterTank.writeToNBT(registries, new CompoundTag()));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("steamTank")) steamTank.readFromNBT(registries, tag.getCompound("steamTank"));
        if (tag.contains("waterTank")) waterTank.readFromNBT(registries, tag.getCompound("waterTank"));
    }
}
