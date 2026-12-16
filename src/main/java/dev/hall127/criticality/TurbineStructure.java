package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks and scores a big steam turbine: a box of turbine casing with the bearing in the middle
 * of one end, a rotor shaft running from it to the far end, and rings of blades around the shaft.
 *
 * <p>Every slice of the box across the shaft is one ring: rotor blades fixed to the shaft, which
 * turn, or stator blades fixed to the casing, which do not. Each rotor ring is a stage that takes
 * energy from the steam. A stator ring just upstream of it turns the steam onto the blades at the
 * right angle, and the stage does far better. Steam swells as it gives up its energy, so each
 * rotor ring should be somewhat bigger than the last one: about a fifth to four fifths more blades.
 */
public final class TurbineStructure {

    /** Interior length along the shaft and half the interior width, so 5x5x5 to 9x9x16 outside. */
    static final int MIN_LENGTH = 3, MAX_LENGTH = 14, MIN_RADIUS = 1, MAX_RADIUS = 3;
    /** Stages a turbine needs, all perfect, to use all the energy in the steam. */
    static final int IDEAL_STAGES = 7;
    /** Steam each blade of the biggest rotor ring lets through, in mB per tick. */
    static final int STEAM_PER_BLADE = 50;

    static final float NO_STATOR = 0.3f;
    /** Radius of the rotor's hub discs, which the rotor blades stand on. */
    static final float HUB = 0.42f;

    /** How much more each blade tier gets from the same steam: steel, machined, precision. */
    static final float[] TIER_POWER = {1f, 4f, 10f};

    /** One rotor ring, from the inlet end on. */
    record Stage(int blades, float stator, float expansion, int tier) {
        float work() {
            return stator * expansion;
        }
    }

    /**
     * One ring of blades as it is drawn: how far along the shaft it is (1 next to the bearing),
     * rotor or stator, how many blade blocks it has, and the radius its blades reach in to and out
     * to, in blocks from the shaft's middle.
     */
    record Ring(int at, boolean rotor, int blocks, float inner, float outer, int tier) {}

    /**
     * {@code power} is the efficiency with each stage's work weighed by its blades' tier: what the
     * turbine gets from its steam, from 0 up to 10 for perfect precision stages. {@code windows} is whether
     * any of the casing is glass, so that the rotor can be seen at all.
     */
    record Result(String problem, BlockPos where, int width, int length, List<Stage> stages, float efficiency,
                  float power, int throughput, List<BlockPos> inlets, List<BlockPos> exhausts, List<Ring> rings, boolean windows) {
        static Result fail(String problem, BlockPos where) {
            return new Result(problem, where, 0, 0, List.of(), 0f, 0f, 0, List.of(), List.of(), List.of(), false);
        }
    }

    private TurbineStructure() {}

    static boolean isWall(Block block) {
        return block instanceof TurbinePortBlock || block == Criticality.TURBINE_CASING.get()
                || block == Criticality.REACTOR_GLASS.get();
    }

    /** The range of blade growth from one rotor ring to the next that gives full expansion. */
    static final float MIN_GROWTH = 1.2f, MAX_GROWTH = 1.8f;

    /** How well a rotor ring of {@code ratio} times the blades of the one before it suits the swelling steam. */
    static float expansion(float ratio) {
        if (ratio <= 0.8f) return 0.4f;
        if (ratio < 1f) return 0.4f + (ratio - 0.8f) / 0.2f * 0.3f;
        if (ratio < MIN_GROWTH) return 0.7f + (ratio - 1f) / 0.2f * 0.3f;
        if (ratio <= MAX_GROWTH) return 1f;
        if (ratio <= 3f) return 1f - (ratio - MAX_GROWTH) / 1.2f * 0.3f;
        return 0.7f;
    }

