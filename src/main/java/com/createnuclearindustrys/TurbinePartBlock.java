package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A rotor or stator blade block of a big turbine. While the turbine is formed its bearing hides
 * the blocks and draws the real rotor in their place, turning; the blocks come back when it is not.
 */
public class TurbinePartBlock extends Block {

    /** Set by the bearing of a formed turbine: the block is not drawn. */
    public static final BooleanProperty HIDDEN = BooleanProperty.create("hidden");
    /** Blade tiers: steel, machined, precision. */
    static final int STEEL = 0, MACHINED = 1, PRECISION = 2;
    static final String[] TIER_NAMES = {"steel", "machined", "precision"};

    /** A rotor blade, which turns; else a stator blade, which stands still. */
    final boolean rotor;
    final int tier;

    public TurbinePartBlock(Properties properties, boolean rotor, int tier) {
        super(properties);
        this.rotor = rotor;
        this.tier = tier;
        registerDefaultState(defaultBlockState().setValue(HIDDEN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HIDDEN);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(HIDDEN) ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(HIDDEN) ? Shapes.empty() : super.getOcclusionShape(state, level, pos);
    }

    static boolean hideable(BlockState state) {
        return state.hasProperty(HIDDEN) && (state.getBlock() instanceof TurbinePartBlock || state.getBlock() instanceof Shaft);
    }

    /** The rotor shaft: hidden the same way, as the bearing draws it turning. */
    public static class Shaft extends RotatedPillarBlock {

        public Shaft(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(HIDDEN, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(HIDDEN);
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return state.getValue(HIDDEN) ? RenderShape.INVISIBLE : RenderShape.MODEL;
        }

        @Override
        protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
            return state.getValue(HIDDEN) ? Shapes.empty() : super.getOcclusionShape(state, level, pos);
        }
    }
}
