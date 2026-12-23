package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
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
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Custom Annunciator: windows the player letters, colours and gives a tone, each watching
 * machines of their choice on the panel's Signal Cables. Eight to a block, kept by the block they
 * are on, so panels can be joined and taken apart without losing any; panels side by side are
 * acknowledged, tested and sounded as one. An alarm window behaves as one of the reactor's
 * {@link Annunciator}; a status window only lights while its condition holds.
 */
public final class CustomAnnunciator {

    private CustomAnnunciator() {}

    static final int COLS = 2, ROWS = 4, WINDOWS = COLS * ROWS;
    private static final int CHIME = 7;
    /** How "none" is saved: there were eight tones once, and it came after them. Later tones are saved one higher. */
    private static final int SAVED_NONE = 8;
    static final int MAX_TEXT = 16, MAX_LINKS = 32, TONES = 17, COLOURS_COUNT = 5;
    private static final int MOST_BLOCKS = 256, MOST_MACHINES = 400;
    /** Half seconds a machine must be out of reach to count as lost: chunks load in their own time. */
    private static final int LOST_AFTER = 6;
    static final int[] COLOURS = {Annunciator.RED, Annunciator.AMBER, Annunciator.WHITE, 0xFF62C95A, 0xFF69AEF0};

    /** What lights a window. */
    enum When {
        /** It stands still, or for a breaker is open, for a valve shut. */
        STOPS, RUNS,
        /** One of its readings against a number. */
        BELOW, ABOVE,
        /** It does not answer over the cables. */
        LOST,
        /** The panel's own block has a redstone signal. No machine needed. */
        REDSTONE;

        String key() {
            return "criticality.custom_annunciator.when." + name().toLowerCase(java.util.Locale.ROOT);
        }

        boolean reads() {
            return this == BELOW || this == ABOVE;
        }

