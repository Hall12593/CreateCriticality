package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

import java.util.List;

/**
 * The Setpoint Keypad: a control-room panel for the reactor's steam target. Two red readouts show
 * the steam the reactor makes and the target it is held to; type a number on the keys, press SET
 * to make it the target, RESET to clear what you typed. SET with nothing typed, or 0, holds power
 * where it is. It reaches its reactor over the Signal Cables like a Reactor Gauge: the one reactor
 * its cables lead to, or the one whose computer it was linked to with a sneak-right-click.
 */
public final class SetpointKeypad {

    private SetpointKeypad() {}

    static final float THICKNESS = 1.5f / 16f;
    /** The most digits it takes: enough for the highest target. */
    static final int DIGITS = 6;

    // Where things are on the face, in pixels from its top left corner
    static final float KEY_X = 8.4f, KEY_Y = 5.3f, KEY_W = 2.0f, KEY_H = 2.2f, KEY_GAP_X = 0.4f, KEY_GAP_Y = 0.27f;
    static final float BUTTON_X = 2.0f, SET_Y = 11.4f, RESET_Y = 14.1f, BUTTON_R = 1.05f;
    static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "000", "0", "<"};
    /** What a hit can press: a key 0 to 11 as in {@link #KEYS}, SET or RESET, or nothing. */
    static final int SET = 12, RESET = 13, NONE = -1;

    /** The key (or button) under a point given in pixels of the face. */
    static int keyAt(float x, float y) {
        for (int i = 0; i < KEYS.length; i++) {
            float x0 = KEY_X + (i % 3) * (KEY_W + KEY_GAP_X), y0 = KEY_Y + (i / 3) * (KEY_H + KEY_GAP_Y);
            if (x >= x0 - 0.15f && x <= x0 + KEY_W + 0.15f && y >= y0 - 0.1f && y <= y0 + KEY_H + 0.1f) return i;
        }
        // The buttons, or the labels beside them
        if (x >= 0.6f && x <= 7.8f) {
            if (y >= SET_Y - 1.3f && y <= SET_Y + 1.3f) return SET;
            if (y >= RESET_Y - 1.3f && y <= RESET_Y + 1.3f) return RESET;
        }
        return NONE;
    }

    /** A point on the block, in pixels of the face from its top left. */
    static float[] facePixels(BlockState state, BlockPos pos, Vec3 point) {
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        Vector3f local = new Vector3f((float) (point.x - pos.getX() - 0.5), (float) (point.y - pos.getY() - 0.5),
                (float) (point.z - pos.getZ() - 0.5));
        return new float[]{(local.dot(f.right()) + 0.5f) * 16f, (local.dot(f.down()) + 0.5f) * 16f};
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class KeypadBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock {
        public static final MapCodec<KeypadBlock> CODEC = simpleCodec(KeypadBlock::new);

        public KeypadBlock(Properties properties) {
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
            ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
            Vector3f n = f.normal();
            double t = THICKNESS;
            // The plate against the face it hangs on
            double x0 = n.x > 0.5f ? 0 : n.x < -0.5f ? 1 - t : 0, x1 = n.x > 0.5f ? t : 1;
            double y0 = n.y > 0.5f ? 0 : n.y < -0.5f ? 1 - t : 0, y1 = n.y > 0.5f ? t : 1;
            double z0 = n.z > 0.5f ? 0 : n.z < -0.5f ? 1 - t : 0, z1 = n.z > 0.5f ? t : 1;
            return Shapes.box(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            super.setPlacedBy(level, pos, state, placer, stack);
            if (!level.isClientSide() && level.getBlockEntity(pos) instanceof KeypadBlockEntity keypad) {
                keypad.pad.link = ReactorGauge.GaugeItem.link(stack);
                keypad.refresh(true);
            }
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!(level.getBlockEntity(pos) instanceof KeypadBlockEntity keypad)) return InteractionResult.PASS;
            // Only the front of the plate has keys
            Vector3f n = ReactorGauge.Frame.of(state).normal();
            if (hit.getDirection().getStepX() != Math.round(n.x) || hit.getDirection().getStepY() != Math.round(n.y)
                    || hit.getDirection().getStepZ() != Math.round(n.z)) return InteractionResult.PASS;
            float[] at = facePixels(state, pos, hit.getLocation());
            int key = keyAt(at[0], at[1]);
            if (key == NONE) return InteractionResult.PASS;
            if (!level.isClientSide()) keypad.press(key, player);
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new KeypadBlockEntity(Criticality.SETPOINT_KEYPAD_BE.get(), pos, state);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            if (level.isClientSide() || type != Criticality.SETPOINT_KEYPAD_BE.get()) return null;
            return (BlockEntityTicker<T>) (BlockEntityTicker<KeypadBlockEntity>) (l, p, s, be) -> be.tick();
        }
    }

    // ── The block entity ──────────────────────────────────────────────────────

    /** What the status window says under the readouts. */
    static final int TRACKING = 0, HOLDING = 1, NOT_RUNNING = 2, MANUAL = 3;

    /** How far the tops of the keys stand out of the face, in pixels: where a player's eye meets them. */
    static final float KEY_TOP = THICKNESS * 16f + 0.3f;

    /**
     * What a keypad knows, as a block of its own or over the face of a Control Desk or Mimic Board:
     * its link, what has been typed, and what the readouts show. It reaches its reactor from the
     * blocks given, over their Signal Cables.
     */
    static final class Pad {
        /** The computer it was linked to; null to use the one reactor its cables reach. */
        BlockPos link;
        /** What has been typed and not yet set. */
        String entry = "";
        // What the client draws
        int state = ReactorGauge.UNLINKED;
        int actual, target, status;
        /** The tolerance the steam is held to, in mB/t. */
        int band;
        /** The key last pressed and when, for the client to show it pushed in. */
        int pressed = NONE;
        long pressedAt = -100;

        /** The reactor it works, as a Reactor Gauge finds it; null when none can be reached. */
        ReactorControllerBlockEntity reactor(Level level, List<BlockPos> from) {
            if (level == null) return null;
            if (link == null) return SignalNetwork.required() ? SignalNetwork.onlyReactor(level, from) : null;
            if (!level.isLoaded(link) || !SignalNetwork.reaches(level, from, link)) return null;
            ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, link);
            return reactor != null && reactor.hasComputer(link) ? reactor : null;
        }

        private int check(Level level, List<BlockPos> from, ReactorControllerBlockEntity reactor) {
            boolean cabled = link == null && SignalNetwork.required();
            if (link == null && !cabled) return ReactorGauge.UNLINKED;
            if (reactor != null) return ReactorGauge.OK;
            if (cabled) return SignalNetwork.reactors(level, from).isEmpty() ? ReactorGauge.NO_SIGNAL : ReactorGauge.UNLINKED;
            ReactorControllerBlockEntity there = level.isLoaded(link) ? ReactorControllerBlockEntity.around(level, link) : null;
            return there != null && !there.hasComputer(link) && SignalNetwork.reaches(level, from, link)
                    ? ReactorGauge.NO_COMPUTER : ReactorGauge.NO_SIGNAL;
        }

        /** Server: reads the reactor again; true when what the readouts show changed, or always when forced. */
        boolean refresh(Level level, List<BlockPos> from, boolean force) {
            ReactorControllerBlockEntity reactor = reactor(level, from);
            int newState = check(level, from, reactor);
            int newActual = 0, newTarget = 0, newStatus = NOT_RUNNING, newBand = 0;
            if (reactor != null) {
                newActual = Math.min(999_999, Math.round(reactor.steamRate));
                newTarget = reactor.powerTarget;
                newBand = Math.round(reactor.targetBandNow());
                newStatus = reactor.mode != ReactorControllerBlockEntity.MODE_RUNNING ? NOT_RUNNING
                        : !reactor.autoControl || reactor.computers == 0 ? MANUAL
                        : reactor.powerTarget > 0 ? TRACKING : HOLDING;
            }
            if (!force && newState == state && newActual == actual && newTarget == target && newStatus == status
                    && newBand == band) return false;
            band = newBand;
            state = newState;
            actual = newActual;
            target = newTarget;
            status = newStatus;
            return true;
        }

        /** Server: a player pressed a key or button, with the sound at pos. Read again after. */
        void press(Level level, BlockPos pos, List<BlockPos> from, int key, Player player) {
            pressed = key;
            pressedAt = level.getGameTime();
            level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS,
                    key == SET || key == RESET ? 0.5f : 0.3f, key == SET || key == RESET ? 1.1f : 1.9f);
            if (key < 9 || key == 10) entry = (entry + KEYS[key]).replaceFirst("^0+(?=.)", "");
            else if (key == 9) entry = entry.isEmpty() ? "" : entry + "000";
            else if (key == 11) entry = entry.isEmpty() ? "" : entry.substring(0, entry.length() - 1);
            else if (key == RESET) entry = "";
            else if (key == SET) set(level, pos, from, player);
            if (entry.length() > DIGITS) entry = entry.substring(0, DIGITS);
            refresh(level, from, true);
        }

        private void set(Level level, BlockPos pos, List<BlockPos> from, Player player) {
            ReactorControllerBlockEntity reactor = reactor(level, from);
            if (reactor == null) {
                player.displayClientMessage(Component.translatable("criticality.keypad." + switch (check(level, from, null)) {
                    case ReactorGauge.NO_COMPUTER -> "no_computer";
                    case ReactorGauge.UNLINKED -> link == null && SignalNetwork.required() && !SignalNetwork.reactors(level,
                            from).isEmpty() ? "many_reactors" : "not_linked";
                    default -> "no_signal";
                }).withStyle(ChatFormatting.RED), true);
                return;
            }
            int value = entry.isEmpty() ? 0 : Integer.parseInt(entry);
            entry = "";
            // Sneaking, SET makes the number the tolerance instead
            if (player.isShiftKeyDown()) {
                LogRecorder.watched(reactor, player, () -> reactor.setTargetBand(value));
                level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, 1.6f);
                player.displayClientMessage(reactor.targetBand > 0
                        ? Component.translatable("criticality.keypad.band", reactor.targetBand).withStyle(ChatFormatting.GREEN)
                        : Component.translatable("criticality.keypad.band_auto").withStyle(ChatFormatting.AQUA), true);
                return;
            }
            LogRecorder.watched(reactor, player, () -> reactor.setPowerTarget(value));
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, 1.4f);
            player.displayClientMessage(reactor.powerTarget > 0
                    ? Component.translatable(value > reactor.powerTarget ? "criticality.keypad.set_max"
                            : "criticality.keypad.set", reactor.powerTarget).withStyle(ChatFormatting.GREEN)
                    : Component.translatable("criticality.keypad.hold").withStyle(ChatFormatting.AQUA), true);
        }

        /** What is kept: the link and what was typed; with client, what the readouts show too. */
        void save(CompoundTag tag, boolean client) {
            if (link != null) tag.putLong("Link", link.asLong());
            tag.putString("Entry", entry);
            if (!client) return;
            tag.putInt("State", state);
            tag.putInt("Actual", actual);
            tag.putInt("Target", target);
            tag.putInt("Status", status);
            tag.putInt("Band", band);
            tag.putInt("Pressed", pressed);
            tag.putLong("PressedAt", pressedAt);
        }

        void load(CompoundTag tag) {
            link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            entry = tag.getString("Entry");
            if (tag.contains("State")) {
                state = tag.getInt("State");
                actual = tag.getInt("Actual");
                target = tag.getInt("Target");
                status = tag.getInt("Status");
                band = tag.getInt("Band");
                pressed = tag.getInt("Pressed");
                pressedAt = tag.getLong("PressedAt");
            }
        }
    }

    public static class KeypadBlockEntity extends BlockEntity {
        final Pad pad = new Pad();

        public KeypadBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
            super(type, pos, blockState);
        }

        void tick() {
            if (level != null && level.getGameTime() % 5 == Math.floorMod(worldPosition.hashCode(), 5)) refresh(false);
        }

        void refresh(boolean force) {
            if (level == null || level.isClientSide()) return;
            if (pad.refresh(level, List.of(worldPosition), force)) sync();
        }

        private void sync() {
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        void press(int key, Player player) {
            pad.press(level, worldPosition, List.of(worldPosition), key, player);
            sync();
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            pad.save(tag, false);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            pad.load(tag);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            pad.save(tag, true);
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

    /** Sneak-right-click a reactor computer to link it; otherwise it goes over a desk's face, or places like any block. */
    public static class KeypadItem extends FacePanel.PanelItem {
        public KeypadItem(Block block, Item.Properties properties) {
            super(block, properties);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            Player player = context.getPlayer();
            BlockPos pos = context.getClickedPos();
            if (player != null && player.isShiftKeyDown() && level.getBlockState(pos).getBlock() instanceof ReactorComputerBlock) {
                if (level.isClientSide()) return InteractionResult.SUCCESS;
                if (ReactorControllerBlockEntity.around(level, pos) == null) {
                    player.displayClientMessage(Component.translatable("criticality.gauge.no_reactor")
                            .withStyle(ChatFormatting.RED), true);
                    return InteractionResult.FAIL;
                }
                ReactorGauge.GaugeItem.setLink(context.getItemInHand(), pos);
                player.displayClientMessage(Component.translatable("criticality.keypad.linked")
                        .withStyle(ChatFormatting.GREEN), true);
                level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, 1.6f);
                return InteractionResult.SUCCESS;
            }
            return super.useOn(context);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            BlockPos link = ReactorGauge.GaugeItem.link(stack);
            if (link != null) tooltip.add(Component.translatable("criticality.gauge.linked_at",
                    link.getX(), link.getY(), link.getZ()).withStyle(ChatFormatting.GREEN));
        }
    }
}
