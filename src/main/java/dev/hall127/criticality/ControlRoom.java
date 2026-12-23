package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hardwired control-room equipment on the signal network: the SCRAM button, the switch panel
 * and the computer terminal. Each acts on the one reactor its cables reach.
 */
public final class ControlRoom {

    private ControlRoom() {}

    public static final BooleanProperty PRESSED = BooleanProperty.create("pressed");
    public static final BooleanProperty COVER_OPEN = BooleanProperty.create("cover_open");
    public static final BooleanProperty OPEN = BooleanProperty.create("open");

    /** The reactor a control at pos acts on: the one its cables reach (or, with cables not required, the nearest). */
    static ReactorControllerBlockEntity reactor(Level level, BlockPos pos) {
        return reactor(level, List.of(pos));
    }

    /** The reactor a control that cables may come to at any of these blocks acts on. */
    static ReactorControllerBlockEntity reactor(Level level, List<BlockPos> from) {
        if (from.isEmpty()) return null;
        if (SignalNetwork.required()) return SignalNetwork.onlyReactor(level, from);
        return ReactorControllerBlockEntity.nearest(level, from.getFirst(), 128);
    }

    /** Whether a stack is a wrench: Create's, or any in the common wrench tag. */
    static boolean isWrench(net.minecraft.world.item.ItemStack stack) {
        return com.simibubi.create.AllItems.WRENCH.isIn(stack) || stack.is(net.neoforged.neoforge.common.Tags.Items.TOOLS_WRENCH);
    }

    /** Why a control at pos has no reactor, for the player. */
    static Component noReactor(Level level, BlockPos pos) {
        return noReactor(level, List.of(pos));
    }

    static Component noReactor(Level level, List<BlockPos> from) {
        boolean many = SignalNetwork.required() && SignalNetwork.reactors(level, from).size() > 1;
        return Component.translatable(many ? "criticality.control.many_reactors" : "criticality.control.no_reactor")
                .withStyle(ChatFormatting.RED);
    }

    // ── Where things are on a face-attached control ──────────────────────────

    /** Local pixel coordinates on the face (from its centre, x right, y down, z out of the mount) of a hit. */
    static float[] local(BlockState state, BlockPos pos, Vec3 hit) {
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        Vector3f p = new Vector3f((float) (hit.x - pos.getX() - 0.5), (float) (hit.y - pos.getY() - 0.5), (float) (hit.z - pos.getZ() - 0.5));
        return new float[]{p.dot(f.right()) * 16f, p.dot(f.down()) * 16f};
    }

    private static final Map<String, VoxelShape> SHAPES = new ConcurrentHashMap<>();

