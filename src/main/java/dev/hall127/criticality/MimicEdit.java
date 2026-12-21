package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Trace Pen's finer work: one straight piece of a trace slid sideways, and traces rubbed out a
 * step at a time.
 *
 * <p>A piece runs on to where its trace turns, ends or comes to a symbol, past the branches that
 * leave it. Those get longer or shorter with it. From a symbol the trace sets out as before and
 * steps aside just past the drawing. Where the piece would lie on another trace, hit a symbol, cut
 * one off or leave the board, it is blocked. Slid past the symbol a branch ends at, it comes to that
 * symbol from the other side, if nothing of its trace is there yet. Worked out the same way for the preview and the server.
 */
final class MimicEdit {

    /** Longest piece, and the furthest it slides at once, in points. */
    private static final int MOST = 32 * MimicBoard.N;

    private final Level level;
    private final BlockState state;
    private final MimicBoard.Spot origin;
    private final boolean down;
    private final int colour;
    private final Map<BlockPos, MimicBoard.BoardBlockEntity> boards = new HashMap<>();
    /** Each stretch that changes, with its new colour or 0 for none. */
    private final Map<MimicBoard.Stretch, Integer> changes = new LinkedHashMap<>();
    /** Where the piece begins and ends, and the part of it that slides, in points along it; and how far it slides. */
    private int lo, hi = 1, first, last, by;
    /** It cannot go there. */
    boolean blocked;

    /** The symbol drawn over a point, and how far off its middle that is. */
    private record Near(MimicBoard.Spot middle, MimicBoard.Symbol symbol, int far) {
        boolean covers() {
            return 2 * far <= symbol.half;
        }
    }

    /** Plans a slide of the piece that has the stretch between these points, to level with another; null if there is no trace. */
    static MimicEdit plan(Level level, BlockState state, MimicBoard.Spot a, MimicBoard.Spot b, MimicBoard.Spot to) {
        int[] step = MimicBoard.between(state, a, b), way = MimicBoard.between(state, a, to);
        if (step == null || way == null || step[0] + step[1] != 1 || step[0] * step[1] != 0) return null;
        MimicEdit edit = new MimicEdit(level, state, a, step[1] == 1);
        if (edit.colour == 0) return null;
        edit.by = step[1] == 1 ? way[0] : way[1];
        edit.work();
        return edit;
    }

    private MimicEdit(Level level, BlockState state, MimicBoard.Spot origin, boolean down) {
        this.level = level;
        this.state = state;
        this.origin = origin;
        this.down = down;
        colour = get(along(0, 0));
    }

    // ── The drawing around the piece ─────────────────────────────────────────

    /** A point so far along the piece and so far beside it. */
    private MimicBoard.Spot at(int i, int j) {
        return down ? origin.move(state, j, i) : origin.move(state, i, j);
    }

    private MimicBoard.Stretch along(int i, int j) {
        return new MimicBoard.Stretch(at(i, j), down);
    }

    /** The stretch beside the piece from this point on to the next, on either side. */
    private MimicBoard.Stretch across(int i, int j, int side) {
        return new MimicBoard.Stretch(at(i, side > 0 ? j : j - 1), !down);
    }

    private MimicBoard.BoardBlockEntity board(BlockPos pos) {
        if (boards.containsKey(pos)) return boards.get(pos);
        boolean here = level.isLoaded(pos) && MimicBoard.between(state, origin, new MimicBoard.Spot(pos, 0, 0)) != null;
        MimicBoard.BoardBlockEntity board = here ? MimicBoard.board(level, state, pos) : null;
        boards.put(pos, board);
        return board;
    }

    private boolean on(MimicBoard.Stretch s) {
        MimicBoard.Spot to = s.to(state);
        MimicBoard.BoardBlockEntity one = board(s.from().pos()), two = board(to.pos());
        return MimicBoard.joins(one, two) && !MimicBoard.outside(one, s.from().x(), s.from().y()) && !MimicBoard.outside(two, to.x(), to.y());
    }

    private int get(MimicBoard.Stretch s) {
        return on(s) ? board(s.from().pos()).traces[MimicBoard.index(s)] : 0;
    }

    private boolean ours(MimicBoard.Stretch s) {
        return get(s) == colour;
    }

    /** Whether our trace comes to a point already. */
    private boolean had(MimicBoard.Spot p) {
        for (MimicBoard.Stretch s : MimicBoard.around(state, p)) if (ours(s)) return true;
        return false;
    }

