package dev.hall127.criticality;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Moves a part of what is drawn on a Mimic Board: the symbols, labels and traces within a
 * rectangle. Traces that lead out of it stay joined. Each is followed straight on to where it
 * turns, branches or ends, and drawn again from where it starts now: a branch slides along the
 * trace it leaves, and one that ends at a symbol gets a step halfway.
 *
 * <p>Nothing is ever drawn over. Where a move would hit a symbol or a trace of another colour, or
 * run off the board, it is blocked. Worked out the same way for the pen's preview and the move itself.
 */
final class MimicMove {

    /** The longest side of a part, and the furthest it goes at once, in points. */
    static final int MOST = 32 * MimicBoard.N;

    /** A point, counted from the first corner of the part. */
    private record Point(int x, int y) {
        Point go(int dx, int dy) {
            return new Point(x + dx, y + dy);
        }
    }

    /** The stretch from a point to the next one right or down. */
    private record Line(Point from, boolean down) {
        Point to() {
            return down ? from.go(0, 1) : from.go(1, 0);
        }

        static Line between(Point a, Point b) {
            return a.x > b.x || a.y > b.y ? new Line(b, a.x == b.x) : new Line(a, a.x == b.x);
        }
    }

    /** A trace that leads out of the part: where it starts in there, where it was followed to, and how that end is. */
    private record Lead(Point in, Point out, boolean down, int colour, boolean joint) {}

    private final Level level;
    private final BlockState state;
    private final MimicBoard.Spot origin;
    private final int x0, y0, x1, y1, dx, dy;
    /** The boards looked at so far, by how many blocks right and down of the first corner's; null where there is none. */
    private final Long2ObjectOpenHashMap<MimicBoard.BoardBlockEntity> boards = new Long2ObjectOpenHashMap<>();
    /** Where a trace of some colour meets the edge of a symbol. */
    private record Edge(Point at, int colour) {}

    /** Traces that go along although they meet their symbol outside the rectangle, and those in it that stay with one outside. */
    private final Set<Edge> along = new HashSet<>(), stay = new HashSet<>();

    /** Each stretch that changes, with its new colour or 0 for none; and the symbols moved, with where to. */
    private final Map<Line, Integer> lines = new LinkedHashMap<>();
    private final Map<Point, MimicBoard.Mark> marks = new LinkedHashMap<>();
    /** It cannot go there. */
    boolean blocked;

    /** Plans a move of what lies between two corners by so many points right and down; null if the corners share no surface. */
    static MimicMove plan(Level level, BlockState state, MimicBoard.Spot a, MimicBoard.Spot b, int dx, int dy) {
        int[] way = MimicBoard.between(state, a, b);
        if (way == null || Math.abs(way[0]) > MOST || Math.abs(way[1]) > MOST) return null;
        MimicMove move = new MimicMove(level, state, a, way, dx, dy);
        if (Math.abs(dx) > MOST || Math.abs(dy) > MOST) move.blocked = true;
        else move.work();
        return move;
    }

    private MimicMove(Level level, BlockState state, MimicBoard.Spot origin, int[] way, int dx, int dy) {
        this.level = level;
        this.state = state;
        this.origin = origin;
        x0 = Math.min(0, way[0]);
        x1 = Math.max(0, way[0]);
        y0 = Math.min(0, way[1]);
        y1 = Math.max(0, way[1]);
        this.dx = dx;
        this.dy = dy;
    }

    // ── The drawing, with the changes so far ─────────────────────────────────

    private MimicBoard.Spot spot(Point p) {
        return origin.move(state, p.x, p.y);
    }

    /** The board under a point, or null off the surface. */
    private MimicBoard.BoardBlockEntity board(Point p) {
        return block(Math.floorDiv(origin.x() + p.x, MimicBoard.N), Math.floorDiv(origin.y() + p.y, MimicBoard.N));
    }

