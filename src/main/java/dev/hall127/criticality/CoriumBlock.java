package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;

/** Radioactive molten core. Burns like lava and boils off water, see Corium. */
public class CoriumBlock extends LiquidBlock {

    public CoriumBlock(FlowingFluid fluid, Properties properties) {
        super(fluid, properties);
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (level instanceof ServerLevel serverLevel) {
            RadiationManager.get(serverLevel).addCorium(pos);
            level.scheduleTick(pos, this, 2);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        level.scheduleTick(pos, this, 2);
    }

    // Water must not simply overwrite it
    @Override
    protected boolean canBeReplaced(BlockState state, Fluid fluid) {
        return false;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        boolean wet = false;
        for (Direction dir : Direction.values()) {
            BlockPos side = pos.relative(dir);
            if (!level.isLoaded(side)) continue;
            BlockState other = level.getBlockState(side);
            if (!(other.getBlock() instanceof LiquidBlock) || !other.getFluidState().is(FluidTags.WATER)) continue;
            level.setBlock(side, Blocks.AIR.defaultBlockState(), 3);
            wet = true;
        }
        if (wet) Corium.waterContact(level, pos, state.getFluidState().isSource());
    }

    /*
     * Decay heat keeps corium molten a long time, but left alone a source does set: on average after
     * a few days, the edges of a pool first, since corium all round keeps the middle hot.
     */
    private static final int COOLING_CHANCE = 50;

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return state.getFluidState().isSource();
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getFluidState().isSource()) return;
        for (int i = 0; i < 4; i++) Contamination.settleNear(level, pos, 3, 20f, 400f);
        int hot = 0;
        for (Direction dir : Direction.values())
            if (level.getBlockState(pos.relative(dir)).getBlock() instanceof CoriumBlock) hot++;
        if (random.nextInt(COOLING_CHANCE * (1 + hot)) != 0) return;
        level.setBlock(pos, Criticality.SOLID_CORIUM.get().defaultBlockState(), 3);
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.4f, 0.5f);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        entity.lavaHurt();
    }
}