    private Near over(MimicBoard.Spot p) {
        Near best = null;
        int nearest = Integer.MAX_VALUE;
        for (int r = -1; r <= 1; r++)
            for (int c = -1; c <= 1; c++) {
                MimicBoard.BoardBlockEntity board = board(p.move(state, c * MimicBoard.N, r * MimicBoard.N).pos());
                if (!MimicBoard.joins(board(p.pos()), board)) continue;
                for (MimicBoard.Mark mark : board.marks) {
                    if (mark.symbol == MimicBoard.Symbol.LABEL) continue;
                    int x = c * MimicBoard.N + mark.x - p.x(), y = r * MimicBoard.N + mark.y - p.y(), far = Math.max(Math.abs(x), Math.abs(y));
                    if (far > MimicLive.reach(mark.symbol) || x * x + y * y >= nearest) continue;
                    nearest = x * x + y * y;
                    best = new Near(new MimicBoard.Spot(board.getBlockPos(), mark.x, mark.y), mark.symbol, far);
                }
            }
        return best;
    }

    private boolean middle(int i, int j) {
        MimicBoard.Spot p = at(i, j);
        MimicBoard.BoardBlockEntity board = board(p.pos());
        MimicBoard.Mark mark = board == null ? null : board.at(p.x(), p.y());
        return mark != null && mark.symbol != MimicBoard.Symbol.LABEL;
    }

    // ── The slide ────────────────────────────────────────────────────────────

    private void work() {
        while (hi - lo < MOST && !middle(lo, 0) && ours(along(lo - 1, 0))) lo--;
        while (hi - lo < MOST && !middle(hi, 0) && ours(along(hi, 0))) hi++;
        first = clear(lo, 1);
        last = clear(hi, -1);
        if (by == 0) return;
        if (Math.abs(by) > MOST || hi - lo >= MOST || first >= last) {
            blocked = true;
            return;
        }
        int side = Integer.signum(by);
        for (int i = first; i < last; i++) changes.put(along(i, 0), 0);
        for (int i = first; i <= last; i++) {
            boolean toward = ours(across(i, 0, side)), away = ours(across(i, 0, -side));
            // A symbol the trace branches under would lose it
            if (i > first && i < last && toward != away && over(at(i, 0)) instanceof Near near && near.covers()) blocked = true;
            if (away || i == first && first > lo || i == last && last < hi) fill(i, 0, side);
            else if (toward) shorten(i, side);
        }
        for (int i = first; i < last; i++) {
            if (get(along(i, by)) != 0) blocked = true;
            draw(along(i, by));
        }
    }

    /** Where the piece can step aside: its end, or if that is joined to a symbol, the first point past the drawing. */
    private int clear(int end, int step) {
        if (!(over(at(end, 0)) instanceof Near near)) return end;
        if (near.far > 0 && !near.covers() && (ours(across(end, 0, 1)) || ours(across(end, 0, -1)))) return end;
        int i = end;
        while (i >= lo && i <= hi) {
            int[] way = MimicBoard.between(state, near.middle, at(i, 0));
            if (way == null || Math.max(Math.abs(way[0]), Math.abs(way[1])) > MimicLive.reach(near.symbol)) break;
            i += step;
        }
        return i;
    }

    /** Draws the trace beside the piece from so far out to where the piece goes. */
    private void fill(int i, int from, int side) {
        for (int k = from; k < Math.abs(by); k++) {
            MimicBoard.Stretch s = across(i, side * k, side);
            if (ours(s)) continue;
            if (get(s) != 0) blocked = true;
            draw(s);
        }
    }

    /** Takes in a branch the piece slides along, as far as it goes straight on with nothing joined to it. */
    private void shorten(int i, int side) {
        int k = 0;
        while (k < Math.abs(by)) {
            changes.put(across(i, side * k, side), 0);
            k++;
            boolean branch = ours(along(i - 1, side * k)) || ours(along(i, side * k)), ends = !ours(across(i, side * k, side));
            if (!middle(i, side * k) && !branch && !ends) continue;
            // What else meets a symbol at its middle is joined to it all the same
            if (ends && (!branch || middle(i, side * k)) && round(i, side * k, side)) return;
            // The trace has to come to its symbol as it did, with a step left at least
            if (over(at(i, side * k)) instanceof Near near && (near.far == 0 || near.covers() || !branch)) blocked = true;
            fill(i, k, side);
            return;
        }
    }

    /** Where the piece goes past the symbol a branch ends at: draws the branch anew from the symbol's other side. */
    private boolean round(int i, int j, int side) {
        if (!(over(at(i, j)) instanceof Near near)) return false;
        int[] way = MimicBoard.between(state, at(i, j), near.middle);
        int ahead = way == null ? -1 : side * (down ? way[0] : way[1]), out = side * j + ahead + MimicLive.reach(near.symbol);
        if (ahead < 0 || out >= Math.abs(by)) return false;
        for (int k = side * j + ahead + 1; k < Math.abs(by); k++) if (had(at(i, side * k))) blocked = true;
        fill(i, out, side);
        return true;
    }

    private void draw(MimicBoard.Stretch s) {
        if (!on(s)) {
            blocked = true;
            return;
        }
        changes.put(s, colour);
        for (MimicBoard.Spot p : new MimicBoard.Spot[]{s.from(), s.to(state)})
            if (!had(p) && over(p) instanceof Near near && near.covers()) blocked = true;
    }

    /** How far it slides, in points; 0 for not at all. */
    int by() {
        return by;
    }

