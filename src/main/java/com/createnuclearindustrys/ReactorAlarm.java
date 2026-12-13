package com.createnuclearindustrys;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;

/**
 * A reactor alarm: a lamp and a horn that sound while something is wrong. Linked to a reactor's
 * computer it watches one condition (low water, high pressure, hot fuel, a SCRAM, or the reactor
 * being destroyed); without a link, or set to Redstone, it sounds on a redstone signal or on a
 * Create redstone link frequency. The sound loops until the condition clears or it is silenced.
 */
public final class ReactorAlarm {

    private ReactorAlarm() {}

    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    /** What it watches. */
    enum Trigger {
        WATER_LOW, PRESSURE_HIGH, FUEL_HOT, SCRAM, DESTROYED, ANY, REDSTONE;

        static Trigger of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }

        String key() {
            return "createnuclearindustrys.alarm.trigger." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** What it plays. */
    enum Tone {
        KLAXON, SIREN, BUZZER, BELL, WHOOP;

        static Tone of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }

        String key() {
            return "createnuclearindustrys.alarm.sound." + name().toLowerCase(java.util.Locale.ROOT);
        }

        SoundEvent event() {
            return CreateNuclearIndustrys.ALARM_SOUNDS.get(ordinal()).get();
        }
    }

    /**
     * How close to the computer's SCRAM limits it starts sounding: before the trip, so there is
     * time to act. Fuel and pressure at 90% of their limit, water within 10 points above its.
     */
    static final float WARN_FRACTION = 0.9f;
    static final int WATER_MARGIN = 10;

