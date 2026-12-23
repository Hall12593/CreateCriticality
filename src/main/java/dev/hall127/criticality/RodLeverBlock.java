package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Three-position lever: right-click moves it up a step, sneak + right-click down a step.
 * Right-click with a wrench to choose frequencies.
 */
public class RodLeverBlock extends FaceAttachedHorizontalDirectionalBlock implements IBE<RodLeverBlockEntity> {

    /** 0 down, 1 stop, 2 up. */
    public static final IntegerProperty POSITION = IntegerProperty.create("position", 0, 2);
    public static final MapCodec<RodLeverBlock> CODEC = simpleCodec(RodLeverBlock::new);

    public RodLeverBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(POSITION, 1));
    }

    @Override
    protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACE, FACING, POSITION);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACE)) {
            case FLOOR -> Block.box(3, 0, 3, 13, 8, 13);
            case CEILING -> Block.box(3, 8, 3, 13, 16, 13);
            case WALL -> switch (state.getValue(FACING)) {
                case NORTH -> Block.box(3, 3, 8, 13, 13, 16);
                case SOUTH -> Block.box(3, 3, 0, 13, 13, 8);
                case WEST -> Block.box(8, 3, 3, 16, 13, 13);
                default -> Block.box(0, 3, 3, 8, 13, 13);
            };
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!AllItems.WRENCH.isIn(stack))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide())
            withBlockEntityDo(level, pos, be -> FrequencyMenu.open(player, pos, be.links));
        return ItemInteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        int next = Math.max(0, Math.min(2, state.getValue(POSITION) + (player.isShiftKeyDown() ? -1 : 1)));
        if (next != state.getValue(POSITION) && !level.isClientSide()) {
            level.setBlock(pos, state.setValue(POSITION, next), 3);
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, 0.5f + next * 0.15f);
            withBlockEntityDo(level, pos, be -> {
                be.links.transmit();
                LogRecorder.lever(level, java.util.List.of(pos), player, be.links, state.getValue(POSITION), next);
            });
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<RodLeverBlockEntity> getBlockEntityClass() {
        return RodLeverBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends RodLeverBlockEntity> getBlockEntityType() {
        return Criticality.ROD_LEVER_BE.get();
    }
}
