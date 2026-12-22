package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Rust-brown leaves of a tree that radiation killed. They hang on until something breaks them. */
public class DeadLeavesBlock extends LeavesBlock {
    /** Colour laid over the grey leaf texture. */
    static final int COLOR = 0x9A5226;

    public DeadLeavesBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(PERSISTENT, true));
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        return 60;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        return 30;
    }
}
