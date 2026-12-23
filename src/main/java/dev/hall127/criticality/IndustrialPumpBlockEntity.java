package dev.hall127.criticality;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Pulls from whatever the pipes behind it reach and pushes into whatever the pipes in front reach. */
public class IndustrialPumpBlockEntity extends KineticBlockEntity implements PanelControls.Target, Metered, MotorSupply.Wired {

    /** Flow at full speed; less in proportion below it. */
    static final int FULL_FLOW = 4000;
    static final float FULL_SPEED = 256f;
    /** Stress units per RPM it puts on its shaft. */
    static final float STRESS = 8f;
    private static final int REPORT_TICKS = 20;

    /** The throttle panel controls set, in percent: how much of what its speed gives it lets through. */
    int throttle = 100;
    private int movedThisSecond;
    /** Moved per tick over the last second, as the goggles show it. */
    int flow;
    // Outlets at either end outside the simulation distance, of all it reaches, for the goggles
    private int asleep, reached;

    public IndustrialPumpBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Its terminals, with Create: Power Grid installed; null without. */
    final MotorSupply supply = MotorSupply.of(STRESS);

    @Override
    public MotorSupply supply() {
        return supply;
    }

    /** What the shaft gives, as a share of full speed. */
    float shaftShare() {
        return isOverStressed() || supply != null && !supply.shaftAllowed ? 0f : Math.min(1f, Math.abs(getSpeed()) / FULL_SPEED);
    }

    /** How fast it turns, by shaft or by wire, as a share of full speed. */
    private float speedShare() {
        float shaft = shaftShare();
        return supply == null ? shaft : Math.max(shaft, supply.share);
    }

    /** Water it drives round a reactor's loop, which no tank gives and none takes; for as many ticks ahead. */
    void circulates(int perTick, int ticks) {
        movedThisSecond += perTick * ticks;
    }

    int capacity() {
        return Math.round(FULL_FLOW * speedShare() * throttle / 100f);
    }

    @Override
    public void set(int percent) {
        throttle = Math.max(0, Math.min(100, percent));
        setChanged();
        sendData();
    }

    @Override
    public void step(int direction) {
        set((Math.round(throttle / 10f) + direction) * 10);
    }

    @Override
    public void press() {
        set(throttle > 0 ? 0 : 100);
    }

    @Override
    public boolean working() {
        return running();
    }

    @Override
    public boolean on() {
        return throttle > 0;
    }

    @Override
    public Component targetName() {
        return Component.translatable("block.criticality.industrial_pump");
    }

    @Override
    public boolean running() {
        return speedShare() * throttle > 0f;
    }

    @Override
    public boolean moving() {
        return flow > 0;
    }

    @Override
    public List<Meter> meters() {
        List<Meter> all = new java.util.ArrayList<>(List.of(Metered.rate("pump_flow", "FLOW", flow, FULL_FLOW, Metered.Scale.LOAD),
                Metered.percent("throttle", "THROT", throttle, Metered.Scale.PLAIN),
                Metered.rpm(speedShare() * FULL_SPEED, FULL_SPEED)));
        if (supply != null) all.addAll(supply.meters());
        return all;
    }

    @Override
    public Component meteredName() {
        return targetName();
    }

    @Override
    public void tick() {
        super.tick();
        if (level == null) return;
        if (level.isClientSide()) {
            if (supply != null) supply.spin();
            return;
        }
        movedThisSecond += pump(capacity());
        if (level.getGameTime() % REPORT_TICKS == 0) {
            int now = Math.round(movedThisSecond / (float) REPORT_TICKS);
            movedThisSecond = 0;
            Direction out = getBlockState().getValue(DirectionalKineticBlock.FACING);
            java.util.Set<IndustrialPipes.Outlet> ends = new java.util.LinkedHashSet<>(IndustrialPipes.outlets(level, worldPosition, out));
            ends.addAll(IndustrialPipes.outlets(level, worldPosition, out.getOpposite()));
            int nowAsleep = IndustrialPipes.asleep(level, ends);
            if (now != flow || nowAsleep != asleep || ends.size() != reached) {
                flow = now;
                asleep = nowAsleep;
                reached = ends.size();
                sendData();
            }
        }
    }

    private int pump(int budget) {
        if (budget <= 0) return 0;
        Direction out = getBlockState().getValue(DirectionalKineticBlock.FACING);
        List<IndustrialPipes.Outlet> front = IndustrialPipes.outlets(level, worldPosition, out);
        return Pressure.byPump(() -> IndustrialPipes.pump(level, IndustrialPipes.outlets(level, worldPosition, out.getOpposite()), front, budget));
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        tooltip.add(Component.literal("    ").append(Component.translatable("criticality.industrial_pump.flow",
                flow, capacity()).withStyle(ChatFormatting.GRAY)));
        if (throttle < 100)
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.industrial_pump.throttle",
                    throttle).withStyle(throttle == 0 ? ChatFormatting.RED : ChatFormatting.GOLD)));
        if (asleep > 0)
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.pipes.asleep",
                    asleep, reached).withStyle(ChatFormatting.GOLD)));
        if (supply != null) supply.addToGoggles(tooltip, shaftShare() > 0f);
        return GoggleText.wrap(tooltip);
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putInt("Throttle", throttle);
        if (supply != null) supply.write(tag, clientPacket);
        if (clientPacket) {
            tag.putInt("Flow", flow);
            tag.putInt("Asleep", asleep);
            tag.putInt("Reached", reached);
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        throttle = tag.contains("Throttle") ? tag.getInt("Throttle") : 100;
        if (supply != null) supply.read(tag, clientPacket);
        if (clientPacket) {
            flow = tag.getInt("Flow");
            asleep = tag.getInt("Asleep");
            reached = tag.getInt("Reached");
        }
    }
}