    private MimicBoard.BoardBlockEntity block(int right, int down) {
        long key = (long) right << 32 | down & 0xFFFFFFFFL;
        MimicBoard.BoardBlockEntity board = boards.get(key);
        if (board == null && !boards.containsKey(key)) {
            BlockPos at = new MimicBoard.Spot(origin.pos(), 0, 0).move(state, right * MimicBoard.N, down * MimicBoard.N).pos();
            boards.put(key, board = level.isLoaded(at) ? MimicBoard.board(level, state, at) : null);
        }
        return board;
    }

    private int get(Line line) {
        Integer now = lines.get(line);
        return now != null ? now : before(line);
    }

    /** What a line was before the move. */
    private int before(Line line) {
        MimicBoard.BoardBlockEntity board = board(line.from);
        if (!MimicBoard.joins(board, board(line.to())) || outside(line.from) || outside(line.to())) return 0;
        return board.traces[(Math.floorMod(origin.y() + line.from.y, MimicBoard.N) * MimicBoard.N + Math.floorMod(origin.x() + line.from.x, MimicBoard.N)) * 2
                + (line.down ? 1 : 0)];
    }

    /** Whether a point is past the slant of a corner desk, off its face. */
    private boolean outside(Point p) {
        return MimicBoard.outside(board(p), Math.floorMod(origin.x() + p.x, MimicBoard.N), Math.floorMod(origin.y() + p.y, MimicBoard.N));
    }

    /** Whether a gauge, control or panel set into the board hides a point. */
    private boolean underPart(Point p) {
        MimicBoard.BoardBlockEntity board = board(p);
        int x = Math.floorMod(origin.x() + p.x, MimicBoard.N), y = Math.floorMod(origin.y() + p.y, MimicBoard.N);
        return board != null && board.taken((x < MimicBoard.N / 2 ? 0 : 1) | (y < MimicBoard.N / 2 ? 0 : 2));
    }

    private MimicBoard.Mark mark(Point p) {
        MimicBoard.BoardBlockEntity board = board(p);
        return board == null || board.marks.isEmpty() ? null
                : board.at(Math.floorMod(origin.x() + p.x, MimicBoard.N), Math.floorMod(origin.y() + p.y, MimicBoard.N));
    }

    private boolean symbol(Point p) {
        MimicBoard.Mark mark = mark(p);
        return mark != null && mark.symbol != MimicBoard.Symbol.LABEL;
    }

    /** The traces that meet at a point. */
    private List<Line> around(Point p) {
        List<Line> all = new ArrayList<>(4);
        for (Line line : new Line[]{new Line(p, false), new Line(p, true), new Line(p.go(-1, 0), false), new Line(p.go(0, -1), true)})
            if (get(line) != 0) all.add(line);
        return all;
    }

    /** Whether a symbol stands at a point after the move. */
    private boolean stands(Point p) {
        MimicBoard.Mark moved = marks.get(p);
        return moved != null ? moved.symbol != MimicBoard.Symbol.LABEL : symbol(p) && !inside(p);
    }

    /** The middles of the symbols no further than this from a point, before the move. */
    private List<Point> symbols(Point p, int far) {
        List<Point> all = new ArrayList<>(2);
        int x = origin.x() + p.x, y = origin.y() + p.y;
        for (int r = Math.floorDiv(x - far, MimicBoard.N); r <= Math.floorDiv(x + far, MimicBoard.N); r++)
            for (int d = Math.floorDiv(y - far, MimicBoard.N); d <= Math.floorDiv(y + far, MimicBoard.N); d++) {
                MimicBoard.BoardBlockEntity board = block(r, d);
                if (board == null || board(p) != null && !MimicBoard.joins(board(p), board)) continue;
                for (MimicBoard.Mark mark : board.marks) {
                    if (mark.symbol == MimicBoard.Symbol.LABEL) continue;
                    Point at = new Point(r * MimicBoard.N + mark.x - origin.x(), d * MimicBoard.N + mark.y - origin.y());
                    if (apart(at, p) <= far) all.add(at);
                }
            }
        return all;
    }

    private static int apart(Point a, Point b) {
        return Math.max(Math.abs(a.x - b.x), Math.abs(a.y - b.y));
    }

    /** Whether a symbol is drawn over a point after the move. */
    private boolean covered(Point p) {
        return over(p, false) != null;
    }