    static Result check(Level level, BlockPos bearing, Direction facing) {
        Direction in = facing.getOpposite();
        Direction u, v;
        switch (facing.getAxis()) {
            case X -> { u = Direction.SOUTH; v = Direction.UP; }
            case Z -> { u = Direction.EAST; v = Direction.UP; }
            default -> { u = Direction.EAST; v = Direction.SOUTH; }
        }
        Block shaft = Criticality.TURBINE_SHAFT.get();

        int length = 0;
        while (length <= MAX_LENGTH && level.getBlockState(bearing.relative(in, length + 1)).getBlock() == shaft) length++;
        if (length == 0) return Result.fail("no_shaft", bearing.relative(in));
        if (length > MAX_LENGTH) return Result.fail("too_long", bearing.relative(in, length));
        if (length < MIN_LENGTH) return Result.fail("too_short", bearing.relative(in, length + 1));
        if (!isWall(level.getBlockState(bearing.relative(in, length + 1)).getBlock()))
            return Result.fail("wall", bearing.relative(in, length + 1));

        BlockPos first = bearing.relative(in);
        int radius = 0;
        while (radius <= MAX_RADIUS && !isWall(level.getBlockState(first.relative(u, radius + 1)).getBlock())) radius++;
        if (radius < MIN_RADIUS || radius > MAX_RADIUS) return Result.fail("width", first.relative(u, radius + 1));

        int side = 2 * radius + 1;
        // Per slice across the shaft: 0 empty, 1 rotor, 2 stator
        byte[][] grid = new byte[length][side * side];
        // The worst rotor blade tier in each slice
        int[] sliceTier = new int[length];
        java.util.Arrays.fill(sliceTier, TurbinePartBlock.PRECISION);
        List<BlockPos> inlets = new ArrayList<>(), exhausts = new ArrayList<>();
        int inletSum = 0, exhaustSum = 0;
        boolean windows = false;
        for (int a = 0; a <= length + 1; a++)
            for (int i = -radius - 1; i <= radius + 1; i++)
                for (int j = -radius - 1; j <= radius + 1; j++) {
                    BlockPos pos = bearing.relative(in, a).relative(u, i).relative(v, j);
                    Block block = level.getBlockState(pos).getBlock();
                    boolean boundary = a == 0 || a == length + 1 || Math.abs(i) == radius + 1 || Math.abs(j) == radius + 1;
                    if (boundary) {
                        if (pos.equals(bearing)) continue;
                        if (!isWall(block)) return Result.fail("wall", pos);
                        if (block == Criticality.REACTOR_GLASS.get()) windows = true;
                        if (block instanceof TurbinePortBlock port) {
                            if (port.exhaust) {
                                exhausts.add(pos.immutable());
                                exhaustSum += a;
                            } else {
                                inlets.add(pos.immutable());
                                inletSum += a;
                            }
                        }
                    } else if (i == 0 && j == 0) {
                        if (block != shaft) return Result.fail("foreign", pos);
                    } else if (block instanceof TurbinePartBlock part && part.rotor) {
                        grid[a - 1][(i + radius) * side + j + radius] = 1;
                        sliceTier[a - 1] = Math.min(sliceTier[a - 1], part.tier);
                    } else if (block instanceof TurbinePartBlock) {
                        grid[a - 1][(i + radius) * side + j + radius] = 2;
                    } else if (!level.getBlockState(pos).isAir()) {
                        return Result.fail("foreign", pos);
                    }
                }
        if (inlets.isEmpty()) return Result.fail("no_inlet", bearing);
        if (exhausts.isEmpty()) return Result.fail("no_exhaust", bearing);
        // Compare the mean positions along the shaft, scaled to avoid fractions
        long inletAt = (long) inletSum * exhausts.size(), exhaustAt = (long) exhaustSum * inlets.size();
        if (inletAt == exhaustAt) return Result.fail("same_end", inlets.get(0));
        boolean fromBearing = inletAt < exhaustAt;

        // Every blade must hold on: rotors through other rotors to the shaft, stators to the casing
        for (int a = 0; a < length; a++) {
            byte[] slice = grid[a];
            int rotors = 0, stators = 0;
            for (byte cell : slice) {
                if (cell == 1) rotors++;
                if (cell == 2) stators++;
            }
            BlockPos at = bearing.relative(in, a + 1);
            if (rotors > 0 && stators > 0) return Result.fail("mixed_ring", at);
            if (rotors > 0) {
                int loose = loose(slice, side, (byte) 1, true);
                if (loose >= 0) return Result.fail("loose_rotor", cell(at, u, v, loose, side, radius));
            }
            if (stators > 0) {
                int loose = loose(slice, side, (byte) 2, false);
                if (loose >= 0) return Result.fail("loose_stator", cell(at, u, v, loose, side, radius));
            }
        }

        List<Stage> stages = new ArrayList<>();
        int previousRotor = 0, before = 0, biggest = 0;
        byte previousKind = 0;
        for (int n = 0; n < length; n++) {
            int a = fromBearing ? n : length - 1 - n;
            byte[] slice = grid[a];
            int rotors = 0, stators = 0;
            for (byte cell : slice) {
                if (cell == 1) rotors++;
                if (cell == 2) stators++;
            }
            if (rotors > 0) {
                float statorFactor = previousKind == 2 ? NO_STATOR + (1f - NO_STATOR) * Math.min(1f, 2f * before / rotors)
                        : NO_STATOR;
                float expansion = previousRotor == 0 ? 1f : expansion((float) rotors / previousRotor);
                stages.add(new Stage(rotors, statorFactor, expansion, sliceTier[a]));
                previousRotor = rotors;
                biggest = Math.max(biggest, rotors);
                previousKind = 1;
                before = rotors;
            } else if (stators > 0) {
                previousKind = 2;
                before = stators;
            } else {
                previousKind = 0;
                before = 0;
            }
        }
        if (stages.isEmpty()) return Result.fail("no_rotor", first);

        // The rings as drawn: round, inside the casing's walls
        List<Ring> rings = new ArrayList<>();
        float wall = radius + 0.5f;
        for (int a = 0; a < length; a++) {
            byte[] slice = grid[a];
            int count = 0;
            byte kind = 0;
            float near = Float.MAX_VALUE, far = 0;
            for (int k = 0; k < slice.length; k++) {
                if (slice[k] == 0) continue;
                kind = slice[k];
                count++;
                float d = (float) Math.sqrt(Math.pow(k / side - radius, 2) + Math.pow(k % side - radius, 2));
                near = Math.min(near, d);
                far = Math.max(far, d);
            }
            if (count == 0) continue;
            if (kind == 1) rings.add(new Ring(a + 1, true, count, HUB, Math.min(wall - 0.06f, far + 0.5f), sliceTier[a]));
            else rings.add(new Ring(a + 1, false, count, Math.max(HUB + 0.08f, Math.min(wall - 0.3f, near - 0.5f)), wall, 0));
        }
        float work = 0, weighed = 0;
        for (Stage stage : stages) {
            work += stage.work();
            weighed += stage.work() * TIER_POWER[stage.tier()];
        }
        float efficiency = Math.min(1f, work / IDEAL_STAGES);
        // Past seven stages the extra ones add nothing: scale the weighed work down alike
        float power = work <= 0 ? 0f : efficiency * weighed / work;
        return new Result("", bearing, side + 2, length + 2, stages, efficiency, power, biggest * STEAM_PER_BLADE, inlets,
                exhausts, rings, windows);
    }

