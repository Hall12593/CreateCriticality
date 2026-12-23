package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Annunciator Panel: backlit windows, each naming one thing wrong with the reactor its cables
 * reach. A panel shows all of them or one group, picked with a wrench on its name. A window that comes on flashes fast and sounds its own tone until acknowledged,
 * then stays lit while the trouble lasts; once it clears it flashes slowly until reset.
 * Right-clicking the panel acknowledges and resets at once; sneak-right-click tests every lamp.
 * The Annunciator Controls do the same from a desk, button by button: acknowledge, master reset
 * and silence, for every panel on the same reactor.
 */
public final class Annunciator {

    private Annunciator() {}

    /** Panels loaded on the server, for the controls to find. */
    private static final Set<PanelBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>());

    /** Panels that the Annunciator Controls work as one. */
    interface Working {
        void act(Button button);

        boolean any(byte state);

        /** Whether a new window has been silenced. */
        boolean hushed();

        /** Tells the players near by. */
        void changed();
    }

    /** A panel that sounds tones, a bit for each of {@link Criticality#ANNUNCIATOR_SOUNDS}. */
    interface Sounding {
        int horn();

        BlockPos getBlockPos();

        boolean isRemoved();
    }

    /** Window states. */
    static final byte OFF = 0, NEW = 1, LIT = 2, CLEARED = 3;

    /** RX LEVEL LOW lights this many percent above the water trip limit (LO LO at ReactorAlarm.WATER_MARGIN). */
    static final int LEVEL_LOW_MARGIN = 20;

    /** Open breakers named when the window is looked at. */
    private static final int MOST_NAMED = 8;

    static final int RED = 0xFFE8453A, AMBER = 0xFFF2A52C, WHITE = 0xFFEDEBDF;

    /** The windows, the order a panel of all of them reads in; earlier ones sound first. */
    enum Window {
        SCRAM("REACTOR", "SCRAM", RED, 0),
        BREACH("VESSEL", "BREACH", RED, 1),
        FUEL_HOT("FUEL", "TEMP HI", RED, 2),
        PRESSURE_HIGH("PRESS", "HIGH", RED, 3),
        WATER_LOW("RX LEVEL", "LO LO", AMBER, 4),
        PUMP_TRIP("MCP", "TRIP", AMBER, 5),
        PERIOD_SHORT("PERIOD", "SHORT", AMBER, 6),
        RELIEF_OPEN("RELIEF VLV", "OPEN", AMBER, 10),
        ROD_STUCK("ROD", "STUCK", AMBER, 11),
        TRIP_BYPASS("TRIP", "BYPASSED", AMBER, 13),
        XENON_HIGH("XENON", "HIGH", WHITE, 7),
        AUTO_OFF("AUTO ROD", "OFF", WHITE, 7),
        NO_COMPUTER("NO", "COMPUTER", WHITE, 16),
        SIGNAL_LOST("SIGNAL", "LOST", WHITE, 16),
        ROD_DROP("ROD", "DROP", AMBER, 11),
        TRIP_BREAKER("TRIP BKR", "OPEN", AMBER, 13),
        // Last, so panels saved before it keep their windows in place
        LEVEL_LOW("RX LEVEL", "LOW", AMBER, 14),
        // The fuel is near the end of its rated life: plan a refuel before it coasts down
        FUEL_BURNUP("FUEL", "BURNUP HI", WHITE, 7),
        // The plant's own electricity, with Create: Power Grid
        UNDERVOLTAGE("BUS", "UNDERVOLT", AMBER, 12),
        BREAKER_OPEN("GRID BKR", "OPEN", AMBER, 12),
        // The turbines and what goes round them
        TURBINE_TRIP("TURBINE", "TRIP", RED, 8),
        LOAD_LOST("LOSS OF", "LOAD", RED, 9),
        EXHAUST_HIGH("EXHAUST", "HIGH", AMBER, 15),
        DUMP_OPEN("STEAM DUMP", "OPEN", WHITE, 10),
        // Pressurised water reactors
        PRESSURE_LOW("PRESS", "LOW", RED, 3),
        GENERATOR_LOW("SG LEVEL", "LOW", AMBER, 4),
        GENERATOR_LEAK("SG TUBE", "LEAK", RED, 1);

        final String top, bottom;
        final int colour, sound;

        Window(String top, String bottom, int colour, int sound) {
            this.top = top;
            this.bottom = bottom;
            this.colour = colour;
            this.sound = sound;
        }

        String key() {
            return "criticality.annunciator." + name().toLowerCase(java.util.Locale.ROOT);
        }

        SoundEvent event() {
            return Criticality.ANNUNCIATOR_SOUNDS.get(sound).get();
        }

        /** Whether the trouble holds; reactor is null when the panel reaches none. */
        boolean on(ReactorControllerBlockEntity r, Grid grid) {
            if (this == SIGNAL_LOST) return r == null;
            if (r == null) return false;
            return switch (this) {
                case SCRAM -> !r.scram.isEmpty();
                case BREACH -> r.breachCount > 0;
                case FUEL_HOT -> r.fuelTemp >= r.fuelLimit * ReactorAlarm.WARN_FRACTION;
                case PRESSURE_HIGH -> r.pressureNearLimit();
                case WATER_LOW -> r.waterCapacity() > 0
                        && r.water * 100f / r.waterCapacity() <= r.waterLimit + ReactorAlarm.WATER_MARGIN;
                // Below the normal band, well before the trip: time to add feedwater
                case LEVEL_LOW -> r.waterCapacity() > 0
                        && r.water * 100f / r.waterCapacity() <= r.waterLimit + LEVEL_LOW_MARGIN;
                case PUMP_TRIP -> r.pumpsRunning < r.pumpCount;
                case PERIOD_SHORT -> r.k > 1f + r.promptCritical() * 0.46f;
                case ROD_STUCK -> r.autoStuck;
                case ROD_DROP -> r.rodsDropped > 0;
                case TRIP_BREAKER -> r.getLevel() != null && r.breakers() == 2;
                case XENON_HIGH -> r.xenonWorth() > 0.02f;
                case FUEL_BURNUP -> r.fuelBlocks > 0 && r.burnupAverage >= ReactorControllerBlockEntity.BURNUP_WARN;
                case AUTO_OFF -> r.computers > 0 && !r.autoControl;
                case RELIEF_OPEN -> r.reliefOpen;
                case TRIP_BYPASS -> r.computers > 0 && (!r.autoScram || !r.tripPrompt || !r.tripFuel || !r.tripWater || !r.tripPressure);
                case NO_COMPUTER -> r.computers == 0;
                case UNDERVOLTAGE -> grid.undervoltage;
                case BREAKER_OPEN -> !grid.open.isEmpty();
                case TURBINE_TRIP -> grid.trip;
                case LOAD_LOST -> grid.loadLost;
                case EXHAUST_HIGH -> grid.exhaust;
                case DUMP_OPEN -> grid.dump;
                // Only once it runs: on the way up from cold it is low for good reason
                case PRESSURE_LOW -> r.loop.pressurised() && r.mode == ReactorControllerBlockEntity.MODE_RUNNING && r.pressure() < PrimaryLoop.LOW;
                case GENERATOR_LOW -> r.loop.worstLevel() < 0.4f;
                case GENERATOR_LEAK -> r.loop.leaking;
                default -> false;
            };
        }

        boolean spare() {
            return top.isEmpty();
        }
    }

    /** What a panel watches: everything, or one part of the plant. Its name is on the strip along the top. */
    enum Group implements net.minecraft.util.StringRepresentable {
        ALL("ALL ALARMS", Window.values()),
        REACTOR("REACTOR", Window.SCRAM, Window.FUEL_HOT, Window.PERIOD_SHORT, Window.ROD_DROP, Window.ROD_STUCK, Window.TRIP_BREAKER,
                Window.TRIP_BYPASS, Window.AUTO_OFF, Window.XENON_HIGH, Window.FUEL_BURNUP, Window.NO_COMPUTER, Window.SIGNAL_LOST),
        COOLANT("COOLANT", Window.BREACH, Window.PRESSURE_HIGH, Window.WATER_LOW, Window.LEVEL_LOW, Window.PUMP_TRIP, Window.RELIEF_OPEN,
                Window.PRESSURE_LOW, Window.GENERATOR_LOW, Window.GENERATOR_LEAK, Window.SIGNAL_LOST),
        GRID("TURBINE & GRID", Window.TURBINE_TRIP, Window.LOAD_LOST, Window.EXHAUST_HIGH, Window.DUMP_OPEN, Window.UNDERVOLTAGE, Window.BREAKER_OPEN, Window.SIGNAL_LOST);

        final String text;
        final List<Window> windows;

        Group(String text, Window... windows) {
            this.text = text;
            this.windows = List.of(windows);
        }

        String key() {
            return "criticality.annunciator.group." + getSerializedName();
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    static final net.minecraft.world.level.block.state.properties.EnumProperty<Group> GROUP =
            net.minecraft.world.level.block.state.properties.EnumProperty.create("group", Group.class);

    /**
     * The turbines and the electricity of the plant, from what is cabled to the panel's network or the
     * reactor's: a turbine tripped, without its load or with its exhaust backing up, a Steam Dump
     * Valve open, a motor with wires that gets too little voltage, and the essential high voltage
     * breakers standing open, by name. Unseen are the names of what is not loaded.
     */
    record Grid(boolean undervoltage, List<String> open, List<String> unseen, boolean trip, boolean loadLost, boolean exhaust, boolean dump) {
        static final Grid FINE = new Grid(false, List.of(), List.of(), false, false, false, false);

        static Grid of(Level level, ReactorControllerBlockEntity reactor, List<BlockPos> panel) {
            if (!SignalNetwork.required() || !(level instanceof net.minecraft.server.level.ServerLevel server)) return FINE;
            boolean low = false, trip = false, lost = false, exhaust = false, dump = false;
            SignalNetwork net = SignalNetwork.of(server);
            Set<String> open = new java.util.TreeSet<>(), unseen = new java.util.TreeSet<>();
            for (List<BlockPos> network : SignalNetwork.groups(server)) {
                if (network.stream().noneMatch(p -> reactor.isWallBlock(p) || panel.contains(p))) continue;
                for (BlockPos p : network) {
                    if (!level.isLoaded(p)) {
                        unseen.add(net.name(p));
                        continue;
                    }
                    BlockEntity be = level.getBlockEntity(p);
                    if (be instanceof TurbineBearingBlockEntity turbine) {
                        trip |= turbine.trip.tripped();
                        lost |= turbine.trip.runaway || turbine.trip.cause == TurbineTrip.Cause.LOAD;
                        exhaust |= turbine.trip.exhaustHigh;
                    } else if (be instanceof SteamDump.DumpBlockEntity valve) dump |= valve.running();
                    if (!MotorSupply.AVAILABLE) continue;
                    MotorSupply supply = be instanceof MotorSupply.Wired machine ? machine.supply() : null;
                    low |= supply != null && supply.undervoltage();
                    if (net.quiet(p)) {
                        if (GridMachines.breaker(be)) continue;
                        net.quiet(p, false);
                    }
                    if (be != null && GridMachines.openBreaker(be)) open.add(net.name(p));
                }
            }
            return new Grid(low, List.copyOf(open), List.copyOf(unseen), trip, lost, exhaust, dump);
        }
    }

    // ── Panels of several blocks ──────────────────────────────────────────────

    /**
     * How a group's windows are laid out on a panel of width by height blocks, under the strip with
     * its name. All of them take the grid whose windows come out nearest a little wider than tall:
     * a single block is five by five, and a long strip spreads them out in two rows. A smaller
     * group takes the grid with the biggest lettering, blanks and all. Coordinates are pixels of
     * the whole panel from its top left.
     */
    record Layout(Group group, int cols, int rows, int width, int height) {
        static final int[][] GRIDS = {{7, 4}, {6, 5}, {5, 6}, {4, 7}, {14, 2}, {9, 3}, {3, 9}, {27, 1}, {2, 14}, {1, 27}};
        static final float ASPECT = 1.15f;

        static Layout of(Group group, int width, int height) {
            Layout best = null;
            double bestScore = Double.MAX_VALUE;
            int count = group.windows.size();
            for (int g = 0; g < (group == Group.ALL ? GRIDS.length : count); g++) {
                int cols = group == Group.ALL ? GRIDS[g][0] : g + 1, rows = group == Group.ALL ? GRIDS[g][1] : Math.ceilDiv(count, cols);
                Layout l = new Layout(group, cols, rows, width, height);
                double score = (group == Group.ALL ? Math.abs(Math.log(l.cellWidth() / l.cellHeight() / ASPECT)) : -Math.log(l.scale())) + 0.001 * cols * rows;
                if (score < bestScore) {
                    bestScore = score;
                    best = l;
                }
            }
            return best;
        }

        /** How high the strip with the name is. */
        float strip() {
            return 1.5f * Math.min(3, Math.min(width, height));
        }

        /** Where the windows begin. */
        float top() {
            return 1.1f + strip();
        }

        float cellWidth() {
            return (width * 16f - 1f) / cols;
        }

        float cellHeight() {
            return (height * 16f - 1.4f - top()) / rows;
        }

        /** How much bigger than on a single block lettering can be. */
        float scale() {
            return Math.min(cellWidth() / 3.75f, cellHeight() / 3.3f);
        }

        /** The window in cell i, or null for a blank. */
        Window window(int i) {
            return i < group.windows.size() ? group.windows.get(i) : null;
        }

        float x(int i) {
            return 0.5f + cellWidth() * (i % cols + 0.5f);
        }

        float y(int i) {
            return top() + cellHeight() * (i / cols + 0.5f);
        }

        /** The named window under panel pixel (x, y), or null. */
        Window at(float x, float y) {
            int c = (int) Math.floor((x - 0.5f) / cellWidth()), r = (int) Math.floor((y - top()) / cellHeight());
            if (c < 0 || r < 0 || c >= cols || r >= rows) return null;
            Window w = window(r * cols + c);
            return w == null || w.spare() ? null : w;
        }
    }

    /** The panel a block is part of: those beside it that show the same group. */
    static HeatDisplay.Screen screen(Level level, BlockPos pos, BlockState state) {
        return HeatDisplay.Screen.of(pos, state, p -> HeatDisplay.sameScreen(level, p, state) && level.getBlockState(p).getValue(GROUP) == state.getValue(GROUP));
    }

    /** The panel block that keeps the state of the panel pos is part of. */
    static PanelBlockEntity origin(Level level, BlockPos pos, BlockState state) {
        HeatDisplay.Screen screen = screen(level, pos, state);
        return level.getBlockEntity(screen.origin()) instanceof PanelBlockEntity be ? be : null;
    }

    /** The window under a hit on any block of a panel, or null. */
    static Window windowAt(Level level, BlockPos pos, BlockState state, net.minecraft.world.phys.Vec3 hit) {
        HeatDisplay.Screen screen = screen(level, pos, state);
        float[] at = point(screen, pos, state, hit);
        return at == null ? null : Layout.of(state.getValue(GROUP), screen.width(), screen.height()).at(at[0], at[1]);
    }

    /** Whether a hit is on the strip with the panel's name. */
    static boolean onStrip(Level level, BlockPos pos, BlockState state, net.minecraft.world.phys.Vec3 hit) {
        HeatDisplay.Screen screen = screen(level, pos, state);
        float[] at = point(screen, pos, state, hit);
        return at != null && at[1] < Layout.of(state.getValue(GROUP), screen.width(), screen.height()).top();
    }

    /** A hit in pixels from the panel's top left, or null. */
    private static float[] point(HeatDisplay.Screen screen, BlockPos pos, BlockState state, net.minecraft.world.phys.Vec3 hit) {
        int[] place = screen.place(state, pos);
        if (place == null) return null;
        float[] at = ControlRoom.local(state, pos, hit);
        return new float[]{place[0] * 16 + 8 + at[0], place[1] * 16 + 8 + at[1]};
    }

    /**
     * Changes what a panel shows, or only one column of its blocks, which then stands on its own; the
     * rest is still a rectangle, or two. Windows shown before and after keep how they stand.
     */
    static void show(Level level, BlockPos pos, Group group, boolean alone) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof PanelBlock) || state.getValue(GROUP) == group) return;
        HeatDisplay.Screen screen = screen(level, pos, state);
        List<BlockPos> blocks = screen.blocks(state);
        int[] at = screen.place(state, pos);
        if (at == null) return;
        PanelBlockEntity from = origin(level, pos, state);
        byte[] stood = from == null ? new byte[Window.values().length] : from.windows.clone();
        boolean silenced = from != null && from.silenced;
        for (BlockPos p : blocks) if (!alone || screen.place(state, p)[0] == at[0]) level.setBlock(p, level.getBlockState(p).setValue(GROUP, group), 3);
        for (BlockPos p : blocks) {
            PanelBlockEntity now = origin(level, p, level.getBlockState(p));
            // One that was not part of this panel has a state of its own
            if (now == null || !blocks.contains(now.getBlockPos())) continue;
            for (Window w : Window.values()) now.windows[w.ordinal()] = now.shows(w) ? stood[w.ordinal()] : OFF;
            now.silenced = silenced;
            now.horn = 0;
            now.testWindow = -1;
            now.changed();
        }
    }

    /**
     * The blocks a panel hears its reactor through: its own, or with no cable to those, all the
     * Annunciator Panels that touch it. So one cable does for a row of panels.
     */
    static List<BlockPos> wired(Level level, List<BlockPos> blocks) {
        if (!SignalNetwork.required() || SignalNetwork.onlyReactor(level, blocks) != null) return blocks;
        BlockState state = level.getBlockState(blocks.getFirst());
        if (!(state.getBlock() instanceof PanelBlock)) return blocks;
        Set<BlockPos> all = new java.util.LinkedHashSet<>(blocks);
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>(blocks);
        while (!queue.isEmpty() && all.size() < 256) {
            BlockPos p = queue.poll();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos next = p.relative(d);
                if (level.isLoaded(next) && HeatDisplay.sameScreen(level, next, state) && all.add(next)) queue.add(next);
            }
        }
        return List.copyOf(all);
    }

    /** The reactor a panel's blocks reach. */
    static ReactorControllerBlockEntity reactor(Level level, List<BlockPos> blocks) {
        if (SignalNetwork.required()) return SignalNetwork.onlyReactor(level, blocks);
        return ReactorControllerBlockEntity.nearest(level, blocks.get(0), 128);
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class PanelBlock extends ControlRoom.LinkedBlock implements com.simibubi.create.content.equipment.wrench.IWrenchable {
        public static final MapCodec<PanelBlock> CODEC = simpleCodec(PanelBlock::new);

        public PanelBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(GROUP, Group.ALL));
        }

        /** Placed beside panels that show one group, it joins them. */
        @Override
        public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
            BlockState state = super.getStateForPlacement(context);
            if (state == null) return null;
            Set<Group> beside = java.util.EnumSet.noneOf(Group.class);
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos p = context.getClickedPos().relative(d);
                if (HeatDisplay.sameScreen(context.getLevel(), p, state)) beside.add(context.getLevel().getBlockState(p).getValue(GROUP));
            }
            return beside.size() == 1 ? state.setValue(GROUP, beside.iterator().next()) : state;
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
            builder.add(FACE, FACING, GROUP);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return ControlRoom.faceBox(state, -8, -7.4f, 8, 7.4f, 2);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PanelBlockEntity(Criticality.ANNUNCIATOR_BE.get(), pos, state);
        }

        /** Lets a wrench through to the wrench's own use, which calls onWrenched, instead of acknowledging. */
        @Override
        protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level,
                BlockPos pos, Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
            return ControlRoom.isWrench(stack) ? net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
                    : net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        /** A wrench on the name picks what the panel shows. On a window it tests that: its lamp flashes and its tone sounds for five seconds. Again stops it. */
        @Override
        public InteractionResult onWrenched(BlockState state, net.minecraft.world.item.context.UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            if (onStrip(level, pos, state, context.getClickLocation())) {
                if (level.isClientSide()) AnnunciatorScreen.open(pos);
                return InteractionResult.SUCCESS;
            }
            Window w = windowAt(level, pos, state, context.getClickLocation());
            if (w == null) return InteractionResult.PASS;
            if (!level.isClientSide() && origin(level, pos, state) instanceof PanelBlockEntity be) {
                boolean stop = be.testWindow == w.ordinal() && level.getGameTime() < be.testWindowUntil;
                be.testWindow = stop ? -1 : w.ordinal();
                be.testWindowUntil = stop ? 0 : level.getGameTime() + 100;
                be.changed();
                if (context.getPlayer() != null) context.getPlayer().displayClientMessage(stop
                        ? Component.translatable("criticality.alarm.test_stopped")
                        : Component.translatable("criticality.annunciator.testing", Component.translatable(w.key())), true);
            }
            return InteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (origin(level, pos, state) instanceof PanelBlockEntity be) {
                if (player.isShiftKeyDown()) {
                    be.testUntil = level.getGameTime() + 60;
                    level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5f, 1.2f);
                } else {
                    if (be.any(NEW) || be.any(CLEARED)) worked(level, wired(level, screen(level, pos, state).blocks(state)), player, Button.ACKNOWLEDGE);
                    be.acknowledge();
                    level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.6f, 1.5f);
                }
                be.changed();
            }
            return InteractionResult.CONSUME;
        }
    }

    public static class PanelBlockEntity extends ControlRoom.LinkedBlockEntity implements Working, Sounding {
        final byte[] windows = new byte[Window.values().length];
        long testUntil;
        /** A window under test by wrench (-1 for none, synced) and until when. */
        int testWindow = -1;
        long testWindowUntil;
        /** Silenced: no tone until another window comes on. */
        boolean silenced;
        /** Synced: whether the lamp test runs, and the tones sounding, a bit per tone (see Window.sound). */
        boolean testing;
        int horn;
        /** Synced: the essential breakers standing open, by name. */
        List<String> open = List.of();

        public PanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        void tick() {
            if (level != null && level.isClientSide()) {
                Sounds.update(this);
                return;
            }
            super.tick();
            if (level == null || level.getGameTime() % 10 != Math.floorMod(worldPosition.hashCode(), 10)) return;
            HeatDisplay.Screen screen = screen(level, worldPosition, getBlockState());
            if (!screen.origin().equals(worldPosition)) {
                // Part of a bigger panel: the top left block keeps it all
                if (horn != 0 || testing || any(NEW) || any(LIT) || any(CLEARED)) {
                    java.util.Arrays.fill(windows, OFF);
                    horn = 0;
                    testing = false;
                    changed();
                }
                return;
            }
            List<BlockPos> wired = wired(level, screen.blocks(getBlockState()));
            ReactorControllerBlockEntity r = reactor(level, wired);
            Grid grid = r == null || !shows(Window.BREAKER_OPEN) ? Grid.FINE : Grid.of(level, r, wired);
            boolean dirty = r != null && !grid.open.equals(open);
            if (dirty) open = grid.open;
            for (Window w : Window.values()) {
                if (!shows(w)) {
                    dirty |= windows[w.ordinal()] != OFF;
                    windows[w.ordinal()] = OFF;
                    continue;
                }
                // With the reactor gone from the network the panel cannot know: every other window
                // keeps what it last showed, and its tone, rather than going quiet under SIGNAL LOST
                if (r == null && w != Window.SIGNAL_LOST) continue;
                byte s = windows[w.ordinal()], n = s;
                boolean on = w.on(r, grid);
                if (on && (s == OFF || s == CLEARED)) {
                    n = NEW;
                    silenced = false;
                }
                else if (!on && (s == LIT || s == NEW)) n = CLEARED;
                if (n != s) {
                    windows[w.ordinal()] = n;
                    dirty = true;
                }
            }
            boolean nowTesting = level.getGameTime() < testUntil;
            if (testWindow >= 0 && level.getGameTime() >= testWindowUntil) {
                testWindow = -1;
                dirty = true;
            }
            // Every unacknowledged window sounds its tone together, or only the most serious one
            int nowHorn = testWindow >= 0 ? 1 << Window.values()[testWindow].sound : 0;
            if (!silenced)
                for (Window w : Window.values())
                    if (windows[w.ordinal()] == NEW) {
                        nowHorn |= 1 << w.sound;
                        if (!Config.ANNUNCIATOR_LAYERED.get()) break;
                    }
            if (dirty || nowTesting != testing || nowHorn != horn) {
                testing = nowTesting;
                horn = nowHorn;
                changed();
            }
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

        /** Acknowledge and reset at once, as a click on the panel itself does. */
        void acknowledge() {
            act(Button.ACKNOWLEDGE);
            act(Button.RESET);
        }

        @Override
        public int horn() {
            return horn;
        }

        @Override
        public boolean hushed() {
            return silenced && any(NEW);
        }

        @Override
        public void changed() {
            super.changed();
        }

        @Override
        public void act(Button button) {
            switch (button) {
                case ACKNOWLEDGE -> {
                    for (int i = 0; i < windows.length; i++) if (windows[i] == NEW) windows[i] = LIT;
                    horn = 0;
                }
                case RESET -> {
                    // With no reactor to read, acknowledged windows are only what it last showed: reset clears them too
                    // (once the signal is back, they are real again and stay)
                    byte signal = windows[Window.SIGNAL_LOST.ordinal()];
                    boolean lost = signal == NEW || signal == LIT;
                    for (int i = 0; i < windows.length; i++)
                        if (windows[i] == CLEARED || lost && windows[i] == LIT && i != Window.SIGNAL_LOST.ordinal()) windows[i] = OFF;
                }
                case SILENCE -> {
                    silenced = true;
                    horn = 0;
                }
            }
        }

        @Override
        public boolean any(byte state) {
            for (byte w : windows) if (w == state) return true;
            return false;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putByteArray("Windows", windows);
            tag.putBoolean("Silenced", silenced);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            silenced = tag.getBoolean("Silenced");
            byte[] saved = tag.getByteArray("Windows");
            System.arraycopy(saved, 0, windows, 0, Math.min(saved.length, windows.length));
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            tag.putByteArray("Windows", windows);
            tag.putBoolean("Testing", testing);
            tag.putInt("Horn", horn);
            tag.putBoolean("Silenced", silenced);
            tag.putInt("TestWindow", testWindow);
            net.minecraft.nbt.ListTag names = new net.minecraft.nbt.ListTag();
            for (String name : open) names.add(net.minecraft.nbt.StringTag.valueOf(name));
            tag.put("Open", names);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            super.handleUpdateTag(tag, registries);
            byte[] saved = tag.getByteArray("Windows");
            System.arraycopy(saved, 0, windows, 0, Math.min(saved.length, windows.length));
            testing = tag.getBoolean("Testing");
            horn = tag.getInt("Horn");
            silenced = tag.getBoolean("Silenced");
            open = tag.getList("Open", net.minecraft.nbt.Tag.TAG_STRING).stream().map(net.minecraft.nbt.Tag::getAsString).toList();
            testWindow = tag.contains("TestWindow") ? tag.getInt("TestWindow") : -1;
        }

        /** Whether this panel has the window. */
        boolean shows(Window w) {
            return getBlockState().getValue(GROUP).windows.contains(w);
        }

        /** Whether window i is lit now, flashing as its state says. */
        boolean lit(int i) {
            if (testing) return true;
            long ms = System.currentTimeMillis();
            if (i == testWindow) return (ms / 200) % 2 == 0;
            return switch (windows[i]) {
                case NEW -> (ms / 200) % 2 == 0;
                case LIT -> true;
                case CLEARED -> (ms / 700) % 2 == 0;
                default -> false;
            };
        }
    }

    // ── The controls ──────────────────────────────────────────────────────────

    /** The buttons of the Annunciator Controls, left to right. */
    enum Button {
        ACKNOWLEDGE("ACK"), RESET("RESET"), SILENCE("SILENCE");

        final String text;

        Button(String text) {
            this.text = text;
        }

        String key() {
            return "criticality.annunciator.button." + name().toLowerCase(java.util.Locale.ROOT);
        }

        static Button at(float x, float y) {
            if (Math.abs(x) > 8f || Math.abs(y) > 4.5f) return null;
            float cell = 16f / 3f;
            return values()[x < -cell / 2 ? 0 : x < cell / 2 ? 1 : 2];
        }

        float x() {
            return (ordinal() - 1) * 16f / 3f;
        }

        /** Whether its lamp is lit: something new to acknowledge, cleared to reset, or a tone silenced. */
        boolean lamp(ControlsBlockEntity be) {
            return switch (this) {
                case ACKNOWLEDGE -> be.anyNew && (System.currentTimeMillis() / 200) % 2 == 0;
                case RESET -> be.anyCleared && (System.currentTimeMillis() / 700) % 2 == 0;
                case SILENCE -> be.silenced;
            };
        }

        int lampColour() {
            return switch (this) {
                case ACKNOWLEDGE -> 0xFFFF7A50;
                case RESET -> 0xFFF2A52C;
                case SILENCE -> 0xFFEDEBDF;
            };
        }
    }

    /** Tells the Log Recorders that a player worked the alarms. */
    static void worked(Level level, java.util.Collection<BlockPos> from, Player player, Button button) {
        if (button == Button.ACKNOWLEDGE) Milestones.reached(player, "acknowledge");
        LogRecorder.action(level, from, player, Component.translatable("criticality.log.alarms"), null, Component.translatable("criticality.log." + button.name().toLowerCase(java.util.Locale.ROOT)), null);
    }

    /** The panels a control at pos works: every loaded one on the same reactor, or on its network without one; Custom Annunciators too. */
    static List<Working> panels(Level level, BlockPos pos) {
        ReactorControllerBlockEntity reactor = ControlRoom.reactor(level, pos);
        List<BlockPos> network = level instanceof net.minecraft.server.level.ServerLevel server && SignalNetwork.required()
                ? SignalNetwork.network(server, pos) : List.of();
        List<Working> found = new ArrayList<>(CustomAnnunciator.worked(level, pos));
        for (PanelBlockEntity panel : List.copyOf(LOADED)) {
            if (panel.isRemoved() || panel.getLevel() != level) continue;
            HeatDisplay.Screen screen = screen(level, panel.getBlockPos(), panel.getBlockState());
            if (!screen.origin().equals(panel.getBlockPos())) continue;
            List<BlockPos> blocks = wired(level, screen.blocks(panel.getBlockState()));
            boolean same = reactor != null ? reactor(level, blocks) == reactor
                    : blocks.stream().anyMatch(network::contains) || (!SignalNetwork.required() && panel.getBlockPos().closerThan(pos, 32));
            if (same) found.add(panel);
        }
        return found;
    }

    /** Three push buttons, acknowledge, master reset and silence, each with its lamp, for panels out of reach. */
    public static class ControlsBlock extends ControlRoom.LinkedBlock {
        public static final MapCodec<ControlsBlock> CODEC = simpleCodec(ControlsBlock::new);

        public ControlsBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
            builder.add(FACE, FACING);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return ControlRoom.faceBox(state, -8, -4.5f, 8, 4.5f, 4);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new ControlsBlockEntity(Criticality.ANNUNCIATOR_CONTROLS_BE.get(), pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            float[] at = ControlRoom.local(state, pos, hit.getLocation());
            Button button = Button.at(at[0], at[1]);
            if (button == null) return InteractionResult.PASS;
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (level.getBlockEntity(pos) instanceof ControlsBlockEntity be) press(be, pos, player, button);
            return InteractionResult.CONSUME;
        }

        /** Server: a player pressed a button of the controls be, at pos, as a block or over a desk's face. */
        static void press(ControlsBlockEntity be, BlockPos pos, Player player, Button button) {
            Level level = be.getLevel();
            level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.5f, 1.6f);
            List<Working> panels = panels(level, be.from().getFirst());
            // Pressed with nothing for it to do, it is not worth a line
            byte waits = button == Button.RESET ? CLEARED : NEW;
            if (panels.stream().anyMatch(panel -> panel.any(waits))) worked(level, be.from(), player, button);
            for (Working panel : panels) {
                panel.act(button);
                panel.changed();
            }
            be.pressed = button.ordinal();
            be.pressedUntil = level.getGameTime() + 6;
            be.refresh();
            player.displayClientMessage(panels.isEmpty()
                    ? Component.translatable("criticality.annunciator.no_panels").withStyle(ChatFormatting.RED)
                    : Component.translatable(button.key() + ".done", panels.size()), true);
        }
    }

    public static class ControlsBlockEntity extends ControlRoom.LinkedBlockEntity {
        /** Synced: what the lamps show, and the button held in (-1 for none). */
        boolean anyNew, anyCleared, silenced;
        int pressed = -1;
        long pressedUntil;

        public ControlsBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        void tick() {
            super.tick();
            if (level == null || level.isClientSide()) return;
            if (pressed >= 0 && level.getGameTime() >= pressedUntil) {
                pressed = -1;
                changed();
            }
            if (level.getGameTime() % 10 == Math.floorMod(worldPosition.hashCode(), 10)) refresh();
        }

        void refresh() {
            boolean n = false, c = false, s = false;
            for (Working panel : panels(level, from().getFirst())) {
                n |= panel.any(NEW);
                c |= panel.any(CLEARED);
                s |= panel.hushed();
            }
            if (n != anyNew || c != anyCleared || s != silenced || pressed >= 0) {
                anyNew = n;
                anyCleared = c;
                silenced = s;
                changed();
            }
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            tag.putBoolean("New", anyNew);
            tag.putBoolean("Cleared", anyCleared);
            tag.putBoolean("Silenced", silenced);
            tag.putInt("Pressed", pressed);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            super.handleUpdateTag(tag, registries);
            anyNew = tag.getBoolean("New");
            anyCleared = tag.getBoolean("Cleared");
            silenced = tag.getBoolean("Silenced");
            pressed = tag.getInt("Pressed");
        }
    }

    static List<Component> label(ControlsBlockEntity be, BlockState state, BlockHitResult hit) {
        return label(ControlRoom.local(state, hit.getBlockPos(), hit.getLocation()));
    }

    /** The label of the button at a point of the controls, in pixels from their middle. */
    static List<Component> label(float[] at) {
        Button b = Button.at(at[0], at[1]);
        if (b == null) return null;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(b.key()));
        lines.add(Component.translatable(b.key() + ".what").withStyle(ChatFormatting.GRAY));
        return lines;
    }

    /** Draws the controls: a grey plate, guard rails, a lamp over each button, the pressed one sunk in. */
    public static class ControlsRenderer implements BlockEntityRenderer<ControlsBlockEntity> {
        private final net.minecraft.client.gui.Font font;
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public ControlsRenderer(BlockEntityRendererProvider.Context context) {
            font = context.getFont();
        }

        @Override
        public void render(ControlsBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            meshes.drawMoving(pose, buffers, (p, b) -> lay(be, p, b, light));
        }

        private void lay(ControlsBlockEntity be, PoseStack pose, MultiBufferSource buffers, int light) {
            ReactorGauge.Frame frame = ReactorGauge.Frame.of(be.getBlockState());
            pose.pushPose();
            pose.translate(0.5f, 0.5f, 0.5f);
            pose.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
            pose.last().pose().mul(new Matrix4f(
                    frame.right().x, frame.right().y, frame.right().z, 0,
                    frame.down().x, frame.down().y, frame.down().z, 0,
                    frame.normal().x, frame.normal().y, frame.normal().z, 0,
                    0, 0, 0, 1));
            pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
            drawCentered(pose, buffers, buffers.getBuffer(RenderType.textBackground()), be, light);
            pose.popPose();
        }

        /** The controls on their face, in pixels from its middle. On their own block or over a desk's face alike. */
        void drawCentered(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, ControlsBlockEntity be, int light) {
            Matrix4f m = pose.last().pose();
            ControlRoomRenderer.plate(m, vc, -8f, -4.5f, 8f, 4.5f, 0, 0.8f, 0xFF3A3D40, light);
            for (int i = 0; i <= 3; i++) {
                float x = Math.max(-7.7f, Math.min(7.7f, -8f + i * 16f / 3f));
                ControlRoomRenderer.box(m, vc, x - 0.3f, -4.2f, x + 0.3f, 4.2f, 0.8f, 3.2f, 0xFFC4C8CC, light);
            }
            for (Button b : Button.values()) {
                float x = b.x();
                boolean lit = b.lamp(be);
                int off = 0xFF000000 | ((b.lampColour() >> 2) & 0x3F3F3F);
                ControlRoomRenderer.box(m, vc, x - 0.9f, -3.6f, x + 0.9f, -1.8f, 0.8f, 1.2f, 0xFF2A2A2A, light);
                ControlRoomRenderer.box(m, vc, x - 0.7f, -3.4f, x + 0.7f, -2.0f, 1.2f, 1.7f, lit ? b.lampColour() : off,
                        lit ? LightTexture.FULL_BRIGHT : light);
                float top = be.pressed == b.ordinal() ? 1.5f : 2.4f;
                int cap = b == Button.ACKNOWLEDGE ? 0xFFB8BCB2 : b == Button.RESET ? 0xFF2F6FB0 : 0xFF2A2A2A;
                ControlRoomRenderer.box(m, vc, x - 1.9f, -0.8f, x + 1.9f, 3.6f, 0.8f, top, cap, light);
                int ink = b == Button.ACKNOWLEDGE ? 0xFF202020 : 0xFFE8E8E8;
                float scale = 0.075f, w = font.width(b.text) * scale;
                if (w > 3.4f) scale *= 3.4f / w;
                pose.pushPose();
                pose.translate(x, 1.0f, top + 0.05f);
                pose.scale(scale, scale, scale);
                font.drawInBatch(b.text, -font.width(b.text) / 2f, 0, ink, false, pose.last().pose(), buffers,
                        net.minecraft.client.gui.Font.DisplayMode.POLYGON_OFFSET, 0, light);
                pose.popPose();
            }
        }
    }

    /** What the crosshair label says of the window looked at. */
    static List<Component> label(PanelBlockEntity looked, BlockState state, BlockHitResult hit) {
        PanelBlockEntity be = origin(looked.getLevel(), hit.getBlockPos(), state);
        if (be == null) return null;
        Window w = windowAt(looked.getLevel(), hit.getBlockPos(), state, hit.getLocation());
        List<Component> lines = new ArrayList<>();
        Group group = state.getValue(GROUP);
        lines.add(Component.translatable("block.criticality.annunciator_panel").withStyle(ChatFormatting.GOLD));
        if (onStrip(looked.getLevel(), hit.getBlockPos(), state, hit.getLocation())) {
            lines.add(Component.translatable(group.key()));
            lines.add(Component.translatable("criticality.annunciator.group.change").withStyle(ChatFormatting.GRAY));
        }
        if (w != null) {
            byte s = be.windows[w.ordinal()];
            lines.add(Component.translatable(w.key()));
            if (w == Window.BREAKER_OPEN) {
                for (String name : be.open.subList(0, Math.min(be.open.size(), MOST_NAMED)))
                    lines.add(Component.literal("  " + name).withStyle(ChatFormatting.WHITE));
                if (be.open.size() > MOST_NAMED) lines.add(Component.translatable("criticality.annunciator.more", be.open.size() - MOST_NAMED).withStyle(ChatFormatting.WHITE));
            }
            lines.add(Component.translatable("criticality.annunciator.state." + s)
                    .withStyle(s == NEW ? ChatFormatting.RED : s == LIT ? ChatFormatting.GOLD : s == CLEARED ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
        }
        if (be.horn != 0) lines.add(Component.translatable("criticality.annunciator.acknowledge").withStyle(ChatFormatting.GRAY));
        else if (be.silenced && be.any(NEW)) lines.add(Component.translatable("criticality.annunciator.silenced").withStyle(ChatFormatting.GRAY));
        return lines;
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    public static class Renderer implements BlockEntityRenderer<PanelBlockEntity> {
        private final net.minecraft.client.gui.Font font;
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public Renderer(BlockEntityRendererProvider.Context context) {
            font = context.getFont();
        }

        @Override
        public void render(PanelBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            HeatDisplay.Screen screen = screen(be.getLevel(), be.getBlockPos(), be.getBlockState());
            // The top left block draws the whole panel
            if (!screen.origin().equals(be.getBlockPos())) return;
            long key = PanelMesh.mix(light, (long) screen.width() << 32 | screen.height());
            key = PanelMesh.mix(key, be.getBlockState().getValue(GROUP).ordinal());
            for (int i = 0; i < be.windows.length; i++) key = PanelMesh.mix(key, be.lit(i) ? 1 : 0);
            meshes.draw(be, key, pose, buffers, (p, b) -> lay(be, screen, p, b, light));
        }

        private void lay(PanelBlockEntity be, HeatDisplay.Screen screen, PoseStack pose, MultiBufferSource buffers, int light) {
            Group group = be.getBlockState().getValue(GROUP);
            Layout layout = Layout.of(group, screen.width(), screen.height());
            ReactorGauge.Frame frame = ReactorGauge.Frame.of(be.getBlockState());
            pose.pushPose();
            pose.translate(0.5f, 0.5f, 0.5f);
            pose.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
            pose.last().pose().mul(new Matrix4f(
                    frame.right().x, frame.right().y, frame.right().z, 0,
                    frame.down().x, frame.down().y, frame.down().z, 0,
                    frame.normal().x, frame.normal().y, frame.normal().z, 0,
                    0, 0, 0, 1));
            pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
            // Panel pixels from its top left
            pose.translate(-8f, -8f, 0f);
            VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
            Matrix4f m = pose.last().pose();
            float w = screen.width() * 16f, h = screen.height() * 16f;
            ControlRoomRenderer.box(m, vc, 0f, 0.6f, w, h - 0.6f, 0f, 1.2f, 0xFF3A3D40, light);
            ControlRoomRenderer.box(m, vc, 0.4f, 1.1f, w - 0.4f, h - 1.1f, 1.2f, 1.4f, 0xFF16181A, light);
            float strip = layout.strip(), size = strip / 1.5f;
            ControlRoomRenderer.box(m, vc, 0.7f, 0.95f, w - 0.7f, 0.65f + strip, 1.4f, 1.6f, 0xFFD8D4C4, light);
            text(pose, buffers, group.text, w / 2, 0.8f + strip / 2 - 0.45f * size, w - 2.5f, 0.12f * size, 1.65f, 0xFF101010, light);
            float k = layout.scale();
            float hw = layout.cellWidth() / 2 - 0.225f * k, hh = layout.cellHeight() / 2 - 0.2f * k;
            for (int i = 0; i < layout.cols() * layout.rows(); i++) {
                Window win = layout.window(i);
                boolean lit = win != null && be.lit(win.ordinal());
                int base = win == null ? WHITE : win.colour;
                float x = layout.x(i), y = layout.y(i);
                ControlRoomRenderer.box(m, vc, x - hw, y - hh, x + hw, y + hh, 1.4f, 1.9f, lit ? base : dim(base),
                        lit ? LightTexture.FULL_BRIGHT : light);
                if (win == null || win.spare()) continue;
                // Engraved black lettering, readable lit or dark
                int ink = 0xFF101010, l = lit ? LightTexture.FULL_BRIGHT : light;
                text(pose, buffers, win.top, x, y - 1.0f * k, 3.0f * k, 0.08f * k, 1.95f, ink, l);
                text(pose, buffers, win.bottom, x, y + 0.1f * k, 3.0f * k, 0.08f * k, 1.95f, ink, l);
            }
            pose.popPose();
        }

        @Override
        public net.minecraft.world.phys.AABB getRenderBoundingBox(PanelBlockEntity be) {
            HeatDisplay.Screen screen = screen(be.getLevel(), be.getBlockPos(), be.getBlockState());
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(be.getBlockPos());
            for (BlockPos p : screen.blocks(be.getBlockState())) box = box.minmax(new net.minecraft.world.phys.AABB(p));
            return box;
        }

        private static int dim(int colour) {
            int r = (colour >> 16) & 0xFF, g = (colour >> 8) & 0xFF, b = colour & 0xFF;
            return 0xFF000000 | (r * 45 / 100) << 16 | (g * 45 / 100) << 8 | (b * 45 / 100);
        }

        private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float y, float width, float scale, float z,
                          int colour, int light) {
            float w = font.width(s) * scale;
            if (w > width) scale *= width / w;
            pose.pushPose();
            pose.translate(cx, y, z);
            pose.scale(scale, scale, scale);
            font.drawInBatch(s, -font.width(s) / 2f, 0, colour, false, pose.last().pose(), buffers,
                    net.minecraft.client.gui.Font.DisplayMode.POLYGON_OFFSET, 0, light);
            pose.popPose();
        }
    }

    // ── The horn ──────────────────────────────────────────────────────────────

    /**
     * Client side: a loop for each tone sounding, once in a room. Panels near each other that want
     * the same tone take turns: the next one starts it when the first stops.
     */
    static final class Sounds {
        /** How near panels are in one room. */
        private static final int ROOM = 12;
        /** Per panel, the loop of each tone sounding. */
        private static final Map<BlockPos, Map<Integer, Loop>> PLAYING = new HashMap<>();

        private record Tone(BlockPos panel, int tone) {}

        private Sounds() {}

        static void update(Sounding panel) {
            BlockPos pos = panel.getBlockPos();
            Map<Integer, Loop> loops = PLAYING.computeIfAbsent(pos, p -> new HashMap<>());
            var sounds = Minecraft.getInstance().getSoundManager();
            loops.entrySet().removeIf(e -> {
                boolean wanted = (panel.horn() & (1 << e.getKey())) != 0;
                if (wanted && sounds.isActive(e.getValue())) return false;
                if (wanted) LoopRetry.dropped(new Tone(pos, e.getKey()));
                e.getValue().end();
                return true;
            });
            for (int tone = 0; tone < Criticality.ANNUNCIATOR_SOUNDS.size(); tone++)
                if ((panel.horn() & (1 << tone)) != 0 && !loops.containsKey(tone) && !elsewhere(pos, tone) && LoopRetry.mayStart(new Tone(pos, tone))) {
                    Loop loop = new Loop(panel, tone);
                    loops.put(tone, loop);
                    sounds.play(loop);
                }
            if (loops.isEmpty()) PLAYING.remove(pos);
        }

        private static boolean elsewhere(BlockPos pos, int tone) {
            var sounds = Minecraft.getInstance().getSoundManager();
            for (var playing : PLAYING.entrySet()) {
                Loop loop = playing.getKey().equals(pos) || !playing.getKey().closerThan(pos, ROOM) ? null : playing.getValue().get(tone);
                if (loop != null && !loop.isStopped() && sounds.isActive(loop)) return true;
            }
            return false;
        }

        private static final class Loop extends AbstractTickableSoundInstance {
            final Sounding panel;
            final int tone;

            Loop(Sounding panel, int tone) {
                super(Criticality.ANNUNCIATOR_SOUNDS.get(tone).get(), SoundSource.BLOCKS, RandomSource.create());
                this.panel = panel;
                this.tone = tone;
                looping = true;
                delay = 0;
                volume = 1.2f;
                attenuation = SoundInstance.Attenuation.LINEAR;
                x = panel.getBlockPos().getX() + 0.5;
                y = panel.getBlockPos().getY() + 0.5;
                z = panel.getBlockPos().getZ() + 0.5;
            }

            @Override
            public void tick() {
                if (panel.isRemoved() || (panel.horn() & (1 << tone)) == 0) stop();
            }

            void end() {
                stop();
            }
        }
    }
}
