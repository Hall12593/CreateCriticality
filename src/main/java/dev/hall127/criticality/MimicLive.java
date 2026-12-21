package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mimic Boards that show the plant as it runs. The server reads the machine each linked symbol
 * stands for; from that, each client works out which traces are live.
 *
 * <p>Every linked symbol whose machine runs feeds the traces that meet at it, breakers, contactors
 * and valves apart, which only let through, and meters, which change nothing. From there the light follows the trace, keeping to its colour,
 * until a symbol. It goes on past one whose machine runs in any colour, as steam becomes power, and
 * past one with no link in its own colour only: what such a machine does with it is not known. A
 * stopped machine, one below the limit the player set for it, a turbine without steam, a pump that moves nothing, an open breaker, a shut valve or a switch or lever set to nothing ends it.
 * A load, motor or gearbox with no link lights itself when a live trace reaches it.
 *
 * <p>A trace meets a symbol at its middle, by turning under its drawing, or by ending there or one step short of it.
 */
final class MimicLive {

    private MimicLive() {}

    /** How a symbol's machine is: none linked, linked but out of reach, stopped (or open), running (or closed), turning with nothing to move, running below the player's limit, a turbine without steam. */
    static final byte UNLINKED = 0, LOST = 1, OFF = 2, ON = 3, IDLE = 4, LOW = 5, COASTING = 6;

    /** Boards followed as one surface. */
    private static final int MOST_BOARDS = 1024;

    // ── What a symbol can stand for ──────────────────────────────────────────

    /** The name of what a symbol linked to this block would show, or null if it can show nothing of it. */
    static Component linkable(Level level, BlockPos pos) {
        Metered machine = Metered.at(level, pos);
        if (machine != null) return machine.meteredName();
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof ReactorComputerBlock || state.getBlock() instanceof ReactorControllerBlock
                || state.getBlock() instanceof SignalNetwork.DataPortBlock ? state.getBlock().getName() : null;
    }

    /** Reads a symbol's machines again; true if it shows differently. The lines are read less often than the rest. */
    static boolean read(MimicBoard.Mark mark, Level level, List<BlockPos> from, boolean lines) {
        // Linked one by one, they may be blocks of one machine: a tower grown together, or linked before towers were one
        if (lines && !mark.more.isEmpty()) {
            List<BlockPos> once = MimicBank.tidy(level, mark.all());
            if (once.size() <= mark.more.size()) mark.more = List.copyOf(once.subList(1, once.size()));
        }
        List<BlockPos> links = mark.all();
        List<MimicBank.Reading> bank = new ArrayList<>();
        for (BlockPos link : links) bank.add(one(level, from, link, lines, mark));
        // A bank runs while any of it does
        byte now = UNLINKED;
        int on = 0;
        for (byte status : new byte[]{LOST, OFF, LOW, COASTING, IDLE, ON}) for (MimicBank.Reading one : bank) if (one.status() == status) now = status;
        for (MimicBank.Reading one : bank) if (one.status() == ON) on++;
        boolean changed = now != mark.status || on != mark.on || links.size() != mark.total;
        mark.status = now;
        mark.on = on;
        mark.total = links.size();
        if (!lines && now >= OFF) return changed;
        List<MimicBank.Line> all = bank.size() == 1 ? bank.getFirst().lines() : MimicBank.combine(bank);
        List<String> read = new ArrayList<>(), down = new ArrayList<>();
        for (MimicBank.Line line : all) {
            read.add(line.key());
            read.add(line.value());
        }
        if (on > 0 && on < bank.size() && level instanceof net.minecraft.server.level.ServerLevel server)
            for (int i = 0; i < bank.size() && down.size() < 3; i++) if (bank.get(i).status() != ON) down.add(CustomAnnunciator.called(server, links.get(i)));
        changed |= !read.equals(mark.lines) || !down.equals(mark.down);
        mark.lines = read;
        mark.down = down;
        int shown = mark.symbol == MimicBoard.Symbol.METER ? mark.shown() / 2 : mark.symbol == MimicBoard.Symbol.TANK ? level(all) : -1;
        float part = mark.lines.isEmpty() || shown < 0 ? -1 : all.get(shown).fraction();
        int needle = part < 0 ? -1 : Math.round(Math.min(1f, part) * MimicBoard.Mark.DIAL);
        changed |= needle != mark.needle;
        mark.needle = needle;
        return changed;
    }

