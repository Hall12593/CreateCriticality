package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.neoforged.neoforge.capabilities.Capabilities;

/**
 * A wide steel pipe for the plant's big flows. It has no pump of its own: the blocks that make a
 * fluid push it through, into anything on the network that takes it: a High-Flow Reactor Port
 * under pressure, or an Industrial Pump. It joins other industrial pipes and any block that holds fluid.
 *
 * <p>It can be painted with a dye, as real plants mark each line by what it carries. Pipes of two
 * different colours (or painted and bare) do not join, so lines can run side by side; an Industrial
 * Pipe Joiner joins any two.</p>
 */
public class IndustrialPipeBlock extends PipeBlock {

    public static final MapCodec<IndustrialPipeBlock> CODEC = simpleCodec(IndustrialPipeBlock::new);

    /** The paint on a pipe: bare, or one of the dye colours. */
    public enum Paint implements StringRepresentable {
        NONE(null), WHITE(DyeColor.WHITE), ORANGE(DyeColor.ORANGE), MAGENTA(DyeColor.MAGENTA),
        LIGHT_BLUE(DyeColor.LIGHT_BLUE), YELLOW(DyeColor.YELLOW), LIME(DyeColor.LIME), PINK(DyeColor.PINK),
        GRAY(DyeColor.GRAY), LIGHT_GRAY(DyeColor.LIGHT_GRAY), CYAN(DyeColor.CYAN), PURPLE(DyeColor.PURPLE),
        BLUE(DyeColor.BLUE), BROWN(DyeColor.BROWN), GREEN(DyeColor.GREEN), RED(DyeColor.RED), BLACK(DyeColor.BLACK);

        final DyeColor dye;

        Paint(DyeColor dye) {
            this.dye = dye;
        }

        static Paint of(DyeColor dye) {
            for (Paint p : values()) if (p.dye == dye) return p;
            return NONE;
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final EnumProperty<Paint> PAINT = EnumProperty.create("paint", Paint.class);

    /** The most pipes a Paint Roller does in one go. */
    static final int ROLLER_REACH = 128;

    public IndustrialPipeBlock(Properties properties) {
        super(0.3125f, properties);
        BlockState state = stateDefinition.any().setValue(PAINT, Paint.NONE);
        for (Direction d : Direction.values()) state = state.setValue(PROPERTY_BY_DIRECTION.get(d), false);
        registerDefaultState(state);
    }

    @Override
    protected MapCodec<? extends PipeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN, PAINT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState();
        for (Direction d : Direction.values())
            state = state.setValue(PROPERTY_BY_DIRECTION.get(d), connects(context.getLevel(), context.getClickedPos(), state, d));
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbour, LevelAccessor level,
                                     BlockPos pos, BlockPos neighbourPos) {
        return state.setValue(PROPERTY_BY_DIRECTION.get(direction), connects(level, pos, state, direction));
    }

    static boolean connects(BlockGetter level, BlockPos pos, Direction direction) {
        return connects(level, pos, level.getBlockState(pos), direction);
    }

    /** Whether two pipes join: the same paint, or either one a joiner. */
    static boolean joins(BlockState a, BlockState b) {
        if (!(a.getBlock() instanceof IndustrialPipeBlock) || !(b.getBlock() instanceof IndustrialPipeBlock)) return false;
        if (a.getBlock() instanceof PipeJoinerBlock || b.getBlock() instanceof PipeJoinerBlock) return true;
        return a.getValue(PAINT) == b.getValue(PAINT);
    }

    /** Whether the pipe in {@code self}, at pos, joins what lies that way. */
    static boolean connects(BlockGetter level, BlockPos pos, BlockState self, Direction direction) {
        BlockPos other = pos.relative(direction);
        BlockState state = level.getBlockState(other);
        if (state.getBlock() instanceof IndustrialPipeBlock)
            return !(self.getBlock() instanceof IndustrialPipeBlock) || joins(self, state);
        // A pump takes pipes at its front and back only
        if (state.getBlock() instanceof IndustrialPumpBlock)
            return state.getValue(IndustrialPumpBlock.FACING).getAxis() == direction.getAxis();
        // A big pump's nozzle takes a pipe on its open face only
        if (state.getBlock() instanceof LargePump.NozzleBlock)
            return state.getValue(LargePump.NozzleBlock.FACING) == direction.getOpposite();
        if (state.getBlock() instanceof NitrogenGenerator.GeneratorBlock)
            return state.getValue(NitrogenGenerator.GeneratorBlock.HORIZONTAL_FACING) == direction.getOpposite();
        // A valve takes pipes at its two ends only
        if (state.getBlock() instanceof IndustrialValve.ValveBlock)
            return state.getValue(IndustrialValve.AXIS) == direction.getAxis();
        if (state.getBlock() instanceof CheckValve.CheckBlock)
            return state.getValue(CheckValve.CheckBlock.FACING).getAxis() == direction.getAxis();
        return level instanceof Level l && l.getCapability(Capabilities.FluidHandler.BLOCK, other, direction.getOpposite()) != null;
    }

