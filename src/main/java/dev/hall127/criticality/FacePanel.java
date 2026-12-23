package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/**
 * A panel as big as a whole face, set onto a Control Desk or a Mimic Board in place of its four
 * quarters: it lies flat on the face, on a desk's slope as it is, and works as it does as a block of
 * its own, through the same logic. Clicks and the crosshair label go by where the player's line of
 * sight meets the tops of its controls, as on the block.
 */
abstract class FacePanel {

    enum Kind {
        MOTION, SELECT, KEYPAD, MODES, SWITCHES, ANNUNCIATOR_CONTROLS, SOURCE_RANGE, ROD_LEVER;

        Item item() {
            return switch (this) {
                case MOTION -> Criticality.ROD_MOTION_CONTROLS_ITEM.get();
                case SELECT -> Criticality.ROD_SELECT_PANEL_ITEM.get();
                case KEYPAD -> Criticality.SETPOINT_KEYPAD_ITEM.get();
                case MODES -> Criticality.MODE_PANEL_ITEM.get();
                case SWITCHES -> Criticality.SWITCH_PANEL_ITEM.get();
                case ANNUNCIATOR_CONTROLS -> Criticality.ANNUNCIATOR_CONTROLS_ITEM.get();
                case SOURCE_RANGE -> Criticality.SOURCE_RANGE_ITEM.get();
                case ROD_LEVER -> Criticality.ROD_LEVER_ITEM.get();
            };
        }

        /** The block whose entity a control lying here works through, for those that have one. */
        Block block() {
            return switch (this) {
                case MODES -> Criticality.MODE_PANEL.get();
                case SWITCHES -> Criticality.SWITCH_PANEL.get();
                case ANNUNCIATOR_CONTROLS -> Criticality.ANNUNCIATOR_CONTROLS.get();
                case SOURCE_RANGE -> Criticality.SOURCE_RANGE.get();
                default -> null;
            };
        }

        /** Whether it takes half the face, the top or the bottom two quarters, rather than all of it. */
        boolean half() {
            return this == MODES || this == SWITCHES || this == ANNUNCIATOR_CONTROLS;
        }

        /** Whether it takes one quarter only. */
        boolean quarter() {
            return this == ROD_LEVER;
        }

        FacePanel create() {
            return switch (this) {
                case MOTION -> new Motion();
                case SELECT -> new Select();
                case KEYPAD -> new Keypad();
                case MODES, SWITCHES, ANNUNCIATOR_CONTROLS, SOURCE_RANGE -> new Linked(this);
                case ROD_LEVER -> new Lever();
            };
        }

        static Kind of(Item item) {
            for (Kind kind : values()) if (kind.item() == item) return kind;
            return null;
        }
    }

    abstract Kind kind();

    /** For one over half the face: 0 on the top half, 1 on the bottom. */
    int row;
    /** For one in a quarter: which. */
    int quarter;

    /** Server: it was taken off, or its board is gone or unloaded. */
    void removed() {}

    /** How far the tops of its controls stand out of the face, in pixels. */
    abstract float top();

    /** Server, every tick: true when what clients draw changed. */
    abstract boolean tick(MimicBoard.BoardBlockEntity host);

