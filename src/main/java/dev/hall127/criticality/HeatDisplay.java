package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import org.joml.Vector3f;

import java.util.List;

/**
 * The Core Heat Display: a full block whose screen shows the reactor core from above as a grid of
 * regions, each coloured by its fuel's temperature, like a control room's core heat distribution
 * board. Displays side by side, facing the same way, make one bigger screen: every block adds two
 * by two regions, up to one per column of the core. Linked to a reactor's computer like a gauge.
 */
public final class HeatDisplay {

    private HeatDisplay() {}

    /** Regions per block, along each side. */
    static final int PER_BLOCK = 2;
    static final int OK = 0, UNLINKED = 1, NO_SIGNAL = 2, NO_COMPUTER = 3;

    // ── Screens made of several blocks ────────────────────────────────────────

    /** The way to the next block of a screen: to the right or down, as the screen is read. */
    static BlockPos step(BlockState state, boolean down) {
        // A desk is the foot of the wall of boards above it
        if (down && state.getBlock() instanceof ControlDesk.DeskBlock) return new BlockPos(0, -1, 0);
        Vector3f v = down ? ReactorGauge.Frame.of(state).down() : ReactorGauge.Frame.of(state).right();
        return new BlockPos(Math.round(v.x), Math.round(v.y), Math.round(v.z));
    }