    /** Which of a tank's readings is how full it is; -1 for none. */
    private static int level(List<MimicBank.Line> lines) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).key().equals("criticality.meter.tank_level") || lines.get(i).key().equals("criticality.meter.tower_basin")) return i;
        return -1;
    }

    private static MimicBank.Reading one(Level level, List<BlockPos> from, BlockPos link, boolean lines, MimicBoard.Mark mark) {
        List<MimicBank.Line> read = new ArrayList<>();
        Metered machine = Metered.at(level, link);
        if (machine != null) {
            if (from.stream().noneMatch(p -> SignalNetwork.reachesAny(level, p, machine.signalPoints()))) return new MimicBank.Reading(LOST, read, 0);
            if (lines) for (Metered.Meter meter : machine.meters()) read.add(new MimicBank.Line(meter.key(), meter.value(), meter.fraction()));
            byte status = !machine.running() ? OFF : machine.moving() ? ON : machine instanceof TurbineBearingBlockEntity ? COASTING : IDLE;
            if (status == ON && mark.limited())
                for (Metered.Meter meter : machine.meters()) if (meter.key().equals(mark.limit) && below(mark, meter.value())) status = LOW;
            return new MimicBank.Reading(status, read, machine.weight());
        }
        if (!level.isLoaded(link)) return new MimicBank.Reading(LOST, read, 0);
        ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, link);
        if (reactor == null || !SignalNetwork.reaches(level, from, link)) return new MimicBank.Reading(LOST, read, 0);
        if (lines) for (ReactorReadings reading : new ReactorReadings[]{ReactorReadings.HEAT, ReactorReadings.BOILING, ReactorReadings.PRESSURE, ReactorReadings.WATER})
            read.add(new MimicBank.Line(reading.key(), reading.value(reactor).getString(), reading.fraction(reactor)));
        byte status = reactor.steamRate >= 1f ? ON : OFF;
        if (status == ON && mark.limited())
            for (ReactorReadings reading : ReactorReadings.values()) if (reading.key().equals(mark.limit) && below(mark, reading.value(reactor).getString())) status = LOW;
        return new MimicBank.Reading(status, read, 1);
    }

    /** Whether a reading falls short of the limit set on a symbol. One without a number never does. */
    private static boolean below(MimicBoard.Mark mark, String value) {
        return Math.abs(CustomAnnunciator.number(value)) < mark.least;
    }

    /** Tells the network what the board calls a symbol's machine, and reads whether it is a breaker that raises no alarm; true if it shows differently. */
    static boolean readAlarm(MimicBoard.Mark mark, net.minecraft.server.level.ServerLevel level, BlockState state, BlockPos board) {
        if (mark.link == null || mark.symbol == MimicBoard.Symbol.LABEL) return false;
        SignalNetwork net = SignalNetwork.of(level);
        String name = mark.text.isEmpty() ? under(level, state, new MimicBoard.Spot(board, mark.x, mark.y), mark.symbol) : mark.text;
        if (name != null) name(net, mark, level, name);
        if (!MotorSupply.AVAILABLE || !level.isLoaded(mark.link)) return false;
        BlockEntity be = level.getBlockEntity(mark.link);
        boolean breaker = GridMachines.breaker(be);
        // Another breaker put there later starts as essential
        if (!breaker) net.quiet(mark.link, false);
        boolean quiet = mark.quiet, works = mark.works;
        mark.quiet = breaker && net.quiet(mark.link);
        mark.works = GridMachines.isBreaker(be);
        return mark.quiet != quiet || mark.works != works;
    }

    /** Names a symbol's machine after it. Those of a bank are numbered, and keep the name a symbol of their own gave them. */
    private static void name(SignalNetwork net, MimicBoard.Mark mark, Level level, String name) {
        int rank = mark.symbol == MimicBoard.Symbol.METER ? SignalNetwork.METER : mark.total > 1 ? SignalNetwork.BANK : SignalNetwork.OWN;
        String told = mark.told == null ? name : mark.told;
        int i = 0;
        for (BlockPos link : mark.all()) {
            i++;
            if (!level.isLoaded(link)) continue;
            BlockPos at = CustomAnnunciator.canonical(level, link);
            String now = net.named(at);
            boolean ours = now == null || now.equals(told) || now.startsWith(told + " #");
            if (!ours && rank < SignalNetwork.OWN && rank <= net.rank(at)) continue;
            net.name(at, mark.total > 1 ? name + " #" + i : name, rank);
        }
        mark.told = name;
    }

    /** The first label straight below a symbol, for a breaker or transformer past what it feeds; null if there is none, or another of its kind comes first. */
    private static String under(Level level, BlockState state, MimicBoard.Spot from, MimicBoard.Symbol symbol) {
        int far = symbol == MimicBoard.Symbol.BREAKER || symbol == MimicBoard.Symbol.TRANSFORMER ? 12 : 5;
        for (int y = 1; y <= far; y++) {
            MimicBoard.Spot at = from.move(state, 0, y);
            MimicBoard.BoardBlockEntity be = MimicBoard.board(level, state, at.pos());
            MimicBoard.Mark mark = be == null ? null : be.at(at.x(), at.y());
            // What stands on the desk under a board is named for itself
            if (be == null || MimicBoard.plain(be.getBlockState()) != MimicBoard.plain(state) || mark != null && mark.symbol == symbol) return null;
            if (mark != null && mark.symbol == MimicBoard.Symbol.LABEL && !mark.text.isEmpty()) return mark.text;
        }
        return null;
    }

    /** Sets whether the breaker a symbol is linked to raises an alarm when open; null if it is not one, else what to tell the player. */
    static Component alarm(MimicBoard.Mark mark, Level level) {
        if (!MotorSupply.AVAILABLE || mark.link == null || !(level instanceof net.minecraft.server.level.ServerLevel server) || !level.isLoaded(mark.link)
                || !GridMachines.breaker(level.getBlockEntity(mark.link))) return null;
        if (mark.status == LOST) return Component.translatable("criticality.control.cut_off");
        SignalNetwork net = SignalNetwork.of(server);
        net.quiet(mark.link, !net.quiet(mark.link));
        return Component.translatable(net.quiet(mark.link) ? "criticality.mimic.now_quiet" : "criticality.mimic.now_essential");
    }

    /** Opens or closes the breaker a symbol is linked to; null if it is not one, else what to tell the player. */
    static Component work(MimicBoard.Mark mark, Level level) {
        if (!MotorSupply.AVAILABLE || mark.link == null || !level.isLoaded(mark.link)) return null;
        BlockEntity be = level.getBlockEntity(mark.link);
        if (be == null || !GridMachines.isBreaker(be)) return null;
        if (mark.status == LOST) return Component.translatable("criticality.control.cut_off");
        if (!GridMachines.work(be)) return Component.translatable("criticality.mimic.not_charged");
        return Component.translatable(GridMachines.openBreaker(be) ? "criticality.mimic.opened" : "criticality.mimic.closed");
    }

    // ── Which traces are live, on the client ─────────────────────────────────

    /** Goes up whenever anything on any board changes: what was worked out before is then out of date. */
    private static volatile int epoch;

    static void changed() {
        epoch++;
    }

    /** Differs whenever a board may have changed since. */
    static int epoch() {
        return epoch;
    }

    /** Brings a board's lit traces up to date, with the rest of its surface. */
    static void follow(MimicBoard.BoardBlockEntity board) {
        if (board.litAt == epoch || board.getLevel() == null) return;
        new Plant(board).follow();
    }

    /** How many points from a symbol's middle its drawing reaches. */
    static int reach(MimicBoard.Symbol symbol) {
        return (int) ((symbol.half + 1f) / 2f);
    }

    /** Whether a trace meets the symbol drawn over a point, by what of its colour leaves the point: any but one that only passes. */
    static boolean meets(boolean left, boolean right, boolean up, boolean down) {
        return (left || right || up || down) && (left != right || up != down);
    }

    /** Every surface of boards joined to one, round inside corners too, being followed. */
    private static final class Plant {
        private final Map<BlockState, Surface> surfaces = new java.util.LinkedHashMap<>();
        private final Map<MimicBoard.BoardBlockEntity, Surface> of = new java.util.IdentityHashMap<>();
        private final Deque<Arrival> open = new ArrayDeque<>();
        /** The points where a trace went round a corner already, with its colour. */
        private final java.util.Set<List<Object>> crossed = new java.util.HashSet<>();

        Plant(MimicBoard.BoardBlockEntity first) {
            MimicBoard.faces(first, MOST_BOARDS).forEach((face, state) -> {
                Surface surface = surfaces.computeIfAbsent(state, s -> new Surface(this, first.getLevel(), s));
                surface.boards.put(face.getBlockPos(), face);
                of.put(face, surface);
            });
        }

        void follow() {
            boolean live = false;
            for (Surface surface : surfaces.values())
                for (MimicBoard.BoardBlockEntity board : surface.boards.values()) {
                    Arrays.fill(board.lit, false);
                    board.litAt = epoch;
                    for (MimicBoard.Mark mark : board.marks) {
                        mark.fed = false;
                        if (mark.link == null) continue;
                        live = true;
                        if (mark.status == ON && !mark.symbol.gate() && mark.symbol != MimicBoard.Symbol.METER)
                            open.add(new Arrival(surface, new MimicBoard.Spot(board.getBlockPos(), mark.x, mark.y), 0));
                    }
                }
            for (Surface surface : surfaces.values())
                for (MimicBoard.BoardBlockEntity board : surface.boards.values()) {
                    board.live = live;
                    if (live) for (MimicBoard.Mark mark : board.marks)
                        if (mark.link == null && mark.symbol.source()) open.add(new Arrival(surface, new MimicBoard.Spot(board.getBlockPos(), mark.x, mark.y), 0));
                }
            while (!open.isEmpty()) {
                Arrival next = open.poll();
                next.on.spread(next);
            }
        }

        /** A trace that reaches the seam of a corner board goes on, in its colour, on the other face. */
        void round(MimicBoard.BoardBlockEntity face, MimicBoard.Spot at, int colour) {
            MimicBoard.Spot other = MimicBoard.across(face, at);
            Surface there = other == null ? null : of.get(face.twin());
            if (there != null && crossed.add(List.of(face, at, colour))) open.add(new Arrival(there, other, colour));
        }
    }

    private record Arrival(Surface on, MimicBoard.Spot at, int colour) {}

    /** One surface of boards being followed. */
    private static final class Surface {
        private final Plant plant;
        private final Level level;
        private final BlockState state;
        private final Map<BlockPos, MimicBoard.BoardBlockEntity> boards = new HashMap<>();
        private final Deque<Arrival> open;

        Surface(Plant plant, Level level, BlockState state) {
            this.plant = plant;
            this.level = level;
            this.state = state;
            open = plant.open;
        }

        /** Lights the traces that go on from a point reached along one of this colour (0: from a symbol, any colour). */
        private void spread(Arrival arrival) {
            MimicBoard.Spot at = arrival.at;
            MimicBoard.BoardBlockEntity board = boards.get(at.pos());
            if (board == null || switchedOff(board, at)) return;
            MimicBoard.Mark mark = board.at(at.x(), at.y());
            if ((mark == null || mark.symbol == MimicBoard.Symbol.LABEL) && arrival.colour != 0) {
                MimicBoard.Spot over = met(at, arrival.colour);
                if (over != null) {
                    // One that turns here goes on round the corner too
                    light(at, arrival.colour);
                    at = over;
                    board = boards.get(at.pos());
                    mark = board.at(at.x(), at.y());
                }
            }
            int colour = arrival.colour;
            if (mark != null && mark.symbol != MimicBoard.Symbol.LABEL) {
                if (mark.link == null) mark.fed = true;
                // A meter only looks on
                if (mark.symbol != MimicBoard.Symbol.METER) {
                    if (mark.status != UNLINKED && mark.status != ON) return;
                    if (mark.status == ON) colour = 0;
                }
                // Traces that stop or turn at its edge
                int reach = reach(mark.symbol);
                for (int x = -reach; x <= reach; x++)
                    for (int y = -reach; y <= reach; y++) {
                        MimicBoard.Spot end = at.move(state, x, y);
                        MimicBoard.BoardBlockEntity under = boards.get(end.pos());
                        if (!MimicBoard.joins(board, under) || x == 0 && y == 0 || under.at(end.x(), end.y()) instanceof MimicBoard.Mark other && other.symbol != MimicBoard.Symbol.LABEL
                                || switchedOff(under, end)) continue;
                        for (int c : colours(end)) if ((colour == 0 || colour == c) && at.equals(met(end, c))) light(end, c);
                    }
            }
            light(at, colour);
        }

        /** Lights the traces at a point that are of this colour, and goes on to their other ends. */
        private void light(MimicBoard.Spot at, int colour) {
            for (MimicBoard.Stretch s : MimicBoard.around(state, at)) {
                MimicBoard.BoardBlockEntity on = boards.get(s.from().pos());
                MimicBoard.Spot to = s.to(state);
                if (!MimicBoard.joins(on, boards.get(to.pos()))) continue;
                int i = MimicBoard.index(s);
                if (on.traces[i] == 0 || on.lit[i] || colour != 0 && on.traces[i] != colour) continue;
                on.lit[i] = true;
                open.add(new Arrival(this, s.from().equals(at) ? to : s.from(), on.traces[i]));
            }
            MimicBoard.BoardBlockEntity here = boards.get(at.pos());
            if (here != null && here.twin() != null) plant.round(here, at, colour);
        }

        /** The colours of the traces that go left, right, up and down from a point; 0 for none. */
        private int[] colours(MimicBoard.Spot at) {
            return new int[]{trace(new MimicBoard.Stretch(at.move(state, -1, 0), false)), trace(new MimicBoard.Stretch(at, false)),
                    trace(new MimicBoard.Stretch(at.move(state, 0, -1), true)), trace(new MimicBoard.Stretch(at, true))};
        }

        private int trace(MimicBoard.Stretch s) {
            MimicBoard.BoardBlockEntity on = boards.get(s.from().pos());
            return !MimicBoard.joins(on, boards.get(s.to(state).pos())) ? 0 : on.traces[MimicBoard.index(s)];
        }

        /** The middle of the symbol that a trace of this colour meets at a point, or null. */
        private MimicBoard.Spot met(MimicBoard.Spot at, int colour) {
            if (colour == 0) return null;
            int[] c = colours(at);
            boolean left = c[0] == colour, right = c[1] == colour, up = c[2] == colour, down = c[3] == colour;
            if (!meets(left, right, up, down)) return null;
            MimicBoard.Spot best = null;
            float half = 0;
            int far = 0;
            int nearest = Integer.MAX_VALUE;
            for (int x = -3; x <= 3; x++)
                for (int y = -3; y <= 3; y++) {
                    MimicBoard.Spot middle = at.move(state, x, y);
                    MimicBoard.BoardBlockEntity board = boards.get(middle.pos());
                    MimicBoard.Mark mark = board == null ? null : board.at(middle.x(), middle.y());
                    if (mark == null || mark.symbol == MimicBoard.Symbol.LABEL || !MimicBoard.joins(boards.get(at.pos()), board) || Math.max(Math.abs(x), Math.abs(y)) > reach(mark.symbol) || x * x + y * y >= nearest) continue;
                    nearest = x * x + y * y;
                    best = middle;
                    half = mark.symbol.half;
                    far = Math.max(Math.abs(x), Math.abs(y));
                }
            // One that turns beside the drawing only goes round it
            return (left || right) && (up || down) && 2 * far > half ? null : best;
        }

        /** Whether the point is under a switch or speed lever that is set to nothing. */
        private static boolean switchedOff(MimicBoard.BoardBlockEntity board, MimicBoard.Spot at) {
            PanelControls.Slot slot = board.controls.slots[(at.x() >= MimicBoard.N / 2 ? 1 : 0) + (at.y() >= MimicBoard.N / 2 ? 2 : 0)];
            return slot != null && slot.position == 0 && (slot.kind == PanelControls.Kind.SWITCH || slot.kind == PanelControls.Kind.SPEED_LEVER);
        }
    }
}
