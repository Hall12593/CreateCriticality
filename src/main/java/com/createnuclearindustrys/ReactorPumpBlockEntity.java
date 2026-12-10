package com.createnuclearindustrys;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** The controller reads the pump's speed; the pump itself only takes rotation. */
public class ReactorPumpBlockEntity extends KineticBlockEntity {

    public ReactorPumpBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Share of full flow, from 0 at rest to 1 at 256 RPM. */
    float flow() {
        return Math.min(1f, Math.abs(getSpeed()) / 256f);
    }
}
