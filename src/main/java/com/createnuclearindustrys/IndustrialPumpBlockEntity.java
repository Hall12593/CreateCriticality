package com.createnuclearindustrys;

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
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/** Pulls from whatever the pipes behind it reach and pushes into whatever the pipes in front reach. */
public class IndustrialPumpBlockEntity extends KineticBlockEntity {

    /** Flow at full speed; less in proportion below it. */
    static final int FULL_FLOW = 4000;
    static final float FULL_SPEED = 256f;
    private static final int REPORT_TICKS = 20;

    private int movedThisSecond;
    /** Moved per tick over the last second, as the goggles show it. */
    private int flow;

    public IndustrialPumpBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    int capacity() {
        return Math.round(FULL_FLOW * Math.min(1f, Math.abs(getSpeed()) / FULL_SPEED));
    }

    @Override
    public void tick() {
        super.tick();
        if (level == null || level.isClientSide()) return;
        if (!isOverStressed()) movedThisSecond += pump(capacity());
        if (level.getGameTime() % REPORT_TICKS == 0) {
            int now = Math.round(movedThisSecond / (float) REPORT_TICKS);
            movedThisSecond = 0;
            if (now != flow) {
                flow = now;
                sendData();
            }
        }
    }

    private int pump(int budget) {
        if (budget <= 0) return 0;
        Direction out = getBlockState().getValue(DirectionalKineticBlock.FACING);
        List<IndustrialPipes.Outlet> front = IndustrialPipes.outlets(level, worldPosition, out);
        if (front.isEmpty()) return 0;
        int moved = 0;
        for (IndustrialPipes.Outlet in : IndustrialPipes.outlets(level, worldPosition, out.getOpposite())) {
            IFluidHandler from = level.getCapability(Capabilities.FluidHandler.BLOCK, in.pos(), in.side());
            if (from == null) continue;
            moved += IndustrialPipes.push(level, front, from, budget - moved);
            if (moved >= budget) break;
        }
        return moved;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.industrial_pump.flow",
                flow, capacity()).withStyle(ChatFormatting.GRAY)));
        return true;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (clientPacket) tag.putInt("Flow", flow);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket) flow = tag.getInt("Flow");
    }
}