    /** The middle of the symbol drawn over a point before the move, or null. */
    private Point over(Point p) {
        return over(p, true);
    }

    /** The nearest symbol drawn over a point, before the move or after it, named by where it stood before; or null. */
    private Point over(Point p, boolean before) {
        Point best = null;
        int nearest = Integer.MAX_VALUE;
        for (int turn = 0; turn < (before ? 1 : 2); turn++) {
            Point from = turn == 0 ? p : p.go(-dx, -dy);
            for (Point at : symbols(from, 3)) {
                if (!before && inside(at) != (turn == 1)) continue;
                int far = Mth.square(at.x - from.x) + Mth.square(at.y - from.y);
                if (far >= nearest || apart(at, from) > MimicLive.reach(mark(at).symbol)) continue;
                nearest = far;
                best = at;
            }
        }
        return best;
    }

    private boolean inside(Point p) {
        return p.x >= x0 && p.x <= x1 && p.y >= y0 && p.y <= y1;
    }

    /** Whether a trace of this colour goes along at a point. */
    private boolean in(Point p, int colour) {
        return inside(p) ? !stay.contains(new Edge(p, colour)) : along.contains(new Edge(p, colour));
    }

    // ── The move ─────────────────────────────────────────────────────────────

    private void work() {
        List<Point> points = new ArrayList<>();
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) if (board(new Point(x, y)) != null) points.add(new Point(x, y));
        Set<Point> from = new HashSet<>();
        for (Point p : points) if (mark(p) != null) {
            from.add(p);
            marks.put(p.go(dx, dy), mark(p));
        }
        Set<Point> ends = new LinkedHashSet<>(points);
        Set<Point> symbols = new LinkedHashSet<>();
        for (Point p : points) if (!around(p).isEmpty()) symbols.addAll(symbols(p, 3));
        for (Point p : from) if (symbol(p)) symbols.add(p);
        for (Point p : symbols) for (Edge edge : edges(p)) {
            if (inside(edge.at) == inside(p)) continue;
            (inside(p) ? along : stay).add(edge);
            ends.add(edge.at);
        }

        Set<Line> whole = new LinkedHashSet<>();
        List<Lead> leads = new ArrayList<>();
        Set<Line> led = new LinkedHashSet<>();
        for (Point p : ends) for (Line line : around(p)) {
            Point next = line.from.equals(p) ? line.to() : line.from;
            if (!in(p, get(line))) continue;
            if (in(next, get(line))) whole.add(line);
            else follow(p, next, whole, led, leads);
        }
        Map<Line, Integer> moved = new LinkedHashMap<>();
        for (Line line : whole) moved.put(new Line(line.from.go(dx, dy), line.down), get(line));
        for (Line line : whole) lines.put(line, 0);
        for (Line line : led) lines.put(line, 0);