    /** The pipe at pos with the given paint, its arms worked out again for it. */
    static BlockState painted(Level level, BlockPos pos, BlockState state, Paint paint) {
        BlockState next = state.setValue(PAINT, paint);
        for (Direction d : Direction.values())
            next = next.setValue(PROPERTY_BY_DIRECTION.get(d), connects(level, pos, next, d));
        return next;
    }

    /** Paints the pipes at these positions and joins or parts them from their neighbours as their paint now says. */
    static void paint(Level level, java.util.List<BlockPos> pipes, Paint paint) {
        for (BlockPos p : pipes) {
            BlockState state = level.getBlockState(p);
            if (state.getBlock() instanceof IndustrialPipeBlock && !(state.getBlock() instanceof PipeJoinerBlock))
                level.setBlock(p, state.setValue(PAINT, paint), Block.UPDATE_CLIENTS);
        }
        // Arms only once every pipe has its new paint, so a line half painted never parts from itself
        java.util.Set<BlockPos> touched = new java.util.HashSet<>();
        for (BlockPos p : pipes) {
            touched.add(p);
            for (Direction d : Direction.values()) touched.add(p.relative(d));
        }
        for (BlockPos p : touched) {
            BlockState state = level.getBlockState(p);
            if (!(state.getBlock() instanceof IndustrialPipeBlock)) continue;
            BlockState next = painted(level, p, state, state.getValue(PAINT));
            if (next != state) level.setBlock(p, next, Block.UPDATE_ALL);
        }
        IndustrialPipes.changed();
    }

    /**
     * The line of pipes from pos, joined to one another, as far as a roller reaches: in order of how
     * far along the line they lie.
     */
    static java.util.List<BlockPos> line(Level level, BlockPos from, int reach) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        seen.add(from);
        queue.add(from);
        while (!queue.isEmpty() && out.size() < reach) {
            BlockPos p = queue.poll();
            BlockState state = level.getBlockState(p);
            if (!(state.getBlock() instanceof IndustrialPipeBlock) || state.getBlock() instanceof PipeJoinerBlock) continue;
            out.add(p);
            for (Direction d : Direction.values()) {
                BlockPos next = p.relative(d);
                if (state.getValue(PROPERTY_BY_DIRECTION.get(d)) && level.isLoaded(next) && seen.add(next)) queue.add(next);
            }
        }
        return out;
    }

    /** A block a valve or pump lines up with: a pipe, a valve or a pump. */
    static boolean pipeLike(BlockState state) {
        return state.getBlock() instanceof IndustrialPipeBlock || state.getBlock() instanceof IndustrialValve.ValveBlock
                || state.getBlock() instanceof IndustrialPumpBlock || state.getBlock() instanceof CheckValve.CheckBlock
                || state.getBlock() instanceof SteamDump.DumpBlock;
    }

    /**
     * The axis a valve or pump goes in when placed: in line with the pipe clicked; else with the
     * pipes next to it, the one nearest the way the player looks first; else the way they look.
     */
    static Direction.Axis placementAxis(net.minecraft.world.item.context.BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction clicked = context.getClickedFace();
        if (!context.replacingClickedOnBlock() && pipeLike(level.getBlockState(pos.relative(clicked.getOpposite()))))
            return clicked.getAxis();
        Direction.Axis best = null;
        for (Direction look : context.getNearestLookingDirections()) {
            if (pipeLike(level.getBlockState(pos.relative(look))) || pipeLike(level.getBlockState(pos.relative(look.getOpposite())))) {
                best = look.getAxis();
                break;
            }
        }
        return best != null ? best : context.getNearestLookingDirection().getAxis();
    }

    static boolean isWaterBottle(ItemStack stack) {
        return stack.is(Items.POTION) && stack.has(DataComponents.POTION_CONTENTS)
                && stack.get(DataComponents.POTION_CONTENTS).is(Potions.WATER);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (state.getBlock() instanceof PipeJoinerBlock) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        // A roller in the other hand does the painting, the whole line, with this dye
        InteractionHand other = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (player.getItemInHand(other).getItem() instanceof PaintRollerItem)
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        Paint paint;
        if (stack.getItem() instanceof DyeItem dye) paint = Paint.of(dye.getDyeColor());
        else if (isWaterBottle(stack)) paint = Paint.NONE;
        else return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (state.getValue(PAINT) == paint) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide()) {
            paint(level, java.util.List.of(pos), paint);
            level.playSound(null, pos, paint == Paint.NONE ? SoundEvents.BOTTLE_EMPTY : SoundEvents.DYE_USE,
                    SoundSource.BLOCKS, 1f, 1f);
            if (!player.getAbilities().instabuild) {
                if (paint == Paint.NONE) player.setItemInHand(hand, net.minecraft.world.item.ItemUtils.createFilledResult(
                        stack, player, new ItemStack(Items.GLASS_BOTTLE)));
                else stack.shrink(1);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        IndustrialPipes.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        super.onRemove(state, level, pos, newState, moving);
        IndustrialPipes.changed();
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
