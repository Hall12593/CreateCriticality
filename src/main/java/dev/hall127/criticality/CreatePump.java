package dev.hall127.criticality;

import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.PipeConnection;
import com.simibubi.create.content.fluids.pump.PumpBlock;
import com.simibubi.create.content.fluids.pump.PumpBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Collection;
import java.util.List;

/** Create's Mechanical Pump as the control room reads it. */
record CreatePump(PumpBlockEntity be) implements Metered {

    private static final float TOP_RPM = 256f;

    static Metered at(BlockEntity be) {
        return be instanceof PumpBlockEntity pump ? new CreatePump(pump) : null;
    }

    @Override
    public boolean running() {
        return be.getSpeed() != 0;
    }

    /** Fluid comes in at one end and leaves by the other. */
    @Override
    public boolean moving() {
        FluidTransportBehaviour pipe = be.getBehaviour(FluidTransportBehaviour.TYPE);
        if (pipe == null) return false;
        Direction front = be.getBlockState().getValue(PumpBlock.FACING);
        for (Direction end : new Direction[]{front, front.getOpposite()}) {
            PipeConnection joint = pipe.getConnection(end);
            if (joint == null || !joint.hasFlow()) return false;
        }
        return true;
    }

    @Override
    public List<Meter> meters() {
        return List.of(Metered.rpm(be.getSpeed(), TOP_RPM));
    }

    @Override
    public Component meteredName() {
        return be.getBlockState().getBlock().getName();
    }

    @Override
    public Collection<BlockPos> signalPoints() {
        return List.of(be.getBlockPos());
    }
}