    /** A box given in face pixels (x, y from the centre, z out of the mount) as a shape for this state. */
    static VoxelShape faceBox(BlockState state, float x0, float y0, float x1, float y1, float depth) {
        String key = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE) + "/"
                + state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING) + "/" + x0 + "," + y0 + "," + x1 + "," + y1 + "," + depth;
        return SHAPES.computeIfAbsent(key, k -> {
            ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
            double[] min = {1, 1, 1}, max = {0, 0, 0};
            for (float x : new float[]{x0, x1}) for (float y : new float[]{y0, y1}) for (float z : new float[]{0, depth}) {
                Vector3f p = new Vector3f(0.5f, 0.5f, 0.5f)
                        .add(new Vector3f(f.right()).mul(x / 16f)).add(new Vector3f(f.down()).mul(y / 16f))
                        .add(new Vector3f(f.normal()).mul(z / 16f - 0.5f));
                double[] c = {p.x, p.y, p.z};
                for (int i = 0; i < 3; i++) {
                    min[i] = Math.min(min[i], c[i]);
                    max[i] = Math.max(max[i], c[i]);
                }
            }
            return Shapes.box(min[0], min[1], min[2], max[0], max[1], max[2]);
        });
    }

    // ── What a control shows: the reactor it reaches, kept in step every half second ──

    public static class LinkedBlockEntity extends BlockEntity {
        boolean reached, computer, scram, autoControl, autoScram;
        int mode;

        /**
         * Set when it lies over the face of a desk or board instead of standing as a block: the blocks
         * whose cables it reaches its reactor by, and what to do when what it shows changed.
         */
        List<BlockPos> from;
        Runnable onChanged;

        public LinkedBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        /** The blocks whose cables it reaches its reactor by. */
        List<BlockPos> from() {
            return from != null ? from : List.of(worldPosition);
        }

        void tick() {
            if (level == null || level.isClientSide() || level.getGameTime() % 10 != Math.floorMod(worldPosition.hashCode(), 10)) return;
            tickNow();
        }

        /** Reads the reactor now, as every half second. */
        void tickNow() {
            if (level == null || level.isClientSide()) return;
            ReactorControllerBlockEntity r = reactor(level, from());
            boolean nReached = r != null, nComputer = r != null && r.computers > 0, nScram = r != null && !r.scram.isEmpty();
            boolean nAuto = r != null && r.autoControl, nAutoScram = r != null && r.autoScram;
            int nMode = r == null ? 0 : r.mode;
            if (nReached != reached || nComputer != computer || nScram != scram || nAuto != autoControl
                    || nAutoScram != autoScram || nMode != mode) {
                reached = nReached;
                computer = nComputer;
                scram = nScram;
                autoControl = nAuto;
                autoScram = nAutoScram;
                mode = nMode;
                changed();
            }
        }

        /** Called after the shown state changed, on the server. */
        void changed() {
            if (onChanged != null) {
                onChanged.run();
                return;
            }
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            tag.putBoolean("Reached", reached);
            tag.putBoolean("Computer", computer);
            tag.putBoolean("Scram", scram);
            tag.putBoolean("Auto", autoControl);
            tag.putBoolean("AutoScram", autoScram);
            tag.putInt("Mode", mode);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            reached = tag.getBoolean("Reached");
            computer = tag.getBoolean("Computer");
            scram = tag.getBoolean("Scram");
            autoControl = tag.getBoolean("Auto");
            autoScram = tag.getBoolean("AutoScram");
            mode = tag.getInt("Mode");
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void onDataPacket(net.minecraft.network.Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
            handleUpdateTag(packet.getTag(), registries);
        }
    }

    /** A face-attached control with a LinkedBlockEntity. */
    abstract static class LinkedBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock {
        LinkedBlock(Properties properties) {
            super(properties);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return (l, p, s, be) -> {
                if (be instanceof LinkedBlockEntity linked) linked.tick();
            };
        }
    }

    // ── The SCRAM button ──────────────────────────────────────────────────────

    /**
     * The big red button under a hinged cover. Sneak-right-click lifts or lowers the cover; with
     * it up, a right-click trips a SCRAM that stands until it is reset on the computer or a
     * switch panel. It glows while a SCRAM stands.
     */
    public static class ScramButtonBlock extends LinkedBlock {
        public static final MapCodec<ScramButtonBlock> CODEC = simpleCodec(ScramButtonBlock::new);

        public ScramButtonBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(PRESSED, false).setValue(COVER_OPEN, false));
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING, PRESSED, COVER_OPEN);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return faceBox(state, -3.5f, -4, 3.5f, 4, 4);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new LinkedBlockEntity(Criticality.SCRAM_BUTTON_BE.get(), pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player.isShiftKeyDown()) {
                boolean open = !state.getValue(COVER_OPEN);
                if (!level.isClientSide()) {
                    level.setBlock(pos, state.setValue(COVER_OPEN, open), Block.UPDATE_ALL);
                    level.playSound(null, pos, open ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE,
                            SoundSource.BLOCKS, 0.6f, 1.4f);
                }
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            if (!state.getValue(COVER_OPEN)) {
                if (!level.isClientSide()) player.displayClientMessage(Component.translatable("criticality.scram_button.covered")
                        .withStyle(ChatFormatting.GOLD), true);
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            if (state.getValue(PRESSED)) return InteractionResult.SUCCESS;
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            level.setBlock(pos, state.setValue(PRESSED, true), Block.UPDATE_ALL);
            level.scheduleTick(pos, this, 20);
            level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 1f, 0.6f);
            ReactorControllerBlockEntity reactor = reactor(level, pos);
            if (reactor == null) {
                player.displayClientMessage(noReactor(level, pos), true);
                return InteractionResult.SUCCESS;
            }
            LogRecorder.action(level, List.of(pos), player, getName(), null, Component.translatable("criticality.log.pressed"), null);
            reactor.manualScram();
            player.displayClientMessage(Component.translatable("criticality.scram_button.pressed")
                    .withStyle(ChatFormatting.RED, ChatFormatting.BOLD), true);
            if (level.getBlockEntity(pos) instanceof LinkedBlockEntity be) be.tick();
            return InteractionResult.SUCCESS;
        }

        @Override
        protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            if (state.getValue(PRESSED)) {
                level.setBlock(pos, state.setValue(PRESSED, false), Block.UPDATE_ALL);
                level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_OFF, SoundSource.BLOCKS, 1f, 0.5f);
            }
        }
    }

    /**
     * The SCRAM Button's item: placed on a wall or floor it is a button of its own; put into a free
     * quarter of a Mimic Board, a Control Desk or a control panel, it goes in there like the other controls.
     */
    public static class ScramItem extends net.minecraft.world.item.BlockItem {
        public ScramItem(Block block, Properties properties) {
            super(block, properties);
        }

        @Override
        public InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
            InteractionResult into = PanelControls.ControlItem.into(context, PanelControls.Kind.SCRAM);
            return into != null ? into : super.useOn(context);
        }
    }

    // ── The switch panel ──────────────────────────────────────────────────────

    /** The buttons of a Mode Panel, then the toggles of a Switch Panel, each three in a row, as computer actions. */
    enum Switch {
        SHUTDOWN, STARTUP, RUNNING, AUTO_RODS, AUTO_SCRAM, RESET;

        String key() {
            return "criticality.switch_panel." + name().toLowerCase(java.util.Locale.ROOT);
        }

        /** Whether the switch stands up. */
        boolean on(LinkedBlockEntity be) {
            return switch (this) {
                case SHUTDOWN -> be.mode == ReactorControllerBlockEntity.MODE_SHUTDOWN;
                case STARTUP -> be.mode == ReactorControllerBlockEntity.MODE_STARTUP;
                case RUNNING -> be.mode == ReactorControllerBlockEntity.MODE_RUNNING;
                case AUTO_RODS -> be.autoControl;
                case AUTO_SCRAM -> be.autoScram;
                case RESET -> false;
            };
        }

        /** The lamp's colour when lit, and whether it is. */
        int lamp() {
            return switch (this) {
                case SHUTDOWN -> 0xFF8FBDEB;
                case STARTUP -> 0xFFF0D060;
                case RUNNING -> 0xFF5CFF4A;
                case AUTO_RODS, AUTO_SCRAM -> 0xFFFFAA00;
                case RESET -> 0xFFFF3A2A;
            };
        }

        boolean lit(LinkedBlockEntity be) {
            return be.reached && (this == RESET ? be.scram : on(be));
        }

        int action() {
            return switch (this) {
                case SHUTDOWN -> ReactorControllerBlockEntity.MODE_SHUTDOWN;
                case STARTUP -> ReactorControllerBlockEntity.MODE_STARTUP;
                case RUNNING -> ReactorControllerBlockEntity.MODE_RUNNING;
                case AUTO_RODS -> 10;
                case AUTO_SCRAM -> 11;
                case RESET -> 30;
            };
        }

        static final float CELL = 16f / 3f;

        /** The button (modes) or toggle under face pixel (x, y), or null off the panel. */
        static Switch at(float x, float y, boolean modes) {
            if (Math.abs(x) > 8f || Math.abs(y) > 4.5f) return null;
            int column = x < -CELL / 2 ? 0 : x < CELL / 2 ? 1 : 2;
            return values()[(modes ? 0 : 3) + column];
        }

        /** Centre of this control across its panel, in face pixels. */
        float x() {
            return (ordinal() % 3 - 1) * CELL;
        }
    }

    /** Three push buttons for the computer's mode, a lamp above each; the one selected stays in. */
    public static class ModePanelBlock extends SwitchPanelBlock {
        public static final MapCodec<ModePanelBlock> CODEC = simpleCodec(ModePanelBlock::new);

        public ModePanelBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        boolean modes() {
            return true;
        }
    }

    /** Three toggles with lamps: automatic rod control, automatic SCRAM and SCRAM reset. */
    public static class SwitchPanelBlock extends LinkedBlock {
        public static final MapCodec<SwitchPanelBlock> CODEC = simpleCodec(SwitchPanelBlock::new);

        public SwitchPanelBlock(Properties properties) {
            super(properties);
        }

        boolean modes() {
            return false;
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return faceBox(state, -8, -4.5f, 8, 4.5f, 4);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new LinkedBlockEntity(Criticality.SWITCH_PANEL_BE.get(), pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            float[] at = local(state, pos, hit.getLocation());
            Switch sw = Switch.at(at[0], at[1], modes());
            if (sw == null) return InteractionResult.PASS;
            if (!level.isClientSide() && level.getBlockEntity(pos) instanceof LinkedBlockEntity be) press(be, pos, player, sw);
            return InteractionResult.SUCCESS;
        }

        /** Server: a player worked a switch of the panel be, at pos, as a block or over a desk's face. */
        static void press(LinkedBlockEntity be, BlockPos pos, Player player, Switch sw) {
            Level level = be.getLevel();
            ReactorControllerBlockEntity reactor = reactor(level, be.from());
            level.playSound(null, pos, sw.ordinal() <= Switch.RUNNING.ordinal() ? SoundEvents.STONE_BUTTON_CLICK_ON : SoundEvents.LEVER_CLICK,
                    SoundSource.BLOCKS, 0.5f, 1.6f);
            if (reactor == null) {
                player.displayClientMessage(noReactor(level, be.from()), true);
                return;
            }
            if (sw != Switch.RESET && reactor.computers == 0) {
                player.displayClientMessage(Component.translatable("criticality.switch_panel.no_computer")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
            if (sw.ordinal() <= Switch.RUNNING.ordinal() && !reactor.scram.isEmpty() && sw != Switch.SHUTDOWN) {
                player.displayClientMessage(Component.translatable("criticality.switch_panel.scram_first")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
            LogRecorder.watched(reactor, player, () -> reactor.computerAction(sw.action()));
            be.tickNow();
        }
    }

    // ── The computer terminal ─────────────────────────────────────────────────

    /**
     * A cabinet on the wall with a hinged door. Right-click opens the door; with it open, a
     * right-click brings up the computer's settings of the reactor its cables reach. Sneak to close it.
     */
    public static class TerminalBlock extends FaceAttachedHorizontalDirectionalBlock {
        public static final MapCodec<TerminalBlock> CODEC = simpleCodec(TerminalBlock::new);

        public TerminalBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(OPEN, false));
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING, OPEN);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return state.getValue(OPEN) ? Shapes.or(faceBox(state, -7, -7, 7, 7, 3), faceBox(state, -6, -7, 6, -6, 13))
                    : faceBox(state, -7, -7, 7, 7, 4);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            boolean open = state.getValue(OPEN);
            if (!open || player.isShiftKeyDown()) {
                if (!level.isClientSide()) {
                    level.setBlock(pos, state.setValue(OPEN, !open), Block.UPDATE_ALL);
                    level.playSound(null, pos, open ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.IRON_TRAPDOOR_OPEN,
                            SoundSource.BLOCKS, 0.7f, 1.2f);
                }
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            ReactorControllerBlockEntity reactor = reactor(level, pos);
            if (reactor == null) player.displayClientMessage(noReactor(level, pos), true);
            else if (reactor.computers == 0) player.displayClientMessage(Component.translatable(
                    "criticality.switch_panel.no_computer").withStyle(ChatFormatting.RED), true);
            else ReactorMenu.openComputer(player, reactor.getBlockPos(), pos);
            return InteractionResult.SUCCESS;
        }
    }

    // ── What the crosshair label says ─────────────────────────────────────────

    /** The label of a control at a point of its face, in pixels from the face's middle. */
    static List<Component> label(LinkedBlockEntity be, BlockState state, float[] at) {
        List<Component> lines = new ArrayList<>();
        if (be instanceof TripBreaker.TripBreakerBlockEntity breaker) {
            lines.add(Component.translatable("block.criticality.trip_breaker").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            String key = breaker.charge > 0 ? "charging" : breaker.closed() ? "closed" : be.scram ? "open_scram" : "open";
            lines.add(Component.translatable("criticality.trip_breaker.state." + key)
                    .withStyle(breaker.closed() ? ChatFormatting.GREEN : ChatFormatting.RED));
        } else if (be instanceof SourceRange.MonitorBlockEntity monitor) {
            lines.add(Component.translatable("block.criticality.source_range_monitor").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            // With no signal, the line for that comes last, as for every control
            if (!monitor.reached) {
            } else if (monitor.aboveRange()) lines.add(Component.translatable("criticality.source_range.above").withStyle(ChatFormatting.GOLD));
            else lines.add(Component.translatable("criticality.source_range.reading",
                    monitor.cps < 10 ? String.format(java.util.Locale.ROOT, "%.1f", monitor.cps) : String.valueOf(Math.round(monitor.cps)),
                    String.format(java.util.Locale.ROOT, "%+.2f", monitor.dpm)).withStyle(ChatFormatting.GRAY));
        } else if (state.getBlock() instanceof ScramButtonBlock) {
            lines.add(Component.translatable("block.criticality.scram_button").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
            lines.addAll(scramLines(state.getValue(COVER_OPEN), be.reached, be.scram));
            return lines;
        } else {
            Switch sw = Switch.at(at[0], at[1],
                    state.getBlock() instanceof SwitchPanelBlock panel && panel.modes());
            if (sw == null) return null;
            lines.add(Component.translatable(sw.key()));
            if (sw == Switch.RESET)
                lines.add(Component.translatable(be.scram ? "criticality.switch_panel.scram_standing"
                        : "criticality.switch_panel.no_scram").withStyle(be.scram ? ChatFormatting.RED : ChatFormatting.GRAY));
            else lines.add(Component.translatable(sw.on(be) ? "criticality.switch_panel.on" : "criticality.switch_panel.off")
                    .withStyle(sw.on(be) ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        }
        if (!be.reached) lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
        return lines;
    }

    /** What a SCRAM Button's label says under its name, as a block or in a quarter alike: its cover, then whether a SCRAM stands. */
    static List<Component> scramLines(boolean open, boolean reached, boolean standing) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(open ? "criticality.scram_button.armed" : "criticality.scram_button.cover").withStyle(ChatFormatting.GRAY));
        if (!reached) lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
        else lines.add(Component.translatable(standing ? "criticality.scram_button.standing" : "criticality.scram_button.none")
                .withStyle(standing ? ChatFormatting.RED : ChatFormatting.GRAY));
        return lines;
    }
}