        static When of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }
    }

    /** One window: how it looks and sounds, what it watches, and how it stands. */
    static final class Window {
        String top = "", bottom = "";
        int colour = 1;
        /** Its tone, or TONES for none. */
        int tone = CHIME;
        /** Only lights, with nothing to acknowledge. */
        boolean status;
        /** Every machine must meet the condition, not just one. */
        boolean all;
        When when = When.STOPS;
        /** For BELOW and ABOVE: the reading's lang key, and the number. */
        String meter = "";
        float limit;
        List<BlockPos> links = new ArrayList<>();

        byte state;
        /** Silenced while new. */
        boolean silenced;
        /** Synced: the machines that meet the condition now, as {@link #called} writes them. */
        List<String> found = List.of();
        private int lostFor;

        boolean set() {
            return when == When.REDSTONE || !links.isEmpty();
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("Top", top);
            tag.putString("Bottom", bottom);
            tag.putByte("Colour", (byte) colour);
            tag.putByte("Tone", (byte) (tone == TONES ? SAVED_NONE : tone < SAVED_NONE ? tone : tone + 1));
            tag.putBoolean("Status", status);
            tag.putBoolean("All", all);
            tag.putString("When", when.name());
            tag.putString("Meter", meter);
            tag.putFloat("Limit", limit);
            tag.putLongArray("Links", links.stream().mapToLong(BlockPos::asLong).toArray());
            tag.putByte("State", state);
            tag.putBoolean("Silenced", silenced);
            return tag;
        }

        /** Reads a window, from a save or from a player's screen: nothing in it is trusted. */
        static Window load(CompoundTag tag) {
            Window w = new Window();
            w.top = cut(tag.getString("Top"));
            w.bottom = cut(tag.getString("Bottom"));
            w.colour = Mth.clamp(tag.getByte("Colour"), 0, COLOURS_COUNT - 1);
            int tone = Mth.clamp(tag.getByte("Tone"), 0, TONES);
            w.tone = tone == SAVED_NONE ? TONES : tone < SAVED_NONE ? tone : tone - 1;
            w.status = tag.getBoolean("Status");
            w.all = tag.getBoolean("All");
            for (When when : When.values()) if (when.name().equals(tag.getString("When"))) w.when = when;
            w.meter = tag.getString("Meter");
            if (w.meter.length() > 100) w.meter = "";
            w.limit = tag.getFloat("Limit");
            if (!Float.isFinite(w.limit)) w.limit = 0;
            for (long link : tag.getLongArray("Links")) if (w.links.size() < MAX_LINKS) w.links.add(BlockPos.of(link));
            w.state = (byte) Mth.clamp(tag.getByte("State"), Annunciator.OFF, Annunciator.CLEARED);
            w.silenced = tag.getBoolean("Silenced");
            return w;
        }

        private static String cut(String s) {
            s = s.strip();
            return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) : s;
        }

        private boolean watchesAs(Window o) {
            return when == o.when && all == o.all && status == o.status && limit == o.limit && meter.equals(o.meter) && links.equals(o.links);
        }
    }

    // ── The machines on the cables ────────────────────────────────────────────

    /** One machine as a window reads it: its state as {@link MimicLive} has it, and its readings, lang keys and values in turn. */
    record Machine(BlockPos at, String name, byte status, List<String> lines) {
        String value(String key) {
            for (int i = 0; i + 1 < lines.size(); i += 2) if (lines.get(i).equals(key)) return lines.get(i + 1);
            return null;
        }
    }

    static Machine read(ServerLevel level, List<BlockPos> from, BlockPos at, boolean lines) {
        MimicBoard.Mark probe = new MimicBoard.Mark(0, 0, MimicBoard.Symbol.PUMP, 0);
        probe.link = at;
        MimicLive.read(probe, level, from, lines);
        List<String> read = probe.lines;
        if (lines && probe.status >= MimicLive.OFF && Metered.at(level, at) == null && ReactorControllerBlockEntity.around(level, at) instanceof ReactorControllerBlockEntity reactor) {
            read = new ArrayList<>();
            for (ReactorReadings reading : ReactorReadings.values()) if (reading != ReactorReadings.STATUS) {
                read.add(reading.key());
                read.add(reading.value(reactor).getString());
            }
        }
        return new Machine(at, called(level, at), probe.status, read);
    }

    /** The one block that stands for a machine of several, whichever of them this is. */
    static BlockPos canonical(Level level, BlockPos at) {
        Metered machine = Metered.at(level, at);
        return machine == null ? at : machine.signalPoints().stream().min(Comparator.comparingLong(BlockPos::asLong)).orElse(at).immutable();
    }

    /** What a Mimic Board calls a machine; else its block's lang key, a tab and its position. */
    static String called(ServerLevel level, BlockPos at) {
        String name = SignalNetwork.of(level).named(canonical(level, at));
        if (name != null) return name;
        // A tower is named as a tower, not by the block that stands for it
        if (Metered.at(level, at) instanceof CoolingTower.Part tower && tower.meteredName().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents whole)
            return whole.getKey() + "\t" + at.getX() + ", " + at.getY() + ", " + at.getZ();
        String block = level.isLoaded(at) ? Metered.at(level, at) == null && ReactorControllerBlockEntity.around(level, at) != null
                ? "criticality.mimic.reactor" : level.getBlockState(at).getBlock().getDescriptionId() : "criticality.custom_annunciator.away";
        return block + "\t" + at.getX() + ", " + at.getY() + ", " + at.getZ();
    }

    /** A machine's name to show, with its position if it has no name of its own. */
    static MutableComponent shown(String called, boolean place) {
        int tab = called.indexOf('\t');
        if (tab < 0) return Component.literal(called);
        MutableComponent name = Component.translatable(called.substring(0, tab));
        return place ? name.append(Component.literal(" (" + called.substring(tab + 1) + ")").withStyle(ChatFormatting.GRAY)) : name;
    }

    private static final Pattern NUMBER = Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s?([mkM]?)([AVW]?)");

    /** The number in a reading as it is shown, thousands and thousandths of electrical units counted; NaN if it has none. */
    static float number(String value) {
        if (value == null) return Float.NaN;
        // A motor past its load limit shows a word instead
        if (value.equals("OVER")) return Float.POSITIVE_INFINITY;
        // "7,703" is seven thousand, not seven
        Matcher m = NUMBER.matcher(value.replaceAll("(?<=\\d),(?=\\d{3}(?!\\d))", ""));
        if (!m.find()) return Float.NaN;
        float n = Float.parseFloat(m.group(1));
        if (m.group(3).isEmpty()) return n;
        return switch (m.group(2)) {
            case "k" -> n * 1000f;
            case "M" -> n * 1_000_000f;
            case "m" -> n / 1000f;
            default -> n;
        };
    }

    /** Every machine a panel's cables reach, or with cables not required, those around it. Named ones come first. */
    static List<Machine> machines(ServerLevel level, List<BlockPos> from, BlockPos near, Collection<BlockPos> chosen) {
        Set<BlockPos> places = new LinkedHashSet<>();
        for (BlockPos link : chosen) places.add(canonical(level, link));
        Collection<BlockPos> network = new ArrayList<>();
        if (SignalNetwork.required()) {
            List<ReactorControllerBlockEntity> reactors = SignalNetwork.reactors(level, from);
            for (List<BlockPos> group : SignalNetwork.groups(level))
                if (group.stream().anyMatch(p -> from.contains(p) || reactors.stream().anyMatch(r -> r.isWallBlock(p)))) network.addAll(group);
            for (ReactorControllerBlockEntity reactor : reactors) {
                if (places.stream().anyMatch(reactor::isWallBlock)) continue;
                network.stream().filter(p -> reactor.isWallBlock(p) && Metered.at(level, p) == null && MimicLive.linkable(level, p) != null).findFirst().ifPresent(places::add);
            }
        } else {
            ChunkPos middle = new ChunkPos(near);
            for (int x = -4; x <= 4; x++)
                for (int z = -4; z <= 4; z++)
                    if (level.getChunkSource().getChunkNow(middle.x + x, middle.z + z) instanceof net.minecraft.world.level.chunk.LevelChunk chunk)
                        network.addAll(chunk.getBlockEntities().keySet());
        }
        for (BlockPos p : network) if (places.size() < MOST_MACHINES && Metered.at(level, p) != null) places.add(canonical(level, p));
        List<Machine> found = new ArrayList<>();
        for (BlockPos p : places) found.add(read(level, from, p, true));
        found.sort(Comparator.<Machine>comparingInt(m -> m.name.indexOf('\t') < 0 ? 0 : 1).thenComparing(Machine::name, String.CASE_INSENSITIVE_ORDER));
        return found;
    }

    // ── Panels of several blocks ──────────────────────────────────────────────

    /** Panels loaded on the server, for the Annunciator Controls to find. */
    private static final Set<PanelBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>());

    /** Every panel joined side by side with this one, the one that sounds for them all first. */
    static List<PanelBlockEntity> joined(Level level, BlockPos pos, BlockState state) {
        List<PanelBlockEntity> found = new ArrayList<>();
        for (BlockPos at : surface(level, pos, state, s -> s == state)) if (level.getBlockEntity(at) instanceof PanelBlockEntity be) found.add(be);
        found.sort(Comparator.comparingLong(be -> be.getBlockPos().asLong()));
        return found;
    }

    /** Every block that lies side by side with this one, as its face is read, and is one of the same kind. */
    static Set<BlockPos> surface(Level level, BlockPos pos, BlockState state, java.util.function.Predicate<BlockState> same) {
        BlockPos right = HeatDisplay.step(state, false), down = HeatDisplay.step(state, true);
        Set<BlockPos> seen = new LinkedHashSet<>(Set.of(pos));
        Deque<BlockPos> open = new ArrayDeque<>(seen);
        while (!open.isEmpty()) {
            BlockPos at = open.poll();
            for (BlockPos next : new BlockPos[]{at.offset(right), at.subtract(right), at.offset(down), at.subtract(down)})
                if (seen.size() < MOST_BLOCKS && !seen.contains(next) && level.isLoaded(next) && same.test(level.getBlockState(next))) {
                    seen.add(next);
                    open.add(next);
                }
        }
        return seen;
    }

    /**
     * Where panels side by side are on a cable: their own blocks that have one; with none of their own,
     * those of the Mimic Boards and desks they touch, as when one is set into a gap in a board. This block if there are none at all.
     */
    static List<BlockPos> wired(Level level, BlockPos pos, BlockState state, Collection<BlockPos> panels) {
        List<BlockPos> own = panels.stream().filter(p -> SignalNetwork.cabled(level, p)).toList();
        if (!own.isEmpty()) return own;
        // Touching a board as another board would
        BlockState as = Criticality.MIMIC_BOARD.get().defaultBlockState().setValue(PanelBlock.FACE, state.getValue(PanelBlock.FACE)).setValue(PanelBlock.FACING, state.getValue(PanelBlock.FACING));
        BlockPos right = HeatDisplay.step(state, false), down = HeatDisplay.step(state, true);
        Set<BlockPos> found = new LinkedHashSet<>();
        for (BlockPos at : panels)
            for (BlockPos next : new BlockPos[]{at.offset(right), at.subtract(right), at.offset(down), at.subtract(down)})
                if (level.isLoaded(next) && !found.contains(next) && MimicBoard.board(level, as, next) instanceof MimicBoard.BoardBlockEntity board && MimicBoard.joins(as, at, board.getBlockState(), next))
                    found.addAll(board.points());
        found.removeIf(p -> !SignalNetwork.cabled(level, p));
        return found.isEmpty() ? List.of(pos) : List.copyOf(found);
    }

    /** Joined panels, worked by a click on them or by the Annunciator Controls. */
    private record Group(List<PanelBlockEntity> panels) implements Annunciator.Working {
        @Override
        public void act(Annunciator.Button button) {
            for (PanelBlockEntity panel : panels)
                for (Window w : panel.windows)
                    switch (button) {
                        case ACKNOWLEDGE -> {
                            if (w.state == Annunciator.NEW) w.state = Annunciator.LIT;
                        }
                        case RESET -> {
                            if (w.state == Annunciator.CLEARED) w.state = Annunciator.OFF;
                        }
                        case SILENCE -> w.silenced = w.state == Annunciator.NEW;
                    }
            sound();
        }

        @Override
        public boolean any(byte state) {
            for (PanelBlockEntity panel : panels) for (Window w : panel.windows) if (w.state == state) return true;
            return false;
        }

        @Override
        public boolean hushed() {
            for (PanelBlockEntity panel : panels) for (Window w : panel.windows) if (w.state == Annunciator.NEW && w.silenced) return true;
            return false;
        }

        @Override
        public void changed() {
            panels.forEach(PanelBlockEntity::changed);
        }

        /** Works out what the first panel sounds for them all. */
        void sound() {
            int tones = 0;
            for (PanelBlockEntity panel : panels)
                for (Window w : panel.windows)
                    if (w.state == Annunciator.NEW && !w.silenced && w.tone < TONES && (tones == 0 || Config.ANNUNCIATOR_LAYERED.get())) tones |= 1 << w.tone;
            for (int i = 0; i < panels.size(); i++) {
                PanelBlockEntity panel = panels.get(i);
                int own = i == 0 ? tones : 0;
                if (panel.horn == own) continue;
                panel.horn = own;
                panel.changed();
            }
        }
    }

    /** The joined panels that Annunciator Controls at pos work: those on their network, or on the same reactor's. */
    static List<Annunciator.Working> worked(Level level, BlockPos pos) {
        List<Annunciator.Working> found = new ArrayList<>();
        Set<PanelBlockEntity> done = new HashSet<>();
        for (PanelBlockEntity panel : List.copyOf(LOADED)) {
            if (panel.isRemoved() || panel.getLevel() != level || done.contains(panel)) continue;
            List<PanelBlockEntity> joined = joined(level, panel.getBlockPos(), panel.getBlockState());
            done.addAll(joined);
            if (SignalNetwork.required() ? SignalNetwork.connected(level, joined.getFirst().points(), pos)
                    : panel.getBlockPos().closerThan(pos, 32)) found.add(new Group(joined));
        }
        return found;
    }

    /** The window under a hit on the panel's front, or -1. */
    static int windowAt(BlockState state, BlockPos pos, Vec3 hit) {
        float[] at = ControlRoom.local(state, pos, hit);
        int c = Mth.floor((at[0] + 8) / (16f / COLS)), r = Mth.floor((at[1] + 8) / (16f / ROWS));
        return c < 0 || r < 0 || c >= COLS || r >= ROWS ? -1 : r * COLS + c;
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class PanelBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock, com.simibubi.create.content.equipment.wrench.IWrenchable {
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
            return ControlRoom.faceBox(state, -8, -8, 8, 8, 2);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PanelBlockEntity(Criticality.CUSTOM_ANNUNCIATOR_BE.get(), pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return (l, p, s, be) -> {
                if (be instanceof PanelBlockEntity panel) panel.tick();
            };
        }

        /** Lets a wrench or a Trace Pen through to its own use. */
        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            return ControlRoom.isWrench(stack) || stack.getItem() instanceof MimicBoard.PenItem ? ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
                    : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        /** A wrench sets a window up. */
        @Override
        public InteractionResult onWrenched(BlockState state, UseOnContext context) {
            open(context.getLevel(), context.getClickedPos(), windowAt(state, context.getClickedPos(), context.getClickLocation()), context.getPlayer());
            return InteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            List<PanelBlockEntity> panels = joined(level, pos, state);
            Group group = new Group(panels);
            if (player.isShiftKeyDown()) {
                for (PanelBlockEntity panel : panels) panel.testUntil = level.getGameTime() + 60;
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5f, 1.2f);
                return InteractionResult.CONSUME;
            }
            int i = windowAt(state, pos, hit.getLocation());
            boolean waiting = group.any(Annunciator.NEW) || group.any(Annunciator.CLEARED);
            if (!waiting && i >= 0 && level.getBlockEntity(pos) instanceof PanelBlockEntity panel && !panel.windows[i].set()) {
                open(level, pos, i, player);
                return InteractionResult.CONSUME;
            }
            if (waiting) Annunciator.worked(level, panels.getFirst().points(), player, Annunciator.Button.ACKNOWLEDGE);
            group.act(Annunciator.Button.ACKNOWLEDGE);
            group.act(Annunciator.Button.RESET);
            group.changed();
            level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.6f, 1.5f);
            return InteractionResult.CONSUME;
        }
    }

    /** Server: shows the player a window's settings, with the machines it can watch. */
    static void open(Level level, BlockPos pos, int index, Player player) {
        if (index < 0 || !(player instanceof ServerPlayer server) || !player.mayBuild() || !(level instanceof ServerLevel world)
                || !(level.getBlockEntity(pos) instanceof PanelBlockEntity panel)) return;
        PacketDistributor.sendToPlayer(server, new CustomAnnunciatorPacket.Open(pos, index, panel.windows[index].save(),
                machines(world, panel.points(), pos, panel.windows[index].links)));
    }

    /** A Trace Pen on a window: the machines it holds join those the window watches; holding none, it sets the window up. */
    static InteractionResult pen(Level level, BlockPos pos, Vec3 hit, Player player, List<BlockPos> held) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        int i = windowAt(level.getBlockState(pos), pos, hit);
        if (i < 0 || !(level instanceof ServerLevel server) || !(level.getBlockEntity(pos) instanceof PanelBlockEntity panel)) return InteractionResult.PASS;
        if (held.isEmpty()) {
            open(level, pos, i, player);
            return InteractionResult.CONSUME;
        }
        Window w = panel.windows[i];
        if (w.when == When.REDSTONE) w.when = When.STOPS;
        BlockPos link = null;
        for (BlockPos one : held) {
            link = canonical(level, one);
            if (w.links.contains(link)) continue;
            if (w.links.size() >= MAX_LINKS) {
                player.displayClientMessage(Component.translatable("criticality.custom_annunciator.full", MAX_LINKS).withStyle(ChatFormatting.RED), true);
                return InteractionResult.FAIL;
            }
            w.links.add(link);
        }
        letter(server, w);
        panel.changed();
        player.displayClientMessage(Component.translatable("criticality.custom_annunciator.added", shown(called(server, link), false), w.links.size()).withStyle(ChatFormatting.GREEN), true);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.6f, 1.4f);
        return InteractionResult.CONSUME;
    }

    /** Letters a window the player left blank after the one machine it watches. */
    private static void letter(ServerLevel level, Window w) {
        if (!w.top.isEmpty() || !w.bottom.isEmpty() || w.links.size() != 1) return;
        BlockPos at = w.links.getFirst();
        boolean breaker = MotorSupply.AVAILABLE && level.isLoaded(at) && GridMachines.breaker(level.getBlockEntity(at));
        w.top = Window.cut(shown(called(level, at), false).getString());
        w.bottom = switch (w.when) {
            case STOPS -> breaker ? "OPEN" : "STOPPED";
            case RUNS -> breaker ? "CLOSED" : "RUNNING";
            case BELOW -> "LOW";
            case ABOVE -> "HIGH";
            case LOST -> "SIGNAL LOST";
            case REDSTONE -> "";
        };
    }

    /** Server: what a player set in a window's screen. */
    static void set(ServerLevel level, BlockPos pos, int index, CompoundTag tag) {
        if (index < 0 || index >= WINDOWS || !(level.getBlockEntity(pos) instanceof PanelBlockEntity panel)) return;
        Window now = Window.load(tag), old = panel.windows[index];
        now.links = new ArrayList<>(now.links.stream().map(p -> canonical(level, p)).distinct().toList());
        boolean same = now.watchesAs(old);
        now.state = same ? old.state : Annunciator.OFF;
        now.silenced = same && old.silenced;
        letter(level, now);
        panel.windows[index] = now;
        panel.follow();
        new Group(joined(level, pos, panel.getBlockState())).sound();
        panel.changed();
    }

    // ── The block entity ──────────────────────────────────────────────────────

    public static class PanelBlockEntity extends BlockEntity implements Annunciator.Sounding {
        final Window[] windows = new Window[WINDOWS];
        long testUntil;
        /** Synced: the lamp test, and the tones the first of joined panels sounds, a bit each. */
        boolean testing;
        int horn;
        /** Client: goes up with every update, to draw it again. */
        int revision;
        private List<BlockPos> points = List.of();
        private long pointsAt = Long.MIN_VALUE;

        public PanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
            for (int i = 0; i < WINDOWS; i++) windows[i] = new Window();
        }

        @Override
        public int horn() {
            return horn;
        }

        void tick() {
            if (level == null) return;
            if (level.isClientSide()) {
                Annunciator.Sounds.update(this);
                return;
            }
            boolean test = level.getGameTime() < testUntil;
            boolean dirty = test != testing;
            testing = test;
            if (level.getGameTime() % 10 == Math.floorMod(worldPosition.hashCode(), 10)) {
                dirty |= follow();
                List<PanelBlockEntity> joined = joined(level, worldPosition, getBlockState());
                if (joined.getFirst() == this) new Group(joined).sound();
            }
            if (dirty) changed();
        }

        /** Where the joined panels are on a cable (see {@link #wired}). Looked up every two seconds. */
        List<BlockPos> points() {
            if (!SignalNetwork.required()) return List.of(worldPosition);
            if (pointsAt != Long.MIN_VALUE && level.getGameTime() >= pointsAt && level.getGameTime() - pointsAt < 40) return points;
            pointsAt = level.getGameTime();
            return points = wired(level, worldPosition, getBlockState(), surface(level, worldPosition, getBlockState(), s -> s == getBlockState()));
        }

        /** Server: looks at every window's machines; true if any window shows differently. */
        boolean follow() {
            boolean dirty = false;
            for (Window w : windows) {
                List<String> was = w.found;
                Boolean on = holds(w);
                byte next = w.state;
                if (!w.set()) next = Annunciator.OFF;
                else if (on == null) continue;
                else if (w.status) next = on ? Annunciator.LIT : Annunciator.OFF;
                else if (on && (w.state == Annunciator.OFF || w.state == Annunciator.CLEARED)) {
                    next = Annunciator.NEW;
                    w.silenced = false;
                } else if (!on && (w.state == Annunciator.NEW || w.state == Annunciator.LIT)) next = Annunciator.CLEARED;
                dirty |= next != w.state || !was.equals(w.found);
                if (!w.status && w.set() && next != w.state && (next == Annunciator.NEW || next == Annunciator.CLEARED)) {
                    String text = (w.top + " " + w.bottom).strip();
                    Component name = text.isEmpty() ? getBlockState().getBlock().getName() : Component.literal(text);
                    LogRecorder.alarm(level, points(), null, next == Annunciator.NEW ? name : Component.translatable("criticality.log.cleared", name));
                }
                w.state = next;
            }
            return dirty;
        }

        /** Whether a window's condition holds; null if its machines cannot be read, and it keeps what it shows. */
        private Boolean holds(Window w) {
            if (w.when == When.REDSTONE) return level.hasNeighborSignal(worldPosition);
            if (w.links.isEmpty() || !(level instanceof ServerLevel server)) return false;
            List<String> found = new ArrayList<>();
            int met = 0, not = 0, unknown = 0;
            // Once lit, it goes out only a little past the number, so a reading that wavers there does not ring again and again
            boolean lit = w.state == Annunciator.NEW || w.state == Annunciator.LIT;
            float band = lit && !w.meter.equals(ReactorReadings.K.key()) ? Math.abs(w.limit) * 0.02f : 0f;
            for (BlockPos link : w.links) {
                Machine m = read(server, points(), link, w.when.reads());
                boolean lost = m.status <= MimicLive.LOST, on;
                if (w.when == When.LOST) on = lost;
                else if (lost) {
                    unknown++;
                    continue;
                } else if (w.when.reads()) {
                    float n = number(m.value(w.meter));
                    // Not a reading this machine has
                    if (Float.isNaN(n)) continue;
                    on = w.when == When.BELOW ? n < w.limit + band : n > w.limit - band;
                } else on = (m.status == MimicLive.OFF || m.status == MimicLive.COASTING) == (w.when == When.STOPS);
                if (on) {
                    met++;
                    found.add(m.name);
                } else not++;
            }
            w.found = List.copyOf(found);
            if (w.all ? not > 0 : met == 0 && unknown == 0) {
                w.lostFor = 0;
                return false;
            }
            if (unknown > 0 && (w.all || met == 0)) return null;
            if (met == 0) return false;
            return w.when != When.LOST || ++w.lostFor >= LOST_AFTER ? Boolean.TRUE : null;
        }

        /** Saves, and tells the players near by. */
        void changed() {
            setChanged();
            if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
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

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            ListTag list = new ListTag();
            for (Window w : windows) list.add(w.save());
            tag.put("Windows", list);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            ListTag list = tag.getList("Windows", Tag.TAG_COMPOUND);
            for (int i = 0; i < WINDOWS; i++) {
                windows[i] = i < list.size() ? Window.load(list.getCompound(i)) : new Window();
                if (i < list.size()) windows[i].found = list.getCompound(i).getList("Found", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
            }
            testing = tag.getBoolean("Testing");
            horn = tag.getInt("Horn");
            revision++;
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = saveWithoutMetadata(registries);
            ListTag list = tag.getList("Windows", Tag.TAG_COMPOUND);
            for (int i = 0; i < WINDOWS; i++) {
                ListTag found = new ListTag();
                for (String name : windows[i].found) found.add(StringTag.valueOf(name));
                list.getCompound(i).put("Found", found);
            }
            tag.putBoolean("Testing", testing);
            tag.putInt("Horn", horn);
            return tag;
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        /** Whether a window shows lit now, flashing as its state says. */
        boolean shows(int i) {
            if (testing) return true;
            long ms = System.currentTimeMillis();
            return switch (windows[i].state) {
                case Annunciator.NEW -> (ms / 200) % 2 == 0;
                case Annunciator.LIT -> true;
                case Annunciator.CLEARED -> (ms / 700) % 2 == 0;
                default -> false;
            };
        }
    }

    // ── What the player sees aimed at a window ────────────────────────────────

    /** Machines named when a window is looked at. */
    private static final int MOST_NAMED = 8;

    static List<Component> label(PanelBlockEntity be, BlockState state, BlockHitResult hit) {
        int i = windowAt(state, hit.getBlockPos(), hit.getLocation());
        if (i < 0) return null;
        Window w = be.windows[i];
        List<Component> lines = new ArrayList<>();
        String words = (w.top + " " + w.bottom).strip();
        lines.add((words.isEmpty() ? Component.translatable(w.set() ? "block.criticality.custom_annunciator" : "criticality.custom_annunciator.blank") : Component.literal(words))
                .withStyle(ChatFormatting.GOLD));
        if (!w.set()) {
            lines.add(Component.translatable("criticality.custom_annunciator.set_up").withStyle(ChatFormatting.GRAY));
            return lines;
        }
        lines.add(condition(w).withStyle(ChatFormatting.GRAY));
        boolean lit = w.state == Annunciator.LIT;
        lines.add(w.status ? Component.translatable(lit ? "criticality.custom_annunciator.lit" : "criticality.annunciator.state.0").withStyle(lit ? ChatFormatting.GREEN : ChatFormatting.GRAY)
                : Component.translatable("criticality.annunciator.state." + w.state).withStyle(w.state == Annunciator.NEW ? ChatFormatting.RED : lit ? ChatFormatting.GOLD
                        : w.state == Annunciator.CLEARED ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
        for (String name : w.found.subList(0, Math.min(w.found.size(), MOST_NAMED))) lines.add(Component.literal("  ").append(shown(name, true)).withStyle(ChatFormatting.WHITE));
        if (w.found.size() > MOST_NAMED) lines.add(Component.translatable("criticality.annunciator.more", w.found.size() - MOST_NAMED).withStyle(ChatFormatting.WHITE));
        if (w.state == Annunciator.NEW) lines.add(Component.translatable(w.silenced ? "criticality.annunciator.silenced" : "criticality.annunciator.acknowledge").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("criticality.custom_annunciator.change").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    /** What lights a window, in words. */
    static MutableComponent condition(Window w) {
        MutableComponent when = Component.translatable(w.when.key());
        if (w.when == When.REDSTONE) return when;
        if (w.when.reads()) when = Component.translatable(w.when.key() + ".at", Component.translatable(w.meter), figure(w.limit));
        return w.links.size() < 2 ? when : Component.translatable(w.all ? "criticality.custom_annunciator.all_of" : "criticality.custom_annunciator.any_of", w.links.size(), when);
    }

    /** A number without needless decimals. */
    static String figure(float n) {
        return new java.math.BigDecimal(Float.toString(n)).stripTrailingZeros().toPlainString();
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    /** Draws the windows over a brass-edged plate; joined panels have the edge only round the outside. */
    public static class Renderer implements BlockEntityRenderer<PanelBlockEntity> {
        private static final int BRASS = 0xFFB08A3C, WELL = 0xFF16181A, BLANK = 0xFF2C3033;
        private final net.minecraft.client.gui.Font font;
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public Renderer(BlockEntityRendererProvider.Context context) {
            font = context.getFont();
        }

        @Override
        public void render(PanelBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            BlockState state = be.getBlockState();
            BlockPos right = HeatDisplay.step(state, false), down = HeatDisplay.step(state, true), at = be.getBlockPos();
            int edges = 0, shown = 0, bit = 1;
            for (BlockPos next : new BlockPos[]{at.subtract(right), at.offset(right), at.subtract(down), at.offset(down)}) {
                if (be.getLevel() == null || be.getLevel().getBlockState(next) != state) edges |= bit;
                bit <<= 1;
            }
            for (int i = 0; i < WINDOWS; i++) if (be.shows(i)) shown |= 1 << i;
            int e = edges, s = shown;
            meshes.draw(be, PanelMesh.mix(PanelMesh.mix(light, be.revision), e << 8 | s), pose, buffers, (p, b) -> lay(be, e, s, p, b, light));
        }

        private void lay(PanelBlockEntity be, int edges, int shown, PoseStack pose, MultiBufferSource buffers, int light) {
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
            pose.translate(-8f, -8f, 0f);
            VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
            Matrix4f m = pose.last().pose();
            ControlRoomRenderer.box(m, vc, 0, 0, 16, 16, 0, 1.3f, WELL, light);
            if ((edges & 1) != 0) ControlRoomRenderer.box(m, vc, 0, 0, 0.45f, 16, 0, 2f, BRASS, light);
            if ((edges & 2) != 0) ControlRoomRenderer.box(m, vc, 15.55f, 0, 16, 16, 0, 2f, BRASS, light);
            if ((edges & 4) != 0) ControlRoomRenderer.box(m, vc, 0, 0, 16, 0.45f, 0, 1.99f, BRASS, light);
            if ((edges & 8) != 0) ControlRoomRenderer.box(m, vc, 0, 15.55f, 16, 16, 0, 1.99f, BRASS, light);
            float w = 16f / COLS, h = 16f / ROWS;
            for (int i = 0; i < WINDOWS; i++) {
                Window window = be.windows[i];
                float x = w * (i % COLS + 0.5f), y = h * (i / COLS + 0.5f), hw = w / 2 - 0.6f, hh = h / 2 - 0.35f;
                // Clear of the brass at the top and bottom
                float y0 = y - hh + (i / COLS == 0 ? 0.25f : 0), y1 = y + hh - (i / COLS == ROWS - 1 ? 0.25f : 0);
                boolean lit = (shown >> i & 1) != 0, used = window.set() || !window.top.isEmpty() || !window.bottom.isEmpty();
                int colour = COLOURS[window.colour], l = lit ? LightTexture.FULL_BRIGHT : light;
                ControlRoomRenderer.box(m, vc, x - hw, y0, x + hw, y1, 1.3f, 1.8f, lit ? colour : used ? dim(colour) : BLANK, l);
                y = (y0 + y1) / 2;
                boolean both = !window.top.isEmpty() && !window.bottom.isEmpty();
                if (!window.top.isEmpty()) text(pose, buffers, window.top, x, both ? y - 0.72f : y, l);
                if (!window.bottom.isEmpty()) text(pose, buffers, window.bottom, x, both ? y + 0.72f : y, l);
            }
            pose.popPose();
        }

        private static int dim(int colour) {
            int r = (colour >> 16) & 0xFF, g = (colour >> 8) & 0xFF, b = colour & 0xFF;
            return 0xFF000000 | (r * 45 / 100) << 16 | (g * 45 / 100) << 8 | (b * 45 / 100);
        }

        /** Engraved black lettering, its middle at cx, cy. */
        private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float cy, int light) {
            float scale = Math.min(0.16f, 6.3f / font.width(s));
            pose.pushPose();
            pose.translate(cx, cy, 1.85f);
            pose.scale(scale, scale, scale);
            font.drawInBatch(s, -font.width(s) / 2f, -3.5f, 0xFF101010, false, pose.last().pose(), buffers,
                    net.minecraft.client.gui.Font.DisplayMode.POLYGON_OFFSET, 0, light);
            pose.popPose();
        }
    }
}