    /** The ends of the piece as it lies now, or of the part that slides where it would lie. */
    MimicBoard.Spot[] ends(boolean there) {
        return there ? new MimicBoard.Spot[]{at(first, by), at(last, by)} : new MimicBoard.Spot[]{at(lo, 0), at(hi, 0)};
    }

    /** Every trace there would be anew, with its colour. */
    Map<MimicBoard.Stretch, Integer> drawn() {
        Map<MimicBoard.Stretch, Integer> all = new LinkedHashMap<>(changes);
        all.values().removeIf(c -> c == 0);
        all.keySet().removeIf(s -> !on(s));
        return all;
    }

    /** Makes the change on the server; false if it is blocked. */
    boolean apply() {
        if (blocked) return false;
        Set<MimicBoard.BoardBlockEntity> touched = new HashSet<>();
        changes.forEach((s, c) -> {
            MimicBoard.BoardBlockEntity board = board(s.from().pos());
            if (board == null) return;
            MimicUndo.touch(board);
            board.traces[MimicBoard.index(s)] = (byte) (int) c;
            touched.add(board);
        });
        touched.forEach(MimicBoard.BoardBlockEntity::sync);
        return true;
    }

    // ── Rubbing out ──────────────────────────────────────────────────────────

    /** Where a player's pen last rubbed, in pixels on that block, and the colour it takes off; 0 for none yet. */
    private record Stroke(ResourceKey<Level> level, BlockState state, BlockPos pos, float x, float y, int colour, long time) {}

    private static final Map<UUID, Stroke> STROKES = new HashMap<>();
    /** Ticks between two clicks of a button held down, with some to spare; and the furthest a pen goes in them, in points. */
    private static final int HELD = 6, SWEEP = 6 * MimicBoard.N;

    static void forget(UUID player) {
        STROKES.remove(player);
    }

    /**
     * Rubs out the step of trace clicked. With the button held down the pen goes on from there: every
     * step of the same colour that it passes over the middle of goes too. True if any did.
     */
    static boolean rub(Level level, BlockState state, BlockPos pos, Vec3 clicked, Player player) {
        float[] p = MimicBoard.pixels(state, pos, clicked);
        long time = level.getGameTime();
        Stroke from = STROKES.get(player.getUUID());
        int[] way = from == null || from.level != level.dimension() || !MimicBoard.kin(from.state, state) || time < from.time || time - from.time > HELD ? null
                : MimicBoard.between(state, new MimicBoard.Spot(from.pos, 0, 0), new MimicBoard.Spot(pos, 0, 0));
        boolean goesOn = way != null && Math.max(Math.abs(way[0]), Math.abs(way[1])) <= SWEEP;
        MimicUndo.stroke(goesOn);
        int colour = goesOn ? from.colour : 0;
        Set<MimicBoard.Stretch> gone = new LinkedHashSet<>();
        if (goesOn) {
            MimicBoard.Spot corner = new MimicBoard.Spot(from.pos, 0, 0);
            float dx = p[0] + 2 * way[0] - from.x, dy = p[1] + 2 * way[1] - from.y;
            int steps = Math.max(1, Mth.ceil(Mth.sqrt(dx * dx + dy * dy) * 2));
            for (int i = 0; i <= steps; i++) {
                MimicBoard.Stretch s = under(state, corner, (from.x + dx * i / steps - 1) / 2, (from.y + dy * i / steps - 1) / 2);
                int c = s == null ? 0 : MimicBoard.trace(level, state, s);
                if (c == 0 || colour != 0 && c != colour) continue;
                colour = c;
                gone.add(s);
            }
        } else if (MimicBoard.nearest(level, state, pos, clicked) instanceof MimicBoard.Stretch s) {
            colour = MimicBoard.trace(level, state, s);
            gone.add(s);
        }
        STROKES.put(player.getUUID(), new Stroke(level.dimension(), state, pos.immutable(), p[0], p[1], colour, time));
        if (!gone.isEmpty()) MimicBoard.draw(level, state, java.util.List.copyOf(gone), 0);
        return !gone.isEmpty();
    }

    /** The stretch whose middle half lies under a place, given in points from a corner; null for none. */
    private static MimicBoard.Stretch under(BlockState state, MimicBoard.Spot corner, float x, float y) {
        float offRow = Math.abs(y - Math.round(y)), offColumn = Math.abs(x - Math.round(x)), right = x - Mth.floor(x), down = y - Mth.floor(y);
        boolean level = offRow <= 0.45f && right >= 0.25f && right <= 0.75f, upright = offColumn <= 0.45f && down >= 0.25f && down <= 0.75f;
        if (!level && !upright) return null;
        if (level && (!upright || offRow <= offColumn)) return new MimicBoard.Stretch(corner.move(state, Mth.floor(x), Math.round(y)), false);
        return new MimicBoard.Stretch(corner.move(state, Math.round(x), Mth.floor(y)), true);
    }
}
