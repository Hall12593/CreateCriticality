package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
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
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Panel controls: small square plates, four to a block face like the gauges, each working one
 * thing or several out in the plant over the Signal Cables. Sneak-right-click them with the control
 * in hand to link it (valves, pumps, Panel Relays, in any mix), then place the control anywhere its
 * cables reach them. A wrench opens its name and a list to tick more.
 *
 * <ul>
 * <li>Speed Lever: a T-handle over a scale of five notches, 0 to 100 percent; right-click moves
 * it up a notch, sneak-right-click down. Sets the level.</li>
 * <li>Switch Lever: on or off, with a green and a red lamp. Sets the level full or nothing.</li>
 * <li>Control Knob: springs back to the middle; right-click turns it up a step, sneak-right-click
 * down a step.</li>
 * <li>Push Button: a press. A dye paints its cap.</li>
 * <li>Breaker Control: a button to close or start and one to open or stop, under two lamps that
 * show how the machines stand.</li>
 * <li>SCRAM Button: set into a quarter, it SCRAMs the reactor the cables reach, under a cover that
 * is always there. It links to nothing.</li>
 * </ul>
 */
public final class PanelControls {

    private PanelControls() {}

    /** Something a panel control can work. Each control acts through one of these. */
    interface Target {
        /** A lever set it to this, 0 to 100 percent. */
        void set(int percent);

        /** A knob turned it a step up (1) or down (-1): a tenth for a valve or a pump, one for a relay. */
        void step(int direction);

        /** A button pressed. */
        void press();

        /** What a player sees linked, as in "Linked to {name}". */
        Component targetName();

        /** Whether it is set to anything above nothing, which a button turns it off from. */
        boolean on();

        /** Whether it does what it was set to do: a pump set to run may have nothing to turn it. */
        default boolean working() {
            return on();
        }

        /** Whether it is set to match a lever that gets to it again. A breaker never moves unless somebody works it. */
        default boolean follows() {
            return true;
        }

        /** Whether a button turns it on and off, not only sends a pulse. */
        default boolean toggles() {
            return true;
        }
    }

    enum Kind {
        SPEED_LEVER, SWITCH, KNOB, BUTTON, BREAKER, SCRAM;

        /** Whether sneaking works it the other way, so cannot close its cover. */
        boolean sneakMoves() {
            return this == SPEED_LEVER || this == KNOB;
        }

        String id() {
            return switch (this) {
                case SPEED_LEVER -> "speed_lever";
                case SWITCH -> "switch_lever";
                case KNOB -> "control_knob";
                case BUTTON -> "push_button";
                case BREAKER -> "breaker_control";
                case SCRAM -> "scram_button";
            };
        }

        Item item() {
            return switch (this) {
                case SPEED_LEVER -> Criticality.SPEED_LEVER_ITEM.get();
                case SWITCH -> Criticality.SWITCH_LEVER_ITEM.get();
                case KNOB -> Criticality.CONTROL_KNOB_ITEM.get();
                case BUTTON -> Criticality.PUSH_BUTTON_ITEM.get();
                case BREAKER -> Criticality.BREAKER_CONTROL_ITEM.get();
                case SCRAM -> Criticality.SCRAM_BUTTON_ITEM.get();
            };
        }

        /** Whether it stays where it was put, so that a machine can be out of step with it. */
        boolean stays() {
            return this == SPEED_LEVER || this == SWITCH;
        }

        /** Whether it has a green and a red lamp. */
        boolean lamps() {
            return this == SWITCH || this == BREAKER;
        }