    private static final Set<AlarmBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>());

    /** A reactor blew apart: every alarm linked to it latches on. */
    static void reactorDestroyed(Level level, BlockPos min, BlockPos max) {
        for (AlarmBlockEntity alarm : List.copyOf(LOADED)) {
            if (alarm.isRemoved() || alarm.getLevel() != level || alarm.link == null
                    || !alarm.reaches(alarm.link)) continue;
            BlockPos l = alarm.link;
            if (l.getX() >= min.getX() - 1 && l.getX() <= max.getX() + 1 && l.getY() >= min.getY() - 1
                    && l.getY() <= max.getY() + 1 && l.getZ() >= min.getZ() - 1 && l.getZ() <= max.getZ() + 1) {
                alarm.destroyed = true;
                alarm.silenced = false;
                alarm.setChanged();
            }
        }
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class AlarmBlock extends FaceAttachedHorizontalDirectionalBlock implements IBE<AlarmBlockEntity>,
            com.simibubi.create.content.equipment.wrench.IWrenchable {
        public static final MapCodec<AlarmBlock> CODEC = simpleCodec(AlarmBlock::new);
        private static final VoxelShape FLOOR = box(4, 0, 4, 12, 7, 12), CEILING = box(4, 9, 4, 12, 16, 12),
                NORTH = box(4, 4, 9, 12, 12, 16), SOUTH = box(4, 4, 0, 12, 12, 7),
                EAST = box(0, 4, 4, 7, 12, 12), WEST = box(9, 4, 4, 16, 12, 12);

        public AlarmBlock(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(LIT, false));
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING, LIT);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return switch (state.getValue(FACE)) {
                case FLOOR -> FLOOR;
                case CEILING -> CEILING;
                default -> switch (state.getValue(FACING)) {
                    case SOUTH -> SOUTH;
                    case EAST -> EAST;
                    case WEST -> WEST;
                    default -> NORTH;
                };
            };
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            super.setPlacedBy(level, pos, state, placer, stack);
            withBlockEntityDo(level, pos, be -> {
                be.link = ReactorGauge.GaugeItem.link(stack);
                be.setChanged();
            });
        }

        @Override
        protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                                       Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
            // A wrench goes on to its own use, which tests the alarm through onWrenched
            if (ControlRoom.isWrench(stack)) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
            if (!(stack.getItem() instanceof net.minecraft.world.item.DyeItem dye))
                return net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (!level.isClientSide()) withBlockEntityDo(level, pos, be -> {
                be.channel = dye.getDyeColor().getId();
                be.notifyUpdate();
                level.playSound(null, pos, net.minecraft.sounds.SoundEvents.DYE_USE, net.minecraft.sounds.SoundSource.BLOCKS, 1f, 1f);
                player.displayClientMessage(Component.translatable("createnuclearindustrys.radio.channel",
                        Component.translatable("color.minecraft." + dye.getDyeColor().getName())), true);
            });
            return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide());
        }

        /** A wrench sounds it for three seconds, or stops a test that runs. */
        @Override
        public InteractionResult onWrenched(BlockState state, net.minecraft.world.item.context.UseOnContext context) {
            Level level = context.getLevel();
            if (!level.isClientSide()) withBlockEntityDo(level, context.getClickedPos(), be -> {
                boolean running = level.getGameTime() < be.testUntil;
                be.testUntil = running ? 0 : level.getGameTime() + 60;
                if (context.getPlayer() != null) context.getPlayer().displayClientMessage(Component.translatable(
                        running ? "createnuclearindustrys.alarm.test_stopped" : "createnuclearindustrys.alarm.testing"), true);
            });
            return InteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!level.isClientSide()) withBlockEntityDo(level, pos, be -> AlarmMenu.open(player, be));
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        @Override
        public ItemStack getCloneItemStack(BlockState state, net.minecraft.world.phys.HitResult target,
                                           net.minecraft.world.level.LevelReader level, BlockPos pos, Player player) {
            ItemStack stack = new ItemStack(this);
            if (level.getBlockEntity(pos) instanceof AlarmBlockEntity be && be.link != null)
                ReactorGauge.GaugeItem.setLink(stack, be.link);
            return stack;
        }

        @Override
        public Class<AlarmBlockEntity> getBlockEntityClass() {
            return AlarmBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends AlarmBlockEntity> getBlockEntityType() {
            return CreateNuclearIndustrys.REACTOR_ALARM_BE.get();
        }
    }

    // ── The block entity ──────────────────────────────────────────────────────

    public static class AlarmBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation {
        BlockPos link;
        /** The radio channel it listens on, as a dye colour id. */
        int channel = net.minecraft.world.item.DyeColor.WHITE.getId();
        Trigger trigger = Trigger.ANY;
        Tone tone = Tone.KLAXON;
        /** Latched when its reactor blew apart; stays on until silenced. */
        boolean destroyed;
        /** Silenced while the present alarm lasts; cleared once it stops. */
        boolean silenced;
        /** Sounding now (synced). */
        boolean active;
        /** Whether the condition holds, silenced or not. */
        boolean alarmed;
        long testUntil;
        final RodLinks links = new RodLinks(this, (IntSupplier) null);

        public AlarmBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        @Override
        public void initialize() {
            super.initialize();
            links.join();
            // Server only: the client's alarms in the same set would race the server thread
            if (level != null && !level.isClientSide()) LOADED.add(this);
        }

        @Override
        public void invalidate() {
            links.leave();
            if (level != null && level.isClientSide()) AlarmSounds.stop(this);
            super.invalidate();
        }

        /** Whether its reactor's signal gets here: by Signal Cable, or broadcast by a Radio Base on its channel. */
        boolean reaches(BlockPos target) {
            return SignalNetwork.reaches(level, worldPosition, target) || SignalNetwork.hears(level, worldPosition, channel, target);
        }

        /** What it watches, given whether it is linked. */
        Trigger effectiveTrigger() {
            return link == null ? Trigger.REDSTONE : trigger;
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null) return;
            if (level.isClientSide()) {
                AlarmSounds.update(this);
                return;
            }
            if (level.getGameTime() % 10 != Math.floorMod(worldPosition.hashCode(), 10)) return;
            links.poll();
            boolean now = check();
            if (!now) silenced = false;
            alarmed = now;
            boolean sound = (now && !silenced) || level.getGameTime() < testUntil;
            if (sound != active) {
                active = sound;
                setChanged();
                if (getBlockState().getValue(LIT) != sound) level.setBlock(worldPosition, getBlockState().setValue(LIT, sound), Block.UPDATE_ALL);
                sendData();
            }
        }

        private boolean check() {
            Trigger t = effectiveTrigger();
            if (t == Trigger.REDSTONE) return level.hasNeighborSignal(worldPosition) || links.received(0);
            if (destroyed && (t == Trigger.DESTROYED || t == Trigger.ANY)) return true;
            ReactorControllerBlockEntity reactor = level.isLoaded(link) ? ReactorControllerBlockEntity.around(level, link) : null;
            if (reactor == null || !reactor.hasComputer(link) || !reaches(link)) return false;
            boolean water = reactor.waterCapacity() > 0
                    && reactor.water * 100f / reactor.waterCapacity() <= reactor.waterLimit + WATER_MARGIN;
            boolean pressure = reactor.pressure() * 100f >= reactor.pressureLimit * WARN_FRACTION;
            boolean fuel = reactor.fuelTemp >= reactor.fuelLimit * WARN_FRACTION;
            boolean scram = !reactor.scram.isEmpty();
            return switch (t) {
                case WATER_LOW -> water;
                case PRESSURE_HIGH -> pressure;
                case FUEL_HOT -> fuel;
                case SCRAM -> scram;
                case DESTROYED -> false;
                default -> water || pressure || fuel || scram;
            };
        }

        void silence() {
            if (alarmed) silenced = true;
            destroyed = false;
            testUntil = 0;
            setChanged();
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.createnuclearindustrys.reactor_alarm")));
            tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.alarm.goggles",
                    Component.translatable(effectiveTrigger().key()), Component.translatable(tone.key())))
                    .withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.radio.channel",
                    Component.translatable("color.minecraft." + net.minecraft.world.item.DyeColor.byId(channel).getName())))
                    .withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.literal("    ").append(Component.translatable(active ? "createnuclearindustrys.alarm.sounding"
                    : "createnuclearindustrys.alarm.quiet")).withStyle(active ? ChatFormatting.RED : ChatFormatting.DARK_GREEN));
            return true;
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (link != null) tag.putLong("Link", link.asLong());
            tag.putInt("Trigger", trigger.ordinal());
            tag.putInt("Channel", channel);
            tag.putInt("Tone", tone.ordinal());
            tag.putBoolean("Destroyed", destroyed);
            tag.putBoolean("Silenced", silenced);
            tag.putBoolean("Active", active);
            links.save(tag, registries);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            trigger = Trigger.of(tag.getInt("Trigger"));
            channel = tag.contains("Channel") ? tag.getInt("Channel") : net.minecraft.world.item.DyeColor.WHITE.getId();
            tone = Tone.of(tag.getInt("Tone"));
            destroyed = tag.getBoolean("Destroyed");
            silenced = tag.getBoolean("Silenced");
            active = tag.getBoolean("Active");
            links.load(tag, registries);
        }
    }

    // ── The item ──────────────────────────────────────────────────────────────

    /** Sneak-right-click a Reactor Computer to link it, then place it. */
    public static class AlarmItem extends BlockItem {
        public AlarmItem(Block block, Item.Properties properties) {
            super(block, properties);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            Player player = context.getPlayer();
            if (player != null && player.isShiftKeyDown() && level.getBlockState(context.getClickedPos()).getBlock() instanceof ReactorComputerBlock) {
                if (level.isClientSide()) return InteractionResult.SUCCESS;
                ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, context.getClickedPos());
                if (reactor == null) {
                    player.displayClientMessage(Component.translatable("createnuclearindustrys.gauge.no_reactor").withStyle(ChatFormatting.RED), true);
                    return InteractionResult.FAIL;
                }
                ReactorGauge.GaugeItem.setLink(context.getItemInHand(), context.getClickedPos());
                player.displayClientMessage(Component.translatable("createnuclearindustrys.alarm.linked"), true);
                level.playSound(null, context.getClickedPos(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, 1.6f);
                return InteractionResult.SUCCESS;
            }
            return super.useOn(context);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            BlockPos link = ReactorGauge.GaugeItem.link(stack);
            tooltip.add(link == null
                    ? Component.translatable("createnuclearindustrys.alarm.unlinked").withStyle(ChatFormatting.GOLD)
                    : Component.translatable("createnuclearindustrys.gauge.linked_at", link.getX(), link.getY(), link.getZ())
                            .withStyle(ChatFormatting.GREEN));
        }
    }

    // ── The settings screen's menu ────────────────────────────────────────────

    public static class AlarmMenu extends AbstractContainerMenu {
        static final int NEXT_TRIGGER = 0, PREV_TRIGGER = 1, NEXT_TONE = 2, PREV_TONE = 3, TEST = 4, SILENCE = 5;
        final BlockPos pos;
        private final AlarmBlockEntity alarm; // null on the client
        private final SimpleContainer ghosts = new SimpleContainer(2);
        final ContainerData data;

        /** Client side. */
        AlarmMenu(int id, Inventory inventory, BlockPos pos) {
            this(id, inventory, pos, null);
        }

        private AlarmMenu(int id, Inventory inventory, BlockPos pos, AlarmBlockEntity alarm) {
            super(CreateNuclearIndustrys.ALARM_MENU.get(), id);
            this.pos = pos;
            this.alarm = alarm;
            data = alarm == null ? new net.minecraft.world.inventory.SimpleContainerData(4) : new ContainerData() {
                @Override public int get(int i) {
                    return switch (i) {
                        case 0 -> alarm.trigger.ordinal();
                        case 1 -> alarm.tone.ordinal();
                        case 2 -> alarm.link == null ? 0 : 1;
                        default -> alarm.active ? 1 : 0;
                    };
                }
                @Override public void set(int i, int value) {}
                @Override public int getCount() { return 4; }
            };
            addDataSlots(data);
            for (int i = 0; i < 2; i++) {
                if (alarm != null) ghosts.setItem(i, alarm.links.get(i).copy());
                addSlot(new Slot(ghosts, i, 134 + i * 18, 84) {
                    @Override public boolean mayPickup(Player player) { return false; }
                    @Override public boolean mayPlace(ItemStack stack) { return false; }
                });
            }
            for (int row = 0; row < 3; row++)
                for (int col = 0; col < 9; col++)
                    addSlot(new Slot(inventory, 9 + row * 9 + col, 8 + col * 18, 118 + row * 18));
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(inventory, col, 8 + col * 18, 176));
        }

        static void open(Player player, AlarmBlockEntity alarm) {
            BlockPos pos = alarm.getBlockPos();
            MenuProvider provider = new SimpleMenuProvider((id, inventory, p) -> new AlarmMenu(id, inventory, pos, alarm),
                    Component.translatable("block.createnuclearindustrys.reactor_alarm"));
            player.openMenu(provider, buffer -> buffer.writeBlockPos(pos));
        }

        Trigger trigger() { return Trigger.of(data.get(0)); }
        Tone tone() { return Tone.of(data.get(1)); }
        boolean linked() { return data.get(2) != 0; }
        boolean active() { return data.get(3) != 0; }

        @Override
        public boolean clickMenuButton(Player player, int id) {
            if (alarm == null) return true;
            switch (id) {
                case NEXT_TRIGGER, PREV_TRIGGER -> {
                    // Without a link only Redstone makes sense
                    if (alarm.link != null) alarm.trigger = Trigger.of(alarm.trigger.ordinal() + (id == NEXT_TRIGGER ? 1 : -1));
                    alarm.silenced = false;
                }
                case NEXT_TONE, PREV_TONE -> alarm.tone = Tone.of(alarm.tone.ordinal() + (id == NEXT_TONE ? 1 : -1));
                case TEST -> alarm.testUntil = player.level().getGameTime() + 60;
                case SILENCE -> alarm.silence();
                default -> { return false; }
            }
            alarm.setChanged();
            alarm.sendData();
            return true;
        }

        @Override
        public void clicked(int slot, int button, ClickType type, Player player) {
            if (slot >= 0 && slot < 2) {
                if (type == ClickType.PICKUP) setGhost(slot, getCarried());
                return;
            }
            super.clicked(slot, button, type, player);
        }

        @Override
        public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
            return slot.container != ghosts && super.canTakeItemForPickAll(stack, slot);
        }

        @Override
        public ItemStack quickMoveStack(Player player, int slot) {
            if (slot < 2) setGhost(slot, ItemStack.EMPTY);
            else for (int i = 0; i < 2; i++)
                if (ghosts.getItem(i).isEmpty()) {
                    setGhost(i, slots.get(slot).getItem());
                    break;
                }
            return ItemStack.EMPTY;
        }

        private void setGhost(int slot, ItemStack stack) {
            ghosts.setItem(slot, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
            if (alarm != null) alarm.links.set(slot, ghosts.getItem(slot));
        }

        @Override
        public boolean stillValid(Player player) {
            return player.distanceToSqr(pos.getCenter()) <= 64 && (alarm == null || !alarm.isRemoved());
        }
    }
}
