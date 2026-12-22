package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.BlockItemStateProperties;

/**
 * Cooled corium: stops flowing, stays radioactive. Its age counts the times its radiation has halved,
 * ten of them over the rated life of a fuel rod, which leaves a thousandth. RadiationManager keeps
 * when the next one is due, also while its chunk is away.
 */
public class SolidCoriumBlock extends Block {
    static final int OLDEST = 10;
    static final IntegerProperty AGE = IntegerProperty.create("age", 0, OLDEST);

    public SolidCoriumBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AGE, 0));
    }

    /** Ticks in which its radiation halves. */
    static long halfLife() {
        return Math.max(20L, Config.FUEL_LIFE_DAYS.get() * 24000L / OLDEST);
    }

    /** What is left of its radiation, 1 when fresh. */
    static float strength(BlockState state) {
        return (float) Math.pow(0.5, state.getValue(AGE));
    }

    static float strength(ItemStack stack) {
        Integer age = stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY).get(AGE);
        return age == null ? 1f : (float) Math.pow(0.5, age);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AGE);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (level instanceof ServerLevel serverLevel && !oldState.is(this)) RadiationManager.get(serverLevel).addCorium(pos);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        state = RadiationManager.get(level).ageCorium(level, pos, state);
        float strength = strength(state);
        Contamination.settleNear(level, pos, 2, 5f * strength, 200f * strength);
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        ItemStack stack = super.getCloneItemStack(level, pos, state);
        if (state.getValue(AGE) > 0) stack.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(AGE, state));
        return stack;
    }
}
