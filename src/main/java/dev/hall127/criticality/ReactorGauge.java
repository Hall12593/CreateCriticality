package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

import java.util.List;

/**
 * Control-room gauges: small round dials, up to four on one block face, like the panels of a real
 * control room. They take their numbers from a reactor's computer, so a reactor needs one, and
 * they can sit anywhere. A Reactor Gauge shows one reading, chosen by right-clicking it. A Rod
 * Gauge shows how far one control rod is in, with a green lamp when it is fully in and a red one
 * when it is fully out; right-click it to see the rod on the reactor's map.
 */
public final class ReactorGauge {

    private ReactorGauge() {}

    /** Rod insertion, in percent, at or above which the green lamp lights, and at or below which the red one does. */
    static final int FULLY_IN = 95, FULLY_OUT = 5;
    /** How far the panel stands out from what it is mounted on, in blocks. */
    static final float THICKNESS = 1.5f / 16f;

    // ── Where things are on a panel ──────────────────────────────────────────

    /**
     * The way the panel faces, and its "right" and "down" for someone reading it. What it is mounted
     * on is the side of the block behind it, moved by the shift: that of a Control Desk leans inside its block.
     */
    record Frame(Vector3f normal, Vector3f right, Vector3f down, Vector3f shift) {
        static Frame of(BlockState state) {
            if (state.getBlock() instanceof ControlDesk.DeskBlock) return ControlDesk.frame(state);
            AttachFace face = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE);
            Direction facing = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING);
            Vector3f normal, up;
            switch (face) {
                case FLOOR -> { normal = new Vector3f(0, 1, 0); up = facing.step(); }
                case CEILING -> { normal = new Vector3f(0, -1, 0); up = facing.getOpposite().step(); }
                default -> { normal = facing.step(); up = new Vector3f(0, 1, 0); }
            }
            return new Frame(normal, new Vector3f(normal).negate().cross(up), new Vector3f(up).negate(), new Vector3f());
        }

        /** The quarter of the face a point is over: 0 top left, 1 top right, 2 bottom left, 3 bottom right. */
        int slotAt(BlockPos pos, Vec3 point) {
            Vector3f local = new Vector3f((float) (point.x - pos.getX() - 0.5), (float) (point.y - pos.getY() - 0.5),
                    (float) (point.z - pos.getZ() - 0.5)).sub(shift);
            return (local.dot(right) >= 0 ? 1 : 0) + (local.dot(down) >= 0 ? 2 : 0);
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

        /** A gauge only needs something to hang on; it doesn't need a full face like a lever. */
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

        private static VoxelShape slotShape(BlockState state, int slot) {
            Frame f = Frame.of(state);
            // Corners of the quarter in the face's own frame, then into the block
            float u0 = (slot & 1) == 0 ? -0.5f : 0f, v0 = (slot & 2) == 0 ? -0.5f : 0f;
            Vector3f back = new Vector3f(f.normal()).mul(-0.5f), front = new Vector3f(f.normal()).mul(-0.5f + THICKNESS);
            Vector3f a = new Vector3f(f.right()).mul(u0).add(new Vector3f(f.down()).mul(v0)).add(back);
            Vector3f b = new Vector3f(f.right()).mul(u0 + 0.5f).add(new Vector3f(f.down()).mul(v0 + 0.5f)).add(front);
            return Shapes.box(Math.min(a.x, b.x) + 0.5, Math.min(a.y, b.y) + 0.5, Math.min(a.z, b.z) + 0.5,
                    Math.max(a.x, b.x) + 0.5, Math.max(a.y, b.y) + 0.5, Math.max(a.z, b.z) + 0.5);
        }

        /** A dye paints the plate of the gauge you aim at; a sponge wipes the paint off. */
        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                  InteractionHand hand, BlockHitResult hit) {
            boolean dye = stack.getItem() instanceof DyeItem, sponge = stack.is(Items.SPONGE);
            if (!(dye || sponge) || !(panel(level, pos) instanceof PanelBlockEntity panel))
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            Slot slot = panel.slots[Frame.of(state).slotAt(pos, hit.getLocation())];
            if (slot == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            int paint = dye ? ((DyeItem) stack.getItem()).getDyeColor().getId() : -1;
            if (slot.paint == paint) return ItemInteractionResult.FAIL;
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            slot.paint = paint;
            panel.refresh(true);
            if (dye && !player.isCreative()) stack.shrink(1);
            level.playSound(null, pos, dye ? SoundEvents.DYE_USE : SoundEvents.SPONGE_ABSORB, SoundSource.BLOCKS, 0.8f, 1.2f);
            return ItemInteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!(panel(level, pos) instanceof PanelBlockEntity panel)) return InteractionResult.PASS;
            Slot slot = panel.slots[Frame.of(state).slotAt(pos, hit.getLocation())];
            if (slot == null) return InteractionResult.PASS;
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (slot.rod) {
                int index = Frame.of(state).slotAt(pos, hit.getLocation());
                // Unlinked, or sneaking: choose its rod on the map of the reactor its cables reach
                if ((slot.link == null || player.isShiftKeyDown()) && SignalNetwork.required()) {
                    ReactorControllerBlockEntity reached = SignalNetwork.onlyReactor(level, panel.points());
                    if (reached == null) {
                        player.displayClientMessage(Component.translatable(SignalNetwork.reactors(level, panel.points()).isEmpty()
                                ? "criticality.gauge.no_network" : "criticality.gauge.many_reactors")
                                .withStyle(ChatFormatting.RED), true);
                        return InteractionResult.SUCCESS;
                    }
                    ReactorMenu.openFromGauge(player, reached.getBlockPos(), ReactorMenu.PICK, pos, index);
                    return InteractionResult.SUCCESS;
                }
                // Opens the reactor's own panel with this rod picked out on the map
                ReactorControllerBlockEntity reactor = slot.link == null ? null : ReactorControllerBlockEntity.around(level, slot.link);
                int column = reactor == null ? -1 : reactor.columnOfDrive(slot.link);
                if (column < 0 || !SignalNetwork.reaches(level, panel.points(), slot.link) || (reactor.computers == 0 && !SignalNetwork.required())) {
                    player.displayClientMessage(Component.translatable("criticality.gauge.no_signal_chat")
                            .withStyle(ChatFormatting.RED), true);
                    return InteractionResult.SUCCESS;
                }
                ReactorMenu.openFromGauge(player, reactor.getBlockPos(), column, pos, index);
                return InteractionResult.SUCCESS;
            }
            if (slot.machine) {
                slot.meter += player.isShiftKeyDown() ? -1 : 1;
                panel.refresh(true);
                level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.4f, 1.4f);
                player.displayClientMessage(slot.state == OK
                        ? Component.translatable("criticality.gauge.showing", Component.translatable(slot.meterKey))
                        : Component.translatable("criticality.gauge.no_signal_machine").withStyle(ChatFormatting.RED), true);
                return InteractionResult.SUCCESS;
            }
            slot.reading = ReactorReadings.of(slot.reading.ordinal() + (player.isShiftKeyDown() ? -1 : 1));
            panel.refresh(true);
            level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.4f, 1.4f);
            player.displayClientMessage(Component.translatable("criticality.gauge.showing",
                    Component.translatable(slot.reading.key())), true);
            return InteractionResult.SUCCESS;
        }

        /** Breaking takes off only the gauge you are looking at, until it is the last one. */
        @Override
        public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest,
                                           FluidState fluid) {
            if (panel(level, pos) instanceof PanelBlockEntity panel) {
                HitResult hit = player.pick(player.blockInteractionRange(), 1f, false);
                int index = Frame.of(state).slotAt(pos, hit.getLocation());
                if (panel.slots[index] == null) for (int i = 0; i < 4; i++) if (panel.slots[i] != null) index = i;
                if (panel.count() > 1) {
                    if (!level.isClientSide()) {
                        if (!player.isCreative()) Block.popResource(level, pos, panel.slots[index].toStack());
                        panel.slots[index] = null;
                        panel.refresh(true);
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
                Slot slot = panel.slots[Frame.of(state).slotAt(pos, target.getLocation())];
                if (slot != null) return slot.toStack();
            }
            return new ItemStack(Criticality.REACTOR_GAUGE_ITEM.get());
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PanelBlockEntity(Criticality.GAUGE_PANEL_BE.get(), pos, state);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            if (level.isClientSide() || type != Criticality.GAUGE_PANEL_BE.get()) return null;
            return (BlockEntityTicker<T>) (BlockEntityTicker<PanelBlockEntity>) (l, p, s, be) -> be.tick();
        }
    }

    // ── One gauge ─────────────────────────────────────────────────────────────

    static final int OK = 0, UNLINKED = 1, NO_SIGNAL = 2, NO_COMPUTER = 3;

    static class Slot {
        boolean rod;
        /** A Machine Gauge: it reads a plant machine (see {@link Metered}) rather than a reactor. */
        boolean machine;
        BlockPos link;
        ReactorReadings reading = ReactorReadings.HEAT;
        /** Which of its machine's meters a Machine Gauge shows. */
        int meter;
        /** Client: a Machine Gauge's scale colouring and the lang key of what it shows. */
        int scale;
        String meterKey = "";
        // What the client draws
        int state = UNLINKED;
        String title = "", value = "";
        float fraction = -1f;
        boolean green, red, auto, moving;
        /** The dye the plate is painted with, or -1 for bare steel. */
        int paint = -1;
        /** The colour of the dial's face; 0 for the usual cream. The status gauge lights it by mode. */
        int face;
        /** Client only: where the needle is drawn, easing toward {@code fraction}. */
        float shown = -1f;

        ItemStack toStack() {
            ItemStack stack = new ItemStack(machine ? Criticality.MACHINE_GAUGE_ITEM.get()
                    : rod ? Criticality.ROD_GAUGE_ITEM.get() : Criticality.REACTOR_GAUGE_ITEM.get());
            if (link != null) GaugeItem.setLink(stack, link);
            if (paint >= 0) GaugeItem.setPaint(stack, paint);
            return stack;
        }

        /** Reads the reactor again; true if anything the client shows changed. */
        boolean read(Level level, List<BlockPos> at) {
            if (machine) return readMachine(level, at);
            int newState;
            String newTitle = "", newValue = "";
            float newFraction = -1f;
            boolean newGreen = false, newRed = false, newAuto = false, newMoving = false;
            int newFace = 0;
            ReactorControllerBlockEntity reactor = link == null || !level.isLoaded(link) ? null
                    : ReactorControllerBlockEntity.around(level, link);
            // Not linked, a dial reads the one reactor its cables reach (named apart from the auto-rod
            // mark below: the same name here hid that field, and the mark never changed after loading)
            boolean cabled = link == null && !rod && SignalNetwork.required();
            if (cabled) reactor = SignalNetwork.onlyReactor(level, at);
            if (link == null && !cabled) newState = UNLINKED;
            else if (cabled && reactor == null) newState = SignalNetwork.reactors(level, at).isEmpty() ? NO_SIGNAL : UNLINKED;
            else if (reactor == null || (!cabled && !SignalNetwork.reaches(level, at, link))) newState = NO_SIGNAL;
            else if (rod ? reactor.computers == 0 && !SignalNetwork.required() : !cabled && !reactor.hasComputer(link)) newState = NO_COMPUTER;
            else if (rod) {
                int column = reactor.columnOfDrive(link);
                if (column < 0) newState = NO_SIGNAL;
                else {
                    newState = OK;
                    int in = reactor.mapRod[column];
                    newTitle = reactor.rodName(column);
                    newValue = in + "%";
                    newFraction = in / 100f;
                    newGreen = in >= FULLY_IN;
                    newRed = in <= FULLY_OUT;
                    newAuto = reactor.autoRods.contains(column) && reactor.autoControl && reactor.computers > 0;
                    newMoving = level.getBlockEntity(link) instanceof ControlRodDriveBlockEntity drive && drive.moving();
                }
            } else {
                newState = OK;
                newTitle = reading.shortName();
                newValue = reading.value(reactor).getString();
                newFraction = reading.fraction(reactor);
                if (reading == ReactorReadings.STATUS)
                    newFace = reactor.computers > 0 && !reactor.scram.isEmpty() ? 0xFFE86A5A
                            : reactor.mode == 0 ? 0xFF8FBDEB : reactor.mode == 1 ? 0xFFF0D060 : 0xFF84D670;
            }
            boolean changed = newState != state || !newTitle.equals(title) || !newValue.equals(value)
                    || Math.abs(newFraction - fraction) > 0.002f || newGreen != green || newRed != red || newAuto != auto || newMoving != moving || newFace != face;
            state = newState;
            title = newTitle;
            value = newValue;
            fraction = newFraction;
            green = newGreen;
            red = newRed;
            auto = newAuto;
            moving = newMoving;
            face = newFace;
            return changed;
        }

        /** The machine it is linked to, if that is loaded and can be read. */
        Metered machine(Level level) {
            return Metered.at(level, link);
        }

        /** A Machine Gauge reads its machine, over the cables; true if anything the client shows changed. */
        private boolean readMachine(Level level, List<BlockPos> at) {
            int newState, newScale = 0;
            String newTitle = "", newValue = "", newKey = "";
            float newFraction = -1f;
            Metered target = machine(level);
            List<Metered.Meter> meters = target == null ? List.of() : target.meters();
            if (link == null) newState = UNLINKED;
            else if (meters.isEmpty() || at.stream().noneMatch(p -> SignalNetwork.reachesAny(level, p, target.signalPoints()))) newState = NO_SIGNAL;
            else {
                newState = OK;
                meter = Math.floorMod(meter, meters.size());
                Metered.Meter one = meters.get(meter);
                newTitle = one.label();
                newValue = one.value();
                newFraction = one.fraction();
                newScale = one.scale().ordinal();
                newKey = one.key();
            }
            boolean changed = newState != state || !newTitle.equals(title) || !newValue.equals(value)
                    || Math.abs(newFraction - fraction) > 0.002f || newScale != scale || !newKey.equals(meterKey);
            state = newState;
            title = newTitle;
            value = newValue;
            fraction = newFraction;
            scale = newScale;
            meterKey = newKey;
            return changed;
        }

        CompoundTag save(boolean client) {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean("Rod", rod);
            if (machine) {
                tag.putBoolean("Machine", true);
                tag.putInt("Meter", meter);
            }
            if (link != null) tag.putLong("Link", link.asLong());
            tag.putInt("Reading", reading.ordinal());
            tag.putInt("Paint", paint);
            if (client) {
                tag.putInt("State", state);
                tag.putString("Title", title);
                tag.putString("Value", value);
                tag.putFloat("Fraction", fraction);
                tag.putBoolean("Green", green);
                tag.putBoolean("Red", red);
                tag.putBoolean("Auto", auto);
                tag.putBoolean("Moving", moving);
                tag.putInt("Face", face);
                tag.putInt("Scale", scale);
                tag.putString("MeterKey", meterKey);
            }
            return tag;
        }

        static Slot load(CompoundTag tag) {
            Slot slot = new Slot();
            slot.rod = tag.getBoolean("Rod");
            slot.machine = tag.getBoolean("Machine");
            slot.meter = tag.getInt("Meter");
            slot.link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            slot.reading = ReactorReadings.of(tag.getInt("Reading"));
            slot.paint = tag.contains("Paint") ? tag.getInt("Paint") : -1;
            if (tag.contains("State")) {
                slot.state = tag.getInt("State");
                slot.title = tag.getString("Title");
                slot.value = tag.getString("Value");
                slot.fraction = tag.getFloat("Fraction");
                slot.green = tag.getBoolean("Green");
                slot.red = tag.getBoolean("Red");
                slot.auto = tag.getBoolean("Auto");
                slot.moving = tag.getBoolean("Moving");
                slot.face = tag.getInt("Face");
                slot.scale = tag.getInt("Scale");
                slot.meterKey = tag.getString("MeterKey");
            }
            return slot;
        }
    }

    // ── The block entity ──────────────────────────────────────────────────────

    /** The gauges at pos: a panel's, or those set into a Mimic Board. Null for neither. */
    static PanelBlockEntity panel(BlockGetter level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof PanelBlockEntity panel ? panel : be instanceof MimicBoard.BoardBlockEntity board ? board.gauges : null;
    }

    public static class PanelBlockEntity extends BlockEntity implements IHaveGoggleInformation {
        final Slot[] slots = new Slot[4];
        /** The Mimic Board this is a part of, or null for a panel of its own. */
        MimicBoard.BoardBlockEntity board;

        public PanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
            super(type, pos, blockState);
        }

        /** A rod picked on the map for the Rod Gauge in this slot; true if it took it. */
        boolean pickRod(int index, ReactorControllerBlockEntity reactor, int column, Player player) {
            if (index < 0 || index >= 4 || slots[index] == null || !slots[index].rod || !reactor.formed()
                    || column < 0 || column >= reactor.mapKind.length || reactor.mapKind[column] != ReactorControllerBlockEntity.MAP_ROD)
                return false;
            int nz = reactor.maxCorner().getZ() - reactor.minCorner().getZ() + 1;
            BlockPos drive = new BlockPos(reactor.minCorner().getX() + column / nz, reactor.maxCorner().getY() + 1,
                    reactor.minCorner().getZ() + column % nz);
            if (reactor.columnOfDrive(drive) != column) return false;
            slots[index].link = drive;
            refresh(true);
            player.displayClientMessage(Component.translatable("criticality.gauge.linked_rod", reactor.rodName(column))
                    .withStyle(ChatFormatting.GREEN), true);
            return true;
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

        void tick() {
            if (level != null && level.getGameTime() % 5 == Math.floorMod(worldPosition.hashCode(), 5)) refresh(false);
        }

        /** Reads every gauge again; sends them to the clients if anything shows differently, or if told to. */
        void refresh(boolean force) {
            if (level == null || level.isClientSide()) return;
            if (count() == 0 && !force) return;
            boolean changed = force;
            List<BlockPos> from = points();
            for (Slot slot : slots) if (slot != null && slot.read(level, from)) changed = true;
            if (!changed) return;
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.gauge.title")));
            String[] corner = {"top_left", "top_right", "bottom_left", "bottom_right"};
            for (int i = 0; i < 4; i++) {
                Slot slot = slots[i];
                if (slot == null) continue;
                Component where = Component.translatable("criticality.gauge.corner." + corner[i]);
                Component line = slot.state != OK
                        ? Component.translatable("criticality.gauge.goggles_off", where,
                                Component.translatable("criticality.gauge." + switch (slot.state) {
                                    case NO_SIGNAL -> "no_signal";
                                    case NO_COMPUTER -> "screen_no_computer";
                                    default -> "not_linked";
                                })).withStyle(ChatFormatting.RED)
                        : slot.machine
                        ? Component.translatable("criticality.gauge.goggles_reading", where,
                                Component.translatable(slot.meterKey), slot.value).withStyle(ChatFormatting.GRAY)
                        : slot.rod
                        ? Component.translatable(slot.auto ? "criticality.gauge.goggles_rod_auto"
                                : "criticality.gauge.goggles_rod", where, slot.title, slot.value).withStyle(ChatFormatting.GRAY)
                        : Component.translatable("criticality.gauge.goggles_reading", where,
                                Component.translatable(slot.reading.key()), slot.value).withStyle(ChatFormatting.GRAY);
                tooltip.add(Component.literal("    ").append(line));
            }
            return GoggleText.wrap(tooltip);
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
            tag.put("Gauges", list);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            Slot[] old = slots.clone();
            java.util.Arrays.fill(slots, null);
            for (Tag t : tag.getList("Gauges", Tag.TAG_COMPOUND)) {
                CompoundTag one = (CompoundTag) t;
                int i = one.getInt("Index");
                if (i < 0 || i >= 4) continue;
                slots[i] = Slot.load(one);
                // Keep the needle where it was drawn, so an update moves it rather than snapping it
                if (old[i] != null && old[i].rod == slots[i].rod) slots[i].shown = old[i].shown;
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
     * Sneak-right-click a computer (or, for a Rod Gauge, a rod's drive) to link it, then place it
     * anywhere. Placed against a panel that has room, it goes into the quarter you clicked.
     */
    public static class GaugeItem extends Item {
        final boolean rod, machine;

        public GaugeItem(boolean rod, Item.Properties properties) {
            this(rod, false, properties);
        }

        public GaugeItem(boolean rod, boolean machine, Item.Properties properties) {
            super(properties);
            this.rod = rod;
            this.machine = machine;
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
            BlockState clickedState = level.getBlockState(pos);
            Block clicked = clickedState.getBlock();
            boolean target = machine ? Metered.at(level, pos) != null
                    : rod ? clicked instanceof ControlRodDriveBlock : clicked instanceof ReactorComputerBlock;
            if (target && player != null && player.isShiftKeyDown()) return link(context);

            // Nothing goes into the second face of a corner board
            if (MimicBoard.secondFace(level, pos, context.getClickedFace())) return InteractionResult.FAIL;
            // Into a free quarter of a Mimic Board
            if (level.getBlockEntity(pos) instanceof MimicBoard.BoardBlockEntity board
                    && context.getClickedFace() == MimicBoard.front(level.getBlockState(pos))) {
                int index = Frame.of(level.getBlockState(pos)).slotAt(pos, context.getClickLocation());
                if (board.taken(index)) return InteractionResult.FAIL;
                if (!level.isClientSide()) insert(board.gauges, index, context.getItemInHand(), player);
                return InteractionResult.sidedSuccess(level.isClientSide());
            }

            // Into a free quarter of a panel that faces the way we clicked: the panel itself, or the
            // one already on the face of the block we clicked
            Direction face = context.getClickedFace();
            BlockPos panelPos = clicked instanceof PanelBlock ? pos : pos.relative(face);
            BlockState panelState = level.getBlockState(panelPos);
            if (panelState.getBlock() instanceof PanelBlock && level.getBlockEntity(panelPos) instanceof PanelBlockEntity panel) {
                Frame frame = Frame.of(panelState);
                pos = panelPos;
                if (face.getStepX() == Math.round(frame.normal().x) && face.getStepY() == Math.round(frame.normal().y)
                        && face.getStepZ() == Math.round(frame.normal().z)) {
                    int index = frame.slotAt(pos, context.getClickLocation());
                    if (panel.slots[index] != null) return InteractionResult.FAIL;
                    if (!level.isClientSide()) insert(panel, index, context.getItemInHand(), player);
                    return InteractionResult.sidedSuccess(level.isClientSide());
                }
                if (panelPos != context.getClickedPos()) return InteractionResult.FAIL;
            }

            // Or a new panel on the face we clicked
            BlockPlaceContext place = new BlockPlaceContext(context);
            if (!place.canPlace()) return InteractionResult.FAIL;
            BlockPos at = place.getClickedPos();
            BlockState state = Criticality.GAUGE_PANEL.get().getStateForPlacement(place);
            if (state == null) return InteractionResult.FAIL;
            if (!level.isClientSide()) {
                level.setBlock(at, state, Block.UPDATE_ALL);
                if (level.getBlockEntity(at) instanceof PanelBlockEntity panel)
                    insert(panel, Frame.of(state).slotAt(at, context.getClickLocation()), context.getItemInHand(), player);
                level.playSound(null, at, state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8f, 1.1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        private void insert(PanelBlockEntity panel, int index, ItemStack stack, Player player) {
            Slot slot = new Slot();
            slot.rod = rod;
            slot.machine = machine;
            slot.link = link(stack);
            slot.paint = paint(stack);
            panel.slots[index] = slot;
            panel.refresh(true);
            if (player == null || !player.isCreative()) stack.shrink(1);
            panel.getLevel().playSound(null, panel.getBlockPos(), SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.7f, 1.3f);
        }

        private InteractionResult link(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Player player = context.getPlayer();
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (machine) {
                Metered target = Metered.at(level, pos);
                if (target == null) return InteractionResult.FAIL;
                setLink(context.getItemInHand(), pos);
                player.displayClientMessage(Component.translatable(SignalNetwork.required()
                        ? "criticality.gauge.linked_machine_cable" : "criticality.gauge.linked_machine",
                        target.meteredName()).withStyle(ChatFormatting.GREEN), true);
                level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, 1.6f);
                return InteractionResult.SUCCESS;
            }
            ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, pos);
            String problem = reactor == null ? "no_reactor"
                    : rod && reactor.computers == 0 ? "no_computer"
                    : rod && reactor.columnOfDrive(pos) < 0 ? "not_a_rod" : "";
            if (!problem.isEmpty()) {
                player.displayClientMessage(Component.translatable("criticality.gauge." + problem)
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.FAIL;
            }
            setLink(context.getItemInHand(), pos);
            player.displayClientMessage(rod
                    ? Component.translatable("criticality.gauge.linked_rod", reactor.rodName(reactor.columnOfDrive(pos)))
                    : Component.translatable("criticality.gauge.linked"), true);
            level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, 1.6f);
            return InteractionResult.SUCCESS;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            BlockPos link = link(stack);
            tooltip.add(link == null
                    ? Component.translatable(machine ? "criticality.gauge.unlinked_machine"
                            : rod ? "criticality.gauge.unlinked_rod" : "criticality.gauge.unlinked")
                            .withStyle(ChatFormatting.GOLD)
                    : Component.translatable("criticality.gauge.linked_at", link.getX(), link.getY(), link.getZ())
                            .withStyle(ChatFormatting.GREEN));
        }
    }
}
