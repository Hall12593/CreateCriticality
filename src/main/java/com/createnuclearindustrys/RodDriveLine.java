package com.createnuclearindustrys;

import com.simibubi.create.AllBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * What a control rod drive leaves hanging when its rods stand still: the drive line (a lead
 * screw) and, at its foot, the gripper latched onto the top rod. They stand in for Create's
 * rope and pulley magnet, which the drive's pulley code still uses while the rods move.
 */
public class RodDriveLine extends Block implements SimpleWaterloggedBlock {

    private static final VoxelShape LINE = box(6, 0, 6, 10, 16, 10);
    private static final VoxelShape GRIPPER = box(3, 0, 3, 13, 16, 13);

    private final boolean gripper;

    public RodDriveLine(Properties properties, boolean gripper) {
        super(properties);
        this.gripper = gripper;
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, false));
    }

    static boolean isLine(BlockState state) {
        return state.getBlock() instanceof RodDriveLine;
    }

    /** Create's rope or magnet, or ours. */
    static boolean isAny(BlockState state) {
        return isLine(state) || AllBlocks.ROPE.has(state) || AllBlocks.PULLEY_MAGNET.has(state);
    }

    /** The same piece as ours (to Create false) or as Create's, keeping its water. */
    static BlockState swap(BlockState state, boolean toCreate) {
        boolean water = state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED);
        boolean foot = AllBlocks.PULLEY_MAGNET.has(state) || state.getBlock() instanceof RodDriveLine l && l.gripper;
        BlockState to = toCreate
                ? (foot ? AllBlocks.PULLEY_MAGNET : AllBlocks.ROPE).getDefaultState()
                : (foot ? CreateNuclearIndustrys.ROD_GRIPPER : CreateNuclearIndustrys.ROD_DRIVE_LINE).get().defaultBlockState();
        return to.setValue(BlockStateProperties.WATERLOGGED, water);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return gripper ? GRIPPER : LINE;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public PushReaction getPistonPushReaction(BlockState state) {
        return PushReaction.BLOCK;
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(CreateNuclearIndustrys.CONTROL_ROD_DRIVE.get());
    }

    /** Cut the line and the drive lets go of its rods, as with Create's rope. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        boolean waterOnly = newState.getBlock() == state.getBlock();
        if (!isMoving && !waterOnly && !level.isClientSide()) {
            if (level.getBlockEntity(pos.above()) instanceof ControlRodDriveBlockEntity drive) drive.lineBroken();
            if (isLine(level.getBlockState(pos.above()))) level.destroyBlock(pos.above(), false);
            if (isLine(level.getBlockState(pos.below()))) level.destroyBlock(pos.below(), false);
        }
        super.onRemove(state, level, pos, newState, isMoving);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(BlockStateProperties.WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.WATERLOGGED);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbour, LevelAccessor level,
                                     BlockPos pos, BlockPos neighbourPos) {
        if (state.getValue(BlockStateProperties.WATERLOGGED))
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return state;
    }
}
