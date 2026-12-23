package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import static dev.hall127.criticality.ControlRoomRenderer.box;

/**
 * Picking single control rods by hand. The Rod Select Panel has a key for every rod of the reactor
 * its cables reach, laid out as the core is, rows and columns with no rod left out so the keys are
 * as big as they can be; blocks side by side join into one panel. The Rod Motion Controls beside it
 * raise or lower the rods selected, for as long as a knob is held.
 *
 * <p>The selection is the reactor's, so every panel on it shows the same. The rods move through the
 * Reactor Computer, in place of their raise and lower frequencies: they still need their hold
 * signal, and a SCRAM, the Shutdown mode and the automatic rods all come first.
 */
public final class RodSelect {

    private RodSelect() {}

    /** Rods that can be selected, and so moved, together. */
    static final int MAX_SELECTED = 4;
    /** What a panel knows of each rod. */
    static final byte AUTO = 1, SELECTED = 2, NO_DRIVE = 4, MOVING = 8;

    /** The name on a rod's key: the gauges' name without the word. */
    static String name(int column, int depth) {
        return "" + (char) ('A' + column / depth) + (column % depth + 1);
    }

    // ── Where the keys are ────────────────────────────────────────────────────

    /** The keys of a panel, in pixels along its surface from its top left. */
    record Layout(int[] xs, int[] zs, int depth, float cell, float left, float top, float width, float height) {
        private static final float RIM = 1.2f, READOUT = 2.2f, MAX_CELL = 6.5f;

        static Layout of(BlockState state, int[] columns, int depth, int blocksWide, int blocksHigh) {
            return of(blocksWide * 16f, surface(state, blocksHigh * 16f), columns, depth, blocksWide, blocksHigh);
        }

        /** On a surface w by h pixels over so many blocks. */
        static Layout of(float w, float h, int[] columns, int depth, int blocksWide, int blocksHigh) {
            TreeSet<Integer> xs = new TreeSet<>(), zs = new TreeSet<>();
            for (int c : columns) {
                xs.add(c / depth);
                zs.add(c % depth);
            }
            float readout = readout(blocksWide, blocksHigh);
            float cell = xs.isEmpty() ? 0 : Math.min(MAX_CELL,
                    Math.min((w - RIM * 2) / xs.size(), (h - RIM * 2 - readout) / zs.size()));
            return new Layout(xs.stream().mapToInt(i -> i).toArray(), zs.stream().mapToInt(i -> i).toArray(), depth, cell,
                    (w - cell * xs.size()) / 2, RIM + (h - RIM * 2 - readout - cell * zs.size()) / 2, w, h);
        }

        /** Height of the readout strip along the bottom. */
        static float readout(int blocksWide, int blocksHigh) {
            return READOUT * (Math.min(blocksWide, blocksHigh) > 1 ? 1.4f : 1f);
        }

        /** The centre of a rod's key. */
        float x(int column) {
            return left + (Arrays.binarySearch(xs, column / depth) + 0.5f) * cell;
        }

        float y(int column) {
            return top + (Arrays.binarySearch(zs, column % depth) + 0.5f) * cell;
        }

        /** The column whose cell holds panel pixel (x, y), or -1. There may be no rod in it. */
        int at(float x, float y) {
            if (cell <= 0) return -1;
            int c = (int) Math.floor((x - left) / cell), r = (int) Math.floor((y - top) / cell);
            return c < 0 || r < 0 || c >= xs.length || r >= zs.length ? -1 : xs[c] * depth + zs[r];
        }
    }

    // ── The sloping desk ──────────────────────────────────────────────────────

    /** On a floor or a desk the surface rises away from the player, so the far keys can be seen; on a wall it is flat. */
    private static final float TILT = 15f;
    private static final float COS = (float) Math.cos(Math.toRadians(TILT)), SIN = (float) Math.sin(Math.toRadians(TILT));
    /** How much higher each row of blocks is than the one in front, in pixels. */
    private static final float STEP = 16f * SIN / COS;
    /** How far the keys and knobs stand out of the surface, in pixels, and the surface out of the mount. */
    private static final float SURFACE = 1.95f, KEY_TOP = 3.1f;

