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

import java.util.List;

/**
 * Panel controls: small square plates, four to a block face like the gauges, each working one
 * thing out in the plant over the Signal Cables. Sneak-right-click the thing with the control in
 * hand to link it (a valve, a pump, a Panel Relay), then place the control anywhere its cables
 * reach that thing.
 *
 * <ul>
 * <li>Speed Lever: a T-handle over a scale of five notches, 0 to 100 percent; right-click moves
 * it up a notch, sneak-right-click down. Sets the level.</li>
 * <li>Switch Lever: on or off, with a green and a red lamp. Sets the level full or nothing.</li>
 * <li>Control Knob: springs back to the middle; right-click turns it up a step, sneak-right-click
 * down a step.</li>
 * <li>Push Button: a press. A dye paints its cap.</li>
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
    }

    enum Kind {
        SPEED_LEVER, SWITCH, KNOB, BUTTON;

        String id() {
            return switch (this) {
                case SPEED_LEVER -> "speed_lever";
                case SWITCH -> "switch_lever";
                case KNOB -> "control_knob";
                case BUTTON -> "push_button";
            };
        }

        Item item() {
            return switch (this) {
                case SPEED_LEVER -> Criticality.SPEED_LEVER_ITEM.get();
                case SWITCH -> Criticality.SWITCH_LEVER_ITEM.get();
                case KNOB -> Criticality.CONTROL_KNOB_ITEM.get();
                case BUTTON -> Criticality.PUSH_BUTTON_ITEM.get();
            };
        }

        static Kind of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }
    }

    /** Notches of the speed lever: 0, 25, 50, 75 and 100 percent. */
    static final int NOTCHES = 4;
    static final int OK = 0, UNLINKED = 1, NO_SIGNAL = 2;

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
        if (pos == null || !level.isLoaded(pos)) return null;
        return level.getBlockEntity(pos) instanceof Target t ? t : null;
    }

    // ── One control ───────────────────────────────────────────────────────────

    /** Looks (two a second) without a signal before a lever counts its target as cut off. */
    private static final int CUT_OFF_LOOKS = 10;

    static class Slot {
        Kind kind = Kind.BUTTON;
        BlockPos link;
        /** Lever notch (0 to 4), or switch 0 off / 1 on. */
        int position;
        /**
         * Its target has not heard where it stands: newly placed, moved while cut off, or out of signal a
         * while. Once the target answers it is set to match. Not so after merely loading the world, when
         * something else may have set the target since.
         */
        boolean behind = true;
        /** Looks in a row with no signal. */
        private int cutOff;
        int paint = -1;
        /** What a player named it with a wrench; empty for none. */
        String name = "";
        // What the client draws
        int state = UNLINKED;
        /** Client: when the knob was last turned and which way, and when the button was pressed, for the animation. */
        long movedAt = -1000;
        int moved;

        ItemStack toStack() {
            ItemStack stack = new ItemStack(kind.item());
            if (link != null) ControlItem.setLink(stack, link);
            if (paint >= 0) ControlItem.setPaint(stack, paint);
            if (!name.isEmpty()) stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
            return stack;
        }

        CompoundTag save(boolean client) {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Kind", kind.ordinal());
            if (link != null) tag.putLong("Link", link.asLong());
            tag.putInt("Position", position);
            tag.putInt("Paint", paint);
            if (!name.isEmpty()) tag.putString("Name", name);
            tag.putBoolean("Behind", behind);
            if (client) {
                tag.putInt("State", state);
                tag.putLong("MovedAt", movedAt);
                tag.putInt("Moved", moved);
            }
            return tag;
        }

        static Slot load(CompoundTag tag) {
            Slot slot = new Slot();
            slot.kind = Kind.of(tag.getInt("Kind"));
            slot.link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            slot.position = tag.getInt("Position");
            slot.behind = tag.getBoolean("Behind");
            slot.paint = tag.contains("Paint") ? tag.getInt("Paint") : -1;
            slot.name = tag.getString("Name");
            slot.state = tag.contains("State") ? tag.getInt("State") : UNLINKED;
            slot.movedAt = tag.contains("MovedAt") ? tag.getLong("MovedAt") : -1000;
            slot.moved = tag.getInt("Moved");
            return slot;
        }

        /** Whether its target is there and its cables reach it. */
        int check(Level level, List<BlockPos> at) {
            if (link == null) return UNLINKED;
            return target(level, link) != null && SignalNetwork.reaches(level, at, link) ? OK : NO_SIGNAL;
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
                if (level.isClientSide()) ControlNameScreen.open(pos, index, named.slots[index].name);
                return ItemInteractionResult.sidedSuccess(level.isClientSide());
            }
            boolean dye = stack.getItem() instanceof DyeItem, sponge = stack.is(Items.SPONGE);
            if (!(dye || sponge) || !(panel(level, pos) instanceof PanelBlockEntity panel))
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            Slot slot = panel.slots[aimed(state, pos, hit)];
            if (slot == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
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
            if (!level.isClientSide()) panel.use(index, player.isShiftKeyDown(), player);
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

        /** Works the control in slot index: up, or down when sneaking. */
        void use(int index, boolean down, Player player) {
            Slot slot = slots[index];
            if (slot == null || level == null) return;
            long now = level.getGameTime();
            Target target = slot.check(level, points()) == OK ? target(level, slot.link) : null;
            switch (slot.kind) {
                case SPEED_LEVER -> {
                    int next = Math.max(0, Math.min(NOTCHES, slot.position + (down ? -1 : 1)));
                    if (next == slot.position) return;
                    slot.position = next;
                    sound(Criticality.CONTROL_LEVER_SOUND.get(), 0.9f + 0.05f * next);
                    if (target != null) target.set(percent(slot.kind, slot.position));
                }
                case SWITCH -> {
                    slot.position = slot.position > 0 ? 0 : 1;
                    sound(Criticality.CONTROL_SWITCH_SOUND.get(), slot.position > 0 ? 1f : 0.85f);
                    if (target != null) target.set(percent(slot.kind, slot.position));
                }
                case KNOB -> {
                    slot.moved = down ? -1 : 1;
                    slot.movedAt = now;
                    sound(Criticality.CONTROL_KNOB_SOUND.get(), down ? 0.9f : 1.05f);
                    if (target != null) target.step(slot.moved);
                }
                case BUTTON -> {
                    slot.movedAt = now;
                    sound(Criticality.CONTROL_BUTTON_SOUND.get(), 1f);
                    if (target != null) target.press();
                }
            }
            slot.behind = target == null;
            if (target == null && player != null)
                player.displayClientMessage(Component.translatable(slot.link == null ? "criticality.control.unlinked"
                        : "criticality.control.cut_off").withStyle(ChatFormatting.RED), true);
            setChanged();
            sync();
        }

        /** Names the control in slot index; empty clears it. */
        void name(int index, String name) {
            Slot slot = slots[index];
            if (slot == null || level == null) return;
            name = name.strip();
            if (name.length() > ControlNamePacket.MAX) name = name.substring(0, ControlNamePacket.MAX);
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
                int state = slot.check(level, from);
                if (state == OK) {
                    slot.cutOff = 0;
                    if (slot.behind) {
                        // Back in reach: a lever sets its target to where it stands
                        if (slot.kind == Kind.SPEED_LEVER || slot.kind == Kind.SWITCH)
                            target(level, slot.link).set(percent(slot.kind, slot.position));
                        slot.behind = false;
                        setChanged();
                    }
                } else if (!slot.behind && slot.link != null && level.isLoaded(slot.link) && ++slot.cutOff >= CUT_OFF_LOOKS) {
                    // Radio masts and reactors take a few seconds to come up after loading, hence the wait
                    slot.behind = true;
                    setChanged();
                }
                if (state != slot.state) {
                    slot.state = state;
                    changed = true;
                }
            }
            if (changed) sync();
        }

        void sync() {
            if (level == null || level.isClientSide()) return;
            for (Slot slot : slots) if (slot != null) slot.state = slot.check(level, points());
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

        static BlockPos link(ItemStack stack) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            return tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
        }

        static void setLink(ItemStack stack, BlockPos link) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putLong("Link", link.asLong()));
        }

        static int paint(ItemStack stack) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            return tag.contains("Paint") ? tag.getInt("Paint") : -1;
        }

        static void setPaint(ItemStack stack, int paint) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("Paint", paint));
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Player player = context.getPlayer();
            if (player != null && player.isShiftKeyDown() && level.getBlockEntity(pos) instanceof Target target) {
                if (!level.isClientSide()) {
                    setLink(context.getItemInHand(), pos);
                    player.displayClientMessage(Component.translatable("criticality.control.linked", target.targetName())
                            .withStyle(ChatFormatting.GREEN), true);
                    level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, 1.6f);
                }
                return InteractionResult.sidedSuccess(level.isClientSide());
            }

            // Into a free quarter of a Mimic Board
            if (level.getBlockEntity(pos) instanceof MimicBoard.BoardBlockEntity board
                    && context.getClickedFace() == MimicBoard.front(level.getBlockState(pos))) {
                int index = ReactorGauge.Frame.of(level.getBlockState(pos)).slotAt(pos, context.getClickLocation());
                if (board.taken(index)) return InteractionResult.FAIL;
                if (!level.isClientSide()) insert(board.controls, index, context.getItemInHand(), player);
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
                    if (!level.isClientSide()) insert(panel, index, context.getItemInHand(), player);
                    return InteractionResult.sidedSuccess(level.isClientSide());
                }
                if (panelPos != pos) return InteractionResult.FAIL;
            }

            BlockPlaceContext place = new BlockPlaceContext(context);
            if (!place.canPlace()) return InteractionResult.FAIL;
            BlockPos at = place.getClickedPos();
            BlockState state = Criticality.CONTROL_PANEL.get().getStateForPlacement(place);
            if (state == null) return InteractionResult.FAIL;
            if (!level.isClientSide()) {
                level.setBlock(at, state, Block.UPDATE_ALL);
                if (level.getBlockEntity(at) instanceof PanelBlockEntity panel)
                    insert(panel, ReactorGauge.Frame.of(state).slotAt(at, context.getClickLocation()), context.getItemInHand(), player);
                level.playSound(null, at, state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8f, 1.1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        private void insert(PanelBlockEntity panel, int index, ItemStack stack, Player player) {
            Slot slot = new Slot();
            slot.kind = kind;
            slot.link = link(stack);
            slot.paint = paint(stack);
            Component custom = stack.get(DataComponents.CUSTOM_NAME);
            if (custom != null) slot.name = custom.getString().strip();
            if (slot.name.length() > ControlNamePacket.MAX) slot.name = slot.name.substring(0, ControlNamePacket.MAX);
            panel.slots[index] = slot;
            panel.sync();
            if (player == null || !player.isCreative()) stack.shrink(1);
            panel.getLevel().playSound(null, panel.getBlockPos(), SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.7f, 1.3f);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            BlockPos link = link(stack);
            tooltip.add(link == null
                    ? Component.translatable("criticality.control.item_unlinked").withStyle(ChatFormatting.GOLD)
                    : Component.translatable("criticality.gauge.linked_at", link.getX(), link.getY(), link.getZ())
                            .withStyle(ChatFormatting.GREEN));
        }
    }

    // ── What the player sees aimed at a control ───────────────────────────────

    /** Client: the name of the control under the crosshair, how it stands, and what it works. */
    static List<Component> label(PanelBlockEntity panel, BlockState state, BlockHitResult hit) {
        Slot slot = panel.slots[aimed(state, hit.getBlockPos(), hit)];
        if (slot == null) return null;
        List<Component> lines = new java.util.ArrayList<>();
        lines.add(slot.name.isEmpty()
                ? Component.translatable(slot.kind.item().getDescriptionId()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                : Component.literal(slot.name).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        switch (slot.kind) {
            case SPEED_LEVER -> lines.add(Component.translatable("criticality.control.notch", slot.position, NOTCHES,
                    percent(slot.kind, slot.position)).withStyle(ChatFormatting.GRAY));
            case SWITCH -> lines.add(Component.translatable(slot.position > 0 ? "criticality.switch_panel.on"
                    : "criticality.switch_panel.off").withStyle(slot.position > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            default -> {}
        }
        if (slot.state == UNLINKED) {
            lines.add(Component.translatable("criticality.control.item_unlinked").withStyle(ChatFormatting.DARK_RED));
            return lines;
        }
        Target target = panel.getLevel() == null ? null : target(panel.getLevel(), slot.link);
        if (target != null) lines.add(Component.translatable("criticality.control.works", target.targetName())
                .withStyle(ChatFormatting.GRAY));
        if (slot.state == NO_SIGNAL)
            lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
        return lines;
    }
}
