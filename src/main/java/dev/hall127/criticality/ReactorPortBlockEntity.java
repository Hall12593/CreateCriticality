package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/** Water goes in, steam comes out, both through the reactor's controller. */
public class ReactorPortBlockEntity extends BlockEntity implements IHaveGoggleInformation {

    /**
     * The most steam a high-flow port pushes into its industrial pipes each tick, at full pressure.
     * Below that it pushes less, with the square root of the pressure, as flow through a nozzle
     * does; an Industrial Pump makes up the rest.
     */
    static final int HIGH_FLOW = 4000;
    private static final int REPORT_TICKS = 20;

    /** Set by the controller each time it checks the structure. */
    BlockPos controller;

    private int movedThisSecond, outlets, rate, asleep;
    /** Steam pushed per tick over the last second, as the goggles show it. */
    private int flow;

    public ReactorPortBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    private ReactorControllerBlockEntity reactor() {
        if (controller == null || level == null || !level.isLoaded(controller)) return null;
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
                    : new FluidStack(Criticality.STEAM_STILL.get(), (int) be.steam);
        }

        @Override
        public int getTankCapacity(int tank) {
            ReactorControllerBlockEntity be = reactor();
            return be == null ? 0 : tank == 0 ? be.waterCapacity() : Integer.MAX_VALUE;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return tank == 0 && isFeedWater(stack);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            ReactorControllerBlockEntity be = reactor();
            if (be == null || !isFeedWater(resource)) return 0;
            long now = level.getGameTime();
            int in = Pressure.against(be.pressure(), 0f, gate, now, resource.getAmount());
            if (action.execute()) weak(in == 0 && Pressure.tooWeak(be.pressure()));
            int added = in == 0 ? 0 : be.fillWater(in, action.simulate());
            if (action.execute()) gate.pass(now, added);
            return added;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource.getFluid() != Criticality.STEAM_STILL.get()) return FluidStack.EMPTY;
            return drain(resource.getAmount(), action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            ReactorControllerBlockEntity be = reactor();
            if (be == null) return FluidStack.EMPTY;
            int taken = be.drainSteam(maxDrain, action.simulate());
            return taken == 0 ? FluidStack.EMPTY : new FluidStack(Criticality.STEAM_STILL.get(), taken);
        }
    };

    private final Pressure.Gate gate = new Pressure.Gate();
    /** The last pump that fed it was too weak for the pressure inside. */
    private boolean weak;

    private void weak(boolean now) {
        if (now == weak) return;
        weak = now;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /**
     * What the vessel pushes back out through this port into something with less pressure: water where
     * the port lies under the surface, else steam, which a tank of water turns into a tenth as much
     * water. Returns how much arrives.
     */
    int giveBack(int most, boolean asSteam) {
        ReactorControllerBlockEntity be = reactor();
        if (be == null || !be.ready() || most <= 0) return 0;
        boolean under = be.underWater(worldPosition);
        if (asSteam) return under ? 0 : be.drainSteam(most, false);
        if (!under) return be.drainSteam((int) Math.min(most * (long) SteamFluid.STEAM_PER_WATER, be.steam) / SteamFluid.STEAM_PER_WATER * SteamFluid.STEAM_PER_WATER, false) / SteamFluid.STEAM_PER_WATER;
        int out = Math.min(most, (int) be.water);
        be.water -= out;
        return out;
    }

    /** The pressure behind it; none without a reactor. */
    float pressure() {
        ReactorControllerBlockEntity be = reactor();
        return be == null ? 0f : be.pressure();
    }

    boolean underWater() {
        ReactorControllerBlockEntity be = reactor();
        return be != null && be.underWater(worldPosition);
    }

    /** Clean water, the water the condensers give back, or what a shower has used. */
    static boolean isFeedWater(FluidStack stack) {
        return stack.getFluid() == Fluids.WATER || stack.getFluid() == Criticality.CONTAMINATED_WATER_STILL.get()
                || stack.getFluid() == Criticality.LIGHT_WATER_STILL.get();
    }

    IFluidHandler getFluidHandler() {
        return handler;
    }

    /** High-flow ports only: push the reactor's steam into the industrial pipes on this port. */
    void tick() {
        if (level == null) return;
        ReactorControllerBlockEntity reactor = reactor();
        if (reactor != null && IndustrialPipes.attached(level, worldPosition))
            movedThisSecond += Pressure.byVessel(reactor.pressure(), 1f / reactor.steamCapacity(), () -> IndustrialPipes.push(level, worldPosition, handler, pushRate(reactor)));
        if (level.getGameTime() % REPORT_TICKS == 0) {
            int nowFlow = Math.round(movedThisSecond / (float) REPORT_TICKS);
            int nowOutlets = IndustrialPipes.attached(level, worldPosition)
                    ? IndustrialPipes.outlets(level, worldPosition).size() : 0;
            movedThisSecond = 0;
            int nowRate = reactor == null ? 0 : pushRate(reactor);
            int nowAsleep = nowOutlets == 0 ? 0 : IndustrialPipes.asleep(level, IndustrialPipes.outlets(level, worldPosition));
            if (nowFlow != flow || nowOutlets != outlets || nowRate != rate || nowAsleep != asleep) {
                flow = nowFlow;
                asleep = nowAsleep;
                outlets = nowOutlets;
                rate = nowRate;
                setChanged();
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    static int pushRate(ReactorControllerBlockEntity reactor) {
        return Math.round(HIGH_FLOW * (float) Math.sqrt(Math.min(1f, Math.max(0f, reactor.pressure()))));
    }

    private boolean highFlow() {
        return getBlockState().getBlock() instanceof ReactorPortBlock port && port.highFlow;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (weak) {
            tooltip.add(Component.literal("    ").append(getBlockState().getBlock().getName()));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.reactor_port.weak_pump").withStyle(ChatFormatting.RED)));
        }
        if (!highFlow()) return weak && GoggleText.wrap(tooltip);
        tooltip.add(Component.literal("    ").append(Component.translatable("criticality.high_flow_port.title")));
        tooltip.add(Component.literal("    ").append(outlets == 0
                ? Component.translatable("criticality.high_flow_port.no_pipes").withStyle(ChatFormatting.RED)
                : Component.translatable("criticality.high_flow_port.flow", flow, rate, outlets)
                        .withStyle(ChatFormatting.GRAY)));
        if (asleep > 0)
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.pipes.asleep",
                    asleep, outlets).withStyle(ChatFormatting.GOLD)));
        return GoggleText.wrap(tooltip);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putInt("Flow", flow);
        tag.putInt("Outlets", outlets);
        tag.putInt("Rate", rate);
        tag.putInt("Asleep", asleep);
        tag.putBoolean("Weak", weak);
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        flow = tag.getInt("Flow");
        outlets = tag.getInt("Outlets");
        rate = tag.getInt("Rate");
        asleep = tag.getInt("Asleep");
        weak = tag.getBoolean("Weak");
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        handleUpdateTag(packet.getTag(), registries);
    }
}