    private static boolean sloped(BlockState state) {
        return state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE) == AttachFace.FLOOR;
    }

    /** The length up the surface of something this many pixels deep on the desk. */
    private static float surface(BlockState state, float deep) {
        return sloped(state) ? deep / COS : deep;
    }

    /** How many rows of blocks lie in front of a panel block or of the controls standing beside a panel, so their tops line up. */
    private static int rowsInFront(BlockGetter level, BlockPos pos, BlockState state) {
        if (!sloped(state)) return 0;
        BlockPos at = pos;
        BlockState panel = state;
        if (!(state.getBlock() instanceof PanelBlock)) {
            at = null;
            Direction facing = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING);
            for (Direction d : new Direction[]{facing.getClockWise(), facing.getCounterClockWise()}) {
                BlockState beside = level.getBlockState(pos.relative(d));
                if (!(beside.getBlock() instanceof PanelBlock) || !sloped(beside)
                        || beside.getValue(FaceAttachedHorizontalDirectionalBlock.FACING) != facing) continue;
                at = pos.relative(d);
                panel = beside;
            }
            if (at == null) return 0;
        }
        HeatDisplay.Screen screen = HeatDisplay.Screen.of(level, at, panel);
        int[] place = screen.place(panel, at);
        return place == null ? 0 : screen.height() - 1 - place[1];
    }

    private static VoxelShape shape(BlockGetter level, BlockPos pos, BlockState state) {
        float top = sloped(state) ? (rowsInFront(level, pos, state) + 1) * STEP + KEY_TOP : KEY_TOP + 0.4f;
        return ControlRoom.faceBox(state, -8, -8, 8, 8, top);
    }

    /**
     * Where a player's line of sight meets the tops of the keys, in pixels along the surface from its
     * top left, or null. A block's shape is only a box round its part of the slope, so where that was
     * struck does not say which key is seen there; the line from the eye through it does.
     */
    private static float[] aim(BlockState state, BlockPos topLeft, int blocksHigh, int rowsInFront, Vec3 eye, Vec3 hit) {
        float[] a = onFace(state, topLeft, eye), b = onFace(state, topLeft, hit);
        float deep = blocksHigh * 16f, cos = sloped(state) ? COS : 1f, sin = sloped(state) ? SIN : 0f;
        float lift = sloped(state) ? rowsInFront * STEP : 0f;
        // Heights over the surface, and distances up it from its front edge, of the eye and the point struck
        float ha = (a[1] - deep) * sin + (a[2] - lift) * cos, hb = (b[1] - deep) * sin + (b[2] - lift) * cos;
        if (ha <= KEY_TOP || ha - hb < 1e-4f) return null;
        float t = (ha - KEY_TOP) / (ha - hb);
        float y = a[1] + (b[1] - a[1]) * t, z = a[2] + (b[2] - a[2]) * t;
        return new float[]{a[0] + (b[0] - a[0]) * t, deep / cos - ((deep - y) * cos + (z - lift) * sin)};
    }

    /** A point in pixels from the top left of a block's face: right, down and out of the mount. */
    private static float[] onFace(BlockState state, BlockPos pos, Vec3 point) {
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        Vector3f p = new Vector3f((float) (point.x - pos.getX() - 0.5), (float) (point.y - pos.getY() - 0.5), (float) (point.z - pos.getZ() - 0.5));
        return new float[]{p.dot(f.right()) * 16f + 8f, p.dot(f.down()) * 16f + 8f, p.dot(f.normal()) * 16f + 8f};
    }

    /** The block that keeps what the panel pos is part of shows. */
    static PanelBlockEntity origin(Level level, BlockPos pos, BlockState state) {
        return level.getBlockEntity(HeatDisplay.Screen.of(level, pos, state).origin()) instanceof PanelBlockEntity be ? be : null;
    }

    /** Which rod's key a player looking from eye through hit sees there: its index in the panel's list, or -1. */
    static int keyAt(Level level, BlockPos pos, BlockState state, Vec3 eye, Vec3 hit, PanelBlockEntity be) {
        HeatDisplay.Screen screen = HeatDisplay.Screen.of(level, pos, state);
        float[] at = aim(state, screen.origin(), screen.height(), 0, eye, hit);
        return at == null ? -1 : be.keys.at(Layout.of(state, be.keys.columns, be.keys.depth, screen.width(), screen.height()), at[0], at[1]);
    }

    private static void click(Level level, BlockPos pos, SoundEvent sound, float pitch) {
        level.playSound(null, pos, sound, SoundSource.BLOCKS, 0.6f, pitch * (0.97f + 0.06f * level.random.nextFloat()));
    }

    // ── The panel ─────────────────────────────────────────────────────────────

    public static class PanelBlock extends ControlRoom.LinkedBlock {
        public static final MapCodec<PanelBlock> CODEC = simpleCodec(PanelBlock::new);

        public PanelBlock(Properties properties) {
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

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return shape(level, pos, state);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PanelBlockEntity(Criticality.ROD_SELECT_PANEL_BE.get(), pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            PanelBlockEntity be = origin(level, pos, state);
            if (be == null) return InteractionResult.CONSUME;
            int key = keyAt(level, pos, state, player.getEyePosition(), hit.getLocation(), be);
            if (key >= 0) be.keys.press(level, pos, player, key, be.reactor(), () -> ControlRoom.noReactor(level, pos), be::refresh);
            return InteractionResult.CONSUME;
        }
    }

    public static class PanelBlockEntity extends ControlRoom.LinkedBlockEntity {
        /** Synced, on the panel's top left block. */
        final Keys keys = new Keys();

        public PanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        ReactorControllerBlockEntity reactor() {
            return Annunciator.reactor(level, HeatDisplay.Screen.of(level, worldPosition, getBlockState()).blocks(getBlockState()));
        }

        @Override
        void tick() {
            if (level == null || level.isClientSide() || level.getGameTime() % 5 != Math.floorMod(worldPosition.hashCode(), 5)) return;
            refresh();
        }

        void refresh() {
            // Only the top left block of a panel has anything to show
            boolean first = HeatDisplay.Screen.of(level, worldPosition, getBlockState()).origin().equals(worldPosition);
            // Nothing here is saved, so the chunk need not be
            if (keys.update(first ? reactor() : null)) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            keys.save(tag);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            super.handleUpdateTag(tag, registries);
            keys.load(tag);
        }
    }

    /**
     * What a Rod Select Panel shows of its reactor's rods, as a block of its own or over the faces of
     * Control Desks or Mimic Boards: kept by the panel's top left block and synced to clients.
     */
    static final class Keys {
        /** The rods' columns in order, how far each is in, and its flags. */
        int[] columns = new int[0];
        byte[] inserted = new byte[0], flags = new byte[0];
        int depth = 1;
        boolean reached, computer;
        private int lastKey = -1;
        private long lastUse;

        /** Takes what the reactor shows, or nothing for none; true when that changed. */
        boolean update(ReactorControllerBlockEntity r) {
            int[] newColumns = r == null ? new int[0] : r.rodColumns();
            byte[] newInserted = new byte[newColumns.length], newFlags = new byte[newColumns.length];
            for (int i = 0; i < newColumns.length; i++) {
                newInserted[i] = r.mapRod[newColumns[i]];
                newFlags[i] = r.rodFlags(newColumns[i]);
            }
            boolean newReached = r != null, newComputer = r != null && r.computers > 0;
            int newDepth = r == null ? 1 : r.mapDepth;
            if (newReached == reached && newComputer == computer && newDepth == depth && Arrays.equals(newColumns, columns)
                    && Arrays.equals(newInserted, inserted) && Arrays.equals(newFlags, flags)) return false;
            reached = newReached;
            computer = newComputer;
            show(newDepth, newColumns, newInserted, newFlags);
            return true;
        }

        void show(int depth, int[] columns, byte[] inserted, byte[] flags) {
            this.depth = Math.max(1, depth);
            this.columns = columns;
            this.inserted = inserted;
            this.flags = flags;
        }

        /** The index of the key at a point of the layout, or -1. */
        int at(Layout layout, float x, float y) {
            if (columns.length == 0) return -1;
            return Math.max(-1, Arrays.binarySearch(columns, layout.at(x, y)));
        }

        /** A player pressed a key at pos: selects its rod on the reactor, or lets it go. Calls changed after. */
        void press(Level level, BlockPos pos, Player player, int key, ReactorControllerBlockEntity reactor,
                   java.util.function.Supplier<Component> noReactor, Runnable changed) {
            int column = columns[key];
            // Holding the mouse button down uses the block over and over: one press is one press
            long now = level.getGameTime();
            boolean held = column == lastKey && now - lastUse < 6;
            lastKey = column;
            lastUse = now;
            if (held) return;
            click(level, pos, Criticality.CONTROL_BUTTON_SOUND.get(), 1.15f);
            if (reactor == null) {
                player.displayClientMessage(noReactor.get(), true);
                return;
            }
            String[] why = {null};
            LogRecorder.watched(reactor, player, () -> why[0] = reactor.selectRod(column));
            String refused = why[0];
            if (refused != null) player.displayClientMessage(Component.translatable("criticality.rod_select." + refused,
                    name(column, depth), MAX_SELECTED).withStyle(ChatFormatting.GOLD), true);
            changed.run();
        }

        /** What the crosshair label says of a key, or of the panel for -1. */
        List<Component> label(int key) {
            List<Component> lines = new ArrayList<>();
            if (key < 0) {
                lines.add(Component.translatable("block.criticality.rod_select_panel").withStyle(ChatFormatting.GOLD));
            } else {
                byte f = flags[key];
                lines.add(Component.translatable("criticality.rod_select.rod", name(columns[key], depth)).withStyle(ChatFormatting.GOLD));
                lines.add(Component.translatable("criticality.rod_select.inserted", inserted[key]));
                lines.add(Component.translatable("criticality.rod_select.state." + ((f & AUTO) != 0 ? "auto" : (f & NO_DRIVE) != 0 ? "no_drive"
                        : (f & SELECTED) != 0 ? "selected" : "free"))
                        .withStyle((f & AUTO) != 0 ? ChatFormatting.RED : (f & SELECTED) != 0 ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
            }
            if (!reached) lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
            else if (!computer) lines.add(Component.translatable("criticality.rod_motion.no_computer").withStyle(ChatFormatting.DARK_RED));
            return lines;
        }

        void save(CompoundTag tag) {
            tag.putInt("Depth", depth);
            tag.putIntArray("Columns", columns);
            tag.putByteArray("Inserted", inserted);
            tag.putByteArray("Flags", flags);
            tag.putBoolean("KeysReached", reached);
            tag.putBoolean("KeysComputer", computer);
        }

        void load(CompoundTag tag) {
            int[] c = tag.getIntArray("Columns");
            byte[] i = tag.getByteArray("Inserted"), f = tag.getByteArray("Flags");
            if (c.length == i.length && c.length == f.length) show(tag.getInt("Depth"), c, i, f);
            reached = tag.getBoolean("KeysReached");
            computer = tag.getBoolean("KeysComputer");
        }
    }

    // ── The motion controls ───────────────────────────────────────────────────

    enum Control {
        RAISE(-1), LOWER(1), DESELECT(0);

        final int direction;

        Control(int direction) {
            this.direction = direction;
        }

        String key() {
            return "criticality.rod_motion." + name().toLowerCase(java.util.Locale.ROOT);
        }

    }

    /** The control a player sees there: the knobs side by side, the button along the bottom. */
    private static Control controlAt(Level level, BlockPos pos, BlockState state, Vec3 eye, Vec3 hit) {
        float[] at = aim(state, pos, 1, rowsInFront(level, pos, state), eye, hit);
        return at == null ? null : control(at[0], at[1]);
    }

    /** The control at a point of the surface, in pixels from its top left. */
    static Control control(float x, float y) {
        return x < 0 || y < 0 || x > 16 || y > 16 ? null : y > 10.6f ? Control.DESELECT : x < 8f ? Control.RAISE : Control.LOWER;
    }

    /** How far the tops of the knobs stand out of the surface of a desk they lie on, in pixels: where a player's eye meets them. */
    static final float MOTION_TOP = KEY_TOP;
    /** How far the tops of a panel's keys stand out of the surface of a desk they lie on, in pixels. */
    static final float SELECT_TOP = KEY_TOP;

    /**
     * What Rod Motion Controls know, as a block of their own or over the face of a Control Desk or
     * Mimic Board: the control held, synced, and whether a reactor is reached.
     */
    static final class Motion {
        /** A held mouse button uses the block every four ticks; this long after the last the knob springs back. */
        private static final int RELEASE = 7;
        /** The control held, as its place in {@link Control}, or -1. */
        int pressed = -1;
        boolean reached;
        private long pressedUntil;

        /** Holds a control in; true when it was not held already. */
        boolean press(Control control, long now) {
            boolean fresh = pressed != control.ordinal() || now >= pressedUntil;
            pressedUntil = now + RELEASE;
            pressed = control.ordinal();
            return fresh;
        }

        /** Lets go of a control no longer held; true when that changed what is drawn. */
        boolean release(long now) {
            if (pressed < 0 || now < pressedUntil) return false;
            pressed = -1;
            return true;
        }

        /**
         * Works a control, at pos, for a player: raises or lowers the rods selected on the reactor,
         * or lets go of them all. Calls changed when what is drawn changed.
         */
        void use(Level level, BlockPos pos, Player player, Control control, ReactorControllerBlockEntity reactor,
                 java.util.function.Supplier<Component> noReactor, Runnable changed) {
            int was = pressed;
            boolean fresh = press(control, level.getGameTime());
            if (was != pressed) changed.run();
            if (fresh) click(level, pos, control == Control.DESELECT ? Criticality.CONTROL_BUTTON_SOUND.get()
                    : Criticality.CONTROL_KNOB_SOUND.get(), control == Control.LOWER ? 0.9f : 1f);
            if (reactor == null) {
                if (fresh) player.displayClientMessage(noReactor.get(), true);
                return;
            }
            if (control == Control.DESELECT) {
                LogRecorder.watched(reactor, player, reactor.selectedRods::clear);
                return;
            }
            String refused = reactor.moveSelected(control.direction, fresh);
            if (refused == null && fresh) LogRecorder.moved(reactor, player, control.direction < 0);
            if (refused != null && fresh) player.displayClientMessage(Component.translatable("criticality.rod_motion." + refused)
                    .withStyle(ChatFormatting.GOLD), true);
        }

        /** What the crosshair label says of a control. */
        List<Component> label(Control control) {
            if (control == null) return null;
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable(control.key()).withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable(control.key() + ".what").withStyle(ChatFormatting.GRAY));
            if (!reached) lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
            return lines;
        }

        void save(CompoundTag tag) {
            tag.putInt("Pressed", pressed);
            tag.putBoolean("Reached", reached);
        }

        void load(CompoundTag tag) {
            pressed = tag.contains("Pressed") ? tag.getInt("Pressed") : -1;
            reached = tag.getBoolean("Reached");
        }
    }

    public static class MotionBlock extends ControlRoom.LinkedBlock {
        public static final MapCodec<MotionBlock> CODEC = simpleCodec(MotionBlock::new);

        public MotionBlock(Properties properties) {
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

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return shape(level, pos, state);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new MotionBlockEntity(Criticality.ROD_MOTION_CONTROLS_BE.get(), pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(level.getBlockEntity(pos) instanceof MotionBlockEntity be)) return InteractionResult.CONSUME;
            Control control = controlAt(level, pos, state, player.getEyePosition(), hit.getLocation());
            if (control == null) return InteractionResult.CONSUME;
            be.motion.use(level, pos, player, control, be.reactor(), () -> ControlRoom.noReactor(level, pos), be::sync);
            return InteractionResult.CONSUME;
        }
    }

    public static class MotionBlockEntity extends ControlRoom.LinkedBlockEntity {
        final Motion motion = new Motion();

        public MotionBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        /** The reactor its own cables reach, or that of a Rod Select Panel it stands against. */
        ReactorControllerBlockEntity reactor() {
            ReactorControllerBlockEntity own = ControlRoom.reactor(level, worldPosition);
            if (own != null) return own;
            for (Direction d : Direction.values()) {
                BlockPos beside = worldPosition.relative(d);
                if (level.isLoaded(beside) && level.getBlockEntity(beside) instanceof PanelBlockEntity panel
                        && panel.reactor() instanceof ReactorControllerBlockEntity r) return r;
            }
            return null;
        }

        @Override
        void tick() {
            if (level == null || level.isClientSide()) return;
            if (motion.release(level.getGameTime())) sync();
            if (level.getGameTime() % 10 != Math.floorMod(worldPosition.hashCode(), 10)) return;
            boolean now = reactor() != null;
            if (now != motion.reached) {
                motion.reached = now;
                sync();
            }
        }

        private void sync() {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            motion.save(tag);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            super.handleUpdateTag(tag, registries);
            motion.load(tag);
        }
    }

    // ── What the crosshair label says ─────────────────────────────────────────

    static List<Component> label(PanelBlockEntity looked, BlockState state, Vec3 eye, BlockHitResult hit) {
        PanelBlockEntity be = origin(looked.getLevel(), hit.getBlockPos(), state);
        return be == null ? null : be.keys.label(keyAt(looked.getLevel(), hit.getBlockPos(), state, eye, hit.getLocation(), be));
    }

    static List<Component> label(MotionBlockEntity be, BlockState state, Vec3 eye, BlockHitResult hit) {
        return be.motion.label(controlAt(be.getLevel(), hit.getBlockPos(), state, eye, hit.getLocation()));
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    private static final int BODY = 0xFF3A3E42, BODY_SIDE = 0xFF33373A, STEEL = 0xFF50565A, WELL = 0xFF1D2023, BRASS = 0xFFC8A040, BRASS_DARK = 0xFF8A6A28,
            KEY = 0xFFB9BAAF, KEY_AUTO = 0xFFC8402F, KEY_LIT = 0xFFFFC647, KEY_DEAD = 0xFF5C5F60, INK = 0xFF17181A,
            LAMP_IN = 0xFF5CFF4A, LAMP_OUT = 0xFFFF3A2A, LAMP_PART = 0xFFF2A52C, LAMP_OFF = 0xFF2C2622, BLACK = 0xFF151515,
            WHITE = 0xFFE8E4D6, GLOW_TEXT = 0xFFFFC647;

    /**
     * Moves the pose onto a surface w pixels wide and blocksHigh deep whose top left block it is at: pixels
     * from its top left, x right, y toward the player, z out of it. Draws the body under a sloping one.
     */
    private static void toSurface(PoseStack pose, VertexConsumer vc, BlockState state, float w, int blocksHigh, int rowsInFront, int light) {
        ReactorGauge.Frame frame = ReactorGauge.Frame.of(state);
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
        pose.last().pose().mul(new Matrix4f(
                frame.right().x, frame.right().y, frame.right().z, 0,
                frame.down().x, frame.down().y, frame.down().z, 0,
                frame.normal().x, frame.normal().y, frame.normal().z, 0,
                0, 0, 0, 1));
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        pose.translate(-8f, -8f, 0f);
        if (!sloped(state)) return;
        float deep = blocksHigh * 16f, front = rowsInFront * STEP, back = front + blocksHigh * STEP;
        Matrix4f m = pose.last().pose();
        ControlRoomRenderer.quad(m, vc, 0, deep, front, w, deep, front, w, deep, 0, 0, deep, 0, BODY, light);
        ControlRoomRenderer.quad(m, vc, 0, 0, 0, w, 0, 0, w, 0, back, 0, 0, back, BODY, light);
        ControlRoomRenderer.quad(m, vc, 0, 0, back, 0, deep, front, 0, deep, 0, 0, 0, 0, BODY_SIDE, light);
        ControlRoomRenderer.quad(m, vc, w, 0, 0, w, deep, 0, w, deep, front, w, 0, back, BODY_SIDE, light);
        pose.translate(0, deep, front);
        pose.mulPose(Axis.XP.rotationDegrees(-TILT));
        pose.translate(0, -deep / COS, 0);
    }

    /** A steel desk top w by h with a brass edge and a bolt in each corner, from (0, 0). */
    private static void deskTop(Matrix4f m, VertexConsumer vc, float w, float h, int light) {
        box(m, vc, 0, 0, w, h, 0, 1.6f, BRASS_DARK, light);
        box(m, vc, 0.25f, 0.25f, w - 0.25f, h - 0.25f, 1.6f, 1.8f, BRASS, light);
        box(m, vc, 0.55f, 0.55f, w - 0.55f, h - 0.55f, 1.8f, 1.95f, STEEL, light);
    }

    private static void text(Font font, PoseStack pose, MultiBufferSource buffers, String s, float cx, float cy, float width, float height,
                             float z, int colour, int light) {
        float scale = Math.min(height / 7f, width / Math.max(1, font.width(s)));
        pose.pushPose();
        pose.translate(cx, cy - 3.5f * scale, z);
        pose.scale(scale, scale, scale);
        font.drawInBatch(s, -font.width(s) / 2f, 0, colour, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }

    public static class PanelRenderer implements BlockEntityRenderer<PanelBlockEntity> {
        /** Beyond this many blocks per pixel of key the names cannot be read, and are left out. */
        private static final float NAMES_WITHIN = 5f;
        private final Font font;
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public PanelRenderer(BlockEntityRendererProvider.Context context) {
            font = context.getFont();
        }

        @Override
        public void render(PanelBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            HeatDisplay.Screen screen = HeatDisplay.Screen.of(be.getLevel(), be.getBlockPos(), be.getBlockState());
            // The top left block draws the whole panel
            if (!screen.origin().equals(be.getBlockPos())) return;
            Layout layout = Layout.of(be.getBlockState(), be.keys.columns, be.keys.depth, screen.width(), screen.height());
            boolean names = names(be.getLevel(), be.getBlockPos(), layout, screen.width(), screen.height()), blink = blink();
            long key = meshKey(be.keys, light, screen.width(), screen.height(), names, blink);
            meshes.draw(be, key, pose, buffers, (p, b) -> lay(be, screen, layout, names, blink, p, b, light));
        }

        private void lay(PanelBlockEntity be, HeatDisplay.Screen screen, Layout layout, boolean names, boolean blinkOn, PoseStack pose,
                         MultiBufferSource buffers, int light) {
            pose.pushPose();
            VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
            toSurface(pose, vc, be.getBlockState(), layout.width(), screen.height(), 0, light);
            drawKeys(font, pose, vc, buffers, be.keys, layout, screen.width(), screen.height(), names, blinkOn, light);
            pose.popPose();
        }

        /** Whether the names on the keys are drawn: not from so far off that they cannot be read. */
        static boolean names(Level level, BlockPos pos, Layout layout, int blocksWide, int blocksHigh) {
            return level == null || !(level instanceof net.minecraft.client.multiplayer.ClientLevel)
                    || Vec3.atCenterOf(pos).distanceTo(net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera()
                    .getPosition()) < layout.cell() * NAMES_WITHIN + Math.max(blocksWide, blocksHigh);
        }

        /** Lamps of moving rods blink four times a second. */
        static boolean blink() {
            return System.currentTimeMillis() / 250 % 2 == 0;
        }

        /** Everything the drawing of the keys goes by. */
        static long meshKey(Keys keys, int light, int blocksWide, int blocksHigh, boolean names, boolean blink) {
            boolean moving = false;
            for (byte f : keys.flags) moving |= (f & MOVING) != 0;
            long key = PanelMesh.mix(light, (long) java.util.Arrays.hashCode(keys.columns) << 32 | keys.depth);
            key = PanelMesh.mix(key, (long) java.util.Arrays.hashCode(keys.inserted) << 32 | java.util.Arrays.hashCode(keys.flags) & 0xFFFFFFFFL);
            return PanelMesh.mix(key, (long) blocksWide << 32 | blocksHigh << 16 | (names ? 1 : 0) | (moving && blink ? 2 : 0)
                    | (keys.reached ? 4 : 0) | (keys.computer ? 8 : 0));
        }

        /**
         * The keys on a surface laid out as layout, from its top left: x right, y toward the player, z
         * out of it. On their own blocks or over the faces of desks alike.
         */
        static void drawKeys(Font font, PoseStack pose, VertexConsumer vc, MultiBufferSource buffers, Keys keys, Layout layout,
                             int blocksWide, int blocksHigh, boolean names, boolean blinkOn, int light) {
            float w = layout.width(), h = layout.height(), cell = layout.cell();
            Matrix4f m = pose.last().pose();
            deskTop(m, vc, w, h, light);
            float readout = Layout.readout(blocksWide, blocksHigh);
            box(m, vc, 1f, h - readout - 0.7f, w - 1f, h - 0.9f, 1.95f, 2.0f, WELL, light);

            float gap = cell * 0.07f, half = cell / 2 - gap;
            StringBuilder chosen = new StringBuilder();
            for (int i = 0; i < keys.columns.length; i++) {
                int column = keys.columns[i], in = Math.max(0, Math.min(100, keys.inserted[i]));
                byte f = keys.flags[i];
                boolean selected = (f & SELECTED) != 0, auto = (f & AUTO) != 0;
                float x = layout.x(column), y = layout.y(column), inset = half * 0.12f;
                // The key stands proud, and sits in when selected
                float top = selected ? KEY_TOP - 0.6f : KEY_TOP;
                int cap = auto ? KEY_AUTO : selected ? KEY_LIT : (f & NO_DRIVE) != 0 ? KEY_DEAD : KEY;
                int shine = selected ? LightTexture.FULL_BRIGHT : light;
                box(m, vc, x - half, y - half, x + half, y + half, SURFACE, top - 0.25f, cap, shine);
                box(m, vc, x - half + inset, y - half + inset, x + half - inset, y + half - inset, top - 0.25f, top, cap, shine);
                // Its lamp, set in the far edge: green with the rod all the way in, red all the way out, a bar in between
                float left = x - half + inset * 2, wide = (half - inset * 2) * 2, back = y - half + inset * 2, front = back + half * 0.42f;
                boolean blink = blinkOn && (f & MOVING) != 0;
                int lamp = blink ? 0xFF4AE0E8 : in >= 95 ? LAMP_IN : in <= 5 ? LAMP_OUT : LAMP_PART;
                box(m, vc, left, back, left + wide, front, top, top + 0.06f, LAMP_OFF, light);
                box(m, vc, left, back, left + wide * (in <= 5 ? 1f : in / 100f), front, top + 0.06f, top + 0.16f, lamp, LightTexture.FULL_BRIGHT);
                if (names) text(font, pose, buffers, name(column, keys.depth), x, (front + y + half - inset) / 2, half * 1.6f, half * 0.85f,
                        top + 0.02f, INK, shine);
                if (selected) chosen.append(chosen.isEmpty() ? "" : "   ").append(name(column, keys.depth)).append(' ').append(in).append('%');
            }
            String line = !keys.reached ? "NO SIGNAL" : !keys.computer ? "NO COMPUTER" : chosen.isEmpty() ? "NO ROD SELECTED" : chosen.toString();
            text(font, pose, buffers, line, w / 2, h - readout / 2 - 0.8f, w - 3f, readout * 0.6f, 2.03f,
                    keys.reached && keys.computer ? GLOW_TEXT : 0xFFE8402A, LightTexture.FULL_BRIGHT);
        }

        @Override
        public AABB getRenderBoundingBox(PanelBlockEntity be) {
            AABB box = new AABB(be.getBlockPos());
            for (BlockPos p : HeatDisplay.Screen.of(be.getLevel(), be.getBlockPos(), be.getBlockState()).blocks(be.getBlockState()))
                box = box.minmax(new AABB(p));
            return box.inflate(0.3);
        }
    }

    public static class MotionRenderer implements BlockEntityRenderer<MotionBlockEntity> {
        private final Font font;
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public MotionRenderer(BlockEntityRendererProvider.Context context) {
            font = context.getFont();
        }

        @Override
        public void render(MotionBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            int rows = rowsInFront(be.getLevel(), be.getBlockPos(), be.getBlockState());
            meshes.draw(be, PanelMesh.mix(light, (long) rows << 32 | be.motion.pressed & 0xFFFFFFFFL), pose, buffers, (p, b) -> lay(be, rows, p, b, light));
        }

        private void lay(MotionBlockEntity be, int rows, PoseStack pose, MultiBufferSource buffers, int light) {
            pose.pushPose();
            VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
            BlockState state = be.getBlockState();
            toSurface(pose, vc, state, 16, 1, rows, light);
            drawMotion(font, pose, vc, buffers, be.motion, surface(state, 16), light);
            pose.popPose();
        }

        /**
         * The controls on a surface 16 pixels wide and deep pixels long, from its top left: x right, y
         * toward the player, z out of it. On their own block or over the face of a desk alike.
         */
        static void drawMotion(Font font, PoseStack pose, VertexConsumer vc, MultiBufferSource buffers, Motion motion, float deep, int light) {
            Matrix4f m = pose.last().pose();
            deskTop(m, vc, 16, deep, light);
            knob(font, pose, vc, buffers, Control.RAISE, 4.4f, motion, light);
            knob(font, pose, vc, buffers, Control.LOWER, 11.6f, motion, light);
            boolean in = motion.pressed == Control.DESELECT.ordinal();
            box(m, vc, 2.2f, 11.2f, 13.8f, 14.6f, 1.95f, 2.5f, BLACK, light);
            float top = in ? 2.7f : 3.5f;
            box(m, vc, 2.6f, 11.6f, 13.4f, 14.2f, 2.5f, top, KEY, light);
            text(font, pose, buffers, "DESELECT", 8f, 12.95f, 9.4f, 1.5f, top + 0.02f, INK, light);
        }

        /** A pointer knob in a brass ring under its name plate and lamp, turned aside while held. */
        private static void knob(Font font, PoseStack pose, VertexConsumer vc, MultiBufferSource buffers, Control control, float cx, Motion motion, int light) {
            Matrix4f m = pose.last().pose();
            boolean held = motion.pressed == control.ordinal(), raise = control == Control.RAISE;
            box(m, vc, cx - 2.9f, 1.3f, cx + 2.9f, 3.1f, 1.95f, 2.1f, BLACK, light);
            text(font, pose, buffers, raise ? "RAISE" : "LOWER", cx - 0.6f, 2.25f, 4.0f, 1.15f, 2.12f, WHITE, light);
            box(m, vc, cx + 1.7f, 1.7f, cx + 2.5f, 2.7f, 2.1f, 2.5f, held ? 0xFF4AE0E8 : 0xFF1C3638, held ? LightTexture.FULL_BRIGHT : light);
            float cy = 7.2f;
            for (int k = 0; k < 16; k++) {
                double a = Math.PI * 2 * k / 16;
                float x = cx + (float) Math.cos(a) * 2.6f, y = cy + (float) Math.sin(a) * 2.6f;
                box(m, vc, x - 0.55f, y - 0.55f, x + 0.55f, y + 0.55f, 1.95f, 2.3f, k % 2 == 0 ? BRASS : BRASS_DARK, light);
            }
            pose.pushPose();
            pose.translate(cx, cy, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(held ? 50f : 0f));
            Matrix4f t = pose.last().pose();
            box(t, vc, -1.8f, -1.8f, 1.8f, 1.8f, 1.95f, 2.9f, BLACK, light);
            box(t, vc, -0.6f, -2.5f, 0.6f, 1.8f, 2.9f, 3.6f, 0xFF26282A, light);
            box(t, vc, -0.2f, -2.4f, 0.2f, -0.6f, 3.6f, 3.65f, WHITE, light);
            pose.popPose();
        }
    }
}