    private static BlockPos cell(BlockPos centre, Direction u, Direction v, int index, int side, int radius) {
        return centre.relative(u, index / side - radius).relative(v, index % side - radius);
    }

    /** The first blade of {@code kind} not joined to its anchor (the shaft, or the casing), or -1. */
    private static int loose(byte[] slice, int side, byte kind, boolean toShaft) {
        boolean[] held = new boolean[slice.length];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int centre = side / 2;
        for (int k = 0; k < slice.length; k++) {
            if (slice[k] != kind) continue;
            int x = k / side, y = k % side;
            boolean anchored = toShaft ? Math.abs(x - centre) + Math.abs(y - centre) == 1
                    : x == 0 || y == 0 || x == side - 1 || y == side - 1;
            if (anchored) {
                held[k] = true;
                queue.add(k);
            }
        }
        while (!queue.isEmpty()) {
            int k = queue.poll(), x = k / side, y = k % side;
            int[][] near = {{x + 1, y}, {x - 1, y}, {x, y + 1}, {x, y - 1}};
            for (int[] p : near) {
                if (p[0] < 0 || p[1] < 0 || p[0] >= side || p[1] >= side) continue;
                int m = p[0] * side + p[1];
                if (slice[m] == kind && !held[m]) {
                    held[m] = true;
                    queue.add(m);
                }
            }
        }
        for (int k = 0; k < slice.length; k++)
            if (slice[k] == kind && !held[k]) return k;
        return -1;
    }
}
