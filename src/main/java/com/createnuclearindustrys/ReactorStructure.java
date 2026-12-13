package com.createnuclearindustrys;

import java.util.Set;
import java.util.HashSet;
import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * A reactor is a closed box of casing, glass and ports, 3 to 25 blocks wide inside and 4 to 16
 * high, with one controller in a side wall and any number of control rod drives in the lid.
 *
 * It can also be shaped: an upright prism with any floor plan (a circle, an octagon), the same
 * on every layer, with a flat floor and lid. The box is checked first exactly as before; only
 * when that fails is the shaped check tried, so box reactors never go through the new code.
 */
final class ReactorStructure {

    private static final int MIN_WIDTH = 3, MAX_WIDTH = 25, MIN_HEIGHT = 4, MAX_HEIGHT = 16;

    /**
     * {@code problem} is empty when the reactor is complete; min and max bound the inside.
     * {@code footprint} is null for a box; for a shaped reactor it marks which columns of the
     * min-max box are inside, indexed (x - min x) * depth + (z - min z).
     */
    record Result(String problem, BlockPos where, BlockPos min, BlockPos max,
                  int fuel, int boron, int drives, List<BlockPos> ports, List<BlockPos> pumps, List<BlockPos> computers,
                  boolean[] footprint, List<BlockPos> breaches) {
        static Result bad(String problem, BlockPos where) {
            return new Result(problem, where.immutable(), BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, List.of(), List.of(), List.of(), null, List.of());
        }

        int width() { return max.getX() - min.getX() + 1; }
        int height() { return max.getY() - min.getY() + 1; }
        int depth() { return max.getZ() - min.getZ() + 1; }
    }

    private ReactorStructure() {}

    static boolean isWall(Block block) {
        return block == CreateNuclearIndustrys.REACTOR_CASING.get() || block == CreateNuclearIndustrys.REACTOR_GLASS.get()
                || block instanceof ReactorPortBlock || block instanceof ReactorPumpBlock || block instanceof LargePump.HousingBlock
                || block instanceof ReactorComputerBlock || block instanceof SignalNetwork.DataPortBlock;
    }

    static boolean isShell(Block block) {
        return isWall(block) || block instanceof ReactorControllerBlock || block instanceof ControlRodDriveBlock;
    }

    static Result check(Level level, BlockPos controller, Direction inwards) {
        Result box = checkBox(level, controller, inwards);
        if (box.problem().isEmpty()) return box;
        Shaped shaped = checkShaped(level, controller, inwards);
        if (shaped.result().problem().isEmpty()) return shaped.result();
        // Someone building a round vessel wants to hear what is wrong with it, not with a box
        return shaped.round() ? shaped.result() : box;
    }

