package com.createnuclearindustrys;

import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.util.List;

public class SteamTurbineBlockEntity extends GeneratingKineticBlockEntity {

    private static final float SPEED = 16f;
    // Max steam processed per tick; actual throughput is pipe-limited
    private static final int MAX_THROUGHPUT = 100;
    private static final int TANK_CAPACITY = 4000;

    // Steam flow is averaged over the last 100 ticks (5 s) so capacity follows heat smoothly
    // instead of jumping with pipe deliveries
    private static final int FLOW_WINDOW = 100;
    // Below this average flow (mB/tick) the turbine stops spinning
    private static final float MIN_FLOW = 0.5f;
    // Skip network updates for capacity changes smaller than this (per RPM; ×16 = 1.6 SU)
    private static final float CAPACITY_EPSILON = 0.1f;

    /** Steam fed in by pipes. */
    private final FluidTank steamInputTank = new FluidTank(TANK_CAPACITY,
            stack -> stack.getFluid() == CreateNuclearIndustrys.STEAM_STILL.get());

    /** Spent steam pushed out to pipes. */
    private final FluidTank steamOutputTank = new FluidTank(TANK_CAPACITY);

    /**
     * Fill-only handler exposed on the back face (steam enters here).
     * Pipes see no fluid to drain, preventing them from treating the input as a source.
     */
    private final IFluidHandler inputOnlyHandler = new IFluidHandler() {
        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int tank) { return FluidStack.EMPTY; }
        @Override public int getTankCapacity(int tank) { return steamInputTank.getCapacity(); }
        @Override public boolean isFluidValid(int tank, FluidStack stack) { return steamInputTank.isFluidValid(stack); }
        @Override public int fill(FluidStack resource, FluidAction action) {
            int filled = steamInputTank.fill(resource, action);
            if (filled > 0 && action.execute()) setChanged();
            return filled;
        }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
        @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
    };

    /**
     * Drain-only handler exposed on all non-back faces (processed steam exits here).
     * Pipes cannot fill through this side, eliminating ambiguity.
     */
    private final IFluidHandler outputOnlyHandler = new IFluidHandler() {
        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int tank) { return steamOutputTank.getFluid(); }
        @Override public int getTankCapacity(int tank) { return steamOutputTank.getCapacity(); }
        @Override public boolean isFluidValid(int tank, FluidStack stack) { return false; }
        @Override public int fill(FluidStack resource, FluidAction action) { return 0; }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) {
            FluidStack drained = steamOutputTank.drain(resource, action);
            if (!drained.isEmpty() && action.execute()) setChanged();
            return drained;
        }
        @Override public FluidStack drain(int maxDrain, FluidAction action) {
            FluidStack drained = steamOutputTank.drain(maxDrain, action);
            if (!drained.isEmpty() && action.execute()) setChanged();
            return drained;
        }
    };

    // Steam processed each tick over the last FLOW_WINDOW ticks (ring buffer) and its running sum
    private final int[] flowHistory = new int[FLOW_WINDOW];
    private int flowIndex = 0;
    private int flowSum = 0;
    // Average steam processed per tick (mB) — determines stress capacity
    private float steamFlow = 0f;
    private boolean active = false;

    public SteamTurbineBlockEntity(BlockPos pos, BlockState state) {
        super(CreateNuclearIndustrys.STEAM_TURBINE_BLOCK_ENTITY.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

    // ── Kinetic output ────────────────────────────────────────────────────────

    @Override
    public float getGeneratedSpeed() {
        return active ? SPEED : 0f;
    }

    @Override
    public float calculateAddedStressCapacity() {
        // Exactly what the network was last given, kept in lastCapacityProvided as Create's own is:
        // Create saves it, and on reload takes it off what the network remembered for its unloaded
        // parts before counting the turbine live. Any other figure there, and it counts twice
        return lastCapacityProvided;
    }

    /** What the steam gives now. Create multiplies it by RPM, so divide by SPEED to land on the configured SU at full flow. */
    private float capacityNow() {
        return !active ? 0f : (steamFlow / MAX_THROUGHPUT) * Config.TURBINE_MAX_SU.get() / SPEED;
    }

    // ── Per-tick processing ───────────────────────────────────────────────────

    @Override
    public void tick() {
        super.tick();
        if (level == null || level.isClientSide()) return;

        // All steam leaves as exhaust (a closed loop loses no water). Only take in what the
        // exhaust has room for, so a slow or missing exhaust pipe backs the turbine up
        int exhaustRoom = TANK_CAPACITY - steamOutputTank.getFluidAmount();
        if (exhaustRoom < 10) exhaustRoom = 0; // exhaust effectively blocked: stop, don't nibble
        int processed = Math.min(Math.min(MAX_THROUGHPUT, exhaustRoom), steamInputTank.getFluidAmount());

        if (processed > 0) {
            steamInputTank.drain(processed, IFluidHandler.FluidAction.EXECUTE);
            steamOutputTank.fill(
                    new FluidStack(CreateNuclearIndustrys.EXHAUST_STEAM_STILL.get(), processed),
                    IFluidHandler.FluidAction.EXECUTE);
            setChanged();
        }

        flowSum += processed - flowHistory[flowIndex];
        flowHistory[flowIndex] = processed;
        flowIndex = (flowIndex + 1) % FLOW_WINDOW;
        steamFlow = (float) flowSum / FLOW_WINDOW;
        boolean isActive = steamFlow >= MIN_FLOW;

        if (isActive != active) {
            active = isActive;
            lastCapacityProvided = capacityNow();
            // Speed crossing zero — updateGeneratedRotation handles the full network
            // rebuild. Calling notifyStressCapacityChange on the same tick would
            // reach connected block entities (e.g. stress gauge) before their network
            // keys are restored, causing a NPE inside Create's KineticNetwork.
            updateGeneratedRotation();
        } else if (active && hasNetwork()) {
            // Speed unchanged, network is stable — just update the capacity value.
            float capacity = capacityNow();
            if (Math.abs(capacity - lastCapacityProvided) >= CAPACITY_EPSILON) {
                lastCapacityProvided = capacity;
                notifyStressCapacityChange(capacity);
            }
        }
    }

    // ── Fluid API ─────────────────────────────────────────────────────────────

    public IFluidHandler getInputHandler()  { return inputOnlyHandler; }
    public IFluidHandler getOutputHandler() { return outputOnlyHandler; }

    // ── NBT ───────────────────────────────────────────────────────────────────

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.put("steamIn",  steamInputTank.writeToNBT(registries, new CompoundTag()));
        tag.put("steamOut", steamOutputTank.writeToNBT(registries, new CompoundTag()));
        // Saved so a reloaded turbine keeps running at the speed the network was saved with.
        // Without this it loads reporting 0 RPM, Create tears the network down and rebuilds
        // it a moment later, and that rebuild can break blocks (e.g. around a speed controller).
        tag.putIntArray("flowHistory", flowHistory);
        tag.putInt("flowIndex", flowIndex);
        tag.putBoolean("active", active);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains("steamIn"))  steamInputTank.readFromNBT(registries,  tag.getCompound("steamIn"));
        if (tag.contains("steamOut")) steamOutputTank.readFromNBT(registries, tag.getCompound("steamOut"));
        // Older versions held reusable steam in the exhaust
        FluidStack exhaust = steamOutputTank.getFluid();
        if (exhaust.getFluid() == CreateNuclearIndustrys.STEAM_STILL.get())
            steamOutputTank.setFluid(new FluidStack(
                    CreateNuclearIndustrys.EXHAUST_STEAM_STILL.get(), exhaust.getAmount()));
        if (!clientPacket && tag.contains("flowHistory")) {
            int[] saved = tag.getIntArray("flowHistory");
            if (saved.length == FLOW_WINDOW) {
                System.arraycopy(saved, 0, flowHistory, 0, FLOW_WINDOW);
                flowIndex = Math.floorMod(tag.getInt("flowIndex"), FLOW_WINDOW);
                flowSum = 0;
                for (int v : flowHistory) flowSum += v;
                steamFlow = (float) flowSum / FLOW_WINDOW;
                active = tag.getBoolean("active");
                if (!clientPacket && !tag.getCompound("Network").contains("AddedCapacity")) lastCapacityProvided = capacityNow();
            }
        } else if (!clientPacket && getSpeed() != 0 && !hasSource() && !active) {
            // Saved by an older version without the flow history, while generating (spinning with
            // no other source driving it): assume it still is, with a token flow the real steam
            // replaces within the window
            java.util.Arrays.fill(flowHistory, 1);
            flowSum = FLOW_WINDOW;
            steamFlow = 1f;
            active = true;
            lastCapacityProvided = capacityNow();
        }
    }
}