    static boolean sameScreen(BlockGetter level, BlockPos pos, BlockState state) {
        BlockState other = level.getBlockState(pos);
        // Any face-attached block that builds screens: the same block, mounted the same way
        return other.getBlock() == state.getBlock()
                && other.getValue(FaceAttachedHorizontalDirectionalBlock.FACE) == state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE)
                && other.getValue(FaceAttachedHorizontalDirectionalBlock.FACING) == state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING);
    }

    /**
     * The screen a block belongs to: its top left block, and its size in blocks. The screen is the
     * rectangle running right and down from the top left block, as far as its top row and left
     * column go; blocks past that make screens of their own.
     */
    record Screen(BlockPos origin, int width, int height) {
        static final int MAX = 16;

        static Screen of(BlockGetter level, BlockPos pos, BlockState state) {
            return of(pos, state, p -> sameScreen(level, p, state));
        }

        /** The screen of the blocks that join pos: those the test passes. */
        static Screen of(BlockPos pos, BlockState state, java.util.function.Predicate<BlockPos> joins) {
            BlockPos right = step(state, false), down = step(state, true);
            BlockPos origin = pos;
            // Left as far as it goes, then up, until neither moves
            for (int guard = 0; guard < MAX * 2; guard++) {
                boolean moved = false;
                while (joins.test(origin.subtract(right)) && guard++ < MAX * 2) {
                    origin = origin.subtract(right);
                    moved = true;
                }
                while (joins.test(origin.subtract(down)) && guard++ < MAX * 2) {
                    origin = origin.subtract(down);
                    moved = true;
                }
                if (!moved) break;
            }
            int width = 1, height = 1;
            while (width < MAX && joins.test(origin.offset(right.multiply(width)))) width++;
            while (height < MAX && joins.test(origin.offset(down.multiply(height)))) height++;
            return new Screen(origin, width, height);
        }

        /** Where a block is on this screen, in blocks from the top left, or null if it is not on it. */
        int[] place(BlockState state, BlockPos pos) {
            BlockPos right = step(state, false), down = step(state, true), d = pos.subtract(origin);
            int col = d.getX() * right.getX() + d.getY() * right.getY() + d.getZ() * right.getZ();
            int row = d.getX() * down.getX() + d.getY() * down.getY() + d.getZ() * down.getZ();
            return col < 0 || row < 0 || col >= width || row >= height ? null : new int[]{col, row};
        }

        List<BlockPos> blocks(BlockState state) {
            BlockPos right = step(state, false), down = step(state, true);
            List<BlockPos> list = new java.util.ArrayList<>();
            for (int r = 0; r < height; r++)
                for (int c = 0; c < width; c++) list.add(origin.offset(right.multiply(c)).offset(down.multiply(r)));
            return list;
        }
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class DisplayBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock {
        public static final MapCodec<DisplayBlock> CODEC = simpleCodec(DisplayBlock::new);

        public DisplayBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING);
        }

        /** A full block: it stands on its own and needs nothing to hang on. */
        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return true;
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            super.setPlacedBy(level, pos, state, placer, stack);
            if (level.getBlockEntity(pos) instanceof DisplayBlockEntity display) display.link = DisplayItem.link(stack);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new DisplayBlockEntity(Criticality.HEAT_DISPLAY_BE.get(), pos, state);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            if (level.isClientSide() || type != Criticality.HEAT_DISPLAY_BE.get()) return null;
            return (BlockEntityTicker<T>) (BlockEntityTicker<DisplayBlockEntity>) (l, p, s, be) -> be.tick();
        }
    }

    // ── The block entity ──────────────────────────────────────────────────────

    public static class DisplayBlockEntity extends BlockEntity implements IHaveGoggleInformation {
        BlockPos link;
        // Kept by a screen's top left block, for all of it
        int state = UNLINKED;
        /** Regions across and down, and each one's fuel temperature in °C (-1: no fuel there). */
        int columns, rows;
        int[] temps = new int[0];

        public DisplayBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
            super(type, pos, blockState);
        }

        void tick() {
            if (level == null || level.getGameTime() % 20 != Math.floorMod(worldPosition.hashCode(), 20)) return;
            Screen screen = Screen.of(level, worldPosition, getBlockState());
            if (!screen.origin().equals(worldPosition)) return;
            if (read(screen)) {
                setChanged();
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        /** The link the screen uses: this block's, or any other block's of the screen. */
        private BlockPos screenLink(Screen screen) {
            if (link != null) return link;
            for (BlockPos pos : screen.blocks(getBlockState()))
                if (level.getBlockEntity(pos) instanceof DisplayBlockEntity other && other.link != null) return other.link;
            return null;
        }

        /** Reads the reactor again for the whole screen; true if anything shown changed. */
        boolean read(Screen screen) {
            BlockPos at = screenLink(screen);
            ReactorControllerBlockEntity reactor = at == null || !level.isLoaded(at) ? null : ReactorControllerBlockEntity.around(level, at);
            List<BlockPos> blocks = screen.blocks(getBlockState());
            int newState;
            if (at == null && SignalNetwork.required()) {
                // Not linked: the one reactor its cables reach
                reactor = SignalNetwork.onlyReactor(level, blocks);
                newState = reactor != null && reactor.formed() ? OK
                        : SignalNetwork.reactors(level, blocks).isEmpty() ? NO_SIGNAL : UNLINKED;
            } else newState = at == null ? UNLINKED : reactor == null || !reactor.formed()
                    || !SignalNetwork.reaches(level, blocks, at) ? NO_SIGNAL
                    : !reactor.hasComputer(at) ? NO_COMPUTER : OK;
            int newColumns = 0, newRows = 0;
            int[] newTemps = new int[0];
            if (newState == OK) {
                int nx = reactor.mapWidth, nz = reactor.mapDepth;
                newColumns = Math.min(nx, screen.width() * PER_BLOCK);
                newRows = Math.min(nz, screen.height() * PER_BLOCK);
                newTemps = regions(reactor, newColumns, newRows);
            }
            boolean changed = newState != state || newColumns != columns || newRows != rows || !java.util.Arrays.equals(newTemps, temps);
            state = newState;
            columns = newColumns;
            rows = newRows;
            temps = newTemps;
            return changed;
        }

        /**
         * The average fuel temperature of each region, the core seen from above, north up. Regions
         * are all the same size, in fractions of a column if need be (23 columns over 8 regions is
         * 2.875 each): a column cut by a region's edge counts toward both, by how much of it each
         * holds. Whole columns only would make some regions a column narrower than the rest, and
         * the screen lopsided. A region shows only if at least half of it is inside the vessel, so a
         * round core looks round, and it holds at least half a column of fuel.
         */
        static int[] regions(ReactorControllerBlockEntity reactor, int columns, int rows) {
            int nx = reactor.mapWidth, nz = reactor.mapDepth;
            int[] column = reactor.columnTemperatures();
            int[] out = new int[columns * rows];
            for (int r = 0; r < rows; r++)
                for (int c = 0; c < columns; c++) {
                    double x0 = (double) c * nx / columns, x1 = (double) (c + 1) * nx / columns;
                    double z0 = (double) r * nz / rows, z1 = (double) (r + 1) * nz / rows;
                    double sum = 0, weight = 0, inside = 0;
                    for (int x = (int) Math.floor(x0); x < Math.ceil(x1); x++)
                        for (int z = (int) Math.floor(z0); z < Math.ceil(z1); z++) {
                            int i = x * nz + z;
                            if (i >= reactor.mapKind.length || i >= column.length
                                    || reactor.mapKind[i] == ReactorControllerBlockEntity.MAP_OUTSIDE) continue;
                            double w = (Math.min(x + 1, x1) - Math.max(x, x0)) * (Math.min(z + 1, z1) - Math.max(z, z0));
                            inside += w;
                            if (reactor.mapKind[i] != ReactorControllerBlockEntity.MAP_FUEL) continue;
                            sum += column[i] * w;
                            weight += w;
                        }
                    boolean shown = inside >= (x1 - x0) * (z1 - z0) / 2 && weight >= 0.5;
                    out[r * columns + c] = shown ? (int) Math.round(sum / weight) : -1;
                }
            return out;
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            if (level == null) return false;
            Screen screen = Screen.of(level, worldPosition, getBlockState());
            DisplayBlockEntity origin = level.getBlockEntity(screen.origin()) instanceof DisplayBlockEntity o ? o : this;
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.heat_display.title")));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.heat_display.size",
                    screen.width(), screen.height(), origin.columns, origin.rows).withStyle(ChatFormatting.GRAY)));
            if (origin.state != OK) {
                tooltip.add(Component.literal("    ").append(Component.translatable(problemKey(origin.state)).withStyle(ChatFormatting.RED)));
                return GoggleText.wrap(tooltip);
            }
            int hottest = -1;
            for (int t : origin.temps) hottest = Math.max(hottest, t);
            if (hottest >= 0)
                tooltip.add(Component.literal("    ").append(Component.translatable("criticality.heat_display.hottest", hottest)
                        .withStyle(ChatFormatting.GOLD)));
            return GoggleText.wrap(tooltip);
        }

        static String problemKey(int state) {
            return "criticality.gauge." + switch (state) {
                case NO_SIGNAL -> "no_signal";
                case NO_COMPUTER -> "screen_no_computer";
                default -> "not_linked";
            };
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (link != null) tag.putLong("Link", link.asLong());
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            if (tag.contains("State")) {
                state = tag.getInt("State");
                columns = tag.getInt("Columns");
                rows = tag.getInt("Rows");
                temps = tag.getIntArray("Temps");
            }
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            if (link != null) tag.putLong("Link", link.asLong());
            tag.putInt("State", state);
            tag.putInt("Columns", columns);
            tag.putInt("Rows", rows);
            tag.putIntArray("Temps", temps);
            return tag;
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
            loadAdditional(packet.getTag(), registries);
        }
    }

    // ── The item ──────────────────────────────────────────────────────────────

    /** Sneak-right-click a Reactor Computer to link it, then place it; displays next to it join its screen. */
    public static class DisplayItem extends BlockItem {
        public DisplayItem(Block block, Properties properties) {
            super(block, properties);
        }

        static BlockPos link(ItemStack stack) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            return tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            Player player = context.getPlayer();
            BlockPos pos = context.getClickedPos();
            if (player == null || !player.isShiftKeyDown() || !(level.getBlockState(pos).getBlock() instanceof ReactorComputerBlock))
                return super.useOn(context);
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (ReactorControllerBlockEntity.around(level, pos) == null) {
                player.displayClientMessage(Component.translatable("criticality.gauge.no_reactor").withStyle(ChatFormatting.RED), true);
                return InteractionResult.FAIL;
            }
            CustomData.update(DataComponents.CUSTOM_DATA, context.getItemInHand(), tag -> tag.putLong("Link", pos.asLong()));
            player.displayClientMessage(Component.translatable("criticality.gauge.linked"), true);
            level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, 1.6f);
            return InteractionResult.SUCCESS;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            BlockPos link = link(stack);
            tooltip.add(link == null
                    ? Component.translatable("criticality.gauge.unlinked").withStyle(ChatFormatting.GOLD)
                    : Component.translatable("criticality.gauge.linked_at", link.getX(), link.getY(), link.getZ())
                            .withStyle(ChatFormatting.GREEN));
        }
    }
}