    /** Server: a player used it at a point of its surface, in pixels from the top left of the face. */
    abstract void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y);

    /** Client: the crosshair label at a point of its surface, or null. */
    abstract List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y);

    abstract void save(CompoundTag tag, boolean client);

    abstract void load(CompoundTag tag);

    /** Takes what the item it was set on with carries. */
    void placed(ItemStack stack) {}

    ItemStack toStack() {
        return new ItemStack(kind().item());
    }

    CompoundTag save(boolean client) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Kind", kind().name());
        save(tag, client);
        return tag;
    }

    /** The panel saved in tag, or null. */
    static FacePanel read(CompoundTag tag) {
        if (!tag.contains("Kind")) return null;
        Kind kind;
        try {
            kind = Kind.valueOf(tag.getString("Kind"));
        } catch (IllegalArgumentException e) {
            return null;
        }
        FacePanel panel = kind.create();
        panel.load(tag);
        return panel;
    }

    /**
     * Where a line of sight from eye through hit meets a plane top pixels out of the face of state at
     * pos: pixels from the top left of the face, or null if it does not come down to it.
     */
    static float[] seen(BlockState state, BlockPos pos, Vec3 eye, Vec3 hit, float top) {
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        Vector3f e = eye.subtract(pos.getCenter()).toVector3f().sub(f.shift()), h = hit.subtract(pos.getCenter()).toVector3f().sub(f.shift());
        float plane = MimicBoard.THICKNESS - 0.5f + top / 16f, de = e.dot(f.normal()) - plane, dh = h.dot(f.normal()) - plane;
        if (de <= 0 || de - dh < 1e-5f) return null;
        Vector3f p = new Vector3f(h).sub(e).mul(de / (de - dh)).add(e);
        return new float[]{p.dot(f.right()) * 16f + 8f, p.dot(f.down()) * 16f + 8f};
    }

    /** The point of the panel seen, or null. */
    float[] seen(MimicBoard.BoardBlockEntity host, Vec3 eye, Vec3 hit) {
        return seen(host.getBlockState(), host.getBlockPos(), eye, hit, top());
    }

    // ── Setting one onto a face ───────────────────────────────────────────────

    /**
     * The item of a panel that can go onto a face: placed against the front of a Control Desk or a
     * Mimic Board with nothing set into it, it lies on the face; placed anywhere else it is a block.
     */
    static class PanelItem extends BlockItem {
        PanelItem(Block block, Properties properties) {
            super(block, properties);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            InteractionResult onto = onto(context);
            return onto != null ? onto : super.useOn(context);
        }

        /** Sets the panel onto the face clicked, or null where there is no face for it. */
        private InteractionResult onto(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Kind kind = Kind.of(this);
            if (kind == null || !(level.getBlockEntity(pos) instanceof MimicBoard.BoardBlockEntity board)) return null;
            BlockState state = level.getBlockState(pos);
            if (context.getClickedFace() != MimicBoard.front(MimicBoard.plain(state))) return null;
            // Not into the second face of a corner, nor onto a corner desk
            if (MimicBoard.secondFace(level, pos, context.getClickedFace()) || MimicBoard.second(state) != null) return InteractionResult.FAIL;
            if (board.panel != null) return InteractionResult.FAIL;
            // Half a face: the half clicked, its two quarters free; a quarter: the one clicked
            float[] clicked = MimicBoard.pixels(state, pos, context.getClickLocation());
            int row = kind.half() ? clicked[1] < 8 ? 0 : 1 : -1;
            int quarter = kind.quarter() ? (clicked[0] < 8 ? 0 : 1) | (clicked[1] < 8 ? 0 : 2) : -1;
            for (int i = 0; i < 4; i++) if (board.taken(i) && (quarter >= 0 ? i == quarter : row < 0 || i / 2 == row)) {
                if (context.getPlayer() != null && !level.isClientSide())
                    context.getPlayer().displayClientMessage(Component.translatable("criticality.face_panel.taken")
                            .withStyle(net.minecraft.ChatFormatting.GOLD), true);
                return InteractionResult.FAIL;
            }
            if (!level.isClientSide()) {
                FacePanel panel = kind.create();
                panel.placed(context.getItemInHand());
                if (quarter >= 0) {
                    panel.quarter = quarter;
                    board.quarters[quarter] = panel;
                } else if (row < 0) board.panel = panel;
                else {
                    panel.row = row;
                    board.halves[row] = panel;
                }
                board.sync();
                level.updateNeighborsAt(pos, state.getBlock());
                if (context.getPlayer() == null || !context.getPlayer().isCreative()) context.getItemInHand().shrink(1);
                level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.8f, 1.1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
    }

    // ── The Rod Motion Controls ───────────────────────────────────────────────

    static final class Motion extends FacePanel {
        final RodSelect.Motion motion = new RodSelect.Motion();

        @Override
        Kind kind() {
            return Kind.MOTION;
        }

        @Override
        float top() {
            return RodSelect.MOTION_TOP;
        }

        private static ReactorControllerBlockEntity reactor(MimicBoard.BoardBlockEntity host) {
            return ControlRoom.reactor(host.getLevel(), host.points());
        }

        @Override
        boolean tick(MimicBoard.BoardBlockEntity host) {
            Level level = host.getLevel();
            boolean changed = motion.release(level.getGameTime());
            if (level.getGameTime() % 10 == Math.floorMod(host.getBlockPos().hashCode(), 10)) {
                boolean now = reactor(host) != null;
                changed |= now != motion.reached;
                motion.reached = now;
            }
            return changed;
        }

        @Override
        void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y) {
            RodSelect.Control control = RodSelect.control(x, y);
            if (control == null) return;
            Level level = host.getLevel();
            motion.use(level, host.getBlockPos(), player, control, reactor(host), () -> ControlRoom.noReactor(level, host.points()), host::sync);
        }

        @Override
        List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y) {
            return motion.label(RodSelect.control(x, y));
        }

        @Override
        void save(CompoundTag tag, boolean client) {
            if (client) motion.save(tag);
        }

        @Override
        void load(CompoundTag tag) {
            motion.load(tag);
        }
    }

    // ── The Rod Select Panel ──────────────────────────────────────────────────

    /**
     * A Rod Select Panel over a face. Faces side by side that hold one join into one panel, as the
     * blocks do: a row of desks, or a rectangle of boards. Its top left face keeps and draws the keys.
     */
    static final class Select extends FacePanel {
        final RodSelect.Keys keys = new RodSelect.Keys();

        @Override
        Kind kind() {
            return Kind.SELECT;
        }

        @Override
        float top() {
            return RodSelect.SELECT_TOP;
        }

        /** Whether the face at p joins the panel over the face of host: the same kind of block, facing the same way, with one too. */
        private static boolean joins(BlockGetter level, MimicBoard.BoardBlockEntity host, BlockPos p) {
            BlockState state = host.getBlockState(), other = level.getBlockState(p);
            // Desks join along their row only: one on another would be a step apart
            if (state.getBlock() instanceof ControlDesk.DeskBlock && p.getY() != host.getBlockPos().getY()) return false;
            return other.getBlock() == state.getBlock() && MimicBoard.second(other) == null && MimicBoard.front(other) == MimicBoard.front(state)
                    && level.getBlockEntity(p) instanceof MimicBoard.BoardBlockEntity board && board.panel instanceof Select;
        }

        /**
         * The panel the face of host is part of: the rectangle of faces it is in. Where that rectangle
         * has a gap, the faces join along their row only.
         */
        static HeatDisplay.Screen group(MimicBoard.BoardBlockEntity host) {
            BlockPos pos = host.getBlockPos();
            BlockState state = host.getBlockState();
            if (host.getLevel() == null || MimicBoard.second(state) != null) return new HeatDisplay.Screen(pos, 1, 1);
            java.util.function.Predicate<BlockPos> joins = p -> joins(host.getLevel(), host, p);
            HeatDisplay.Screen screen = whole(pos, state, joins);
            if (screen != null) return screen;
            BlockPos down = HeatDisplay.step(state, true);
            screen = whole(pos, state, joins.and(p -> p.subtract(pos).getX() * down.getX() + p.subtract(pos).getY() * down.getY()
                    + p.subtract(pos).getZ() * down.getZ() == 0));
            return screen != null ? screen : new HeatDisplay.Screen(pos, 1, 1);
        }

        /** The screen of the faces that join pos, if pos is on it and every face of it joins. */
        private static HeatDisplay.Screen whole(BlockPos pos, BlockState state, java.util.function.Predicate<BlockPos> joins) {
            HeatDisplay.Screen screen = HeatDisplay.Screen.of(pos, state, joins);
            if (screen.place(state, pos) == null) return null;
            for (BlockPos p : screen.blocks(state)) if (!joins.test(p)) return null;
            return screen;
        }

        /** The panel that keeps the keys of a group. */
        private static Select keeper(Level level, HeatDisplay.Screen screen) {
            return level.getBlockEntity(screen.origin()) instanceof MimicBoard.BoardBlockEntity board && board.panel instanceof Select select ? select : null;
        }

        RodSelect.Layout layout(HeatDisplay.Screen screen) {
            return RodSelect.Layout.of(screen.width() * 16f, screen.height() * 16f, keys.columns, keys.depth, screen.width(), screen.height());
        }

        /** The reactor any face of the panel is cabled to. */
        private static ReactorControllerBlockEntity reactor(Level level, HeatDisplay.Screen screen, BlockState state) {
            List<BlockPos> points = new java.util.ArrayList<>();
            for (BlockPos p : screen.blocks(state))
                if (level.getBlockEntity(p) instanceof MimicBoard.BoardBlockEntity board) points.addAll(board.points());
            return ControlRoom.reactor(level, points);
        }

        @Override
        boolean tick(MimicBoard.BoardBlockEntity host) {
            Level level = host.getLevel();
            if (level.getGameTime() % 5 != Math.floorMod(host.getBlockPos().hashCode(), 5)) return false;
            HeatDisplay.Screen screen = group(host);
            // Only the top left face has anything to show
            return keys.update(screen.origin().equals(host.getBlockPos()) ? reactor(level, screen, host.getBlockState()) : null);
        }

        /** The index of the key seen at a point of the face of host, and the panel that keeps it; null for none. */
        private static Object[] key(MimicBoard.BoardBlockEntity host, float x, float y) {
            HeatDisplay.Screen screen = group(host);
            int[] place = screen.place(host.getBlockState(), host.getBlockPos());
            Select keeper = keeper(host.getLevel(), screen);
            if (place == null || keeper == null) return null;
            return new Object[]{keeper, screen, keeper.keys.at(keeper.layout(screen), place[0] * 16f + x, place[1] * 16f + y)};
        }

        @Override
        void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y) {
            Object[] seen = key(host, x, y);
            if (seen == null || (int) seen[2] < 0) return;
            Select keeper = (Select) seen[0];
            HeatDisplay.Screen screen = (HeatDisplay.Screen) seen[1];
            Level level = host.getLevel();
            ReactorControllerBlockEntity reactor = reactor(level, screen, host.getBlockState());
            keeper.keys.press(level, host.getBlockPos(), player, (int) seen[2], reactor, () -> ControlRoom.noReactor(level, host.points()), () -> {
                if (keeper.keys.update(reactor) && level.getBlockEntity(screen.origin()) instanceof MimicBoard.BoardBlockEntity origin) origin.sync();
            });
        }

        @Override
        List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y) {
            Object[] seen = key(host, x, y);
            return seen == null ? null : ((Select) seen[0]).keys.label((int) seen[2]);
        }

        @Override
        void save(CompoundTag tag, boolean client) {
            if (client) keys.save(tag);
        }

        @Override
        void load(CompoundTag tag) {
            keys.load(tag);
        }
    }

    // ── The Setpoint Keypad ───────────────────────────────────────────────────

    /** A Setpoint Keypad over a face: it reaches its reactor over the cables of the desk or board. */
    static final class Keypad extends FacePanel {
        final SetpointKeypad.Pad pad = new SetpointKeypad.Pad();

        @Override
        Kind kind() {
            return Kind.KEYPAD;
        }

        @Override
        float top() {
            return SetpointKeypad.KEY_TOP;
        }

        @Override
        void placed(ItemStack stack) {
            pad.link = ReactorGauge.GaugeItem.link(stack);
        }

        @Override
        boolean tick(MimicBoard.BoardBlockEntity host) {
            Level level = host.getLevel();
            return level.getGameTime() % 5 == Math.floorMod(host.getBlockPos().hashCode(), 5) && pad.refresh(level, host.points(), false);
        }

        @Override
        void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y) {
            int key = SetpointKeypad.keyAt(x, y);
            if (key == SetpointKeypad.NONE) return;
            pad.press(host.getLevel(), host.getBlockPos(), host.points(), key, player);
            host.sync();
        }

        @Override
        List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y) {
            return null;
        }

        @Override
        void save(CompoundTag tag, boolean client) {
            pad.save(tag, client);
        }

        @Override
        void load(CompoundTag tag) {
            pad.load(tag);
        }
    }

    // ── Controls with a block entity of their own ─────────────────────────────

    /**
     * A control that as a block keeps what it shows in a {@link ControlRoom.LinkedBlockEntity}: lying
     * here it keeps one of its own, made for the desk or board, that reaches the reactor over the
     * cables of the desk or board and works and is drawn as the block's. The Mode Panel and Switch
     * Panel and the Annunciator Controls take half the face, drawn a little smaller to fit.
     */
    static final class Linked extends FacePanel {
        /** How much smaller one is drawn over half a face: it is nine pixels high as a block. */
        static final float HALF_SCALE = 8f / 9f;
        private final Kind kind;
        private ControlRoom.LinkedBlockEntity look;
        private CompoundTag kept = new CompoundTag();
        /** Set when what it shows changed in a tick. */
        private boolean dirty;

        Linked(Kind kind) {
            this.kind = kind;
        }

        @Override
        Kind kind() {
            return kind;
        }

        float scale() {
            return kind.half() ? HALF_SCALE : 1f;
        }

        @Override
        float top() {
            return kind == Kind.SOURCE_RANGE ? 2.6f : 4f * scale();
        }

        /** Its block entity, made for the desk or board the first time it is asked. */
        ControlRoom.LinkedBlockEntity look(MimicBoard.BoardBlockEntity host) {
            if (look == null || !look.getBlockPos().equals(host.getBlockPos())) {
                Block block = kind.block();
                look = (ControlRoom.LinkedBlockEntity) ((net.minecraft.world.level.block.EntityBlock) block)
                        .newBlockEntity(host.getBlockPos(), block.defaultBlockState());
                look.handleUpdateTag(kept, null);
                look.onChanged = () -> dirty = true;
            }
            Level level = host.getLevel();
            if (level != null && look.getLevel() != level) look.setLevel(level);
            if (level != null && !level.isClientSide()) look.from = host.points();
            return look;
        }

        /** A point of the face, in pixels from its top left, as pixels of the control from its middle. */
        float[] local(float x, float y) {
            float middle = kind.half() ? row * 8f + 4f : 8f;
            return new float[]{(x - 8f) / scale(), (y - middle) / scale()};
        }

        /** Client: what it does there on its own, as a Source Range Monitor's speaker clicks. */
        void clientTick(MimicBoard.BoardBlockEntity host) {
            if (kind == Kind.SOURCE_RANGE) look(host).tick();
        }

        @Override
        boolean tick(MimicBoard.BoardBlockEntity host) {
            look(host).tick();
            boolean was = dirty;
            dirty = false;
            return was;
        }

        @Override
        void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y) {
            ControlRoom.LinkedBlockEntity be = look(host);
            float[] at = local(x, y);
            switch (kind) {
                case MODES, SWITCHES -> {
                    ControlRoom.Switch sw = ControlRoom.Switch.at(at[0], at[1], kind == Kind.MODES);
                    if (sw != null) ControlRoom.SwitchPanelBlock.press(be, host.getBlockPos(), player, sw);
                }
                case ANNUNCIATOR_CONTROLS -> {
                    Annunciator.Button button = Annunciator.Button.at(at[0], at[1]);
                    if (button != null) Annunciator.ControlsBlock.press((Annunciator.ControlsBlockEntity) be, host.getBlockPos(), player, button);
                }
                case SOURCE_RANGE -> {
                    SourceRange.MonitorBlockEntity monitor = (SourceRange.MonitorBlockEntity) be;
                    monitor.speaker(!monitor.speaker);
                    player.displayClientMessage(Component.translatable("criticality.source_range.speaker_"
                            + (monitor.speaker ? "on" : "off")).withStyle(net.minecraft.ChatFormatting.GOLD), true);
                }
                default -> {}
            }
            dirty = false;
            host.sync();
        }

        @Override
        List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y) {
            ControlRoom.LinkedBlockEntity be = look(host);
            if (kind == Kind.ANNUNCIATOR_CONTROLS) return Annunciator.label(local(x, y));
            return ControlRoom.label(be, be.getBlockState(), local(x, y));
        }

        @Override
        void save(CompoundTag tag, boolean client) {
            tag.merge(look != null ? look.getUpdateTag(look.getLevel() == null ? null : look.getLevel().registryAccess()) : kept);
            tag.putInt("Row", row);
        }

        @Override
        void load(CompoundTag tag) {
            kept = tag.copy();
            row = tag.getInt("Row");
            if (look != null) look.handleUpdateTag(tag, null);
        }
    }

    // ── The Rod Lever, in a quarter ───────────────────────────────────────────

    /**
     * A Rod Lever set into a quarter: drawn a little smaller, it sends on its frequencies as the block
     * does, from the desk or board, through its own block entity that is never placed.
     */
    static final class Lever extends FacePanel {
        /** How much smaller than the block it is drawn: its ten pixels into a quarter's eight. */
        static final float SCALE = 0.75f;
        private RodLeverBlockEntity look;
        private CompoundTag kept = new CompoundTag();
        /** 0 down, 1 stop, 2 up, as the block's. */
        int position = 1;

        @Override
        Kind kind() {
            return Kind.ROD_LEVER;
        }

        @Override
        float top() {
            return 0f;
        }

        BlockState state() {
            return Criticality.ROD_LEVER.get().defaultBlockState().setValue(RodLeverBlock.POSITION, position);
        }

        /** Its block entity, made for the desk or board the first time it is asked. */
        RodLeverBlockEntity look(MimicBoard.BoardBlockEntity host) {
            Level level = host.getLevel();
            if (look == null || !look.getBlockPos().equals(host.getBlockPos())) {
                look = new RodLeverBlockEntity(Criticality.ROD_LEVER_BE.get(), host.getBlockPos(), state());
                look.links.points = host::points;
                if (level != null) {
                    look.setLevel(level);
                    look.links.load(kept, level.registryAccess());
                }
            }
            if (level != null && look.getLevel() != level) look.setLevel(level);
            return look;
        }

        /** The frequencies of its channels. */
        RodLinks links(MimicBoard.BoardBlockEntity host) {
            return look(host).links;
        }

        /** Its frequencies as last sent to clients, to tell when the wrench screen changed them. */
        private int sent;

        @Override
        boolean tick(MimicBoard.BoardBlockEntity host) {
            RodLeverBlockEntity be = look(host);
            if (be.isRemoved()) be.clearRemoved();
            be.links.join();
            int now = 1;
            for (int i = 0; i < be.links.channelCount() * 2; i++) now = now * 31 + ItemStack.hashItemAndComponents(be.links.get(i));
            boolean changed = now != sent;
            sent = now;
            return changed;
        }

        @Override
        void removed() {
            if (look == null) return;
            look.links.leave();
            look.setRemoved();
        }

        @Override
        void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y) {
            int next = Math.max(0, Math.min(2, position + (player.isShiftKeyDown() ? -1 : 1)));
            if (next == position) return;
            int was = position;
            position = next;
            RodLeverBlockEntity be = look(host);
            be.setBlockState(state());
            host.getLevel().playSound(null, host.getBlockPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, 0.5f + next * 0.15f);
            be.links.transmit();
            LogRecorder.lever(host.getLevel(), host.points(), player, be.links, was, next);
            host.sync();
        }

        @Override
        List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y) {
            List<Component> lines = new java.util.ArrayList<>();
            lines.add(Component.translatable("block.criticality.rod_lever").withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD));
            lines.add(Component.translatable("criticality.rod_lever.position." + position).withStyle(net.minecraft.ChatFormatting.GRAY));
            RodLinks links = links(host);
            if (!links.configured(RodLinks.UP) && !links.configured(RodLinks.DOWN))
                lines.add(Component.translatable("criticality.rod_lever.no_frequency").withStyle(net.minecraft.ChatFormatting.DARK_RED));
            return lines;
        }

        @Override
        void save(CompoundTag tag, boolean client) {
            if (look != null && look.getLevel() != null) look.links.save(tag, look.getLevel().registryAccess());
            else tag.merge(kept);
            tag.putInt("Position", position);
            tag.putInt("Quarter", quarter);
        }

        @Override
        void load(CompoundTag tag) {
            kept = tag.copy();
            position = tag.contains("Position") ? tag.getInt("Position") : 1;
            quarter = tag.getInt("Quarter");
            if (look != null) {
                look.setBlockState(state());
                if (look.getLevel() != null && look.getLevel().isClientSide()) look.links.load(tag, look.getLevel().registryAccess());
            }
        }
    }
}
