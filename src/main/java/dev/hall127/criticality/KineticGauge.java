package dev.hall127.criticality;

import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import com.simibubi.create.content.kinetics.gauge.SpeedGaugeBlockEntity;
import com.simibubi.create.content.kinetics.gauge.StressGaugeBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Collection;
import java.util.List;

/** Create's Speedometer and Stressometer as the control room reads them. */
record KineticGauge(GaugeBlockEntity be) implements Metered {

    /** Full scale: the fastest a shaft turns with Create's own limit. */
    private static final float TOP_RPM = 256f;

    static Metered at(BlockEntity be) {
        return be instanceof SpeedGaugeBlockEntity || be instanceof StressGaugeBlockEntity ? new KineticGauge((GaugeBlockEntity) be) : null;
    }

    @Override
    public boolean running() {
        return be.getSpeed() != 0;
    }

    @Override
    public List<Meter> meters() {
        if (!(be instanceof StressGaugeBlockEntity stress)) return List.of(Metered.rpm(be.getSpeed(), TOP_RPM));
        float used = stress.getNetworkStress(), most = stress.getNetworkCapacity(), share = most <= 0 ? 0 : used / most;
        float dial = Mth.clamp(share, 0f, 1f);
        return List.of(new Meter("stress", "SU", Math.round(used) + " SU", dial, Scale.BUILDUP), new Meter("stress_share", "LOAD", Math.round(share * 100) + "%", dial, Scale.BUILDUP),
                new Meter("stress_capacity", "MAX", Math.round(most) + " SU", most <= 0 ? 0f : 1f, Scale.PLAIN));
    }

    @Override
    public Component meteredName() {
        return be.getBlockState().getBlock().getName();
    }

    @Override
    public Collection<BlockPos> signalPoints() {
        return List.of(be.getBlockPos());
    }

    /** Two on one network would count its stress twice. */
    @Override
    public Object kind() {
        return null;
    }
}