    private static Result checkBox(Level level, BlockPos controller, Direction inwards) {
        BlockPos start = controller.relative(inwards);
        if (isShell(level.getBlockState(start).getBlock())) return Result.bad("no_inside", start);

        // Walk out from behind the controller to find the inside faces of the walls
        int[] reach = new int[6];
        for (Direction dir : Direction.values()) {
            int limit = dir.getAxis().isVertical() ? MAX_HEIGHT : MAX_WIDTH;
            int steps = 0;
            BlockPos pos = start;
            while (!isShell(level.getBlockState(pos.relative(dir)).getBlock())) {
                pos = pos.relative(dir);
                if (++steps >= limit || !level.isLoaded(pos)) return Result.bad("open", pos);
            }
            reach[dir.get3DDataValue()] = steps;
        }
        BlockPos min = start.offset(-reach[Direction.WEST.get3DDataValue()], -reach[Direction.DOWN.get3DDataValue()],
                -reach[Direction.NORTH.get3DDataValue()]);
        BlockPos max = start.offset(reach[Direction.EAST.get3DDataValue()], reach[Direction.UP.get3DDataValue()],
                reach[Direction.SOUTH.get3DDataValue()]);
        int width = max.getX() - min.getX() + 1, height = max.getY() - min.getY() + 1, depth = max.getZ() - min.getZ() + 1;
        if (width < MIN_WIDTH || width > MAX_WIDTH || depth < MIN_WIDTH || depth > MAX_WIDTH
                || height < MIN_HEIGHT || height > MAX_HEIGHT) return Result.bad("size", start);

        int fuel = 0, boron = 0, drives = 0;
        List<BlockPos> ports = new ArrayList<>(), pumps = new ArrayList<>(), computers = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(min.offset(-1, -1, -1), max.offset(1, 1, 1))) {
            BlockState state = level.getBlockState(pos);
            Block block = state.getBlock();
            boolean xIn = pos.getX() >= min.getX() && pos.getX() <= max.getX();
            boolean yIn = pos.getY() >= min.getY() && pos.getY() <= max.getY();
            boolean zIn = pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
            if (xIn && yIn && zIn) {
                if (block instanceof UraniumFuelRod) fuel++;
                else if (block instanceof BoronControlRod) boron++;
                else if (!isFree(state)) return Result.bad("inside", pos);
            } else if (block instanceof ControlRodDriveBlock) {
                if (!(xIn && zIn && pos.getY() == max.getY() + 1)) return Result.bad("drive", pos);
                drives++;
            } else if (block instanceof ReactorControllerBlock) {
                if (!pos.equals(controller)) return Result.bad("two_controllers", pos);
            } else if (block instanceof ReactorPortBlock) {
                ports.add(pos.immutable());
            } else if (block instanceof ReactorPumpBlock || block instanceof LargePump.HousingBlock) {
                pumps.add(pos.immutable());
            } else if (block instanceof ReactorComputerBlock) {
                computers.add(pos.immutable());
            } else if (!isWall(block)) {
                return Result.bad("hole", pos);
            }
        }
        return new Result("", BlockPos.ZERO, min.immutable(), max.immutable(), fuel, boron, drives, ports, pumps, computers, null, List.of());
    }

    /** The shaped check's answer, and whether it found a closed floor plan that is not a rectangle. */
    private record Shaped(Result result, boolean round) {}

    private static final Direction[] FLAT = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    private static Shaped checkShaped(Level level, BlockPos controller, Direction inwards) {
        BlockPos start = controller.relative(inwards);
        if (isShell(level.getBlockState(start).getBlock())) return new Shaped(Result.bad("no_inside", start), false);

        // Floor and lid, straight down and up from behind the controller
        int down = 0, up = 0;
        while (!isShell(level.getBlockState(start.below(down + 1)).getBlock()))
            if (++down >= MAX_HEIGHT || !level.isLoaded(start.below(down))) return new Shaped(Result.bad("open", start.below(down)), false);
        while (!isShell(level.getBlockState(start.above(up + 1)).getBlock()))
            if (++up >= MAX_HEIGHT || !level.isLoaded(start.above(up))) return new Shaped(Result.bad("open", start.above(up)), false);
        int y0 = start.getY() - down, y1 = start.getY() + up;

        // The floor plan: everything reachable across the controller's layer without crossing a wall
        int span = MAX_WIDTH;
        int size = span * 2 + 1;
        boolean[] seen = new boolean[size * size];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{0, 0});
        seen[span * size + span] = true;
        int lowX = 0, highX = 0, lowZ = 0, highZ = 0, area = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        while (!queue.isEmpty()) {
            int[] cell = queue.poll();
            area++;
            lowX = Math.min(lowX, cell[0]); highX = Math.max(highX, cell[0]);
            lowZ = Math.min(lowZ, cell[1]); highZ = Math.max(highZ, cell[1]);
            if (highX - lowX + 1 > MAX_WIDTH || highZ - lowZ + 1 > MAX_WIDTH)
                return new Shaped(Result.bad("open", start.offset(cell[0], 0, cell[1])), false);
            for (Direction d : FLAT) {
                int cx = cell[0] + d.getStepX(), cz = cell[1] + d.getStepZ();
                if (Math.abs(cx) > span || Math.abs(cz) > span) return new Shaped(Result.bad("open", start.offset(cx, 0, cz)), false);
                int key = (cx + span) * size + cz + span;
                if (seen[key]) continue;
                at.set(start.getX() + cx, start.getY(), start.getZ() + cz);
                if (!level.isLoaded(at)) return new Shaped(Result.bad("open", at), false);
                if (isShell(level.getBlockState(at).getBlock())) continue;
                seen[key] = true;
                queue.add(new int[]{cx, cz});
            }
        }
        int width = highX - lowX + 1, depth = highZ - lowZ + 1, height = y1 - y0 + 1;
        boolean round = area != width * depth;
        if (width < MIN_WIDTH || depth < MIN_WIDTH || height < MIN_HEIGHT || height > MAX_HEIGHT)
            return new Shaped(Result.bad("size", start), round);

        BlockPos min = new BlockPos(start.getX() + lowX, y0, start.getZ() + lowZ);
        BlockPos max = new BlockPos(start.getX() + highX, y1, start.getZ() + highZ);
        boolean[] footprint = new boolean[width * depth];
        for (int x = 0; x < width; x++)
            for (int z = 0; z < depth; z++)
                footprint[x * depth + z] = seen[(x + lowX + span) * size + z + lowZ + span];

        // Inside, every layer: only fuel, rods and room for water
        int fuel = 0, boron = 0, drives = 0;
        for (int x = 0; x < width; x++)
            for (int z = 0; z < depth; z++) {
                if (!footprint[x * depth + z]) continue;
                for (int y = y0; y <= y1; y++) {
                    at.set(min.getX() + x, y, min.getZ() + z);
                    BlockState state = level.getBlockState(at);
                    if (state.getBlock() instanceof UraniumFuelRod) fuel++;
                    else if (state.getBlock() instanceof BoronControlRod) boron++;
                    else if (!isFree(state)) return new Shaped(Result.bad("inside", at), round);
                }
            }

        // The shell: beside the plan on every layer, and under and over it
        Set<BlockPos> sides = new HashSet<>(), lid = new HashSet<>(), floor = new HashSet<>();
        for (int x = 0; x < width; x++)
            for (int z = 0; z < depth; z++) {
                if (!footprint[x * depth + z]) continue;
                int wx = min.getX() + x, wz = min.getZ() + z;
                floor.add(new BlockPos(wx, y0 - 1, wz));
                lid.add(new BlockPos(wx, y1 + 1, wz));
                for (Direction d : FLAT) {
                    int nx = x + d.getStepX(), nz = z + d.getStepZ();
                    if (nx >= 0 && nz >= 0 && nx < width && nz < depth && footprint[nx * depth + nz]) continue;
                    for (int y = y0; y <= y1; y++) sides.add(new BlockPos(wx + d.getStepX(), y, wz + d.getStepZ()));
                }
            }
        List<BlockPos> ports = new ArrayList<>(), pumps = new ArrayList<>(), computers = new ArrayList<>();
        for (Set<BlockPos> part : List.of(sides, floor, lid))
            for (BlockPos pos : part) {
                Block block = level.getBlockState(pos).getBlock();
                if (block instanceof ControlRodDriveBlock) {
                    if (part != lid) return new Shaped(Result.bad("drive", pos), round);
                    drives++;
                } else if (block instanceof ReactorControllerBlock) {
                    if (!pos.equals(controller)) return new Shaped(Result.bad("two_controllers", pos), round);
                } else if (block instanceof ReactorPortBlock) {
                    ports.add(pos);
                } else if (block instanceof ReactorPumpBlock || block instanceof LargePump.HousingBlock) {
                    pumps.add(pos);
                } else if (block instanceof ReactorComputerBlock) {
                    computers.add(pos);
                } else if (!isWall(block)) {
                    return new Shaped(Result.bad("hole", pos), round);
                }
            }
        return new Shaped(new Result("", BlockPos.ZERO, min, max, fuel, boron, drives, ports, pumps, computers, footprint, List.of()), round);
    }

    /**
     * Room the water can take: air, the line a drive lowers (ours, or Create rope from older worlds),
     * or a liquid (what spills out of a breach can run back in).
     */
    static boolean isFree(BlockState state) {
        return state.isAir() || RodDriveLine.isAny(state) || state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock;
    }

    /** Most holes a vessel can have and still count as one: past that it is wrecked, not breached. */
    static final int MAX_BREACHES = 32;

    /**
     * Checks a vessel already known, of this size and floor plan, the way the full check does, but
     * a missing shell block is a breach to list, not a reason to give up on it: the full check
     * walks out from the controller to find the walls, and a hole sends it out through the gap.
     * Fails as the full check would on anything else, or with more than MAX_BREACHES holes.
     */
    static Result checkKnown(Level level, BlockPos controller, BlockPos min, BlockPos max, boolean[] footprint) {
        int width = max.getX() - min.getX() + 1, depth = max.getZ() - min.getZ() + 1;
        java.util.function.BiPredicate<Integer, Integer> in = (x, z) -> x >= 0 && z >= 0 && x < width && z < depth
                && (footprint == null || x * depth + z < footprint.length && footprint[x * depth + z]);

        int fuel = 0, boron = 0, drives = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = 0; x < width; x++)
            for (int z = 0; z < depth; z++) {
                if (!in.test(x, z)) continue;
                for (int y = min.getY(); y <= max.getY(); y++) {
                    at.set(min.getX() + x, y, min.getZ() + z);
                    if (!level.isLoaded(at)) return Result.bad("open", at);
                    BlockState state = level.getBlockState(at);
                    if (state.getBlock() instanceof UraniumFuelRod) fuel++;
                    else if (state.getBlock() instanceof BoronControlRod) boron++;
                    else if (!isFree(state)) return Result.bad("inside", at);
                }
            }

        // The shell, as each full check sees it: a box has its edges and corners, a shaped vessel
        // only what touches the inside
        Set<BlockPos> sides = new HashSet<>(), lid = new HashSet<>(), floor = new HashSet<>();
        for (int x = -1; x <= width; x++)
            for (int z = -1; z <= depth; z++) {
                int wx = min.getX() + x, wz = min.getZ() + z;
                boolean inside = in.test(x, z);
                if (footprint == null) {
                    boolean overPlan = x >= 0 && z >= 0 && x < width && z < depth;
                    floor.add(new BlockPos(wx, min.getY() - 1, wz));
                    lid.add(new BlockPos(wx, max.getY() + 1, wz));
                    if (!overPlan) for (int y = min.getY(); y <= max.getY(); y++) sides.add(new BlockPos(wx, y, wz));
                    continue;
                }
                if (inside) {
                    floor.add(new BlockPos(wx, min.getY() - 1, wz));
                    lid.add(new BlockPos(wx, max.getY() + 1, wz));
                    continue;
                }
                boolean beside = false;
                for (Direction d : FLAT) beside |= in.test(x + d.getStepX(), z + d.getStepZ());
                if (beside) for (int y = min.getY(); y <= max.getY(); y++) sides.add(new BlockPos(wx, y, wz));
            }
        if (!sides.contains(controller)) return Result.bad("no_inside", controller);

        List<BlockPos> ports = new ArrayList<>(), pumps = new ArrayList<>(), computers = new ArrayList<>(), breaches = new ArrayList<>();
        for (Set<BlockPos> part : List.of(sides, floor, lid))
            for (BlockPos pos : part) {
                if (!level.isLoaded(pos)) return Result.bad("open", pos);
                Block block = level.getBlockState(pos).getBlock();
                if (block instanceof ControlRodDriveBlock) {
                    // A box's lid edges are not over the inside: a drive there is as wrong as in a wall
                    if (part != lid || pos.getX() < min.getX() || pos.getX() > max.getX()
                            || pos.getZ() < min.getZ() || pos.getZ() > max.getZ()) return Result.bad("drive", pos);
                    drives++;
                } else if (block instanceof ReactorControllerBlock) {
                    if (!pos.equals(controller)) return Result.bad("two_controllers", pos);
                } else if (block instanceof ReactorPortBlock) {
                    ports.add(pos);
                } else if (block instanceof ReactorPumpBlock || block instanceof LargePump.HousingBlock) {
                    pumps.add(pos);
                } else if (block instanceof ReactorComputerBlock) {
                    computers.add(pos);
                } else if (!isWall(block)) {
                    breaches.add(pos);
                    if (breaches.size() > MAX_BREACHES) return Result.bad("wrecked", pos);
                }
            }
        return new Result("", BlockPos.ZERO, min, max, fuel, boron, drives, ports, pumps, computers, footprint, breaches);
    }
}
