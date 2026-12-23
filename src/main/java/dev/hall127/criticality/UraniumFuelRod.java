package dev.hall127.criticality;

import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.jetbrains.annotations.Nullable;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class UraniumFuelRod extends Block implements SimpleWaterloggedBlock, IBE<FuelRodBlockEntity> {
    public static final IntegerProperty HEAT_LEVEL = IntegerProperty.create("heat_level", 0, 15);
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    /** Past its rated life: the burnt-out look. The burnup itself is on the block entity. */
    public static final BooleanProperty SPENT = BooleanProperty.create("spent");
    /** MOX fuel: the same rod with plutonium in its pellets. */
    public static final BooleanProperty MOX = BooleanProperty.create("mox");
    private static final VoxelShape SHAPE = Block.box(4, 0, 4, 12, 16, 12);

    public UraniumFuelRod(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(HEAT_LEVEL, 0).setValue(WATERLOGGED, false).setValue(SPENT, false).setValue(MOX, false));
    }

    /** Glows with heat; a submerged hot rod lights the pool more, backing up the Cherenkov glow. */
    public static int lightLevel(BlockState state) {
        int heat = state.getValue(HEAT_LEVEL);
        return state.getValue(WATERLOGGED) && heat > 0 ? Math.min(15, heat + 5) : heat;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HEAT_LEVEL, WATERLOGGED, SPENT, MOX);
    }

    /**
     * Waterlogging. Create's contraptions leave the water behind when they pick this block up,
     * and recompute waterlogging from wherever the block lands, so a rod hauled out of a
     * reactor pool by a pulley does not carry water up with it.
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        boolean inWater = context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER;
        return defaultBlockState().setValue(WATERLOGGED, inWater);
    }

    /** A rod placed from an item takes the item's history: show it spent if it is. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        // A spent rod with no history (from the creative tab) counts as just spent
        withBlockEntityDo(level, pos, be -> be.fromItem(stack));
    }

    /** The item a rod in this state comes out as. */
    static ItemStack itemFor(BlockState state) {
        return new ItemStack(state.getValue(SPENT) ? Criticality.SPENT_FUEL_ROD.get()
                : state.getValue(MOX) ? Criticality.MOX_FUEL_ROD_ITEM.get() : Criticality.URANIUM_FUEL_ROD_ITEM.get());
    }

    /** How a rod item looks drawn as a block: spent unless it is a fresh rod, MOX if it is MOX. */
    static BlockState lookOf(ItemStack stack) {
        boolean fresh = stack.is(Criticality.URANIUM_FUEL_ROD_ITEM.get()) || stack.is(Criticality.MOX_FUEL_ROD_ITEM.get());
        FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
        boolean mox = stack.is(Criticality.MOX_FUEL_ROD_ITEM.get()) || fuel != null && fuel.mox();
        return Criticality.URANIUM_FUEL_ROD.get().defaultBlockState().setValue(SPENT, !fresh).setValue(MOX, mox);
    }

    /** Picking a rod keeps its history, so a spent one is not passed off as fresh. */
    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        ItemStack stack = itemFor(state);
        if (level.getBlockEntity(pos) instanceof FuelRodBlockEntity rod && rod.grade != Enrichment.LOWEST)
            stack.set(Criticality.FUEL.get(), state.getValue(SPENT) ? rod.fuel() : FuelRodBlockEntity.Fuel.fresh(rod.grade));
        return stack;
    }

    @Override
    public Class<FuelRodBlockEntity> getBlockEntityClass() {
        return FuelRodBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends FuelRodBlockEntity> getBlockEntityType() {
        return Criticality.FUEL_ROD_BE.get();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED))
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    /**
     * Fires whenever a rod appears here by any means — pistons, Create contraptions,
     * falling blocks, /setblock — so a moved rod keeps radiating from its new position.
     */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        // Heat-level updates also re-set this block; only react when a rod newly arrives
        if (oldState.is(this) || !(level instanceof ServerLevel serverLevel)) return;
        RadiationManager.get(serverLevel).registerMovedRod(serverLevel, pos, state.getValue(HEAT_LEVEL));
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