        static Kind of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }
    }

    /** Notches of the speed lever: 0, 25, 50, 75 and 100 percent. */
    static final int NOTCHES = 4;
    /** PARTLY: the signal gets to some of what it works, not all. */
    static final int OK = 0, UNLINKED = 1, NO_SIGNAL = 2, PARTLY = 3;
    /** Things one control can work. */
    static final int MOST = 32;

    /** What a lever in this position sets, 0 to 100 percent. */
    static int percent(Kind kind, int position) {
        return kind == Kind.SPEED_LEVER ? position * 100 / NOTCHES : position > 0 ? 100 : 0;
    }

    /**
     * The quarter a hit is on. The point is moved a hair into the box it struck first: a control's
     * side face lies right on the line between quarters, so read as it is, a click on the side of
     * a back-row control would count for the empty quarter in front of it.
     */
    static int aimed(BlockState state, BlockPos pos, HitResult hit) {
        net.minecraft.world.phys.Vec3 at = hit.getLocation();
        if (hit instanceof BlockHitResult block) {
            net.minecraft.core.Vec3i n = block.getDirection().getNormal();
            at = at.subtract(n.getX() * 0.01, n.getY() * 0.01, n.getZ() * 0.01);
        }
        return ReactorGauge.Frame.of(state).slotAt(pos, at);
    }

    /** The target at pos, if it is loaded and is one. */
    static Target target(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.isLoaded(pos)) return null;
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof Target t ? t : MotorSupply.AVAILABLE && be != null ? GridMachines.target(level, pos) : null;
    }

    // ── One control ───────────────────────────────────────────────────────────

    /** Looks (two a second) without a signal before a lever counts its target as cut off. */
    private static final int CUT_OFF_LOOKS = 10;
    /** Ticks a lifted cover stays up after it was lifted or the control used. */
    private static final int COVER_TICKS = 200;

    /** One of the things a control works. */
    static final class Link {
        final BlockPos at;
        /**
         * It has not heard where the control stands: newly linked, moved while cut off, or out of signal
         * a while. Once it answers it is set to match. Not so after merely loading the world, when
         * something else may have set it since.
         */
        boolean behind = true;
        /** Looks in a row with no signal. */
        private int cutOff;

        Link(BlockPos at) {
            this.at = at.immutable();
        }
    }

    static class Slot {
        Kind kind = Kind.BUTTON;
        final List<Link> links = new ArrayList<>();
        /** How many of them the signal gets to. */
        int reached;
        /** How many of those run, or let something through; and how many do not do what a lever says. */
        int working, astray;
        /** Only for emergencies: red, under a cover to lift first. */
        boolean emergency;
        /** Lamps the other way round, red for closed or running, as many real plants have them. */
        boolean swapped;
        /** Whether the cover is up, and for how long still. Down again after loading. */
        boolean open;
        private long openUntil;
        /** Lever notch (0 to 4), or switch 0 off / 1 on. */
        int position;
        int paint = -1;
        /** What a player named it with a wrench; empty for none. */
        String name = "";
        // What the client draws
        int state = UNLINKED;
        /** Client: when the knob was last turned and which way, and when the button was pressed, for the animation. */
        long movedAt = -1000;
        /** Steps a knob was turned in one go, for the Log Recorders, and when last. */
        int turned;
        long turnedAt = -100;
        int moved;

        /** Where the things it works are. */
        List<BlockPos> at() {
            return links.stream().map(link -> link.at).toList();
        }

        /** Links it to these. Those it worked before are left as they are. */
        void link(List<BlockPos> to) {
            Map<BlockPos, Link> old = links.stream().collect(Collectors.toMap(link -> link.at, link -> link, (a, b) -> a));
            links.clear();
            for (BlockPos at : to.stream().distinct().limit(MOST).toList()) links.add(old.getOrDefault(at, new Link(at)));
        }

        ItemStack toStack() {
            ItemStack stack = new ItemStack(kind.item());
            if (!links.isEmpty()) ControlItem.setLinks(stack, at());
            if (paint >= 0) ControlItem.setPaint(stack, paint);
            if (kind != Kind.SCRAM && (emergency || swapped)) CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                if (emergency) tag.putBoolean("Emergency", true);
                if (swapped) tag.putBoolean("Swapped", true);
            });
            if (!name.isEmpty()) stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
            return stack;
        }

        CompoundTag save(boolean client) {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Kind", kind.ordinal());
            ListTag all = new ListTag();
            for (Link link : links) {
                CompoundTag one = new CompoundTag();
                one.putLong("At", link.at.asLong());
                one.putBoolean("Behind", link.behind);
                all.add(one);
            }
            if (!all.isEmpty()) tag.put("Links", all);
            tag.putInt("Position", position);
            tag.putInt("Paint", paint);
            if (!name.isEmpty()) tag.putString("Name", name);
            if (emergency) tag.putBoolean("Emergency", true);
            if (swapped) tag.putBoolean("Swapped", true);
            if (client) {
                tag.putInt("Working", working);
                tag.putInt("Astray", astray);
                tag.putBoolean("Open", open);
                tag.putInt("State", state);
                tag.putInt("Reached", reached);
                tag.putLong("MovedAt", movedAt);
                tag.putInt("Moved", moved);
            }
            return tag;
        }

        static Slot load(CompoundTag tag) {
            Slot slot = new Slot();
            slot.kind = Kind.of(tag.getInt("Kind"));
            for (Tag t : tag.getList("Links", Tag.TAG_COMPOUND)) {
                Link link = new Link(BlockPos.of(((CompoundTag) t).getLong("At")));
                link.behind = ((CompoundTag) t).getBoolean("Behind");
                slot.links.add(link);
            }
            // Saved when a control had one link only
            if (tag.contains("Link")) {
                Link link = new Link(BlockPos.of(tag.getLong("Link")));
                link.behind = tag.getBoolean("Behind");
                slot.links.add(link);
            }
            slot.position = tag.getInt("Position");
            slot.paint = tag.contains("Paint") ? tag.getInt("Paint") : -1;
            slot.name = tag.getString("Name");
            slot.state = tag.contains("State") ? tag.getInt("State") : UNLINKED;
            slot.reached = tag.getInt("Reached");
            slot.working = tag.getInt("Working");
            slot.astray = tag.getInt("Astray");
            slot.emergency = tag.getBoolean("Emergency");
            slot.swapped = tag.getBoolean("Swapped");
            slot.open = tag.getBoolean("Open");
            slot.movedAt = tag.contains("MovedAt") ? tag.getLong("MovedAt") : -1000;
            slot.moved = tag.getInt("Moved");
            return slot;
        }

        /** The thing linked, if it is there and the cables from these blocks reach it; else null. */
        static Target target(Level level, List<BlockPos> from, Link link) {
            return PanelControls.target(level, link.at) instanceof Target target && SignalNetwork.reaches(level, from, link.at) ? target : null;
        }

        /** Everything linked in turn, null for what is out of reach; notes how it stands. */
        private List<Target> look(Level level, List<BlockPos> from) {
            if (kind == Kind.SCRAM) {
                // Not linked: it works the one reactor the cables reach, and its lamp shows a SCRAM standing
                ReactorControllerBlockEntity reactor = ControlRoom.reactor(level, from);
                reached = reactor == null ? 0 : 1;
                working = reactor != null && !reactor.scram.isEmpty() ? 1 : 0;
                astray = 0;
                state = reactor == null ? NO_SIGNAL : OK;
                return List.of();
            }
            List<Target> found = new ArrayList<>(links.size());
            for (Link link : links) found.add(target(level, from, link));
            reached = working = astray = 0;
            for (Target target : found) {
                if (target == null) continue;
                reached++;
                boolean works = target.working();
                if (works) working++;
                if (kind.stays() && works != position > 0) astray++;
            }
            state = links.isEmpty() ? UNLINKED : reached == 0 ? NO_SIGNAL : reached < links.size() ? PARTLY : OK;
            return found;
        }
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class PanelBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock {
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
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return true;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            boolean[] used = panel(level, pos) instanceof PanelBlockEntity panel ? panel.used() : new boolean[]{true, true, true, true};
            VoxelShape shape = Shapes.empty();
            for (int slot = 0; slot < 4; slot++)
                if (used[slot]) shape = Shapes.or(shape, slotShape(state, slot));
            return shape.isEmpty() ? slotShape(state, 0) : shape;
        }

        /** A quarter of the face, standing out far enough to take hold of the handle. */
        private static VoxelShape slotShape(BlockState state, int slot) {
            ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
            float u0 = (slot & 1) == 0 ? -0.5f : 0f, v0 = (slot & 2) == 0 ? -0.5f : 0f;
            Vector3f back = new Vector3f(f.normal()).mul(-0.5f), front = new Vector3f(f.normal()).mul(-0.5f + 5f / 16f);
            Vector3f a = new Vector3f(f.right()).mul(u0).add(new Vector3f(f.down()).mul(v0)).add(back);
            Vector3f b = new Vector3f(f.right()).mul(u0 + 0.5f).add(new Vector3f(f.down()).mul(v0 + 0.5f)).add(front);
            return Shapes.box(Math.min(a.x, b.x) + 0.5, Math.min(a.y, b.y) + 0.5, Math.min(a.z, b.z) + 0.5,
                    Math.max(a.x, b.x) + 0.5, Math.max(a.y, b.y) + 0.5, Math.max(a.z, b.z) + 0.5);
        }

        /** A dye paints the plate (a button's cap) you aim at; a sponge wipes it. */
        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                  InteractionHand hand, BlockHitResult hit) {
            if (ControlRoom.isWrench(stack) && !player.isShiftKeyDown() && panel(level, pos) instanceof PanelBlockEntity named) {
                int index = aimed(state, pos, hit);
                if (named.slots[index] == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
                if (player instanceof net.minecraft.server.level.ServerPlayer server) ControlSetupPacket.open(server, named, index);
                return ItemInteractionResult.sidedSuccess(level.isClientSide());
            }
            boolean dye = stack.getItem() instanceof DyeItem, sponge = stack.is(Items.SPONGE);
            if (!(dye || sponge) || !(panel(level, pos) instanceof PanelBlockEntity panel))
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            Slot slot = panel.slots[aimed(state, pos, hit)];
            if (slot == null || slot.kind == Kind.SCRAM) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            int paint = dye ? ((DyeItem) stack.getItem()).getDyeColor().getId() : -1;
            if (slot.paint == paint) return ItemInteractionResult.FAIL;
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            slot.paint = paint;
            panel.sync();
            if (dye && !player.isCreative()) stack.shrink(1);
            level.playSound(null, pos, dye ? SoundEvents.DYE_USE : SoundEvents.SPONGE_ABSORB, SoundSource.BLOCKS, 0.8f, 1.2f);
            return ItemInteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!(panel(level, pos) instanceof PanelBlockEntity panel)) return InteractionResult.PASS;
            int index = aimed(state, pos, hit);
            if (panel.slots[index] == null) return InteractionResult.PASS;
            if (!level.isClientSide()) {
                // Of a Breaker Control's two buttons the right one opens
                boolean right = MimicBoard.pixels(state, pos, hit.getLocation())[0] % 8 >= 4;
                if (!panel.covered(index, player)) panel.use(index, panel.slots[index].kind == Kind.BREAKER ? right : player.isShiftKeyDown(), player);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        /** Breaking takes off only the control you are looking at, until it is the last one. */
        @Override
        public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest,
                                           FluidState fluid) {
            if (panel(level, pos) instanceof PanelBlockEntity panel) {
                HitResult hit = player.pick(player.blockInteractionRange(), 1f, false);
                int index = aimed(state, pos, hit);
                if (panel.slots[index] == null) for (int i = 0; i < 4; i++) if (panel.slots[i] != null) index = i;
                if (panel.count() > 1) {
                    if (!level.isClientSide()) {
                        if (!player.isCreative()) Block.popResource(level, pos, panel.slots[index].toStack());
                        panel.slots[index] = null;
                        panel.sync();
                    }
                    level.playSound(player, pos, getSoundType(state, level, pos, player).getBreakSound(), SoundSource.BLOCKS, 0.8f, 1f);
                    return false;
                }
                if (player.isCreative()) java.util.Arrays.fill(panel.slots, null);
            }
            return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (!state.is(newState.getBlock()) && panel(level, pos) instanceof PanelBlockEntity panel)
                for (Slot slot : panel.slots) if (slot != null) Block.popResource(level, pos, slot.toStack());
            super.onRemove(state, level, pos, newState, moving);
        }

        @Override
        public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
            if (panel(level, pos) instanceof PanelBlockEntity panel) {
                Slot slot = panel.slots[aimed(state, pos, target)];
                if (slot != null) return slot.toStack();
            }
            return new ItemStack(Criticality.PUSH_BUTTON_ITEM.get());
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PanelBlockEntity(Criticality.CONTROL_PANEL_BE.get(), pos, state);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            if (level.isClientSide() || type != Criticality.CONTROL_PANEL_BE.get()) return null;
            return (BlockEntityTicker<T>) (BlockEntityTicker<PanelBlockEntity>) (l, p, s, be) -> be.tick();
        }
    }

    // ── The block entity ──────────────────────────────────────────────────────

    /** The controls at pos: a panel's, or those set into a Mimic Board. Null for neither. */
    static PanelBlockEntity panel(BlockGetter level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof PanelBlockEntity panel ? panel : be instanceof MimicBoard.BoardBlockEntity board ? board.controls : null;
    }

    public static class PanelBlockEntity extends BlockEntity {
        final Slot[] slots = new Slot[4];
        /** The Mimic Board this is a part of, or null for a panel of its own. */
        MimicBoard.BoardBlockEntity board;

        public PanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        /** The blocks a cable may come to for these: any block of the board they are set into. */
        List<BlockPos> points() {
            return board == null ? List.of(worldPosition) : board.points();
        }

        boolean[] used() {
            boolean[] used = new boolean[4];
            for (int i = 0; i < 4; i++) used[i] = slots[i] != null;
            return used;
        }

        int count() {
            int n = 0;
            for (Slot slot : slots) if (slot != null) n++;
            return n;
        }

        /**
         * Whether an emergency control's cover took the click. Sneaking lifts it, and closes it again,
         * but on a Speed Lever or Control Knob sneaking moves the control down: theirs only falls shut.
         */
        boolean covered(int index, Player player) {
            Slot slot = slots[index];
            if (slot == null || level == null || !slot.emergency) return false;
            if (player.isShiftKeyDown() && (!slot.open || !slot.kind.sneakMoves())) {
                cover(slot, !slot.open);
                slot.openUntil = level.getGameTime() + COVER_TICKS;
                player.displayClientMessage(Component.translatable(slot.open ? "criticality.control.uncovered"
                        : "criticality.control.covered").withStyle(ChatFormatting.GOLD), true);
                sync();
                return true;
            }
            if (!slot.open) {
                player.displayClientMessage(Component.translatable("criticality.scram_button.covered").withStyle(ChatFormatting.GOLD), true);
                return true;
            }
            slot.openUntil = level.getGameTime() + COVER_TICKS;
            return false;
        }

        private void cover(Slot slot, boolean open) {
            slot.open = open;
            level.playSound(null, worldPosition, open ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.4f, 1.6f);
        }

        /** Sets whether the control in slot index is for emergencies only, and which way round its lamps are. */
        void options(int index, boolean emergency, boolean swapped) {
            Slot slot = slots[index];
            if (slot != null && slot.kind == Kind.SCRAM) emergency = true;
            if (slot == null || level == null || slot.emergency == emergency && slot.swapped == swapped) return;
            slot.emergency = emergency;
            slot.swapped = swapped && slot.kind.lamps();
            slot.open = false;
            sync();
        }

        /** Works the control in slot index: up, or down when sneaking. Down on a Breaker Control is its button to open. */
        void use(int index, boolean down, Player player) {
            Slot slot = slots[index];
            if (slot == null || level == null) return;
            long now = level.getGameTime();
            if (slot.kind == Kind.SCRAM) {
                scram(slot, now, player);
                return;
            }
            List<Target> all = slot.look(level, points()), targets = all.stream().filter(Objects::nonNull).toList();
            int stood = slot.position;
            boolean ran = targets.stream().anyMatch(Target::on);
            switch (slot.kind) {
                case SPEED_LEVER -> {
                    int next = Math.max(0, Math.min(NOTCHES, slot.position + (down ? -1 : 1)));
                    if (next == slot.position) return;
                    slot.position = next;
                    sound(Criticality.CONTROL_LEVER_SOUND.get(), 0.9f + 0.05f * next);
                    for (Target target : targets) target.set(percent(slot.kind, slot.position));
                }
                case SWITCH -> {
                    slot.position = slot.position > 0 ? 0 : 1;
                    sound(Criticality.CONTROL_SWITCH_SOUND.get(), slot.position > 0 ? 1f : 0.85f);
                    for (Target target : targets) target.set(percent(slot.kind, slot.position));
                }
                case KNOB -> {
                    slot.moved = down ? -1 : 1;
                    slot.movedAt = now;
                    sound(Criticality.CONTROL_KNOB_SOUND.get(), down ? 0.9f : 1.05f);
                    for (Target target : targets) target.step(slot.moved);
                }
                case BUTTON -> {
                    slot.movedAt = now;
                    sound(Criticality.CONTROL_BUTTON_SOUND.get(), 1f);
                    // Some on and some off would only swap: with any on, they all go off first
                    boolean on = targets.stream().anyMatch(target -> target.toggles() && target.on());
                    for (Target target : targets) if (!target.toggles() || target.on() == on) target.press();
                }
                case BREAKER -> {
                    slot.moved = down ? -1 : 1;
                    slot.movedAt = now;
                    sound(Criticality.CONTROL_BUTTON_SOUND.get(), down ? 0.9f : 1.05f);
                    for (Target target : targets) target.set(down ? 0 : 100);
                }
            }
            report(slot, index, player, targets, stood, ran, down);
            for (int i = 0; i < all.size(); i++) slot.links.get(i).behind = all.get(i) == null;
            if (slot.state != OK && player != null)
                player.displayClientMessage((slot.state == PARTLY ? Component.translatable("criticality.control.partly", slot.links.size() - slot.reached, slot.links.size())
                        : Component.translatable(slot.state == UNLINKED ? "criticality.control.unlinked" : "criticality.control.cut_off")).withStyle(ChatFormatting.RED), true);
            else if (player != null && (slot.kind == Kind.BREAKER ? !down : slot.kind.stays() && slot.position > 0) && targets.stream().anyMatch(target -> !target.follows() && !target.on()))
                player.displayClientMessage(Component.translatable(targets.stream().anyMatch(target -> target instanceof TurbineBearingBlockEntity && !target.on())
                        ? "criticality.turbine.trip_repair" : "criticality.mimic.not_charged").withStyle(ChatFormatting.RED), true);
            setChanged();
            sync();
        }

        /** Tells the Log Recorders what was worked, and from what to what. */
        private void report(Slot slot, int index, Player player, List<Target> targets, int stood, boolean ran, boolean down) {
            if (targets.size() >= 10) Milestones.reached(player, "many");
            Component before = null, after;
            boolean toggles = targets.stream().anyMatch(Target::toggles);
            switch (slot.kind) {
                case SPEED_LEVER -> {
                    before = Component.literal(percent(slot.kind, stood) + "%");
                    after = Component.literal(percent(slot.kind, slot.position) + "%");
                }
                case SWITCH -> {
                    before = LogRecorder.onOff(stood > 0);
                    after = LogRecorder.onOff(slot.position > 0);
                }
                case KNOB -> {
                    slot.turned = level.getGameTime() - slot.turnedAt <= 60 ? slot.turned + slot.moved : slot.moved;
                    slot.turnedAt = level.getGameTime();
                    after = Component.translatable("criticality.log.steps", (slot.turned > 0 ? "+" : "") + slot.turned);
                }
                case BUTTON -> {
                    before = toggles ? LogRecorder.onOff(ran) : null;
                    after = toggles ? LogRecorder.onOff(!ran) : Component.translatable("criticality.log.pressed");
                }
                default -> {
                    before = targets.isEmpty() ? null : LogRecorder.onOff(ran);
                    after = LogRecorder.onOff(!down);
                }
            }
            if (targets.isEmpty()) after = Component.translatable("criticality.log.no_signal", after);
            else if (slot.kind == Kind.BREAKER && !down && targets.stream().noneMatch(Target::on)) after = Component.translatable("criticality.log.refused", after);
            Component what = Component.literal(slot.name);
            if (slot.name.isBlank()) {
                what = slot.links.isEmpty() ? Component.translatable("item.criticality." + slot.kind.id())
                        : LogRecorder.named(level, slot.links.getFirst().at, targets.isEmpty() ? Component.translatable("item.criticality." + slot.kind.id()) : targets.getFirst().targetName());
                if (slot.links.size() > 1) what = Component.translatable("criticality.log.more", what, slot.links.size() - 1);
            }
            LogRecorder.action(level, points(), player, what, before, after,
                    slot.kind == Kind.SPEED_LEVER || slot.kind == Kind.KNOB ? "control" + worldPosition.asLong() + "." + index : null);
        }

        /** A SCRAM Button set into a quarter, pressed with its cover up. */
        private void scram(Slot slot, long now, Player player) {
            slot.movedAt = now;
            level.playSound(null, worldPosition, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 1f, 0.6f);
            ReactorControllerBlockEntity reactor = ControlRoom.reactor(level, points());
            if (reactor == null) {
                if (player != null) player.displayClientMessage(ControlRoom.noReactor(level, points()), true);
            } else {
                LogRecorder.action(level, points(), player, Component.translatable("block.criticality.scram_button"), null, Component.translatable("criticality.log.pressed"), null);
                reactor.manualScram();
                if (player != null) player.displayClientMessage(Component.translatable("criticality.scram_button.pressed")
                        .withStyle(ChatFormatting.RED, ChatFormatting.BOLD), true);
            }
            setChanged();
            sync();
        }

        /** Links the control in slot index to these and no others. */
        void link(int index, List<BlockPos> to) {
            Slot slot = slots[index];
            if (slot == null || level == null || slot.kind == Kind.SCRAM || to.equals(slot.at())) return;
            slot.link(to);
            sync();
            level.playSound(null, worldPosition, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, 1.6f);
        }

        /** Names the control in slot index; empty clears it. */
        void name(int index, String name) {
            Slot slot = slots[index];
            if (slot == null || level == null) return;
            name = name.strip();
            if (name.length() > ControlSetupPacket.MAX) name = name.substring(0, ControlSetupPacket.MAX);
            if (name.equals(slot.name)) return;
            slot.name = name;
            setChanged();
            sync();
            level.playSound(null, worldPosition, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.BLOCKS, 0.4f, 1.4f);
        }

        private void sound(SoundEvent event, float pitch) {
            level.playSound(null, worldPosition, event, SoundSource.BLOCKS, 0.7f, pitch * (0.97f + 0.06f * level.random.nextFloat()));
        }

        void tick() {
            if (level == null || level.getGameTime() % 10 != Math.floorMod(worldPosition.hashCode(), 10)) return;
            boolean changed = false;
            List<BlockPos> from = count() == 0 ? List.of() : points();
            for (Slot slot : slots) {
                if (slot == null) continue;
                int state = slot.state, reached = slot.reached, working = slot.working, astray = slot.astray;
                if (slot.open && level.getGameTime() >= slot.openUntil) {
                    cover(slot, false);
                    changed = true;
                }
                List<Target> targets = slot.look(level, from);
                for (int i = 0; i < targets.size(); i++) {
                    Link link = slot.links.get(i);
                    if (targets.get(i) instanceof Target target) {
                        link.cutOff = 0;
                        if (!link.behind) continue;
                        // Back in reach: a lever sets it to where it stands
                        if (slot.kind.stays() && target.follows()) target.set(percent(slot.kind, slot.position));
                        link.behind = false;
                        setChanged();
                    } else if (!link.behind && level.isLoaded(link.at) && ++link.cutOff >= CUT_OFF_LOOKS) {
                        // Radio masts and reactors take a few seconds to come up after loading, hence the wait
                        link.behind = true;
                        setChanged();
                    }
                }
                changed |= state != slot.state || reached != slot.reached || working != slot.working || astray != slot.astray;
            }
            if (changed) sync();
        }

        void sync() {
            if (level == null || level.isClientSide()) return;
            for (Slot slot : slots) if (slot != null) slot.look(level, points());
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            save(tag, false);
        }

        void save(CompoundTag tag, boolean client) {
            ListTag list = new ListTag();
            for (int i = 0; i < 4; i++) {
                if (slots[i] == null) continue;
                CompoundTag one = slots[i].save(client);
                one.putInt("Index", i);
                list.add(one);
            }
            tag.put("Controls", list);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            java.util.Arrays.fill(slots, null);
            for (Tag t : tag.getList("Controls", Tag.TAG_COMPOUND)) {
                CompoundTag one = (CompoundTag) t;
                int i = one.getInt("Index");
                if (i >= 0 && i < 4) slots[i] = Slot.load(one);
            }
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            save(tag, true);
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

    // ── The items ─────────────────────────────────────────────────────────────

    /**
     * Sneak-right-click something a control can work to link it, then place it anywhere. Placed
     * against a control panel that has room, it goes into the quarter you clicked.
     */
    public static class ControlItem extends Item {
        final Kind kind;

        public ControlItem(Kind kind, Item.Properties properties) {
            super(properties);
            this.kind = kind;
        }

        /** Where the things it will work are. */
        static List<BlockPos> links(ItemStack stack) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (tag.contains("Link")) return List.of(BlockPos.of(tag.getLong("Link")));
            return java.util.Arrays.stream(tag.getLongArray("Links")).mapToObj(BlockPos::of).toList();
        }

        static void setLinks(ItemStack stack, List<BlockPos> links) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                tag.remove("Link");
                if (links.isEmpty()) tag.remove("Links");
                else tag.putLongArray("Links", links.stream().mapToLong(BlockPos::asLong).toArray());
            });
        }

        static void setLink(ItemStack stack, BlockPos link) {
            setLinks(stack, List.of(link));
        }

        static int paint(ItemStack stack) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            return tag.contains("Paint") ? tag.getInt("Paint") : -1;
        }

        static void setPaint(ItemStack stack, int paint) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("Paint", paint));
        }

        /** Adds one thing to those it will work, or takes it off if it is one already. */
        private static void select(ItemStack stack, Target target, BlockPos pos, Player player) {
            List<BlockPos> links = new ArrayList<>(links(stack));
            boolean off = links.remove(pos);
            if (!off && links.size() >= MOST) {
                player.displayClientMessage(Component.translatable("criticality.control.full", MOST).withStyle(ChatFormatting.RED), true);
                return;
            }
            if (!off) links.add(pos);
            setLinks(stack, links);
            player.displayClientMessage(links.isEmpty() ? Component.translatable("criticality.control.item_unlinked").withStyle(ChatFormatting.GRAY)
                    : off ? Component.translatable("criticality.control.taken_off", target.targetName(), links.size()).withStyle(ChatFormatting.GRAY)
                    : links.size() == 1 ? Component.translatable("criticality.control.linked", target.targetName()).withStyle(ChatFormatting.GREEN)
                    : Component.translatable("criticality.control.linked_more", target.targetName(), links.size()).withStyle(ChatFormatting.GREEN), true);
            player.level().playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, off ? 0.9f : 1.6f);
        }

        /** Sneaking in the air lets go of everything linked. */
        @Override
        public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (!player.isShiftKeyDown() || links(stack).isEmpty()) return super.use(level, player, hand);
            if (!level.isClientSide()) {
                setLinks(stack, List.of());
                player.displayClientMessage(Component.translatable("criticality.control.item_unlinked").withStyle(ChatFormatting.GRAY), true);
            }
            return net.minecraft.world.InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Player player = context.getPlayer();
            if (player != null && player.isShiftKeyDown() && target(level, pos) instanceof Target target) {
                if (!level.isClientSide()) select(context.getItemInHand(), target, pos.immutable(), player);
                return InteractionResult.sidedSuccess(level.isClientSide());
            }

            InteractionResult into = into(context, kind);
            if (into != null) return into;

            BlockPlaceContext place = new BlockPlaceContext(context);
            if (!place.canPlace()) return InteractionResult.FAIL;
            BlockPos at = place.getClickedPos();
            BlockState state = Criticality.CONTROL_PANEL.get().getStateForPlacement(place);
            if (state == null) return InteractionResult.FAIL;
            if (!level.isClientSide()) {
                level.setBlock(at, state, Block.UPDATE_ALL);
                if (level.getBlockEntity(at) instanceof PanelBlockEntity panel)
                    insert(panel, ReactorGauge.Frame.of(state).slotAt(at, context.getClickLocation()), kind, context.getItemInHand(), player);
                level.playSound(null, at, state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8f, 1.1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        /**
         * Puts a control of this kind into the quarter clicked of a Mimic Board, a Control Desk or a
         * control panel. Null when the click was on none of them, for the item to be placed as it is.
         */
        static InteractionResult into(UseOnContext context, Kind kind) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Player player = context.getPlayer();
            // Nothing goes into the second face of a corner board
            if (MimicBoard.secondFace(level, pos, context.getClickedFace())) return InteractionResult.FAIL;
            // Into a free quarter of a Mimic Board
            if (level.getBlockEntity(pos) instanceof MimicBoard.BoardBlockEntity board
                    && context.getClickedFace() == MimicBoard.front(level.getBlockState(pos))) {
                int index = ReactorGauge.Frame.of(level.getBlockState(pos)).slotAt(pos, context.getClickLocation());
                if (board.taken(index)) return InteractionResult.FAIL;
                if (!level.isClientSide()) insert(board.controls, index, kind, context.getItemInHand(), player);
                return InteractionResult.sidedSuccess(level.isClientSide());
            }

            // Into a free quarter of a control panel facing the way we clicked
            Direction face = context.getClickedFace();
            BlockState clicked = level.getBlockState(pos);
            BlockPos panelPos = clicked.getBlock() instanceof PanelBlock ? pos : pos.relative(face);
            BlockState panelState = level.getBlockState(panelPos);
            if (panelState.getBlock() instanceof PanelBlock && level.getBlockEntity(panelPos) instanceof PanelBlockEntity panel) {
                ReactorGauge.Frame frame = ReactorGauge.Frame.of(panelState);
                if (face.getStepX() == Math.round(frame.normal().x) && face.getStepY() == Math.round(frame.normal().y)
                        && face.getStepZ() == Math.round(frame.normal().z)) {
                    int index = frame.slotAt(panelPos, context.getClickLocation());
                    if (panel.slots[index] != null) return InteractionResult.FAIL;
                    if (!level.isClientSide()) insert(panel, index, kind, context.getItemInHand(), player);
                    return InteractionResult.sidedSuccess(level.isClientSide());
                }
                if (panelPos != pos) return InteractionResult.FAIL;
            }

            return null;
        }

        private static void insert(PanelBlockEntity panel, int index, Kind kind, ItemStack stack, Player player) {
            Slot slot = new Slot();
            slot.kind = kind;
            CompoundTag options = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (kind == Kind.SCRAM) slot.emergency = true;
            else {
                slot.link(links(stack));
                slot.paint = paint(stack);
                slot.emergency = options.getBoolean("Emergency");
                slot.swapped = options.getBoolean("Swapped");
            }
            Component custom = stack.get(DataComponents.CUSTOM_NAME);
            if (custom != null) slot.name = custom.getString().strip();
            if (slot.name.length() > ControlSetupPacket.MAX) slot.name = slot.name.substring(0, ControlSetupPacket.MAX);
            panel.slots[index] = slot;
            panel.sync();
            if (player == null || !player.isCreative()) stack.shrink(1);
            panel.getLevel().playSound(null, panel.getBlockPos(), SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.7f, 1.3f);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            List<BlockPos> links = links(stack);
            if (links.isEmpty()) tooltip.add(Component.translatable("criticality.control.item_unlinked").withStyle(ChatFormatting.GOLD));
            else if (links.size() > 1) tooltip.add(Component.translatable("criticality.control.item_linked", links.size()).withStyle(ChatFormatting.GREEN));
            else tooltip.add(Component.translatable("criticality.gauge.linked_at", links.getFirst().getX(), links.getFirst().getY(), links.getFirst().getZ())
                    .withStyle(ChatFormatting.GREEN));
        }
    }

    // ── What the player sees aimed at a control ───────────────────────────────

    /** Client: the name of the control under the crosshair, how it stands, and what it works. */
    static List<Component> label(PanelBlockEntity panel, BlockState state, BlockHitResult hit) {
        Slot slot = panel.slots[aimed(state, hit.getBlockPos(), hit)];
        if (slot == null) return null;
        List<Component> lines = new java.util.ArrayList<>();
        ChatFormatting title = slot.kind == Kind.SCRAM ? ChatFormatting.RED : ChatFormatting.GOLD;
        lines.add(slot.name.isEmpty()
                ? Component.translatable(slot.kind.item().getDescriptionId()).withStyle(title, ChatFormatting.BOLD)
                : Component.literal(slot.name).withStyle(title, ChatFormatting.BOLD));
        switch (slot.kind) {
            case SPEED_LEVER -> lines.add(Component.translatable("criticality.control.notch", slot.position, NOTCHES,
                    percent(slot.kind, slot.position)).withStyle(ChatFormatting.GRAY));
            case SWITCH -> lines.add(Component.translatable(slot.position > 0 ? "criticality.switch_panel.on"
                    : "criticality.switch_panel.off").withStyle(slot.position > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            default -> {}
        }
        // The SCRAM Button says what its block says
        if (slot.kind == Kind.SCRAM) {
            lines.addAll(ControlRoom.scramLines(slot.open, slot.reached > 0, slot.working > 0));
            return lines;
        }
        if (slot.emergency) lines.add(Component.translatable(!slot.open ? "criticality.control.emergency"
                : slot.kind.sneakMoves() ? "criticality.control.emergency_open_falls" : "criticality.control.emergency_open").withStyle(ChatFormatting.GOLD));
        if (slot.state == UNLINKED) {
            lines.add(Component.translatable("criticality.control.item_unlinked").withStyle(ChatFormatting.DARK_RED));
            return lines;
        }
        // Each kind once, with how many of it; those too far away for the client to see are not named
        Map<String, Integer> kinds = new LinkedHashMap<>();
        for (Link link : slot.links) if (target(panel.getLevel(), link.at) instanceof Target target) kinds.merge(target.targetName().getString(), 1, Integer::sum);
        int away = slot.links.size() - kinds.values().stream().mapToInt(n -> n).sum();
        if (!kinds.isEmpty()) lines.add(Component.translatable("criticality.control.works", kinds.entrySet().stream()
                .map(e -> e.getValue() == 1 ? e.getKey() : e.getKey() + " x" + e.getValue()).collect(Collectors.joining(", "))).withStyle(ChatFormatting.GRAY));
        if (away > 0 && slot.links.size() > 1) lines.add(Component.translatable("criticality.control.away", away).withStyle(ChatFormatting.GRAY));
        if (slot.kind == Kind.BREAKER && slot.reached > 0)
            lines.add(Component.translatable("criticality.control.stand", slot.working, slot.reached).withStyle(slot.working > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        if (slot.astray > 0)
            lines.add(Component.translatable(slot.position > 0 ? "criticality.control.not_on" : "criticality.control.not_off", slot.astray, slot.reached).withStyle(ChatFormatting.RED));
        if (slot.state == NO_SIGNAL)
            lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
        if (slot.state == PARTLY)
            lines.add(Component.translatable("criticality.control.partly", slot.links.size() - slot.reached, slot.links.size()).withStyle(ChatFormatting.DARK_RED));
        return lines;
    }
}
