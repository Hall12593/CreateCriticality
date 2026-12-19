package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Several machines of one kind behind one Mimic Board symbol, and how their readings become one:
 * amounts add up, a percentage is the average, and anything else shows the lowest and the highest.
 */
final class MimicBank {

    private MimicBank() {}

    /** Machines one symbol can stand for. */
    static final int MOST = 32;

    /** One reading of a machine: its lang key, its value and how far round a dial it is, or -1. */
    record Line(String key, String value, float fraction) {}

    /** What one machine shows, and how much it counts in an average. */
    record Reading(byte status, List<Line> lines, double weight) {}

    /** What sort of machine stands here; null for one that cannot be put in a bank. */
    static Object kind(Level level, BlockPos pos) {
        return Metered.at(level, pos) instanceof Metered machine ? machine.kind() : null;
    }

    /** Whether a machine can stand behind the same symbol as these. */
    static boolean joins(Level level, List<BlockPos> have, BlockPos more) {
        Object kind = kind(level, more);
        if (kind == null) return false;
        Object theirs = have.stream().map(p -> kind(level, p)).filter(Objects::nonNull).findFirst().orElse(null);
        return kind.equals(theirs);
    }

    /** These machines with more of them added, or only the new ones if they are of another kind. */
    static List<BlockPos> with(Level level, List<BlockPos> have, List<BlockPos> more) {
        if (have.isEmpty() || more.isEmpty() || !joins(level, have, more.getFirst())) return tidy(level, more);
        List<BlockPos> all = new ArrayList<>(have);
        all.addAll(more);
        return tidy(level, all);
    }

    /** Each machine once, whichever of its blocks was clicked, and no more than fit. */
    static List<BlockPos> tidy(Level level, List<BlockPos> links) {
        Map<BlockPos, BlockPos> once = new LinkedHashMap<>();
        for (BlockPos p : links) once.putIfAbsent(CustomAnnunciator.canonical(level, p), p.immutable());
        return once.values().stream().limit(MOST).toList();
    }

    /** Every block of the machine that stands here. */
    static java.util.Collection<BlockPos> blocks(Level level, BlockPos pos) {
        return Metered.at(level, pos) instanceof Metered machine ? machine.signalPoints() : List.of(pos);
    }

    // ── Many readings as one ─────────────────────────────────────────────────

    private static final Pattern PARTS = Pattern.compile("-?\\d+(?:\\.\\d+)?\\s*(.*)");

    /** What follows the number in a reading, thousands and thousandths of electrical units taken off. */
    private static String unit(String value) {
        Matcher m = PARTS.matcher(value);
        if (!m.matches()) return "";
        String unit = m.group(1).strip();
        return unit.matches("[mkM][AVW]") ? unit.substring(1) : unit;
    }

    /** The unit of a reading of one machine or several, with nothing in front of it for thousands; empty if it has none. */
    static String measure(String value) {
        String unit = value.replaceAll("^.*\\d\\s*", "");
        return unit.equals(value) ? "" : unit.matches("[mkM][AVW]") ? unit.substring(1) : unit;
    }

    static List<Line> combine(List<Reading> bank) {
        Map<String, List<Line>> byKey = new LinkedHashMap<>();
        Map<String, List<Double>> weights = new LinkedHashMap<>();
        for (Reading one : bank)
            for (Line line : one.lines) {
                byKey.computeIfAbsent(line.key, k -> new ArrayList<>()).add(line);
                weights.computeIfAbsent(line.key, k -> new ArrayList<>()).add(one.weight);
            }
        List<Line> all = new ArrayList<>();
        byKey.forEach((key, lines) -> all.add(one(key, lines, weights.get(key))));
        return all;
    }

    private static Line one(String key, List<Line> lines, List<Double> weights) {
        Line first = lines.getFirst();
        if (lines.size() == 1) return first;
        if (lines.stream().allMatch(line -> line.value.matches("\\d+ of \\d+"))) return parts(key, lines);
        double sum = 0, low = Double.MAX_VALUE, high = -Double.MAX_VALUE, heavy = 0, average = 0, round = 0, dials = 0;
        String lowest = first.value, highest = first.value;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            float n = CustomAnnunciator.number(line.value);
            if (Float.isNaN(n)) return new Line(key, words(lines), -1f);
            // A motor past its load limit
            if (Float.isInfinite(n)) return line;
            double w = Math.max(0, weights.get(i));
            sum += n;
            heavy += w;
            average += n * w;
            round += line.fraction * w;
            dials += line.fraction;
            if (n < low) {
                low = n;
                lowest = line.value;
            }
            if (n > high) {
                high = n;
                highest = line.value;
            }
        }
        float fraction = (float) (dials / lines.size());
        String unit = unit(first.value);
        return switch (unit) {
            case "%" -> new Line(key, Math.round(heavy > 0 ? average / heavy : sum / lines.size()) + "%", heavy > 0 ? (float) (round / heavy) : fraction);
            case "A" -> new Line(key, MotorSupply.amps((float) sum), fraction);
            case "W" -> new Line(key, MotorSupply.watts((float) sum), fraction);
            case "mB/t", "mB", "su", "SU", "fuel" -> new Line(key, Math.round(sum) + " " + unit, fraction);
            default -> new Line(key, range(lowest, highest), fraction);
        };
    }

    /** "46 of 48" and "20 of 20" make "66 of 68". */
    private static Line parts(String key, List<Line> lines) {
        int some = 0, all = 0;
        for (Line line : lines) {
            String[] two = line.value.split(" of ");
            some += Integer.parseInt(two[0]);
            all += Integer.parseInt(two[1]);
        }
        return new Line(key, some + " of " + all, all == 0 ? 0 : some / (float) all);
    }

    /** "832 V", or "820-835 V" where they differ. */
    private static String range(String low, String high) {
        if (low.equals(high)) return low;
        int cut = low.lastIndexOf(' ');
        return (cut > 0 && high.endsWith(low.substring(cut)) ? low.substring(0, cut) : low) + "-" + high;
    }

    /** "CLOSED", or "3 CLOSED, 1 OPEN" where they differ. */
    private static String words(List<Line> lines) {
        Map<String, Integer> count = new LinkedHashMap<>();
        for (Line line : lines) count.merge(line.value, 1, Integer::sum);
        if (count.size() == 1) return lines.getFirst().value;
        StringBuilder all = new StringBuilder();
        count.forEach((word, n) -> all.append(all.isEmpty() ? "" : ", ").append(String.format(Locale.ROOT, "%d %s", n, word)));
        return all.toString();
    }
}
