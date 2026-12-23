package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * The Log Recorder: prints what players do to the plant on its Signal Cables, with their names, and
 * the alarms and trips in between. Controls, trips and SCRAMs report here as they happen; alarms are
 * looked at twice a second. Its paper is torn off as a Printout, which it also drops when destroyed.
 */
public final class LogRecorder {

    private LogRecorder() {}

    /** Lines kept, lines that go on a Printout, and lines the players near by are sent. */
    static final int KEPT = 500, PRINTED = 200, TAIL = 12;
    /** Ticks in which working one control again changes its line instead of printing another. */
    private static final int MERGE = 60;
    /** Looks an alarm has to be off for before it counts as cleared, and a reactor out of reach before it counts as lost. */
    private static final int CLEAR = 10, LOST = 20;
    /** How far it hears with cables not required. */
    private static final int RANGE = 64;

    private static final Set<PanelBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>());

    enum Kind {ACTION, ALARM, EVENT}

    /** One line of the paper. Before is null where there is nothing to compare with; who is empty for the plant itself. */
    record Line(int number, long time, Kind kind, String who, Component what, Component before, Component after) {
        CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            tag.putInt("N", number);
            tag.putLong("T", time);
            tag.putByte("K", (byte) kind.ordinal());
            if (!who.isEmpty()) tag.putString("W", who);
            tag.putString("S", Component.Serializer.toJson(what, registries));
            if (before != null) tag.putString("B", Component.Serializer.toJson(before, registries));
            tag.putString("A", Component.Serializer.toJson(after, registries));
            return tag;
        }

        static Line load(CompoundTag tag, HolderLookup.Provider registries) {
            int kind = tag.getByte("K");
            return new Line(tag.getInt("N"), tag.getLong("T"), Kind.values()[kind < 0 || kind > 2 ? 2 : kind], tag.getString("W"),
                    text(tag.getString("S"), registries), tag.contains("B") ? text(tag.getString("B"), registries) : null, text(tag.getString("A"), registries));
        }

        private static Component text(String json, HolderLookup.Provider registries) {
            try {
                Component text = Component.Serializer.fromJson(json, registries);
                return text == null ? Component.empty() : text;
            } catch (RuntimeException broken) {
                return Component.empty();
            }
        }

        String detail() {
            return before == null ? after.getString() : before.getString() + " > " + after.getString();
        }
    }

    static List<Line> lines(CompoundTag tag, HolderLookup.Provider registries) {
        List<Line> lines = new ArrayList<>();
        for (Tag t : tag.getList("Lines", Tag.TAG_COMPOUND)) lines.add(Line.load((CompoundTag) t, registries));
        return lines;
    }

    private static CompoundTag write(List<Line> lines, int most, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Line line : lines.subList(Math.max(0, lines.size() - most), lines.size())) list.add(line.save(registries));
        CompoundTag tag = new CompoundTag();
        tag.put("Lines", list);
        return tag;
    }

    // ── The clock ─────────────────────────────────────────────────────────────

    /** The world's time of day, or with the sun held still by doDaylightCycle, its age: a clock that stands is no use in a log. */
    static long time(Level level) {
        return level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT) ? level.getDayTime() : level.getGameTime();
    }

    /** The day, which turns at midnight as the hours do. */
    static long day(long time) {
        return Math.floorDiv(time + 6000, 24000L);
    }

    static String clock(long time, boolean seconds) {
        long second = Math.floorMod(time + 6000, 24000L) * 3600 / 1000;
        return seconds ? String.format("%02d:%02d:%02d", second / 3600, second / 60 % 60, second % 60) : String.format("%02d:%02d", second / 3600, second / 60 % 60);
    }

    static Component date(long time) {
        return Component.translatable("criticality.log.date", day(time), clock(time, false));
    }

    // ── What is reported ──────────────────────────────────────────────────────

    /** A player worked something that is on the cables of these blocks. The same key again soon after changes its line. */
    static void action(Level level, Collection<BlockPos> from, Player who, Component what, Component before, Component after, String key) {
        tell(level, panel -> panel.hears(from), Kind.ACTION, who, what, before, after, key);
    }

    static void alarm(Level level, Collection<BlockPos> from, Player who, Component detail) {
        tell(level, panel -> panel.hears(from), Kind.ALARM, who, Component.translatable("criticality.log.alarm"), null, detail, null);
    }

    static void event(Level level, BlockPos at, Component what, Component detail) {
        tell(level, panel -> panel.hears(List.of(at)), Kind.EVENT, null, what, null, detail, null);
    }

    static void event(ReactorControllerBlockEntity reactor, Component detail) {
        tell(reactor.getLevel(), panel -> panel.hears(reactor), Kind.EVENT, null, Component.translatable("criticality.log.reactor"), null, detail, null);
    }

    static void scram(ReactorControllerBlockEntity reactor) {
        Milestones.near(reactor.getLevel(), net.minecraft.world.phys.AABB.encapsulatingFullBlocks(reactor.minCorner(), reactor.maxCorner()), "scram");
        event(reactor, Component.translatable("criticality.log.scram", Component.translatable("criticality.scram." + reactor.scram)));
    }

    private static void tell(Level level, Predicate<PanelBlockEntity> hears, Kind kind, Player who, Component what, Component before, Component after, String key) {
        if (level == null || level.isClientSide()) return;
        for (PanelBlockEntity panel : List.copyOf(LOADED))
            if (!panel.isRemoved() && panel.getLevel() == level && hears.test(panel))
                panel.print(kind, who == null ? "" : who.getGameProfile().getName(), what, before, after, key);
    }

    /** Does something to a reactor for a player, and reports each setting it changed. */
    static void watched(ReactorControllerBlockEntity reactor, Player who, Runnable what) {
        Map<String, Component> before = settings(reactor);
        what.run();
        settings(reactor).forEach((key, now) -> {
            if (!now.equals(before.get(key)))
                tell(reactor.getLevel(), panel -> panel.hears(reactor), Kind.ACTION, who, Component.translatable("criticality.log.set." + key), before.get(key), now, key + reactor.getBlockPos().asLong());
        });
    }

    /** The Rod Motion Controls: the rods selected go up or down. */
    static void moved(ReactorControllerBlockEntity reactor, Player who, boolean up) {
        tell(reactor.getLevel(), panel -> panel.hears(reactor), Kind.ACTION, who, Component.translatable("criticality.log.rods", reactor.selectedRods.size()), null,
                Component.translatable(up ? "criticality.log.raise" : "criticality.log.lower"), "rods" + up + reactor.getBlockPos().asLong());
    }

    private static Map<String, Component> settings(ReactorControllerBlockEntity r) {
        Map<String, Component> all = new LinkedHashMap<>();
        all.put("scram", Component.translatable(r.scram.isEmpty() ? "criticality.log.reset" : "criticality.log.standing"));
        all.put("mode", Component.translatable("criticality.mode." + r.mode));
        all.put("auto_rods", onOff(r.autoControl));
        all.put("auto_scram", onOff(r.autoScram));
        all.put("trip_prompt", onOff(r.tripPrompt));
        all.put("trip_fuel", onOff(r.tripFuel));
        all.put("trip_water", onOff(r.tripWater));
        all.put("trip_pressure", onOff(r.tripPressure));
        all.put("fuel_limit", Component.literal(Math.round(r.fuelLimit) + "°C"));
        all.put("water_limit", Component.literal(Math.round(r.waterLimit) + "%"));
        all.put("pressure_limit", Component.literal(Math.round(r.pressureLimit) + "%"));
        all.put("target", r.powerTarget > 0 ? Component.literal(r.powerTarget + " mB/t") : Component.translatable("criticality.log.hold"));
        all.put("tolerance", r.targetBand > 0 ? Component.literal(r.targetBand + " mB/t") : Component.literal("1%"));
        all.put("selected", Component.literal(Integer.toString(r.selectedRods.size())));
        all.put("on_auto", Component.literal(Integer.toString(r.autoRods.size())));
        return all;
    }

    static Component onOff(boolean on) {
        return Component.translatable(on ? "criticality.log.on" : "criticality.log.off");
    }

    /** A machine's name from a Mimic Board, else what it is. */
    static Component named(Level level, BlockPos pos, Component otherwise) {
        String name = level instanceof ServerLevel server ? SignalNetwork.of(server).named(pos) : null;
        return name == null || name.isBlank() ? otherwise : Component.literal(name);
    }

    static Component named(Level level, BlockPos pos) {
        return named(level, pos, level.getBlockState(pos).getBlock().getName());
    }

    /** A Rod Lever, told apart by the items of its frequency. */
    static void lever(Level level, Collection<BlockPos> from, Player who, RodLinks links, int was, int now) {
        net.minecraft.network.chat.MutableComponent what = Component.translatable("block.criticality.rod_lever");
        List<Component> frequency = new ArrayList<>();
        for (int i = 0; i < 2; i++) if (!links.get(i).isEmpty()) frequency.add(links.get(i).getHoverName());
        if (frequency.size() == 1) what.append(" (").append(frequency.getFirst()).append(")");
        else if (frequency.size() == 2) what.append(" (").append(frequency.getFirst()).append(", ").append(frequency.getLast()).append(")");
        action(level, from, who, what, Component.translatable("criticality.log.lever." + was), Component.translatable("criticality.log.lever." + now), null);
    }

    // ── The Printout ──────────────────────────────────────────────────────────

    static ItemStack printout(CompoundTag log) {
        ItemStack stack = new ItemStack(Criticality.LOG_PRINTOUT.get());
        CompoundTag tag = new CompoundTag();
        tag.put("Log", log);
        CustomData.set(DataComponents.CUSTOM_DATA, stack, tag);
        return stack;
    }

    static CompoundTag log(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound("Log");
    }

    /** The paper torn off a Log Recorder. Right-click reads it. */
    public static class PrintoutItem extends Item {
        public PrintoutItem(Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level.isClientSide()) LogScreen.open(log(stack));
            else Milestones.read(player, lines(log(stack), level.registryAccess()));
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            // Read as it lies: the lines are not copied for a tooltip drawn every frame
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null) return;
            @SuppressWarnings("deprecation") ListTag lines = data.getUnsafe().getCompound("Log").getList("Lines", Tag.TAG_COMPOUND);
            if (lines.isEmpty()) return;
            tooltip.add(Component.translatable("criticality.log.span", date(lines.getCompound(0).getLong("T")), date(lines.getCompound(lines.size() - 1).getLong("T"))).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("criticality.log.lines", lines.size()).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    /** Server: a player tears off the paper, for a sheet of their own. The recorder keeps its lines. */
    static void tear(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos) instanceof PanelBlockEntity panel)) return;
        if (panel.lines.isEmpty()) return;
        if (!player.hasInfiniteMaterials() && player.getInventory().clearOrCountMatchingItems(s -> s.is(Items.PAPER), 1, player.inventoryMenu.getCraftSlots()) == 0) {
            player.displayClientMessage(Component.translatable("criticality.log.no_paper").withStyle(ChatFormatting.RED), true);
            return;
        }
        Milestones.reached(player, "printout");
        player.getInventory().placeItemBackInInventory(printout(write(panel.lines, PRINTED, player.registryAccess())));
        player.level().playSound(null, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.BLOCKS, 0.7f, 1.2f);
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
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return ControlRoom.faceBox(state, -8, -8, 8, 8, 4);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PanelBlockEntity(Criticality.LOG_RECORDER_BE.get(), pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return level.isClientSide() ? null : (l, p, s, be) -> {
                if (be instanceof PanelBlockEntity panel) panel.tick();
            };
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof PanelBlockEntity panel)
                PacketDistributor.sendToPlayer(server, new LogPacket.Open(pos, write(panel.lines, KEPT, level.registryAccess())));
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        /** However it goes, an explosion too, its paper is left behind, and nothing burns that. */
        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (!state.is(newState.getBlock()) && !level.isClientSide() && level.getBlockEntity(pos) instanceof PanelBlockEntity panel && !panel.lines.isEmpty()) {
                ItemEntity paper = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, printout(write(panel.lines, PRINTED, level.registryAccess())));
                paper.setInvulnerable(true);
                paper.setUnlimitedLifetime();
                paper.setDefaultPickUpDelay();
                level.addFreshEntity(paper);
            }
            super.onRemove(state, level, pos, newState, moving);
        }
    }

    // ── The block entity ──────────────────────────────────────────────────────

    public static class PanelBlockEntity extends BlockEntity {
        /** Oldest first. A client has only the last few. */
        final List<Line> lines = new ArrayList<>();
        /** Lines printed ever, and on a client how far the paper has come and how often it was told something. */
        int count, revision;
        float shown = Float.NaN;
        /** Synced: whether a cable comes to it. */
        boolean wired;
        /** The alarms that stand, a bit for each window, by reactor; with how long each has been off again. */
        private final Map<Long, Long> standing = new HashMap<>();
        private final Map<Long, int[]> quiet = new HashMap<>();
        private final Set<String> open = new TreeSet<>();
        private boolean reached;
        private int unreached;
        /** When it last ran, by the world's age and by its clock. */
        private long ranAt = Long.MIN_VALUE, ranTime;
        private String lastKey;
        private long lastAt, soundAt;
        private boolean first = true, dirty;
        private List<BlockPos> points = List.of();
        private long pointsAt = Long.MIN_VALUE;
        private int pointsOf;

        public PanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (level != null && !level.isClientSide()) LOADED.add(this);
        }

        @Override
        public void setRemoved() {
            LOADED.remove(this);
            super.setRemoved();
        }

        /** Where it is on a cable: its own, or that of a board it touches (see {@link CustomAnnunciator#wired}). Looked up every two seconds. */
        List<BlockPos> points() {
            if (!SignalNetwork.required()) return List.of(worldPosition);
            if (pointsAt != Long.MIN_VALUE && level.getGameTime() >= pointsAt && level.getGameTime() - pointsAt < 40 && pointsOf == SignalNetwork.changes) return points;
            pointsAt = level.getGameTime();
            pointsOf = SignalNetwork.changes;
            return points = CustomAnnunciator.wired(level, worldPosition, getBlockState(), List.of(worldPosition));
        }

        boolean hears(Collection<BlockPos> from) {
            for (BlockPos p : from)
                if (SignalNetwork.required() ? SignalNetwork.reaches(level, points(), p) : p.closerThan(worldPosition, RANGE)) return true;
            return false;
        }

        boolean hears(ReactorControllerBlockEntity reactor) {
            return reactors().contains(reactor);
        }

        private List<ReactorControllerBlockEntity> reactors() {
            if (SignalNetwork.required()) return SignalNetwork.reactors(level, points());
            ReactorControllerBlockEntity near = ReactorControllerBlockEntity.nearest(level, worldPosition, RANGE);
            return near == null ? List.of() : List.of(near);
        }

        void print(Kind kind, String who, Component what, Component before, Component after, String key) {
            long now = level.getGameTime();
            Line last = lines.isEmpty() ? null : lines.getLast();
            if (key != null && last != null && key.equals(lastKey) && who.equals(last.who) && now - lastAt <= MERGE)
                lines.set(lines.size() - 1, new Line(last.number, time(level), kind, who, what, last.before, after));
            else {
                lines.add(new Line(count++, time(level), kind, who, what, before, after));
                if (lines.size() > KEPT) lines.removeFirst();
                if (now - soundAt >= 6 || now < soundAt) {
                    soundAt = now;
                    level.playSound(null, worldPosition, Criticality.LOG_PRINT_SOUND.get(), SoundSource.BLOCKS, 0.35f, 0.97f + 0.06f * level.random.nextFloat());
                }
            }
            lastKey = key;
            lastAt = now;
            dirty = true;
        }

        void tick() {
            if (!(level instanceof ServerLevel server)) return;
            long now = level.getGameTime();
            if (first) {
                first = false;
                if (ranAt != Long.MIN_VALUE && now - ranAt > 100)
                    print(Kind.EVENT, "", getBlockState().getBlock().getName(), null, Component.translatable("criticality.log.was_off", date(ranTime)), null);
            }
            if (now % 10 == Math.floorMod(worldPosition.hashCode(), 10)) {
                boolean cable = !SignalNetwork.required() || points().stream().anyMatch(p -> SignalNetwork.cabled(level, p));
                dirty |= cable != wired;
                wired = cable;
                look(server);
                ranAt = now;
                ranTime = time(level);
                setChanged();
            }
            if (!dirty) return;
            dirty = false;
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        /** Prints alarms that came or cleared and breakers that moved since the last look. */
        private void look(ServerLevel server) {
            List<ReactorControllerBlockEntity> reactors = reactors();
            if (reactors.isEmpty()) {
                if (reached && ++unreached >= LOST) {
                    reached = false;
                    plant(Component.translatable("criticality.log.signal"), Component.translatable("criticality.log.lost"));
                }
                return;
            }
            if (!reached && unreached >= LOST) plant(Component.translatable("criticality.log.signal"), Component.translatable("criticality.log.back"));
            reached = true;
            unreached = 0;
            Set<String> openNow = new TreeSet<>(), unseen = new TreeSet<>();
            for (ReactorControllerBlockEntity r : reactors) {
                Annunciator.Grid grid = Annunciator.Grid.of(level, r, points());
                openNow.addAll(grid.open());
                unseen.addAll(grid.unseen());
                long at = r.getBlockPos().asLong(), stood = standing.getOrDefault(at, 0L), stand = stood;
                int[] off = quiet.computeIfAbsent(at, k -> new int[Annunciator.Window.values().length]);
                for (Annunciator.Window w : Annunciator.Window.values()) {
                    if (w.spare() || told(w)) continue;
                    long bit = 1L << w.ordinal();
                    boolean on = w.on(r, grid);
                    if (on) off[w.ordinal()] = 0;
                    if (on == ((stood & bit) != 0) || !on && ++off[w.ordinal()] < CLEAR) continue;
                    stand ^= bit;
                    Component name = Component.literal(w.top + " " + w.bottom + (reactors.size() == 1 ? "" : " (" + r.getBlockPos().getX() + ", " + r.getBlockPos().getZ() + ")"));
                    print(Kind.ALARM, "", Component.translatable("criticality.log.alarm"), null, on ? name : Component.translatable("criticality.log.cleared", name), null);
                }
                standing.put(at, stand);
            }
            // One in a chunk that is not loaded stands as it was last seen
            for (String name : open) if (unseen.contains(name)) openNow.add(name);
            for (String name : openNow) if (!open.contains(name)) plant(Component.literal(name), Component.translatable("criticality.log.breaker_open"));
            for (String name : open) if (!openNow.contains(name)) plant(Component.literal(name), Component.translatable("criticality.log.breaker_closed"));
            open.clear();
            open.addAll(openNow);
        }

        /** Windows whose trouble is printed as an event, with its cause or its name. */
        private static boolean told(Annunciator.Window w) {
            return switch (w) {
                case SCRAM, TURBINE_TRIP, BREAKER_OPEN, SIGNAL_LOST -> true;
                default -> false;
            };
        }

        private void plant(Component what, Component detail) {
            print(Kind.EVENT, "", what, null, detail, null);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.merge(write(lines, KEPT, registries));
            tag.putInt("Count", count);
            tag.putBoolean("Reached", reached);
            tag.putInt("Unreached", unreached);
            if (ranAt != Long.MIN_VALUE) {
                tag.putLong("RanAt", ranAt);
                tag.putLong("RanTime", ranTime);
            }
            ListTag alarms = new ListTag();
            standing.forEach((at, bits) -> {
                CompoundTag one = new CompoundTag();
                one.putLong("Reactor", at);
                one.putLong("Windows", bits);
                alarms.add(one);
            });
            tag.put("Standing", alarms);
            ListTag breakers = new ListTag();
            for (String name : open) breakers.add(StringTag.valueOf(name));
            tag.put("Open", breakers);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            lines.clear();
            lines.addAll(lines(tag, registries));
            count = tag.getInt("Count");
            wired = tag.getBoolean("Wired");
            revision++;
            reached = tag.getBoolean("Reached");
            unreached = tag.getInt("Unreached");
            ranAt = tag.contains("RanAt") ? tag.getLong("RanAt") : Long.MIN_VALUE;
            ranTime = tag.getLong("RanTime");
            standing.clear();
            for (Tag t : tag.getList("Standing", Tag.TAG_COMPOUND)) standing.put(((CompoundTag) t).getLong("Reactor"), ((CompoundTag) t).getLong("Windows"));
            open.clear();
            for (Tag t : tag.getList("Open", Tag.TAG_STRING)) open.add(t.getAsString());
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = write(lines, TAIL, registries);
            tag.putInt("Count", count);
            tag.putBoolean("Wired", wired);
            return tag;
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }

    /** Lines for the label beside the crosshair. */
    static List<Component> label(PanelBlockEntity be) {
        List<Component> lines = new ArrayList<>();
        lines.add(be.getBlockState().getBlock().getName().withStyle(ChatFormatting.GOLD));
        if (!be.wired) lines.add(Component.translatable("criticality.log.no_cable").withStyle(ChatFormatting.RED));
        else lines.add(Component.translatable("criticality.log.lines", Math.min(KEPT, be.count)).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("criticality.log.read").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    static int ink(Kind kind) {
        return switch (kind) {
            case ACTION -> 0xFF27407E;
            case ALARM -> 0xFFB3241A;
            case EVENT -> 0xFF1C1C1C;
        };
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    /** Draws it in pixels of the face from its centre: x right, y down, z out of the wall. The paper comes up out of the printer. */
    public static class Renderer implements BlockEntityRenderer<PanelBlockEntity> {
        private static final int BODY = 0xFF4A5054, TRIM = 0xFF33383C, RIM = 0xFF1E2022, PAPER = 0xFFF0E9D2, BAND = 0xFFE2E8D2, HOLE = 0xFFB9AF93, STEEL = 0xFF8A9096;
        private static final float LEFT = -6.6f, RIGHT = 6.6f, TOP = -5.4f, BOTTOM = 3f, HIGH = 0.7f, SIZE = 0.076f;
        private final Font font;
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public Renderer(BlockEntityRendererProvider.Context context) {
            font = context.getFont();
        }

        @Override
        public void render(PanelBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            float off = be.count - be.shown;
            be.shown = Float.isNaN(off) || off < 0.01f || off > TAIL ? be.count : be.shown + Math.max(0.01f, off * 0.1f);
            boolean printing = be.shown < be.count;
            long key = PanelMesh.mix(PanelMesh.mix(PanelMesh.mix(light, be.revision), Float.floatToIntBits(be.shown)), be.wired ? 1 : 0);
            meshes.draw(be, key, pose, buffers, (p, b) -> {
                ReactorGauge.Frame frame = ReactorGauge.Frame.of(be.getBlockState());
                p.pushPose();
                p.translate(0.5f, 0.5f, 0.5f);
                p.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
                p.last().pose().mul(new Matrix4f(
                        frame.right().x, frame.right().y, frame.right().z, 0,
                        frame.down().x, frame.down().y, frame.down().z, 0,
                        frame.normal().x, frame.normal().y, frame.normal().z, 0,
                        0, 0, 0, 1));
                p.scale(1 / 16f, 1 / 16f, 1 / 16f);
                draw(be, p, b, b.getBuffer(RenderType.textBackground()), printing, light);
                p.popPose();
            });
        }

        private void draw(PanelBlockEntity be, PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, boolean printing, int light) {
            Matrix4f m = pose.last().pose();
            ControlRoomRenderer.plate(m, vc, -8, -8, 8, 8, 0, 2.4f, BODY, light);
            ControlRoomRenderer.box(m, vc, -7.4f, -7.4f, 7.4f, -6.2f, 2.4f, 2.7f, TRIM, light);
            text(pose, buffers, Component.translatable("criticality.log.plate").getString(), 0, -6.8f, 0.1f, 2.72f, 0xFFE8E2CC, light);
            // The window the paper runs up behind
            ControlRoomRenderer.box(m, vc, LEFT - 0.5f, TOP - 0.5f, RIGHT + 0.5f, TOP, 2.4f, 3f, RIM, light);
            ControlRoomRenderer.box(m, vc, LEFT - 0.5f, TOP, LEFT, BOTTOM, 2.4f, 3f, RIM, light);
            ControlRoomRenderer.box(m, vc, RIGHT, TOP, RIGHT + 0.5f, BOTTOM, 2.4f, 3f, RIM, light);
            flat(m, vc, LEFT, TOP, RIGHT, BOTTOM, 2.42f, PAPER, light);
            // Printed bands and the holes down both sides go up with the paper
            for (int n = (int) Math.floor(be.shown) - 14; n <= be.shown + 1; n++) {
                float y = BOTTOM - (be.shown - n) * HIGH, top = Math.max(TOP, y), bottom = Math.min(BOTTOM, y + HIGH);
                if (bottom <= top) continue;
                if (Math.floorMod(n, 2) == 0) flat(m, vc, LEFT + 0.7f, top, RIGHT - 0.7f, bottom, 2.44f, BAND, light);
                float a = Math.max(TOP, y + 0.22f), b = Math.min(BOTTOM, y + 0.48f);
                if (b <= a) continue;
                flat(m, vc, LEFT + 0.22f, a, LEFT + 0.48f, b, 2.46f, HOLE, light);
                flat(m, vc, RIGHT - 0.48f, a, RIGHT - 0.22f, b, 2.46f, HOLE, light);
            }
            for (Line line : be.lines) {
                float y = BOTTOM - (be.shown - line.number) * HIGH;
                if (y < TOP || y + HIGH > BOTTOM + 0.01f) continue;
                String s = clock(line.time, false) + " " + line.what.getString() + ": " + line.detail();
                pose.pushPose();
                pose.translate(LEFT + 0.9f, y + 0.08f, 2.48f);
                pose.scale(SIZE, SIZE, SIZE);
                font.drawInBatch(font.plainSubstrByWidth(s, (int) ((RIGHT - LEFT - 1.8f) / SIZE)), 0, 0, ink(line.kind), false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
                pose.popPose();
            }
            // The printer: a bar the paper comes out from under, the rail and the head on it, which runs across as it prints
            ControlRoomRenderer.box(m, vc, LEFT - 0.5f, BOTTOM, RIGHT + 0.5f, 4.9f, 2.4f, 3.6f, RIM, light);
            ControlRoomRenderer.box(m, vc, LEFT, 3.75f, RIGHT, 4.05f, 3.6f, 3.8f, STEEL, light);
            float part = printing ? be.shown - (float) Math.floor(be.shown) : 0f, x = LEFT + 0.8f + part * (RIGHT - LEFT - 1.6f);
            ControlRoomRenderer.box(m, vc, x - 0.8f, 3.3f, x + 0.8f, 4.5f, 3.6f, 4f, 0xFF2C3036, light);
            ControlRoomRenderer.box(m, vc, x - 0.8f, 3.3f, x + 0.8f, 3.5f, 4f, 4.05f, 0xFFB3241A, light);
            // A knob for the platen, a lamp and slots to let the heat out
            ControlRoomRenderer.box(m, vc, 5.1f, 5.6f, 6.7f, 7.2f, 2.4f, 3.7f, TRIM, light);
            ControlRoomRenderer.box(m, vc, 5.8f, 5.6f, 6f, 6.4f, 3.7f, 3.75f, STEEL, light);
            for (int i = 0; i < 4; i++) ControlRoomRenderer.box(m, vc, -3.6f + i * 1.9f, 5.7f, -2.6f + i * 1.9f, 7.1f, 2.4f, 2.5f, RIM, light);
            ControlRoomRenderer.box(m, vc, -6.8f, 5.8f, -5.4f, 7.2f, 2.4f, 2.7f, RIM, light);
            ControlRoomRenderer.box(m, vc, -6.55f, 6.05f, -5.65f, 6.95f, 2.7f, 3f, be.wired ? 0xFF7BE05A : 0xFF26391F, be.wired ? LightTexture.FULL_BRIGHT : light);
        }

        private static void flat(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int colour, int light) {
            ControlRoomRenderer.quad(m, vc, x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z, colour, light);
        }

        private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float cy, float size, float z, int colour, int light) {
            float scale = Math.min(size, 13f / Math.max(1, font.width(s)));
            pose.pushPose();
            pose.translate(cx, cy, z);
            pose.scale(scale, scale, scale);
            font.drawInBatch(s, -font.width(s) / 2f, -3.5f, colour, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
            pose.popPose();
        }
    }
}
