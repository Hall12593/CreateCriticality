package com.createnuclearindustrys;

import com.simibubi.create.AllBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * A reactor is a closed box of casing, glass and ports, 3 to 19 blocks wide inside and 4 to 16
 * high, with one controller in a side wall and any number of control rod drives in the lid.
 */
final class ReactorStructure {

    private static final int MIN_WIDTH = 3, MAX_WIDTH = 19, MIN_HEIGHT = 4, MAX_HEIGHT = 16;

    /** {@code problem} is empty when the reactor is complete; min and max bound the inside. */
    record Result(String problem, BlockPos where, BlockPos min, BlockPos max,
                  int fuel, int boron, int drives, List<BlockPos> ports, List<BlockPos> pumps, List<BlockPos> computers) {
        static Result bad(String problem, BlockPos where) {
            return new Result(problem, where.immutable(), BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, List.of(), List.of(), List.of());
        }

        int width() { return max.getX() - min.getX() + 1; }
        int height() { return max.getY() - min.getY() + 1; }
        int depth() { return max.getZ() - min.getZ() + 1; }
    }

    private ReactorStructure() {}

    static boolean isWall(Block block) {
        return block == CreateNuclearIndustrys.REACTOR_CASING.get() || block == CreateNuclearIndustrys.REACTOR_GLASS.get()
                || block instanceof ReactorPortBlock || block instanceof ReactorPumpBlock
                || block instanceof ReactorComputerBlock;
    }

    static boolean isShell(Block block) {
        return isWall(block) || block instanceof ReactorControllerBlock || block instanceof ControlRodDriveBlock;
    }

    static Result check(Level level, BlockPos controller, Direction inwards) {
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
            } else if (block instanceof ReactorPumpBlock) {
                pumps.add(pos.immutable());
            } else if (block instanceof ReactorComputerBlock) {
                computers.add(pos.immutable());
            } else if (!isWall(block)) {
                return Result.bad("hole", pos);
            }
        }
        return new Result("", BlockPos.ZERO, min.immutable(), max.immutable(), fuel, boron, drives, ports, pumps, computers);
    }

    /** Room the water can take: air, or the rope a drive lowers. */
    static boolean isFree(BlockState state) {
        return state.isAir() || AllBlocks.ROPE.has(state) || AllBlocks.PULLEY_MAGNET.has(state);
    }
}
