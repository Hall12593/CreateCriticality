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
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.BlockItem;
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
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The Mimic Board: a wall or desk of plates on which a player draws the plant, as control rooms do:
 * coloured traces for its steam, water and electricity, with symbols for its machines and labels.
 * Boards side by side facing the same way are one surface, and a trace runs on from one to the next.
 * A row of Control Desks right under a wall of them belongs to it: the surface bends forward there.
 *
 * <p>Each block is a grid of {@link #N} by {@link #N} points, two pixels apart. A block keeps the
 * stretch of trace from each of its points to the next one right and the next one down, so every
 * stretch belongs to one block only. Gauges and panel controls are set into it, one to a quarter
 * of a block, over the traces: a switch or a dial in the middle of a line. They are the same
 * ones that make panels of their own ({@link ReactorGauge}, {@link PanelControls}).
 */
public final class MimicBoard {

    private MimicBoard() {}

    /** Points along each side of a block. */
    static final int N = 8;
    /** Longest trace one click may draw, in points: sixteen blocks each way. */
    private static final int REACH = 16 * N;
    /** Stretches one sneak-click may rub out. */
    private static final int MOST_ERASED = 4096;
    static final int MAX_TEXT = 24;
    /** How thick a board is: as a gauge. */
    static final float THICKNESS = ReactorGauge.THICKNESS;
    /** Blocks of one board searched for a cable. */
    private static final int MOST_BLOCKS = 512;

    /** What can stand on a board. {@code half} is how far it reaches from its point, in pixels. */
    enum Symbol {
        GENERATOR(3f), TRANSFORMER(3.5f), BREAKER(2f), BATTERY(3f), PUMP(3f), VALVE(3f), TURBINE(5f), REACTOR(5f), CONDENSER(4f),
        COOLING_TOWER(4.5f), TANK(4f), VENT(3.6f, true), INTAKE(3.6f, true), LOAD(3f, true), MOTOR(3f, true), GEARBOX(3.2f, true), CONTACTOR(3f), METER(3f), LABEL(0.9f);

        final float half;
        /** It is driven by what reaches it: with no machine linked, it lights by its traces. */
        final boolean driven;

        Symbol(float half) {
            this(half, false);
        }

        Symbol(float half, boolean driven) {
            this.half = half;
            this.driven = driven;
        }

        /** It only lets through what reaches it, and starts nothing. */
        boolean gate() {
            return this == BREAKER || this == VALVE || this == CONTACTOR;
        }

        /** Open water: it needs no machine, and what comes from it is always live. */
        boolean source() {
            return this == INTAKE;
        }

        /** Ways a wrench turns it: all four where they differ, two where half a turn changes nothing, one where it would only fall over. */
        int ways() {
            return switch (this) {
                case PUMP, TURBINE, VALVE, BATTERY -> 4;
                case BREAKER, TRANSFORMER, CONTACTOR, CONDENSER -> 2;
                default -> 1;
            };
        }

        /** The player can set from which reading on its machine counts as running. */
        boolean limits() {
            return !gate() && this != METER && this != LABEL;
        }

        /** It stands for one machine only: a click on it works that one. */
        boolean single() {
            return this == BREAKER;
        }

        String key() {
            return "criticality.mimic." + name().toLowerCase(Locale.ROOT);
        }

        static Symbol of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }
    }

    /** A symbol at a point of its block. */
    static final class Mark {
        final int x, y;
        Symbol symbol;
        /** Quarter turns clockwise, fewer than its symbol's {@link Symbol#ways}. */
        int turn;
        /** A dye's id. */
        int colour;
        String text = "";
        /** The machine it stands for, or null. */
        BlockPos link;
        /** The others, for a symbol that stands for a bank of them. */
        List<BlockPos> more = List.of();
        /** For a meter: the reading it shows, by lang key; empty for the first its machine has. */
        String meter = "";
        /** The reading its machine has to reach to count as running, by lang key, and from which figure on; 0 for no limit. */
        String limit = "";
        float least;
        /** How that machine is (see {@link MimicLive}), and its readings: lang keys and values in turn. */
        byte status;
        /** Client: a live trace reaches it, though no machine is linked. */
        boolean fed;
        /** Its breaker raises no alarm when it stands open. */
        boolean quiet;
        /** A click on it opens or closes its breaker. */
        boolean works;
        /** Of a bank: how many machines run, out of how many, and the names of a few that do not. */
        int on, total;
        List<String> down = List.of();
        /** For a meter, how far round its needle stands, and for a tank, how full it is, in parts of {@link #DIAL}; -1 for nowhere. */
        int needle = -1;
        static final int DIAL = 40;
        /** Server: what the network was last told it is called. */
        String told;
        List<String> lines = List.of();

        Mark(int x, int y, Symbol symbol, int colour) {
            this.x = x;
            this.y = y;
            this.symbol = symbol;
            this.colour = colour;
        }

        boolean limited() {
            return least > 0 && !limit.isEmpty() && symbol.limits();
        }

        void limit(String reading, float from) {
            boolean set = symbol.limits() && !reading.isEmpty() && Float.isFinite(from) && from > 0;
            limit = set ? reading : "";
            least = set ? from : 0;
        }

        /** The limit as it is shown, with the unit of the reading where that is known. */
        String least() {
            String unit = "";
            for (int i = 0; i + 1 < lines.size(); i += 2) if (lines.get(i).equals(limit)) unit = MimicBank.measure(lines.get(i + 1));
            return number(least) + (unit.isEmpty() || unit.equals("%") ? unit : " " + unit);
        }

        /** A figure with no more decimals than it has. */
        static String number(float n) {
            return new java.math.BigDecimal(Float.toString(n)).stripTrailingZeros().toPlainString();
        }

        /** Every machine it stands for. */
        List<BlockPos> all() {
            if (link == null) return List.of();
            List<BlockPos> all = new ArrayList<>(List.of(link));
            all.addAll(more);
            return all;
        }

        void link(List<BlockPos> links) {
            link = links.isEmpty() ? null : links.getFirst();
            more = links.size() < 2 ? List.of() : List.copyOf(links.subList(1, links.size()));
            status = link == null ? MimicLive.UNLINKED : MimicLive.LOST;
            lines = down = List.of();
            on = 0;
            total = links.size();
            needle = -1;
            quiet = works = false;
        }

        /** Which of its readings a meter shows, as a place in lines; -1 for none. */
        int shown() {
            int at = -1;
            for (int i = 0; i + 1 < lines.size(); i += 2) if (lines.get(i).equals(meter)) at = i;
            return at < 0 && lines.size() > 1 ? 0 : at;
        }

        /** What a meter shows under its dial. */
        String value() {
            return shown() < 0 || status <= MimicLive.LOST ? "--" : lines.get(shown() + 1);
        }

        /** The same symbol at another point. */
        Mark at(Spot to) {
            Mark mark = new Mark(to.x(), to.y(), symbol, colour);
            mark.turn = turn;
            mark.text = text;
            mark.link = link;
            mark.more = more;
            mark.meter = meter;
            mark.limit = limit;
            mark.least = least;
            mark.status = status;
            mark.quiet = quiet;
            mark.works = works;
            mark.on = on;
            mark.total = total;
            mark.down = down;
            mark.needle = needle;
            mark.told = told;
            mark.lines = lines;
            return mark;
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putByte("X", (byte) x);
            tag.putByte("Y", (byte) y);
            tag.putString("Symbol", symbol.name());
            tag.putByte("Turn", (byte) turn);
            tag.putByte("Colour", (byte) colour);
            if (!text.isEmpty()) tag.putString("Text", text);
            if (link != null) tag.putLong("Link", link.asLong());
            if (!more.isEmpty()) tag.putLongArray("More", more.stream().mapToLong(BlockPos::asLong).toArray());
            if (!meter.isEmpty()) tag.putString("Meter", meter);
            if (limited()) {
                tag.putString("Limit", limit);
                tag.putFloat("Least", least);
            }
            return tag;
        }

        /** What its machine shows, for the clients; sent apart from the drawing, as it changes far more often. */
        CompoundTag saveLive() {
            CompoundTag tag = new CompoundTag();
            tag.putByte("X", (byte) x);
            tag.putByte("Y", (byte) y);
            tag.putByte("Status", status);
            if (quiet) tag.putBoolean("Quiet", true);
            if (works) tag.putBoolean("Works", true);
            if (needle >= 0) tag.putByte("Needle", (byte) needle);
            if (total > 1) {
                tag.putByte("On", (byte) on);
                tag.putByte("Total", (byte) total);
                tag.put("Down", strings(down));
            }
            tag.put("Lines", strings(lines));
            return tag;
        }

        /** Takes over what its machine shows; true if the symbol is drawn differently now. */
        private boolean loadLive(CompoundTag tag) {
            String was = drawn();
            lines = strings(tag, "Lines");
            down = strings(tag, "Down");
            quiet = tag.getBoolean("Quiet");
            works = tag.getBoolean("Works");
            needle = tag.contains("Needle") ? tag.getByte("Needle") : -1;
            total = Math.max(link == null ? 0 : 1, tag.getByte("Total"));
            status = tag.getByte("Status");
            on = total > 1 ? tag.getByte("On") : status == MimicLive.ON ? 1 : 0;
            return !drawn().equals(was);
        }

        private String drawn() {
            return (symbol == Symbol.METER ? value() : "") + "/" + needle + "/" + quiet + "/" + on + "/" + total + "/" + status;
        }

        private static ListTag strings(List<String> all) {
            ListTag list = new ListTag();
            for (String s : all) list.add(net.minecraft.nbt.StringTag.valueOf(s));
            return list;
        }

        private static List<String> strings(CompoundTag tag, String key) {
            List<String> all = new ArrayList<>();
            for (Tag s : tag.getList(key, Tag.TAG_STRING)) all.add(s.getAsString());
            return all;
        }

        static Mark load(CompoundTag tag) {
            Symbol symbol;
            try {
                symbol = Symbol.valueOf(tag.getString("Symbol"));
            } catch (IllegalArgumentException unknown) {
                symbol = Symbol.LABEL;
            }
            Mark mark = new Mark(Mth.clamp(tag.getByte("X"), 0, N - 1), Mth.clamp(tag.getByte("Y"), 0, N - 1), symbol, tag.getByte("Colour") & 15);
            // Boards of before kept only whether it was turned at all
            mark.turn = Math.floorMod(tag.contains("Turn") ? tag.getByte("Turn") : tag.getBoolean("Upright") ? 1 : 0, symbol.ways());
            mark.text = tag.getString("Text");
            mark.link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            if (mark.link != null) mark.more = java.util.Arrays.stream(tag.getLongArray("More")).limit(MimicBank.MOST - 1).mapToObj(BlockPos::of).toList();
            mark.total = mark.all().size();
            mark.meter = tag.getString("Meter");
            mark.limit(tag.getString("Limit"), tag.getFloat("Least"));
            return mark;
        }
    }

    // ── Places on a board ─────────────────────────────────────────────────────

    /** A point of a board: its block, and its column and row there. */
    record Spot(BlockPos pos, int x, int y) {
        /** The point this far right and down, on whichever block that is. */
        Spot move(BlockState state, int right, int down) {
            int c = x + right, r = y + down;
            return new Spot(pos.offset(HeatDisplay.step(state, false).multiply(Math.floorDiv(c, N)))
                    .offset(HeatDisplay.step(state, true).multiply(Math.floorDiv(r, N))), Math.floorMod(c, N), Math.floorMod(r, N));
        }

        /** Where it is in the world, just clear of the board's face. */
        Vec3 at(BlockState state) {
            ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
            Vector3f v = new Vector3f(f.normal()).mul(-0.5f + THICKNESS + 0.01f).add(new Vector3f(f.right()).mul((2 * x + 1) / 16f - 0.5f))
                    .add(new Vector3f(f.down()).mul((2 * y + 1) / 16f - 0.5f));
            v.add(f.shift());
            return pos.getCenter().add(v.x, v.y, v.z);
        }
    }

    /** One stretch of trace: from its point to the next one right, or down. */
    record Stretch(Spot from, boolean down) {
        Spot to(BlockState state) {
            return from.move(state, down ? 0 : 1, down ? 1 : 0);
        }
    }

    static Direction front(BlockState state) {
        Vector3f n = ReactorGauge.Frame.of(state).normal();
        return Direction.getNearest(n.x, n.y, n.z);
    }

    /** Whether a point clicked is on the face or what is set into it. A thin board is all face; a desk has sides of its own. */
    static boolean onFace(BlockState state, BlockPos pos, Vec3 at) {
        if (!(state.getBlock() instanceof ControlDesk.DeskBlock)) return true;
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        return at.subtract(pos.getCenter()).toVector3f().sub(f.shift()).dot(f.normal()) > THICKNESS - 0.5f - 0.005f;
    }

    /** The quarter whose gauge or control is aimed at, or -1 for none. */
    static int aimed(BoardBlockEntity board, HitResult hit) {
        BlockState state = board.getBlockState();
        if (!onFace(state, board.getBlockPos(), hit.getLocation())) return -1;
        // Nothing is set into the second face of a corner, nor into a corner desk
        if (desk(state) && board.twin() != null) return -1;
        if (second(state) != null && hit instanceof BlockHitResult b && faceAt(state, board.getBlockPos(), b.getLocation(), b.getDirection()) != plain(state)) return -1;
        int index = PanelControls.aimed(state, board.getBlockPos(), hit);
        return board.taken(index) ? index : -1;
    }

    /** Where on its face a point of the world is, in pixels from the top left. */
    static float[] pixels(BlockState state, BlockPos pos, Vec3 at) {
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        Vector3f local = at.subtract(pos.getCenter()).toVector3f().sub(f.shift());
        return new float[]{Mth.clamp(local.dot(f.right()) * 16f + 8f, 0f, 15.99f), Mth.clamp(local.dot(f.down()) * 16f + 8f, 0f, 15.99f)};
    }

    static Spot spot(BlockState state, BlockPos pos, Vec3 at) {
        float[] p = pixels(state, pos, at);
        return new Spot(pos.immutable(), (int) (p[0] / 2f), (int) (p[1] / 2f));
    }

    /** The way from one point to another of the same surface: {right, down}, in points, or null if they share none. */
    static int[] between(BlockState state, Spot a, Spot b) {
        BlockPos d = b.pos().subtract(a.pos()), right = HeatDisplay.step(state, false), down = HeatDisplay.step(state, true);
        int c = d.getX() * right.getX() + d.getY() * right.getY() + d.getZ() * right.getZ();
        int r = d.getX() * down.getX() + d.getY() * down.getY() + d.getZ() * down.getZ();
        if (!right.multiply(c).offset(down.multiply(r)).equals(d)) return null;
        return new int[]{c * N + b.x() - a.x(), r * N + b.y() - a.y()};
    }

    /** Where a trace between two points turns: it runs the longer way first. */
    static Spot corner(BlockState state, Spot a, int[] way) {
        return Math.abs(way[0]) >= Math.abs(way[1]) ? a.move(state, way[0], 0) : a.move(state, 0, way[1]);
    }

    /** The stretches of a trace from a to b, or null if it is too long or runs off the board. */
    static List<Stretch> route(BlockGetter level, BlockState state, Spot a, Spot b) {
        int[] way = between(state, a, b);
        if (way == null || Math.abs(way[0]) > REACH || Math.abs(way[1]) > REACH) return null;
        Spot corner = corner(state, a, way);
        List<Stretch> all = new ArrayList<>();
        if (!run(level, state, a, corner, all) || !run(level, state, corner, b, all)) return null;
        return all;
    }

    private static boolean run(BlockGetter level, BlockState state, Spot a, Spot b, List<Stretch> into) {
        int[] way = between(state, a, b);
        if (way == null) return false;
        boolean down = way[1] != 0;
        int length = down ? way[1] : way[0];
        Spot from = length < 0 ? b : a;
        for (int i = 0; i < Math.abs(length); i++) {
            Stretch s = new Stretch(from, down);
            from = s.to(state);
            BoardBlockEntity one = board(level, state, s.from().pos()), two = board(level, state, from.pos());
            if (!joins(one, two) || outside(one, s.from().x(), s.from().y()) || outside(two, from.x(), from.y())) return false;
            into.add(s);
        }
        return true;
    }

    static boolean desk(BlockState state) {
        return state.getBlock() instanceof ControlDesk.DeskBlock;
    }

    // ── Inside corners ────────────────────────────────────────────────────────

    /** Where a board in an inside corner has its second face: on the wall to the left or the right of its first, as that is read. */
    public enum Corner implements net.minecraft.util.StringRepresentable {
        NONE, LEFT, RIGHT;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static Corner cornerOf(BlockState state) {
        return state.hasProperty(BoardBlock.CORNER) ? state.getValue(BoardBlock.CORNER) : Corner.NONE;
    }

    /** The state of a board as it would be with its first face only. */
    static BlockState plain(BlockState state) {
        return cornerOf(state) == Corner.NONE ? state : state.setValue(BoardBlock.CORNER, Corner.NONE);
    }

    /** The second face of a corner board, as the state a board of its own on that wall would have; null for a board with one face. */
    static BlockState second(BlockState state) {
        Corner corner = cornerOf(state);
        if (corner == Corner.NONE) return null;
        Direction facing = state.getValue(BoardBlock.FACING);
        return plain(state).setValue(BoardBlock.FACING, corner == Corner.RIGHT ? facing.getClockWise() : facing.getCounterClockWise());
    }

    /** The face of a board that looks this way, as the state of a board of its own; a desk as it is; null for none. */
    static BlockState faceOf(BlockState state, Direction way) {
        if (!(state.getBlock() instanceof BoardBlock)) return null;
        if (desk(state)) return state;
        if (front(state) == way) return plain(state);
        BlockState second = second(state);
        return second != null && front(second) == way ? second : null;
    }

    /** The face of a board or desk that is turned as this one is, as a block of its own; the block itself if it is no board. Null for none. */
    static BlockState facing(BlockState state, BlockState like) {
        if (!(state.getBlock() instanceof BoardBlock)) return state;
        Direction way = like.getValue(BoardBlock.FACING);
        if (state.getValue(BoardBlock.FACING) == way) return plain(state);
        BlockState second = second(state);
        return second != null && second.getValue(BoardBlock.FACING) == way ? second : null;
    }

    /** The face of a block that a point of the world is on: for a corner board, the face it is nearer. */
    static BlockState faceAt(BlockState state, BlockPos pos, Vec3 at, Direction side) {
        BlockState second = second(state);
        if (second == null) return state;
        // On a corner desk, the face whose row the point is further into
        if (desk(state)) {
            Vector3f v = at.subtract(pos.getCenter()).toVector3f();
            return v.dot(state.getValue(BoardBlock.FACING).step()) <= v.dot(second.getValue(BoardBlock.FACING).step()) ? plain(state) : second;
        }
        if (side == front(second)) return second;
        if (side == front(state)) return plain(state);
        float off = at.subtract(pos.getCenter()).toVector3f().dot(ReactorGauge.Frame.of(second).normal()) + 0.5f;
        return off <= THICKNESS + 0.01f ? second : plain(state);
    }

    /** Whether a side of the block at pos is the second face of a corner board, where nothing can be set in. */
    static boolean secondFace(BlockGetter level, BlockPos pos, Direction side) {
        BlockState state = level.getBlockState(pos), second = second(state);
        return second != null && (desk(state) || front(second) == side);
    }

    /** The face of the board at pos that looks this way (a direction's 3D data value); its first face if it has no such one. Null for no board. */
    static BoardBlockEntity face(BlockGetter level, BlockPos pos, int way) {
        if (!(level.getBlockEntity(pos) instanceof BoardBlockEntity be)) return null;
        BoardBlockEntity side = be.side();
        return side != null && front(side.getBlockState()).get3DDataValue() == way ? side : be;
    }

    static int way(BoardBlockEntity face) {
        return front(face.getBlockState()).get3DDataValue();
    }

    /** The column of a corner board's face that meets its other face: the last where that lies to its right, the first to its left; -1 for a board with one face. */
    static int seam(BoardBlockEntity face) {
        return seam(face, 0);
    }

    /**
     * The same, in a row: on a corner desk the two slopes meet on a slant, so the column of each row
     * that meets it is nearer the front corner the nearer the row is to the front.
     */
    static int seam(BoardBlockEntity face, int row) {
        BoardBlockEntity twin = face.twin();
        if (twin == null) return -1;
        int last = desk(face.getBlockState()) ? DESK_SEAM[Mth.clamp(row, 0, N - 1)] : N - 1;
        return toRight(face) ? last : N - 1 - last;
    }

    /** On a corner desk: the last column of each row on the face, before the slant where the faces meet. */
    private static final int[] DESK_SEAM = {6, 5, 4, 3, 2, 1, 1, 0};

    /** Where on a corner desk's face the slant crosses a row, in pixels from the edge of the face nearer the other face. */
    static float slant(int row) {
        return 16f - (0.644f + 0.8660254f * (15 - 2 * row));
    }

    /** Whether the other face of a corner lies to this face's right. */
    static boolean toRight(BoardBlockEntity face) {
        BoardBlockEntity twin = face.twin();
        return twin != null && ReactorGauge.Frame.of(face.getBlockState()).right().dot(twin.getBlockState().getValue(BoardBlock.FACING).step()) < 0;
    }

    /** Whether a point lies past the seam of a corner desk's face, where the other face is. */
    static boolean outside(BoardBlockEntity face, int x, int y) {
        if (face == null || face.twin() == null || !desk(face.getBlockState())) return false;
        int seam = seam(face, y);
        return toRight(face) ? x > seam : x < seam;
    }

    /** The point itself, or on a corner desk the nearest one this side of the seam. */
    static Spot inside(BlockGetter level, BlockState state, Spot at) {
        BoardBlockEntity face = board(level, state, at.pos());
        if (!outside(face, at.x(), at.y())) return at;
        return new Spot(at.pos(), seam(face, at.y()), at.y());
    }

    /** The same point seen on the other face of a corner board, if it lies on the seam; null otherwise. */
    static Spot across(BoardBlockEntity face, Spot at) {
        int seam = seam(face, at.y());
        return seam < 0 || at.x() != seam ? null : new Spot(at.pos(), N - 1 - seam, at.y());
    }

    /**
     * Every face that a trace or cable can reach from this one, on its surface and round inside corners, with
     * the state of the surface each is on. Up to so many.
     */
    static java.util.Map<BoardBlockEntity, BlockState> faces(BoardBlockEntity first, int most) {
        java.util.Map<BoardBlockEntity, BlockState> found = new java.util.LinkedHashMap<>();
        Level level = first.getLevel();
        if (level == null) {
            found.put(first, first.getBlockState());
            return found;
        }
        found.put(first, plain(first.getBlockState()));
        Deque<BoardBlockEntity> open = new ArrayDeque<>(List.of(first));
        while (!open.isEmpty() && found.size() < most) {
            BoardBlockEntity at = open.poll();
            BlockState state = found.get(at);
            BlockPos pos = at.getBlockPos(), right = HeatDisplay.step(state, false), down = HeatDisplay.step(state, true);
            // Those beside it are on its surface; the other face of a corner begins one of its own
            java.util.Map<BoardBlockEntity, BlockState> next = new java.util.LinkedHashMap<>();
            for (BlockPos p : new BlockPos[]{pos.offset(right), pos.subtract(right), pos.offset(down), pos.subtract(down)})
                if (level.isLoaded(p) && board(level, state, p) instanceof BoardBlockEntity be && joins(at, be)) next.put(be, state);
            if (at.twin() != null) next.put(at.twin(), plain(at.twin().getBlockState()));
            next.forEach((be, on) -> {
                if (found.size() < most && !found.containsKey(be)) {
                    found.put(be, on);
                    open.add(be);
                }
            });
        }
        return found;
    }

    /** A trace drawn from one face of a corner round to the other: the part on each face, with its surface. */
    record Round(BlockState from, List<Stretch> first, Spot seam, BlockState to, List<Stretch> then) {}

    /**
     * The way a trace runs from a point on one wall to a point on the other, round the inside corner where
     * they meet, at the row of the point it starts from; null if there is no corner board there or it is too far.
     */
    static Round round(BlockGetter level, BlockState from, Spot a, BlockState to, Spot b) {
        Direction one0 = from.getValue(BoardBlock.FACING), other0 = to.getValue(BoardBlock.FACING);
        if (one0.getAxis() == other0.getAxis()) return null;
        // Where the row of the one meets that of the other
        BlockPos corner = other0.getAxis() == Direction.Axis.X ? new BlockPos(b.pos().getX(), a.pos().getY(), a.pos().getZ()) : new BlockPos(a.pos().getX(), a.pos().getY(), b.pos().getZ());
        BoardBlockEntity one = board(level, from, corner), other = board(level, to, corner);
        if (one == null || other == null || one.twin() != other) return null;
        Spot seam = new Spot(corner, seam(one, a.y()), a.y()), on = across(one, seam);
        List<Stretch> first = route(level, from, a, seam), then = on.equals(b) ? List.of() : route(level, to, on, b);
        return first == null || then == null ? null : new Round(from, first, on, to, then);
    }

    /** Whether blocks in these states can be on one surface: alike, or a wall board and a desk that face the same way. */
    static boolean kin(BlockState a, BlockState b) {
        a = plain(a);
        b = plain(b);
        if (a == b) return true;
        BlockState wall = desk(a) ? b : a;
        return desk(a) != desk(b) && wall.getBlock() instanceof BoardBlock && wall.getValue(BoardBlock.FACE) == AttachFace.WALL
                && a.getValue(BoardBlock.FACING) == b.getValue(BoardBlock.FACING);
    }

    /** Whether the surface runs on between two blocks next to each other. A desk is the lowest row of it, with nothing but boards above. */
    static boolean joins(BlockState a, BlockPos at, BlockState b, BlockPos to) {
        if (!kin(a, b)) return false;
        a = plain(a);
        b = plain(b);
        return a == b ? !desk(a) || at.getY() == to.getY() : (desk(a) ? to.getY() > at.getY() : at.getY() > to.getY());
    }

    static boolean joins(BoardBlockEntity a, BoardBlockEntity b) {
        return a != null && b != null && joins(a.getBlockState(), a.getBlockPos(), b.getBlockState(), b.getBlockPos());
    }

    /** The board at pos, if it can be on the same surface as one in this state. */
    static BoardBlockEntity board(BlockGetter level, BlockState state, BlockPos pos) {
        BlockState there = level.getBlockState(pos);
        if (!(there.getBlock() instanceof BoardBlock) || !(level.getBlockEntity(pos) instanceof BoardBlockEntity be)) return null;
        if (kin(state, there)) return be;
        // Or the second face of a board in a corner
        BlockState second = second(there);
        return second != null && kin(state, second) ? be.side() : null;
    }

    /** The colour of a stretch: a dye's id plus one, or 0 for no trace. */
    static int trace(BlockGetter level, BlockState state, Stretch s) {
        BoardBlockEntity be = board(level, state, s.from().pos());
        Spot to = s.to(state);
        BoardBlockEntity end = board(level, state, to.pos());
        return !joins(be, end) || outside(be, s.from().x(), s.from().y()) || outside(end, to.x(), to.y()) ? 0 : be.traces[index(s)];
    }

    static int index(Stretch s) {
        return (s.from().y() * N + s.from().x()) * 2 + (s.down() ? 1 : 0);
    }

    /** The four stretches that meet at a point. */
    static List<Stretch> around(BlockState state, Spot at) {
        return List.of(new Stretch(at, false), new Stretch(at, true), new Stretch(at.move(state, -1, 0), false), new Stretch(at.move(state, 0, -1), true));
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class BoardBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock {
        public static final MapCodec<BoardBlock> CODEC = simpleCodec(BoardBlock::new);

        /** Whether, and on which side, a second face lines the other wall of an inside corner. */
        public static final net.minecraft.world.level.block.state.properties.EnumProperty<Corner> CORNER =
                net.minecraft.world.level.block.state.properties.EnumProperty.create("corner", Corner.class);

        public BoardBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING, CORNER);
        }

        /** It needs nothing behind it. */
        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return true;
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new BoardBlockEntity(Criticality.MIMIC_BOARD_BE.get(), pos, state);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            VoxelShape shape = part(state, -0.5f, -0.5f, 1f, 0f, THICKNESS);
            BlockState second = second(state);
            if (second != null) shape = Shapes.or(shape, part(second, -0.5f, -0.5f, 1f, 0f, THICKNESS));
            if (level.getBlockEntity(pos) instanceof BoardBlockEntity board)
                for (int i = 0; i < 4; i++)
                    if (board.taken(i)) shape = Shapes.or(shape, part(state, (i & 1) == 0 ? -0.5f : 0f, (i & 2) == 0 ? -0.5f : 0f, 0.5f,
                            THICKNESS, THICKNESS + (board.gauges.slots[i] != null ? ReactorGauge.THICKNESS : 5f / 16f)));
            return shape;
        }

        /** A square box on the face: its top left corner and size, and how far it stands off the mount, in blocks. */
        private static VoxelShape part(BlockState state, float u, float v, float size, float from, float to) {
            ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
            Vector3f a = new Vector3f(f.right()).mul(u).add(new Vector3f(f.down()).mul(v)).add(new Vector3f(f.normal()).mul(from - 0.5f));
            Vector3f b = new Vector3f(f.right()).mul(u + size).add(new Vector3f(f.down()).mul(v + size)).add(new Vector3f(f.normal()).mul(to - 0.5f));
            return Shapes.box(Math.min(a.x, b.x) + 0.5, Math.min(a.y, b.y) + 0.5, Math.min(a.z, b.z) + 0.5,
                    Math.max(a.x, b.x) + 0.5, Math.max(a.y, b.y) + 0.5, Math.max(a.z, b.z) + 0.5);
        }

        /** The edges between boards of one surface are never seen. */
        @Override
        protected boolean skipRendering(BlockState state, BlockState other, Direction side) {
            return state == other || super.skipRendering(state, other, side);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            if (type != Criticality.MIMIC_BOARD_BE.get()) return null;
            // On the client only a panel over the whole face does anything, as a Source Range Monitor's speaker
            if (level.isClientSide()) return (BlockEntityTicker<T>) (BlockEntityTicker<BoardBlockEntity>) (l, p, s, be) -> {
                if (be.panel instanceof FacePanel.Linked linked) linked.clientTick(be);
            };
            return (BlockEntityTicker<T>) (BlockEntityTicker<BoardBlockEntity>) (l, p, s, be) -> {
                be.gauges.tick();
                be.controls.tick();
                boolean changed = false;
                for (FacePanel panel : be.panels()) changed |= panel.tick(be);
                if (changed) be.sync();
                be.readMachines();
                if (be.side() != null) be.side().readMachines();
            };
        }

        /** What is set into the quarter aimed at works as it does on a panel of its own. */
        @Override
        protected InteractionResult useWithoutItem(BlockState block, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            BlockState state = faceAt(block, pos, hit.getLocation(), hit.getDirection());
            if (!(board(level, state, pos) instanceof BoardBlockEntity board)) return InteractionResult.PASS;
            if (!onFace(state, pos, hit.getLocation())) return InteractionResult.PASS;
            int index = aimed(board, hit);
            // A panel over the face works where the player sees it, not where its box was struck
            if (index >= 0 && board.panelAt(index) instanceof FacePanel panel) {
                if (!level.isClientSide() && panel.seen(board, player.getEyePosition(), hit.getLocation()) instanceof float[] at)
                    panel.use(board, player, at[0], at[1]);
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            if (index >= 0) return board.controls.slots[index] != null ? Criticality.CONTROL_PANEL.get().useWithoutItem(block, level, pos, player, hit)
                    : Criticality.GAUGE_PANEL.get().useWithoutItem(block, level, pos, player, hit);
            // A breaker's symbol works the breaker; sneaking, sets whether it raises an alarm
            Found found = find(level, state, pos, hit.getLocation());
            if (found == null || found.mark.symbol == Symbol.LABEL) return InteractionResult.PASS;
            // A meter goes on to the next reading
            if (found.mark.symbol == Symbol.METER && found.mark.lines.size() > 2 && !player.isShiftKeyDown()) {
                if (!level.isClientSide()) {
                    int next = (found.mark.shown() + 2) % found.mark.lines.size();
                    found.mark.meter = found.mark.lines.get(next);
                    found.board.readNow();
                    found.board.sync();
                    player.displayClientMessage(Component.translatable(found.mark.meter).append(": " + found.mark.value()), true);
                    sound(level, pos, SoundEvents.LEVER_CLICK, 1.5f);
                }
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            boolean breaker = found.mark.link != null && MotorSupply.AVAILABLE && (level.isClientSide() ? found.mark.works
                    : level.isLoaded(found.mark.link) && GridMachines.breaker(level.getBlockEntity(found.mark.link)));
            if (!breaker) {
                if (!player.getMainHandItem().isEmpty() || !player.mayBuild()) return InteractionResult.PASS;
                if (player instanceof net.minecraft.server.level.ServerPlayer server) MimicLinkPacket.open(server, found.board, found.mark);
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            if (!level.isClientSide()) {
                Component said = player.isShiftKeyDown() ? MimicLive.alarm(found.mark, level) : MimicLive.work(found.mark, level);
                if (said != null) {
                    player.displayClientMessage(said, true);
                    sound(level, pos, SoundEvents.STONE_BUTTON_CLICK_ON, 1.2f);
                    found.board.readNow();
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        /** Breaking takes off the gauge or control you are looking at; the board itself where there is none. */
        @Override
        public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
            if (level.getBlockEntity(pos) instanceof BoardBlockEntity board) {
                int index = aimed(board, player.pick(player.blockInteractionRange(), 1f, false));
                if (index >= 0) {
                    if (!level.isClientSide()) {
                        if (!player.isCreative()) Block.popResource(level, pos, board.stack(index));
                        if (board.panelAt(index) != null) board.panelAt(index).removed();
                        if (board.panel != null) board.panel = null;
                        else if (board.halves[index / 2] != null) board.halves[index / 2] = null;
                        else if (board.quarters[index] != null) board.quarters[index] = null;
                        else {
                            board.gauges.slots[index] = null;
                            board.controls.slots[index] = null;
                        }
                        board.sync();
                    }
                    level.playSound(player, pos, getSoundType(state, level, pos, player).getBreakSound(), SoundSource.BLOCKS, 0.8f, 1f);
                    return false;
                }
                // In a corner of boards, only the face looked at comes off; a corner desk was one desk, and goes whole
                if (second(state) != null && !desk(state)) {
                    boolean onSecond = player.pick(player.blockInteractionRange(), 1f, false) instanceof BlockHitResult b && b.getBlockPos().equals(pos)
                            && faceAt(state, pos, b.getLocation(), b.getDirection()) == second(state);
                    if (!level.isClientSide()) {
                        if (!player.isCreative() && player.hasCorrectToolForDrops(state)) Block.popResource(level, pos, new ItemStack(asItem()));
                        board.lose(onSecond);
                    }
                    level.playSound(player, pos, getSoundType(state, level, pos, player).getBreakSound(), SoundSource.BLOCKS, 0.8f, 1f);
                    return false;
                }
                if (player.isCreative()) board.empty();
            }
            return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof BoardBlockEntity board)
                for (ItemStack stack : board.contents()) Block.popResource(level, pos, stack);
            super.onRemove(state, level, pos, newState, moving);
        }

        @Override
        public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
            if (level.getBlockEntity(pos) instanceof BoardBlockEntity board) {
                int index = aimed(board, target);
                if (index >= 0) return board.stack(index);
            }
            return super.getCloneItemStack(state, target, level, pos, player);
        }

        /** The pen draws under what is set into the board; a wrench turns the symbol it is pointed at. */
        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState block, Level level, BlockPos pos, Player player,
                                                  InteractionHand hand, BlockHitResult hit) {
            if (stack.getItem() instanceof PenItem) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
            BlockState state = faceAt(block, pos, hit.getLocation(), hit.getDirection());
            if (board(level, state, pos) instanceof BoardBlockEntity board) {
                int index = aimed(board, hit);
                // A wrench sets a Rod Lever's frequencies, as on the block
                if (index >= 0 && board.panelAt(index) instanceof FacePanel.Lever lever && com.simibubi.create.AllItems.WRENCH.isIn(stack)) {
                    if (!level.isClientSide()) FrequencyMenu.open(player, pos, lever.links(board));
                    return ItemInteractionResult.sidedSuccess(level.isClientSide());
                }
                if (index >= 0 && board.panelAt(index) != null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
                if (index >= 0) return board.controls.slots[index] != null ? Criticality.CONTROL_PANEL.get().useItemOn(stack, block, level, pos, player, hand, hit)
                        : Criticality.GAUGE_PANEL.get().useItemOn(stack, block, level, pos, player, hand, hit);
            }
            if (ControlRoom.isWrench(stack) && hit.getDirection() == front(state)) {
                Found found = find(level, state, pos, hit.getLocation());
                if (found != null && found.mark.symbol != Symbol.LABEL) {
                    if (found.mark.symbol.ways() == 1) {
                        if (!level.isClientSide()) player.displayClientMessage(Component.translatable("criticality.mimic.stands", Component.translatable(found.mark.symbol.key())), true);
                        return ItemInteractionResult.sidedSuccess(level.isClientSide());
                    }
                    if (!level.isClientSide()) {
                        found.mark.turn = (found.mark.turn + 1) % found.mark.symbol.ways();
                        found.board.sync();
                        sound(level, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, 1f);
                    }
                    return ItemInteractionResult.sidedSuccess(level.isClientSide());
                }
            }
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
    }

    record Found(BoardBlockEntity board, Mark mark) {}

    /** The symbol whose drawing covers a point of the world, on this block or over its edge from the next. */
    static Found find(BlockGetter level, BlockState state, BlockPos pos, Vec3 at) {
        float[] p = pixels(state, pos, at);
        Found best = null;
        float nearest = Float.MAX_VALUE;
        for (int r = -1; r <= 1; r++)
            for (int c = -1; c <= 1; c++) {
                BoardBlockEntity be = board(level, state, pos.offset(HeatDisplay.step(state, false).multiply(c)).offset(HeatDisplay.step(state, true).multiply(r)));
                // Past the bend it is drawn into the desk, out of sight
                if (be == null || plain(be.getBlockState()) != plain(state) || !joins(state, pos, state, be.getBlockPos())) continue;
                for (Mark mark : be.marks) {
                    float dx = Math.abs(c * 16 + 2 * mark.x + 1 - p[0]), dy = Math.abs(r * 16 + 2 * mark.y + 1 - p[1]);
                    float wide = mark.symbol == Symbol.LABEL ? Math.max(1f, mark.text.length() * 0.45f) : mark.symbol.half;
                    if (dx > wide || dy > Math.max(1f, mark.symbol.half) || dx + dy >= nearest) continue;
                    nearest = dx + dy;
                    best = new Found(be, mark);
                }
            }
        return best;
    }

    private static void sound(Level level, BlockPos pos, SoundEvent event, float pitch) {
        level.playSound(null, pos, event, SoundSource.BLOCKS, 0.6f, pitch);
    }

    // ── The block entity ──────────────────────────────────────────────────────

    public static class BoardBlockEntity extends BlockEntity implements IHaveGoggleInformation {
        /** For each point, the stretch to its right and the one below it: a dye's id plus one, or 0. */
        final byte[] traces = new byte[N * N * 2];
        final List<Mark> marks = new ArrayList<>();
        /** Counts the changes to the drawing: the client lays it out again only then. */
        int revision;
        /** The gauges and controls set into it, by quarter; no quarter holds both. */
        final ReactorGauge.PanelBlockEntity gauges;
        final PanelControls.PanelBlockEntity controls;
        /** A panel over the whole face in place of the quarters, or null. */
        FacePanel panel;
        /** Panels over the top and the bottom half of the face, each in place of two quarters, or null. */
        final FacePanel[] halves = new FacePanel[2];
        /** Panels in a single quarter, as a Rod Lever. */
        final FacePanel[] quarters = new FacePanel[4];
        /** Client: the stretches that are live, worked out by {@link MimicLive}, and whether its surface has any linked symbol. */
        final boolean[] lit = new boolean[N * N * 2];
        boolean live;
        int litAt = -1;
        private ListTag marksRead;
        private List<BlockPos> points = List.of();
        private long pointsAt = Long.MIN_VALUE;
        private int pointsOf;
        /** In a corner: the second face, kept by the block's own entity, and for that face the entity it belongs to. */
        private BoardBlockEntity side;
        private BoardBlockEntity owner;

        public BoardBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
            gauges = new ReactorGauge.PanelBlockEntity(type, pos, state);
            controls = new PanelControls.PanelBlockEntity(type, pos, state);
            gauges.board = controls.board = this;
        }

        @Override
        public void setLevel(Level level) {
            super.setLevel(level);
            gauges.setLevel(level);
            controls.setLevel(level);
            if (side != null) side.setLevel(level);
        }

        /** The second face of a board in a corner, or null. */
        BoardBlockEntity side() {
            BlockState second = owner == null ? second(getBlockState()) : null;
            if (second == null) return side = null;
            if (side == null || side.getBlockState() != second) {
                side = new BoardBlockEntity(getType(), worldPosition, second);
                side.owner = this;
                if (level != null) side.setLevel(level);
            }
            return side;
        }

        /** The other face of the same block, or null. */
        BoardBlockEntity twin() {
            return owner != null ? owner : side();
        }

        /** Takes one face off a corner board: the other stays, as a board of its own. */
        void lose(boolean second) {
            BoardBlockEntity other = side();
            if (other == null || level == null) return;
            CompoundTag kept = null;
            if (!second) {
                for (ItemStack stack : contents()) Block.popResource(level, worldPosition, stack);
                empty();
                kept = new CompoundTag();
                other.save(kept, false);
            }
            BlockState now = second ? plain(getBlockState()) : other.getBlockState();
            side = null;
            level.setBlock(worldPosition, now, Block.UPDATE_ALL);
            if (kept != null) {
                marksRead = null;
                loadAdditional(kept, level.registryAccess());
            }
            sync();
        }

        boolean taken(int quarter) {
            return panelAt(quarter) != null || gauges.slots[quarter] != null || controls.slots[quarter] != null;
        }

        /** The panel over the face or half of it that covers a quarter, or null. */
        FacePanel panelAt(int quarter) {
            return panel != null ? panel : halves[quarter / 2] != null ? halves[quarter / 2] : quarters[quarter];
        }

        /** Every panel over its face or half of it. */
        List<FacePanel> panels() {
            if (panel == null && halves[0] == null && halves[1] == null && quarters[0] == null && quarters[1] == null && quarters[2] == null && quarters[3] == null)
                return List.of();
            List<FacePanel> all = new ArrayList<>(3);
            if (panel != null) all.add(panel);
            for (FacePanel half : halves) if (half != null) all.add(half);
            for (FacePanel one : quarters) if (one != null) all.add(one);
            return all;
        }

        /** Everything set into it, as items: a panel over the face or half of it once. */
        List<ItemStack> contents() {
            List<ItemStack> all = new ArrayList<>();
            for (FacePanel p : panels()) all.add(p.toStack());
            for (int i = 0; i < 4; i++) if (gauges.slots[i] != null || controls.slots[i] != null) all.add(stack(i));
            return all;
        }

        /** Takes out everything set into it. */
        void empty() {
            for (FacePanel p : panels()) p.removed();
            panel = null;
            java.util.Arrays.fill(halves, null);
            java.util.Arrays.fill(quarters, null);
            java.util.Arrays.fill(gauges.slots, null);
            java.util.Arrays.fill(controls.slots, null);
        }

        /** The controls on it and how they stand, as one number: the traces go by it. */
        private int switches() {
            int all = 0;
            for (PanelControls.Slot slot : controls.slots) all = all * 31 + (slot == null ? 0 : 1 + slot.kind.ordinal() * 8 + slot.position);
            return all;
        }

        /** What is set into a taken quarter, as an item. */
        ItemStack stack(int quarter) {
            if (panelAt(quarter) != null) return panelAt(quarter).toStack();
            return gauges.slots[quarter] != null ? gauges.slots[quarter].toStack() : controls.slots[quarter].toStack();
        }

        /** The blocks of this board with a cable, so one cable serves everything on it; this block if there are none. Looked up every two seconds. */
        List<BlockPos> points() {
            if (level == null || !SignalNetwork.required()) return List.of(worldPosition);
            if (pointsAt != Long.MIN_VALUE && level.getGameTime() - pointsAt < 40 && level.getGameTime() >= pointsAt && pointsOf == SignalNetwork.changes) return points;
            pointsAt = level.getGameTime();
            pointsOf = SignalNetwork.changes;
            // Round inside corners too: the board goes on there
            List<BlockPos> found = new ArrayList<>();
            for (BoardBlockEntity face : faces(this, MOST_BLOCKS).keySet())
                if (!found.contains(face.getBlockPos()) && SignalNetwork.cabled(level, face.getBlockPos())) found.add(face.getBlockPos());
            return points = found.isEmpty() ? List.of(worldPosition) : found;
        }

        /** Server: reads the machines its symbols stand for, twice a second, and their figures once. */
        private void readMachines() {
            if (level == null || level.getGameTime() % 10 != Math.floorMod(worldPosition.hashCode(), 10)) return;
            read(level.getGameTime() % 20 < 10);
        }

        void readNow() {
            read(true);
        }

        /** Makes a symbol stand for these machines. */
        void link(Mark mark, List<BlockPos> links) {
            mark.link(links);
            sync();
            readNow();
        }

        private void read(boolean lines) {
            boolean linked = false, changed = false;
            for (Mark mark : marks) linked |= mark.link != null;
            if (!linked || !(level instanceof net.minecraft.server.level.ServerLevel server)) return;
            List<BlockPos> from = points();
            for (Mark mark : marks) {
                changed |= MimicLive.read(mark, level, from, lines);
                if (lines) changed |= MimicLive.readAlarm(mark, server, getBlockState(), worldPosition);
            }
            if (!changed) return;
            var packet = ClientboundBlockEntityDataPacket.create(this, (be, registries) -> {
                CompoundTag tag = new CompoundTag();
                tag.put(owner != null ? "SideLive" : "Live", saveLive());
                return tag;
            });
            for (var player : server.getChunkSource().chunkMap.getPlayers(new net.minecraft.world.level.ChunkPos(worldPosition), false))
                player.connection.send(packet);
        }

        private ListTag saveLive() {
            ListTag list = new ListTag();
            for (Mark mark : marks) if (mark.link != null) list.add(mark.saveLive());
            return list;
        }

        private void loadLive(ListTag list) {
            for (Tag t : list) {
                CompoundTag one = (CompoundTag) t;
                Mark mark = at(one.getByte("X"), one.getByte("Y"));
                if (mark == null) continue;
                byte was = mark.status;
                if (mark.loadLive(one)) revision++;
                if (mark.status != was) MimicLive.changed();
            }
        }

        @Override
        public void setRemoved() {
            super.setRemoved();
            if (level != null && !level.isClientSide()) for (FacePanel p : panels()) p.removed();
            if (level != null && level.isClientSide()) MimicLive.changed();
        }

        @Override
        public void clearRemoved() {
            super.clearRemoved();
            if (level != null && level.isClientSide()) MimicLive.changed();
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            return gauges.count() > 0 && gauges.addToGoggleTooltip(tooltip, isPlayerSneaking);
        }

        Mark at(int x, int y) {
            for (Mark mark : marks) if (mark.x == x && mark.y == y) return mark;
            return null;
        }

        void sync() {
            revision++;
            marksRead = null;
            if (level != null && level.isClientSide()) MimicLive.changed();
            setChanged();
            if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        private void save(CompoundTag tag, boolean client) {
            gauges.save(tag, client);
            controls.save(tag, client);
            if (panel != null) tag.put("FacePanel", panel.save(client));
            for (int i = 0; i < 2; i++) if (halves[i] != null) tag.put(i == 0 ? "TopPanel" : "BottomPanel", halves[i].save(client));
            for (int i = 0; i < 4; i++) if (quarters[i] != null) tag.put("QuarterPanel" + i, quarters[i].save(client));
            tag.putByteArray("Traces", traces.clone());
            ListTag list = new ListTag();
            for (Mark mark : marks) list.add(mark.save());
            tag.put("Marks", list);
            if (client) tag.put("Live", saveLive());
            if (side() != null) {
                CompoundTag second = new CompoundTag();
                side.save(second, client);
                tag.put("Side", second);
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            save(tag, false);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.contains("Side") && side() != null) side.loadAdditional(tag.getCompound("Side"), registries);
            if (tag.contains("SideLive") && side() != null) side.loadLive(tag.getList("SideLive", Tag.TAG_COMPOUND));
            // Only what the machines show
            if (!tag.contains("Marks")) {
                if (tag.contains("Live")) loadLive(tag.getList("Live", Tag.TAG_COMPOUND));
                return;
            }
            int switches = switches();
            gauges.loadAdditional(tag, registries);
            controls.loadAdditional(tag, registries);
            FacePanel whole = tag.contains("FacePanel") ? FacePanel.read(tag.getCompound("FacePanel")) : null;
            // Read into the one there, so what it keeps on the client, as where its needles stand, carries on
            if (whole != null && panel != null && panel.kind() == whole.kind() && panel instanceof FacePanel.Linked) panel.load(tag.getCompound("FacePanel"));
            else panel = whole;
            for (int i = 0; i < 2; i++) {
                String key = i == 0 ? "TopPanel" : "BottomPanel";
                FacePanel half = tag.contains(key) ? FacePanel.read(tag.getCompound(key)) : null;
                // Read into the one there, so a control lying here keeps what it was not sent
                if (half != null && halves[i] != null && halves[i].kind() == half.kind()) halves[i].load(tag.getCompound(key));
                else halves[i] = half;
                if (halves[i] != null) halves[i].row = i;
            }
            for (int i = 0; i < 4; i++) {
                String key = "QuarterPanel" + i;
                FacePanel one = tag.contains(key) ? FacePanel.read(tag.getCompound(key)) : null;
                if (one != null && quarters[i] != null && quarters[i].kind() == one.kind()) quarters[i].load(tag.getCompound(key));
                else {
                    if (quarters[i] != null && level != null && !level.isClientSide()) quarters[i].removed();
                    quarters[i] = one;
                }
                if (quarters[i] != null) quarters[i].quarter = i;
            }
            // A dial that moved comes with the whole board: the drawing is laid out again only if it changed too
            byte[] read = tag.getByteArray("Traces");
            ListTag list = tag.getList("Marks", Tag.TAG_COMPOUND);
            if (switches != switches()) MimicLive.changed();
            if (list.equals(marksRead) && java.util.Arrays.equals(read, traces)) {
                loadLive(tag.getList("Live", Tag.TAG_COMPOUND));
                return;
            }
            marksRead = list.copy();
            java.util.Arrays.fill(traces, (byte) 0);
            for (int i = 0; i < Math.min(read.length, traces.length); i++) traces[i] = (byte) Mth.clamp(read[i], 0, 16);
            marks.clear();
            for (Tag mark : list) if (marks.size() < N * N) marks.add(Mark.load((CompoundTag) mark));
            loadLive(tag.getList("Live", Tag.TAG_COMPOUND));
            revision++;
            MimicLive.changed();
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

    // ── The item ──────────────────────────────────────────────────────────────

    /** Against a board, another one carries its surface on, past the edge nearest the click. Sneak to place it as any block. */
    public static class BoardItem extends BlockItem {
        public BoardItem(Block block, Properties properties) {
            super(block, properties);
        }

        private static class Beside extends BlockPlaceContext {
            final BlockState like;

            Beside(UseOnContext context, BlockPos pos, BlockState like) {
                super(context.getPlayer(), context.getHand(), context.getItemInHand(),
                        new BlockHitResult(pos.getCenter(), context.getClickedFace(), pos, false));
                this.like = like;
            }
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            BlockState state = level.getBlockState(pos);
            InteractionResult corner = corner(context);
            if (corner != null) return corner;
            if (!state.is(getBlock()) || context.getPlayer() == null || context.getPlayer().isShiftKeyDown()) return super.useOn(context);
            // Beside the face clicked, as a board of its own
            state = plain(faceAt(state, pos, context.getClickLocation(), context.getClickedFace()));
            float[] p = pixels(state, pos, context.getClickLocation());
            float x = p[0] - 8f, y = p[1] - 8f;
            // Desks stand in rows only
            boolean down = Math.abs(y) > Math.abs(x) && !(getBlock() instanceof ControlDesk.DeskBlock);
            BlockPos step = HeatDisplay.step(state, down), at = (down ? y : x) < 0 ? pos.subtract(step) : pos.offset(step);
            Beside beside = new Beside(context, at, state);
            return beside.replacingClickedOnBlock() ? place(beside) : InteractionResult.FAIL;
        }

        /** Against the other wall of an inside corner whose first wall has a board, it lines that wall too: one corner board. Null if it is not put there. */
        private InteractionResult corner(UseOnContext context) {
            Level level = context.getLevel();
            Player player = context.getPlayer();
            Direction side = context.getClickedFace();
            BlockPos at = context.getClickedPos().relative(side);
            BlockState there = level.getBlockState(at);
            if (player == null || getBlock() instanceof ControlDesk.DeskBlock || !there.is(getBlock()) || level.getBlockState(context.getClickedPos()).getBlock() instanceof BoardBlock
                    || there.getValue(BoardBlock.FACE) != AttachFace.WALL || cornerOf(there) != Corner.NONE || side.getAxis().isVertical()
                    || side.getAxis() == there.getValue(BoardBlock.FACING).getAxis()) return null;
            if (!player.mayUseItemAt(at, side, context.getItemInHand())) return InteractionResult.FAIL;
            if (!level.isClientSide()) {
                level.setBlock(at, there.setValue(BoardBlock.CORNER, side == there.getValue(BoardBlock.FACING).getClockWise() ? Corner.RIGHT : Corner.LEFT), Block.UPDATE_ALL);
                var sound = there.getSoundType(level, at, player);
                level.playSound(null, at, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1f) / 2f, sound.getPitch() * 0.8f);
                if (!player.getAbilities().instabuild) context.getItemInHand().shrink(1);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        @Override
        protected BlockState getPlacementState(BlockPlaceContext context) {
            if (!(context instanceof Beside beside)) return super.getPlacementState(context);
            // A desk put where its row meets another turns the corner
            BlockState like = beside.like;
            if (getBlock() instanceof ControlDesk.DeskBlock desk && desk.corner(context.getLevel(), context.getClickedPos(), like.getValue(BoardBlock.FACING)) instanceof BlockState corner)
                like = corner;
            return canPlace(context, like) ? like : null;
        }
    }

    // ── Drawing, on the server ────────────────────────────────────────────────

    static void draw(Level level, BlockState state, List<Stretch> route, int colour) {
        Set<BoardBlockEntity> touched = new HashSet<>();
        for (Stretch s : route) {
            BoardBlockEntity be = board(level, state, s.from().pos());
            if (be == null) continue;
            MimicUndo.touch(be);
            be.traces[index(s)] = (byte) colour;
            touched.add(be);
        }
        touched.forEach(BoardBlockEntity::sync);
    }

    /** Puts a symbol at a point, lying along the trace there, in place of whatever stood on it, which leaves it its words and its link. */
    static void place(Level level, BlockState state, Spot at, Symbol symbol, int colour, String text, BlockPos link) {
        placeAll(level, state, at, symbol, colour, text, link == null ? List.of() : List.of(link));
    }

    /** Puts a symbol on a board that stands for these machines, or with none given for those of the symbol that was there. */
    static void placeAll(Level level, BlockState state, Spot at, Symbol symbol, int colour, String text, List<BlockPos> links) {
        BoardBlockEntity be = board(level, state, at.pos());
        if (be == null || outside(be, at.x(), at.y())) return;
        MimicUndo.touch(be);
        Mark old = be.at(at.x(), at.y());
        be.marks.remove(old);
        Mark mark = new Mark(at.x(), at.y(), symbol, colour);
        mark.text = text.isEmpty() && old != null ? old.text : text;
        if (symbol != Symbol.LABEL) {
            List<BlockPos> all = !links.isEmpty() ? links : old != null ? old.all() : List.of();
            mark.link(symbol.single() && all.size() > 1 ? all.subList(0, 1) : all);
            if (old != null) mark.meter = old.meter;
            if (old != null && old.symbol == symbol) mark.limit(old.limit, old.least);
        }
        // The same symbol put there again, in another colour, stays as it was turned
        mark.turn = old != null && old.symbol == symbol ? old.turn : turn(level, state, at, symbol);
        be.marks.add(mark);
        be.sync();
    }

    /** How a symbol put at a point is turned: to lie along an upright trace there. */
    static int turn(BlockGetter level, BlockState state, Spot at, Symbol symbol) {
        boolean flat = false, up = false;
        for (Stretch s : around(state, at)) if (trace(level, state, s) != 0) {
            if (s.down()) up = true;
            else flat = true;
        }
        // A condenser's pipes are on its sides: it lies only if the player turns it
        return up && !flat && symbol.ways() > 1 && symbol != Symbol.CONDENSER ? 1 : 0;
    }

    /** The stretch of trace nearest a point of the world, or null if none is close by. */
    static Stretch nearest(BlockGetter level, BlockState state, BlockPos pos, Vec3 at) {
        Spot near = spot(state, pos, at);
        float[] p = pixels(state, pos, at);
        Stretch start = null;
        float nearest = 1.6f;
        for (Stretch s : around(state, near)) {
            if (trace(level, state, s) == 0) continue;
            int[] way = between(state, new Spot(pos, 0, 0), s.from());
            float x0 = way[0] * 2 + 1, y0 = way[1] * 2 + 1;
            float dx = p[0] - Mth.clamp(p[0], x0, s.down() ? x0 : x0 + 2), dy = p[1] - Mth.clamp(p[1], y0, s.down() ? y0 + 2 : y0);
            float d = Mth.sqrt(dx * dx + dy * dy);
            if (d < nearest) {
                nearest = d;
                start = s;
            }
        }
        return start;
    }

    /** Rubs out the symbol under a point of the world, or else the trace nearest it as far as it runs without branching. */
    static boolean erase(Level level, BlockState state, BlockPos pos, Vec3 at) {
        Found found = find(level, state, pos, at);
        if (found != null) {
            MimicUndo.touch(found.board);
            found.board.marks.remove(found.mark);
            found.board.sync();
            return true;
        }
        Stretch start = nearest(level, state, pos, at);
        if (start == null) return false;
        int colour = trace(level, state, start);
        Set<Stretch> run = new HashSet<>();
        Deque<Stretch> open = new ArrayDeque<>(List.of(start));
        while (!open.isEmpty() && run.size() < MOST_ERASED) {
            Stretch s = open.poll();
            if (!run.add(s)) continue;
            for (Spot end : new Spot[]{s.from(), s.to(state)}) {
                BoardBlockEntity be = board(level, state, end.pos());
                if (be == null || be.at(end.x(), end.y()) != null) continue;
                List<Stretch> on = new ArrayList<>();
                for (Stretch next : around(state, end)) if (trace(level, state, next) == colour) on.add(next);
                if (on.size() == 2) open.addAll(on);
            }
        }
        draw(level, state, List.copyOf(run), 0);
        return true;
    }

    // ── What the player sees aimed at a symbol ────────────────────────────────

    /** Client: the machine under the crosshair, how it is and what it reads; null away from any symbol with something to tell. */
    static List<Component> label(Level level, BlockState state, BlockHitResult hit) {
        state = faceAt(state, hit.getBlockPos(), hit.getLocation(), hit.getDirection());
        if (hit.getDirection() != front(state)) return null;
        Found found = find(level, state, hit.getBlockPos(), hit.getLocation());
        if (found == null || found.mark.symbol == Symbol.LABEL || found.mark.link == null) return null;
        Mark mark = found.mark;
        List<Component> lines = new ArrayList<>();
        lines.add((mark.text.isEmpty() ? Component.translatable(mark.symbol.key()) : Component.literal(mark.text))
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        if (mark.status <= MimicLive.LOST) {
            lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
            return lines;
        }
        boolean meter = mark.symbol == Symbol.METER;
        String does = mark.symbol == Symbol.BREAKER || mark.symbol == Symbol.CONTACTOR ? "closed" : mark.symbol == Symbol.VALVE ? "open" : mark.symbol == Symbol.TANK ? "filled" : "running";
        if (mark.total > 1) {
            lines.add(Component.translatable("criticality.mimic.bank." + does, mark.on, mark.total)
                    .withStyle(mark.on == mark.total ? ChatFormatting.GREEN : mark.on == 0 ? ChatFormatting.GRAY : ChatFormatting.YELLOW));
            if (mark.on > 0 && mark.on < mark.total) {
                for (String name : mark.down) lines.add(Component.literal("  ").append(CustomAnnunciator.shown(name, true)).withStyle(ChatFormatting.YELLOW));
                int rest = mark.total - mark.on - mark.down.size();
                if (rest > 0) lines.add(Component.literal("  ").append(Component.translatable("criticality.mimic.bank.more", rest)).withStyle(ChatFormatting.YELLOW));
            }
        }
        if (mark.status == MimicLive.IDLE) lines.add(Component.translatable("criticality.mimic.state.idle").withStyle(ChatFormatting.YELLOW));
        if (mark.status == MimicLive.COASTING) lines.add(Component.translatable("criticality.mimic.state.coasting").withStyle(ChatFormatting.YELLOW));
        if (mark.status == MimicLive.LOW) lines.add(Component.translatable("criticality.mimic.state.low").withStyle(ChatFormatting.YELLOW));
        boolean on = mark.status == MimicLive.ON;
        String way = does.equals("closed") ? "breaker_" : mark.symbol == Symbol.VALVE ? "valve_" : mark.symbol == Symbol.TANK ? "tank_" : "";
        if ((on || mark.status == MimicLive.OFF) && mark.total < 2 && !meter) lines.add(Component.translatable("criticality.mimic.state." + way + (on ? "on" : "off")).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        for (int i = 0; i + 1 < mark.lines.size(); i += 2) {
            // Said above already
            if (does.equals("closed") && mark.lines.get(i + 1).equals(on ? "CLOSED" : "OPEN")) continue;
            lines.add(Component.translatable(mark.lines.get(i)).append(": ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(mark.lines.get(i + 1)).withStyle(meter && i == mark.shown() ? ChatFormatting.GREEN : ChatFormatting.WHITE)));
        }
        if (meter && mark.lines.size() > 2) lines.add(Component.translatable("criticality.mimic.next_reading").withStyle(ChatFormatting.DARK_GRAY));
        if (mark.limited()) lines.add(Component.translatable("criticality.mimic.limit.from", Component.translatable(mark.limit), mark.least()).withStyle(ChatFormatting.DARK_GRAY));
        if (mark.quiet) lines.add(Component.translatable("criticality.mimic.quiet").withStyle(ChatFormatting.AQUA));
        if (mark.works) {
            lines.add(Component.translatable("criticality.mimic.work").withStyle(ChatFormatting.DARK_GRAY));
            lines.add(Component.translatable(mark.quiet ? "criticality.mimic.make_essential" : "criticality.mimic.make_quiet").withStyle(ChatFormatting.DARK_GRAY));
        }
        return lines;
    }

    // ── The Trace Pen ─────────────────────────────────────────────────────────

    /**
     * Draws on Mimic Boards. Right-click in the air to choose a colour and what to draw: a trace, a
     * symbol or a label. A trace goes from point to point, each click running on from the last;
     * clicking the same point again lets go of it. Sneak-right-click rubs out.
     */
    public static class PenItem extends Item {
        /** What the pen draws: a trace, or the symbol of this number plus one. */
        static final int TRACE = 0;
        /** Or it moves what is drawn already. */
        static final int MOVE = Symbol.values().length + 1;
        /** Or it works on single pieces of the traces. */
        static final int EDIT = MOVE + 1;

        public PenItem(Item.Properties properties) {
            super(properties);
        }

        private static CompoundTag data(ItemStack stack) {
            return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        }

        static int mode(ItemStack stack) {
            return Mth.clamp(data(stack).getInt("Mode"), 0, EDIT);
        }

        /** A dye's id; red to begin with. */
        static int colour(ItemStack stack) {
            CompoundTag tag = data(stack);
            return tag.contains("Colour") ? tag.getInt("Colour") & 15 : net.minecraft.world.item.DyeColor.RED.getId();
        }

        static void set(ItemStack stack, int mode, int colour) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                tag.putInt("Mode", Mth.clamp(mode, 0, EDIT));
                tag.putInt("Colour", colour & 15);
                tag.remove("Start");
                tag.remove("End");
            });
        }

        /** The point the next trace runs from, or the first corner of the part to move; null for none. */
        static Spot start(ItemStack stack) {
            return point(stack, "Start");
        }

        /** The other corner of the part to move, by which it is held; null until it is chosen. */
        static Spot end(ItemStack stack) {
            return point(stack, "End");
        }

        private static Spot point(ItemStack stack, String key) {
            CompoundTag tag = data(stack);
            return tag.contains(key) ? new Spot(BlockPos.of(tag.getLong(key)), tag.getInt(key + "X") & 7, tag.getInt(key + "Y") & 7) : null;
        }

        /** Whether the point the pen holds is on a face that looks the same way as this one, as it is not on the other face of a corner. */
        static boolean facing(ItemStack stack, BlockState state) {
            CompoundTag tag = data(stack);
            return !tag.contains("Face") || tag.getInt("Face") == turned(state);
        }

        /** Which way a surface is turned: the same for a wall of boards and the desks under it, different for the two faces of a corner. */
        private static int turned(BlockState state) {
            return state.getValue(BoardBlock.FACING).get2DDataValue();
        }

        /** The face the point held is on, as a board of its own; null if it is not known. */
        static BlockState held(BlockGetter level, ItemStack stack) {
            Spot start = start(stack);
            CompoundTag tag = data(stack);
            if (start == null || !tag.contains("Face")) return null;
            if (!(level.getBlockEntity(start.pos()) instanceof BoardBlockEntity be)) return null;
            for (BoardBlockEntity face : new BoardBlockEntity[]{be, be.side()})
                if (face != null && turned(face.getBlockState()) == tag.getInt("Face")) return plain(face.getBlockState());
            return null;
        }

        private static void setStart(ItemStack stack, Spot at, BlockState state) {
            setPoint(stack, "Start", at);
            if (at != null) CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("Face", turned(state)));
        }

        private static void setPoint(ItemStack stack, String key, Spot at) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                if (at == null) {
                    tag.remove(key);
                    if (key.equals("Start")) tag.remove("Face");
                    return;
                }
                tag.putLong(key, at.pos().asLong());
                tag.putInt(key + "X", at.x());
                tag.putInt(key + "Y", at.y());
            });
        }

        /** A symbol or label held on its own, to be put down on another wall: where from, where to, and whether it can go. */
        record Across(BoardBlockEntity from, Mark mark, BoardBlockEntity to, Spot at, boolean blocked, boolean traces) {}

        /**
         * The symbol or label held, put down at a point of another surface, round a corner or anywhere else:
         * null if none is held alone, the point is on its own surface, or a symbol is there to pick up instead.
         * It cannot take traces with it.
         */
        static Across across(Level level, ItemStack stack, BlockState state, Spot at, Found found) {
            Spot start = start(stack), end = end(stack);
            if (start == null || !start.equals(end) || found != null) return null;
            BlockState from = held(level, stack);
            if (from == null || facing(stack, state) && board(level, state, start.pos()) != null && between(state, start, at) != null) return null;
            BoardBlockEntity source = board(level, from, start.pos()), target = board(level, state, at.pos());
            Mark mark = source == null ? null : source.at(start.x(), start.y());
            if (mark == null || target == null) return null;
            MimicMove alone = MimicMove.plan(level, from, start, start, 0, 0);
            boolean traces = alone == null || alone.carries();
            boolean blocked = traces || outside(target, at.x(), at.y()) || target.at(at.x(), at.y()) != null
                    || target.taken((at.x() < N / 2 ? 0 : 1) | (at.y() < N / 2 ? 0 : 2));
            return new Across(source, mark, target, at, blocked, traces);
        }

        /** Picks up the symbol clicked, or the part between two corners, and puts it down at the next click. */
        private static InteractionResult move(Level level, BlockState state, BlockPos pos, Vec3 clicked, Spot at, ItemStack stack, Player player) {
            Spot start = start(stack), end = end(stack);
            Across across = across(level, stack, state, at, find(level, state, pos, clicked));
            if (across != null) {
                if (across.blocked()) {
                    player.displayClientMessage(Component.translatable(across.traces() ? "criticality.mimic.move_traces" : "criticality.mimic.move_blocked").withStyle(ChatFormatting.RED), true);
                    return InteractionResult.FAIL;
                }
                MimicUndo.touch(across.from());
                across.from().marks.remove(across.mark());
                MimicUndo.touch(across.to());
                across.to().marks.add(across.mark().at(at));
                across.from().sync();
                across.to().sync();
                sound(level, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, 1.1f);
                setStart(stack, null, null);
                setPoint(stack, "End", null);
                return InteractionResult.CONSUME;
            }
            if (start == null || !facing(stack, state) || board(level, state, start.pos()) == null || between(state, start, at) == null) {
                Found found = find(level, state, pos, clicked);
                Spot first = found == null ? at : new Spot(found.board.getBlockPos(), found.mark.x, found.mark.y);
                setStart(stack, first, state);
                setPoint(stack, "End", found == null ? null : first);
                sound(level, pos, found == null ? SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT : SoundEvents.ITEM_FRAME_REMOVE_ITEM, 1.4f);
                return InteractionResult.CONSUME;
            }
            if (end == null) {
                MimicMove part = MimicMove.plan(level, state, start, at, 0, 0);
                boolean nothing = part == null || part.empty();
                if (nothing) setStart(stack, null, null);
                else setPoint(stack, "End", at);
                if (nothing) player.displayClientMessage(Component.translatable("criticality.mimic.move_empty").withStyle(ChatFormatting.RED), true);
                sound(level, pos, nothing ? SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT : SoundEvents.ITEM_FRAME_REMOVE_ITEM, 1.1f);
                return InteractionResult.CONSUME;
            }
            int[] way = between(state, end, at);
            if (way != null && (way[0] != 0 || way[1] != 0)) {
                MimicMove part = MimicMove.plan(level, state, start, end, way[0], way[1]);
                if (part != null && !part.apply()) {
                    player.displayClientMessage(Component.translatable("criticality.mimic.move_blocked").withStyle(ChatFormatting.RED), true);
                    return InteractionResult.FAIL;
                }
                sound(level, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, 1.1f);
            }
            setStart(stack, null, null);
            setPoint(stack, "End", null);
            return InteractionResult.CONSUME;
        }

        /** Takes hold of the straight piece of trace clicked, and slides it to level with the next click. */
        private static InteractionResult slide(Level level, BlockState state, BlockPos pos, Vec3 clicked, Spot at, ItemStack stack, Player player) {
            Spot start = start(stack), end = end(stack);
            MimicEdit piece = start == null || end == null || !facing(stack, state) || board(level, state, start.pos()) == null ? null : MimicEdit.plan(level, state, start, end, at);
            if (piece == null) {
                Stretch near = nearest(level, state, pos, clicked);
                letGo(stack);
                if (near == null) {
                    player.displayClientMessage(Component.translatable("criticality.mimic.edit_empty").withStyle(ChatFormatting.RED), true);
                    return InteractionResult.CONSUME;
                }
                setStart(stack, near.from(), state);
                setPoint(stack, "End", near.to(state));
                sound(level, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, 1.4f);
                return InteractionResult.CONSUME;
            }
            if (piece.by() != 0) {
                if (!piece.apply()) {
                    player.displayClientMessage(Component.translatable("criticality.mimic.move_blocked").withStyle(ChatFormatting.RED), true);
                    return InteractionResult.FAIL;
                }
                sound(level, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, 1.1f);
            }
            letGo(stack);
            return InteractionResult.CONSUME;
        }

        /** Forgets the point or part the pen was at. */
        static void letGo(ItemStack stack) {
            setStart(stack, null, null);
            setPoint(stack, "End", null);
        }

        /** The machine the next symbol clicked or drawn will stand for, or null. */
        static BlockPos link(ItemStack stack) {
            CompoundTag tag = data(stack);
            return tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
        }

        /** All of them, for one that will stand for a bank. */
        static List<BlockPos> links(ItemStack stack) {
            BlockPos first = link(stack);
            if (first == null) return List.of();
            List<BlockPos> all = new ArrayList<>(List.of(first));
            for (long p : data(stack).getLongArray("More")) all.add(BlockPos.of(p));
            return all;
        }

        private static void setLinks(ItemStack stack, List<BlockPos> links) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                tag.remove("Link");
                tag.remove("More");
                if (!links.isEmpty()) tag.putLong("Link", links.getFirst().asLong());
                if (links.size() > 1) tag.putLongArray("More", links.stream().skip(1).mapToLong(BlockPos::asLong).toArray());
            });
        }

        /** Lets go of every machine held that is not among these. */
        static void keep(ItemStack stack, List<BlockPos> kept) {
            setLinks(stack, links(stack).stream().filter(kept::contains).toList());
        }

        /** Picks up a machine: another of the same kind joins those held, one held already is let go of, one of another kind takes their place. */
        private static InteractionResult link(UseOnContext context, Level level, BlockPos pos, Player player) {
            Component name = MimicLive.linkable(level, pos);
            if (name == null) return InteractionResult.PASS;
            if (!level.isClientSide()) {
                ItemStack stack = context.getItemInHand();
                List<BlockPos> held = links(stack);
                BlockPos one = CustomAnnunciator.canonical(level, pos);
                List<BlockPos> rest = held.stream().filter(p -> !CustomAnnunciator.canonical(level, p).equals(one)).toList();
                boolean off = rest.size() < held.size();
                if (!off && held.size() >= MimicBank.MOST && MimicBank.joins(level, held, pos)) {
                    player.displayClientMessage(Component.translatable("criticality.mimic.bank.full", MimicBank.MOST).withStyle(ChatFormatting.RED), true);
                    return InteractionResult.CONSUME;
                }
                List<BlockPos> now = off ? rest : MimicBank.with(level, held, List.of(pos));
                setLinks(stack, now);
                player.displayClientMessage((now.isEmpty() ? Component.translatable("criticality.mimic.pen_empty") : now.size() == 1 && !off
                        ? Component.translatable("criticality.mimic.pen_linked", name) : Component.translatable("criticality.mimic.pen_bank", now.size(), name))
                        .withStyle(now.isEmpty() ? ChatFormatting.GRAY : ChatFormatting.GREEN), true);
                level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.3f, off ? 0.9f : 1.6f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        @Override
        public boolean isFoil(ItemStack stack) {
            return link(stack) != null || super.isFoil(stack);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            List<BlockPos> links = links(stack);
            for (BlockPos link : links.subList(0, Math.min(links.size(), 8)))
                tooltip.add(Component.translatable("criticality.gauge.linked_at", link.getX(), link.getY(), link.getZ()).withStyle(ChatFormatting.GREEN));
            if (links.size() > 8) tooltip.add(Component.translatable("criticality.mimic.bank.more", links.size() - 8).withStyle(ChatFormatting.GREEN));
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level.isClientSide()) MimicPenScreen.open(hand, mode(stack), colour(stack), links(stack));
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            BlockState state = level.getBlockState(pos);
            Player player = context.getPlayer();
            if (player != null && state.getBlock() instanceof CustomAnnunciator.PanelBlock) {
                InteractionResult done = CustomAnnunciator.pen(level, pos, context.getClickLocation(), player, links(context.getItemInHand()));
                if (done == InteractionResult.CONSUME && link(context.getItemInHand()) != null) setLinks(context.getItemInHand(), List.of());
                return done;
            }
            if (player != null && player.isShiftKeyDown() && !(state.getBlock() instanceof BoardBlock)) return link(context, level, pos, player);
            if (state.getBlock() instanceof BoardBlock) state = faceAt(state, pos, context.getClickLocation(), context.getClickedFace());
            if (player == null || !(state.getBlock() instanceof BoardBlock) || context.getClickedFace() == front(state).getOpposite()
                    || !onFace(state, pos, context.getClickLocation())) return InteractionResult.PASS;
            if (!player.mayUseItemAt(pos, context.getClickedFace(), context.getItemInHand())) return InteractionResult.FAIL;
            ItemStack stack = context.getItemInHand();
            Spot at = inside(level, state, spot(state, pos, context.getClickLocation()));
            int mode = mode(stack);
            if (mode == Symbol.LABEL.ordinal() + 1 && !player.isShiftKeyDown()) {
                if (level.isClientSide()) {
                    Found found = find(level, state, pos, context.getClickLocation());
                    Spot on = found == null ? at : new Spot(found.board.getBlockPos(), found.mark.x, found.mark.y);
                    MimicPenScreen.write(on, front(state), found == null ? "" : found.mark.text);
                }
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            try (MimicUndo.Recording kept = MimicUndo.record(player)) {
                return change(context, level, state, pos, at, stack, player);
            }
        }

        private static InteractionResult change(UseOnContext context, Level level, BlockState state, BlockPos pos, Spot at, ItemStack stack, Player player) {
            int mode = mode(stack), colour = colour(stack);
            if (player.isShiftKeyDown()) {
                // With a part picked up, it only lets go of that
                boolean holds = (mode == MOVE || mode == EDIT) && start(stack) != null;
                letGo(stack);
                if (!holds && (mode == EDIT ? MimicEdit.rub(level, state, pos, context.getClickLocation(), player) : erase(level, state, pos, context.getClickLocation()))) sound(level, pos, SoundEvents.BRUSH_GENERIC, 1.3f);
                return InteractionResult.CONSUME;
            }
            List<BlockPos> links = links(stack);
            if (!links.isEmpty()) {
                Found found = find(level, state, pos, context.getClickLocation());
                if (found != null && found.mark.symbol != Symbol.LABEL) {
                    Mark mark = found.mark;
                    List<BlockPos> now = mark.symbol.single() ? links.subList(0, 1) : MimicBank.with(level, mark.all(), links);
                    setLinks(stack, List.of());
                    MimicUndo.touch(found.board);
                    found.board.link(mark, now);
                    if (now.size() > 1) player.displayClientMessage(Component.translatable("criticality.mimic.bank.linked", Component.translatable(mark.symbol.key()), now.size())
                            .withStyle(ChatFormatting.GREEN), true);
                    else player.displayClientMessage(Component.translatable(SignalNetwork.required() && found.mark.status == MimicLive.LOST
                            ? "criticality.mimic.linked_cable" : "criticality.mimic.linked", Component.translatable(found.mark.symbol.key()))
                            .withStyle(ChatFormatting.GREEN), true);
                    sound(level, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, 1.4f);
                    return InteractionResult.CONSUME;
                }
            }
            if (mode == MOVE) return move(level, state, pos, context.getClickLocation(), at, stack, player);
            if (mode == EDIT) return slide(level, state, pos, context.getClickLocation(), at, stack, player);
            if (mode != TRACE) {
                placeAll(level, state, at, Symbol.of(mode - 1), colour, "", links);
                if (!links.isEmpty()) setLinks(stack, List.of());
                sound(level, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, 1.1f);
                return InteractionResult.CONSUME;
            }
            Spot start = start(stack);
            // From the other wall of an inside corner, round the corner
            BlockState from = start == null || facing(stack, state) ? null : held(level, stack);
            Round round = from == null ? null : round(level, from, start, state, at);
            if (round != null) {
                draw(level, round.from(), round.first(), colour + 1);
                draw(level, state, round.then(), colour + 1);
                setStart(stack, at, state);
                sound(level, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1.3f);
                return InteractionResult.CONSUME;
            }
            // A start left on a board since broken, or on another wall, is a new start here
            if (start == null || !facing(stack, state) || board(level, state, start.pos()) == null || between(state, start, at) == null) {
                setStart(stack, at, state);
                sound(level, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1.6f);
                return InteractionResult.CONSUME;
            }
            if (start.equals(at)) {
                setStart(stack, null, null);
                return InteractionResult.CONSUME;
            }
            List<Stretch> route = route(level, state, start, at);
            if (route == null) {
                player.displayClientMessage(Component.translatable("criticality.mimic.gap").withStyle(ChatFormatting.RED), true);
                return InteractionResult.FAIL;
            }
            draw(level, state, route, colour + 1);
            setStart(stack, at, state);
            sound(level, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1.3f);
            return InteractionResult.CONSUME;
        }

        @Override
        public Component getName(ItemStack stack) {
            int mode = mode(stack);
            if (!data(stack).contains("Mode")) return super.getName(stack);
            Component what = Component.translatable(mode == TRACE ? "criticality.mimic.trace" : mode == MOVE ? "criticality.mimic.move" : mode == EDIT ? "criticality.mimic.edit" : Symbol.of(mode - 1).key());
            if (mode >= MOVE) return Component.translatable("criticality.mimic.pen_move", super.getName(stack), what);
            return Component.translatable("criticality.mimic.pen", super.getName(stack), what,
                    Component.translatable("color.minecraft." + net.minecraft.world.item.DyeColor.byId(colour(stack)).getName()));
        }

        @Override
        public boolean shouldCauseReequipAnimation(ItemStack old, ItemStack now, boolean slotChanged) {
            return slotChanged;
        }
    }
}
