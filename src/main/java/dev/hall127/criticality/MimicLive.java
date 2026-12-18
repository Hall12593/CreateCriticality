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
 * <p>Every linked symbol whose machine runs feeds the traces that meet at it, breakers and valves
 * apart, which only let through. From there the light follows the trace, keeping to its colour,
 * until a symbol. It goes on past one whose machine runs in any colour, as steam becomes power, and
 * past one with no link in its own colour only: what such a machine does with it is not known. A
 * stopped machine, an open breaker, a shut valve or a switch or lever set to nothing ends it.
 */
final class MimicLive {

    private MimicLive() {}

    /** How a symbol's machine is: none linked, linked but out of reach, stopped (or open), running (or closed). */
    static final byte UNLINKED = 0, LOST = 1, OFF = 2, ON = 3;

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

    /** Reads a symbol's machine again; true if it shows differently. The lines are read less often than the rest. */
    static boolean read(MimicBoard.Mark mark, Level level, List<BlockPos> from, boolean lines) {
        byte now = UNLINKED;
        List<String> read = new ArrayList<>();
        if (mark.link != null) {
            now = LOST;
            Metered machine = Metered.at(level, mark.link);
            if (machine != null) {
                if (from.stream().anyMatch(p -> SignalNetwork.reachesAny(level, p, machine.signalPoints()))) {
                    now = machine.running() ? ON : OFF;
                    if (lines) for (Metered.Meter meter : machine.meters()) {
                        read.add(meter.key());
                        read.add(meter.value());
                    }
                }
            } else if (level.isLoaded(mark.link)) {
                ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, mark.link);
                if (reactor != null && SignalNetwork.reaches(level, from, mark.link)) {
                    now = reactor.steamRate >= 1f ? ON : OFF;
                    if (lines) for (ReactorReadings reading : new ReactorReadings[]{ReactorReadings.HEAT, ReactorReadings.BOILING, ReactorReadings.PRESSURE, ReactorReadings.WATER}) {
                        read.add(reading.key());
                        read.add(reading.value(reactor).getString());
                    }
                }
            }
        }
        boolean changed = now != mark.status;
        mark.status = now;
        if ((lines || now < OFF) && !read.equals(mark.lines)) {
            mark.lines = read;
            changed = true;
        }
        return changed;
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

    /** Brings a board's lit traces up to date, with the rest of its surface. */
    static void follow(MimicBoard.BoardBlockEntity board) {
        if (board.litAt == epoch || board.getLevel() == null) return;
        new Surface(board).follow();
    }

    /** One surface of boards being followed. */
    private static final class Surface {
        private final Level level;
        private final BlockState state;
        private final Map<BlockPos, MimicBoard.BoardBlockEntity> boards = new HashMap<>();
        private final Deque<Arrival> open = new ArrayDeque<>();

        private record Arrival(MimicBoard.Spot at, int colour) {}

        Surface(MimicBoard.BoardBlockEntity first) {
            level = first.getLevel();
            state = first.getBlockState();
            BlockPos right = HeatDisplay.step(state, false), down = HeatDisplay.step(state, true);
            Deque<BlockPos> next = new ArrayDeque<>(List.of(first.getBlockPos()));
            boards.put(first.getBlockPos(), first);
            while (!next.isEmpty()) {
                BlockPos at = next.poll();
                for (BlockPos p : new BlockPos[]{at.offset(right), at.subtract(right), at.offset(down), at.subtract(down)})
                    if (boards.size() < MOST_BOARDS && !boards.containsKey(p) && MimicBoard.board(level, state, p) instanceof MimicBoard.BoardBlockEntity be) {
                        boards.put(p, be);
                        next.add(p);
                    }
            }
        }

        void follow() {
            boolean live = false;
            for (MimicBoard.BoardBlockEntity board : boards.values()) {
                Arrays.fill(board.lit, false);
                board.litAt = epoch;
                for (MimicBoard.Mark mark : board.marks) {
                    if (mark.link == null) continue;
                    live = true;
                    if (mark.status == ON && mark.symbol != MimicBoard.Symbol.BREAKER && mark.symbol != MimicBoard.Symbol.VALVE)
                        open.add(new Arrival(new MimicBoard.Spot(board.getBlockPos(), mark.x, mark.y), 0));
                }
            }
            for (MimicBoard.BoardBlockEntity board : boards.values()) board.live = live;
            while (!open.isEmpty()) spread(open.poll());
        }

        /** Lights the traces that go on from a point reached along one of this colour (0: from a symbol, any colour). */
        private void spread(Arrival arrival) {
            MimicBoard.Spot at = arrival.at;
            MimicBoard.BoardBlockEntity board = boards.get(at.pos());
            if (board == null || switchedOff(board, at)) return;
            MimicBoard.Mark mark = board.at(at.x(), at.y());
            int colour = arrival.colour;
            if (mark != null && mark.symbol != MimicBoard.Symbol.LABEL) {
                if (mark.status == OFF || mark.status == LOST) return;
                if (mark.status == ON) colour = 0;
            }
            for (MimicBoard.Stretch s : MimicBoard.around(state, at)) {
                MimicBoard.BoardBlockEntity on = boards.get(s.from().pos());
                MimicBoard.Spot to = s.to(state);
                if (on == null || !boards.containsKey(to.pos())) continue;
                int i = MimicBoard.index(s);
                if (on.traces[i] == 0 || on.lit[i] || colour != 0 && on.traces[i] != colour) continue;
                on.lit[i] = true;
                open.add(new Arrival(s.from().equals(at) ? to : s.from(), on.traces[i]));
            }
        }

        /** Whether the point is under a switch or speed lever that is set to nothing. */
        private static boolean switchedOff(MimicBoard.BoardBlockEntity board, MimicBoard.Spot at) {
            PanelControls.Slot slot = board.controls.slots[(at.x() >= MimicBoard.N / 2 ? 1 : 0) + (at.y() >= MimicBoard.N / 2 ? 2 : 0)];
            return slot != null && slot.position == 0 && (slot.kind == PanelControls.Kind.SWITCH || slot.kind == PanelControls.Kind.SPEED_LEVER);
        }
    }
}