        for (Point p : marks.keySet()) if (board(p) == null || outside(p) || underPart(p) || mark(p) != null && !from.contains(p)) blocked = true;
        for (Map.Entry<Line, Integer> e : moved.entrySet()) if (!draw(e.getKey(), e.getValue())) blocked = true;
        for (Lead lead : leads) if (!lead(lead)) blocked = true;
        if (!blocked) tidy();
        if (!blocked) blocked = !joined(from);
    }

    /**
     * Where traces are fixed to the edge of a symbol. Of traces that run together under its drawing
     * only the ends are, if there are any: a line that passes close by, with a branch that ends at
     * the symbol, stays where it is. None are that run on to its middle.
     */
    private List<Edge> edges(Point symbol) {
        int reach = MimicLive.reach(mark(symbol).symbol);
        List<Edge> all = new ArrayList<>();
        Set<Edge> seen = new HashSet<>();
        for (int x = -reach; x <= reach; x++) for (int y = -reach; y <= reach; y++) for (Line line : around(symbol.go(x, y))) {
            Edge first = new Edge(symbol.go(x, y), get(line));
            if (!seen.add(first)) continue;
            List<Edge> group = new ArrayList<>(List.of(first));
            for (int i = 0; i < group.size(); i++) {
                Point at = group.get(i).at;
                for (Line on : around(at)) {
                    Edge next = new Edge(on.from.equals(at) ? on.to() : on.from, first.colour);
                    if (get(on) == first.colour && apart(next.at, symbol) <= reach && seen.add(next)) group.add(next);
                }
            }
            if (group.stream().anyMatch(e -> e.at.equals(symbol))) continue;
            group.removeIf(e -> !symbol.equals(over(e.at)) || !meets(colours(e.at, false), e.colour));
            List<Edge> ends = group.stream().filter(e -> count(e.at, e.colour) == 1).toList();
            all.addAll(ends.isEmpty() ? group : ends);
        }
        return all;
    }

    /** Whether a trace of this colour ends at a point in the open. */
    private boolean loose(Point p, int colour) {
        return count(p, colour) == 1 && !covered(p);
    }

    private int count(Point p, int colour) {
        int count = 0;
        for (Line line : around(p)) if (get(line) == colour) count++;
        return count;
    }

    /** Takes away what is left sticking out where a trace now turns off sooner than it did. */
    private void tidy() {
        Set<Edge> tips = new LinkedHashSet<>();
        for (Line line : List.copyOf(lines.keySet())) for (Point p : new Point[]{line.from, line.to()})
            for (Line here : around(p)) if (loose(p, get(here))) tips.add(new Edge(p, get(here)));
        for (Edge tip : tips) {
            Point was = tip.at.go(-dx, -dy);
            if (ended(tip.at, tip.colour) || inside(was) && ended(was, tip.colour)) continue;
            List<Line> stub = new ArrayList<>();
            Point at = tip.at;
            do {
                Line next = null;
                for (Line line : around(at)) if (get(line) == tip.colour && !stub.contains(line)) next = line;
                if (next == null) break;
                stub.add(next);
                at = next.from.equals(at) ? next.to() : next.from;
            } while (count(at, tip.colour) == 2 && !covered(at));
            // Only back to a branch, or to where another trace meets the same symbol: a trace that leads from a symbol into the open is kept
            if (count(at, tip.colour) > 2 || count(at, tip.colour) == 2 && !stands(at)) for (Line line : stub) lines.put(line, 0);
        }
    }

    /** Whether a trace of this colour ended at a point before the move. */
    private boolean ended(Point p, int colour) {
        int count = 0;
        for (Line line : new Line[]{new Line(p, false), new Line(p, true), new Line(p.go(-1, 0), false), new Line(p.go(0, -1), true)})
            if (before(line) == colour) count++;
        return count == 1;
    }

    /** Whether no symbol lies over another now, and all that a trace joined before is still joined by one of its colour. */
    private boolean joined(Set<Point> from) {
        Set<Line> near = new LinkedHashSet<>(lines.keySet());
        for (Point p : from) {
            if (!symbol(p)) continue;
            MimicBoard.Symbol moved = mark(p).symbol;
            Point to = p.go(dx, dy);
            for (Point other : symbols(to, 5)) if (!inside(other) && 2 * apart(other, to) < moved.half + mark(other).symbol.half) return false;
            near.addAll(under(p, moved));
            near.addAll(under(to, moved));
        }
        Set<Line> seen = new HashSet<>();
        for (Line line : near) {
            int colour = before(line);
            if (colour == 0 || seen.contains(line)) continue;
            Set<Point> all = reached(line, colour, true, seen);
            if (!all.isEmpty() && !together(all, colour)) return false;
        }
        return true;
    }

    /** Whether one trace of this colour now reaches all these symbols. */
    private boolean together(Set<Point> all, int colour) {
        Point one = all.iterator().next();
        Set<Line> seen = new HashSet<>();
        for (Line line : under(inside(one) ? one.go(dx, dy) : one, mark(one).symbol))
            if (get(line) == colour && !seen.contains(line) && reached(line, colour, false, seen).containsAll(all)) return true;
        return false;
    }

    /** Every place for a trace under a symbol that stands at a point. */
    private static List<Line> under(Point middle, MimicBoard.Symbol symbol) {
        int reach = MimicLive.reach(symbol);
        List<Line> all = new ArrayList<>();
        for (int x = -reach - 1; x <= reach; x++) for (int y = -reach - 1; y <= reach; y++) {
            all.add(new Line(middle.go(x, y), false));
            all.add(new Line(middle.go(x, y), true));
        }
        return all;
    }

    /** The symbols a trace meets, named by where they stood before the move. */
    private Set<Point> reached(Line start, int colour, boolean before, Set<Line> seen) {
        Set<Point> all = new HashSet<>(), points = new HashSet<>();
        List<Line> run = new ArrayList<>(List.of(start));
        seen.add(start);
        for (int i = 0; i < run.size(); i++) for (Point p : new Point[]{run.get(i).from, run.get(i).to()}) {
            if (!points.add(p)) continue;
            int[] colours = colours(p, before);
            Line[] sides = sides(p);
            for (int k = 0; k < 4; k++) if (colours[k] == colour && seen.add(sides[k])) run.add(sides[k]);
            Point symbol = over(p, before);
            if (symbol != null && (p.equals(before || !inside(symbol) ? symbol : symbol.go(dx, dy)) || meets(colours, colour))) all.add(symbol);
        }
        return all;
    }

    /** The places for a trace to the left, right, up and down of a point. */
    private static Line[] sides(Point p) {
        return new Line[]{new Line(p.go(-1, 0), false), new Line(p, false), new Line(p.go(0, -1), true), new Line(p, true)};
    }

    /** The colours of the traces that go left, right, up and down from a point, before the move or now; 0 for none. */
    private int[] colours(Point p, boolean before) {
        Line[] lines = sides(p);
        int[] colours = new int[4];
        for (int i = 0; i < 4; i++) colours[i] = before ? before(lines[i]) : get(lines[i]);
        return colours;
    }

    private static boolean meets(int[] colours, int colour) {
        return MimicLive.meets(colours[0] == colour, colours[1] == colour, colours[2] == colour, colours[3] == colour);
    }

    /** Follows a trace out of the part, straight on over traces of other colours. */
    private void follow(Point in, Point next, Set<Line> whole, Set<Line> led, List<Lead> leads) {
        int ux = next.x - in.x, uy = next.y - in.y;
        boolean down = uy != 0;
        int colour = get(Line.between(in, next));
        List<Line> run = new ArrayList<>(List.of(Line.between(in, next)));
        Point at = next;
        while (!in(at, colour) && !symbol(at)) {
            Line on = Line.between(at, at.go(ux, uy));
            boolean straight = get(on) == colour;
            int sides = 0;
            for (Line line : around(at)) if (line.down != down && get(line) == colour) sides++;
            if (straight && sides == 0) {
                run.add(on);
                at = at.go(ux, uy);
                continue;
            }
            boolean open = over(at) == null;
            led.addAll(run);
            leads.add(new Lead(in, at, down, colour, open || straight || sides > 0));
            return;
        }
        if (!in(at, colour)) {
            led.addAll(run);
            leads.add(new Lead(in, at, down, colour, false));
        } else whole.addAll(run);
    }

    /** Draws a trace that leads out again, from where it starts now; if it can be, not right beside another of its colour. */
    private boolean lead(Lead lead) {
        return lead(lead, true) || lead(lead, false);
    }

    private boolean lead(Lead lead, boolean apart) {
        Point start = lead.in.go(dx, dy), end = lead.out;
        Point corner = lead.down ? new Point(start.x, end.y) : new Point(end.x, start.y);
        if (lead.joint && route(lead.colour, apart, start, corner, end)) return true;
        int a = lead.down ? start.y : start.x, b = lead.down ? end.y : end.x;
        int middle = Math.floorDiv(a + b, 2), most = apart ? Math.abs(a - b) : 0;
        // A step halfway, or as near to halfway as there is room
        for (int i = 0; i <= most; i++) {
            int at = middle + ((i & 1) == 0 ? i / 2 : -(i + 1) / 2);
            if (at < Math.min(a, b) || at > Math.max(a, b)) continue;
            if (lead.down ? route(lead.colour, apart, start, new Point(start.x, at), new Point(end.x, at), end)
                    : route(lead.colour, apart, start, new Point(at, start.y), new Point(at, end.y), end)) return true;
        }
        return false;
    }

    /** Draws through all these points in turn, or not at all. */
    private boolean route(int colour, boolean apart, Point... points) {
        List<Line> all = new ArrayList<>();
        for (int i = 0; i + 1 < points.length; i++) {
            Point at = points[i], to = points[i + 1];
            int ux = Integer.signum(to.x - at.x), uy = Integer.signum(to.y - at.y);
            while (!at.equals(to)) {
                Point next = at.go(ux, uy);
                Line line = Line.between(at, next);
                if (!free(line, colour)) return false;
                all.add(line);
                at = next;
            }
        }
        Map<Line, Integer> was = new HashMap<>();
        for (Line line : all) if (!was.containsKey(line)) was.put(line, lines.put(line, colour));
        if (!apart || all.stream().noneMatch(line -> beside(line, colour))) return true;
        was.forEach((line, old) -> {
            if (old == null) lines.remove(line);
            else lines.put(line, old);
        });
        return false;
    }

    /** Whether a stretch and others of its colour close the smallest square, as two traces drawn side by side do. */
    private boolean beside(Line line, int colour) {
        Point back = line.down ? line.from.go(-1, 0) : line.from.go(0, -1);
        return square(line.from, colour) || square(back, colour);
    }

    private boolean square(Point p, int colour) {
        return get(new Line(p, false)) == colour && get(new Line(p, true)) == colour
                && get(new Line(p.go(1, 0), true)) == colour && get(new Line(p.go(0, 1), false)) == colour;
    }

    private boolean free(Line line, int colour) {
        int now = get(line);
        return (now == 0 || now == colour) && MimicBoard.joins(board(line.from), board(line.to())) && !outside(line.from) && !outside(line.to());
    }

    private boolean draw(Line line, int colour) {
        if (!free(line, colour)) return false;
        lines.put(line, colour);
        return true;
    }

    // ── What comes of it ─────────────────────────────────────────────────────

    boolean empty() {
        return marks.isEmpty() && lines.isEmpty();
    }

    /** The symbols and labels that go, and where to. */
    Map<MimicBoard.Spot, MimicBoard.Mark> marks() {
        Map<MimicBoard.Spot, MimicBoard.Mark> all = new LinkedHashMap<>();
        marks.forEach((p, mark) -> all.put(spot(p), mark));
        return all;
    }

    /** Every trace there would be anew, with its colour. */
    Map<MimicBoard.Stretch, Integer> drawn() {
        Map<MimicBoard.Stretch, Integer> all = new LinkedHashMap<>();
        lines.forEach((line, colour) -> {
            if (colour != 0 && board(line.from) != null) all.put(new MimicBoard.Stretch(spot(line.from), line.down), colour);
        });
        return all;
    }

    /** Makes the move on the server; false if it is blocked. */
    /** Whether the move takes traces with it, or changes any. */
    boolean carries() {
        return !lines.isEmpty();
    }

    boolean apply() {
        if (blocked) return false;
        Set<MimicBoard.BoardBlockEntity> touched = new HashSet<>();
        lines.forEach((line, colour) -> {
            MimicBoard.BoardBlockEntity board = board(line.from);
            if (board == null) return;
            MimicUndo.touch(board);
            board.traces[MimicBoard.index(new MimicBoard.Stretch(spot(line.from), line.down))] = (byte) (int) colour;
            touched.add(board);
        });
        // All lifted first: one may go where another stood
        marks.forEach((p, mark) -> {
            MimicBoard.BoardBlockEntity board = board(p.go(-dx, -dy));
            MimicUndo.touch(board);
            board.marks.remove(mark);
            touched.add(board);
        });
        marks.forEach((p, mark) -> {
            MimicBoard.BoardBlockEntity board = board(p);
            MimicUndo.touch(board);
            board.marks.add(mark.at(spot(p)));
            touched.add(board);
        });
        touched.forEach(MimicBoard.BoardBlockEntity::sync);
        return true;
    }
}
