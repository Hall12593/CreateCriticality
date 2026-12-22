package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.CubePointRange;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Control Desk: a Mimic Board leaning back on a desk one block high, so that what is set into it
 * faces whoever stands in front. Everything a board takes, it takes too; desks side by side are one
 * surface. Its face is as long as a board's, so points and quarters are the same on both.
 */
final class ControlDesk {

    private ControlDesk() {}

    /** How far the face leans back from level: 30 degrees. */
    private static final float SIN = 0.5f, COS = 0.8660254f;
    /** The desk from the side, in pixels: how far behind its front, and how high. */
    private static final float[][] SIDE = {{0, 0}, {0, 6.9f}, {0.644f, 6.9f}, {14.5f, 14.9f}, {14.5f, 16}, {16, 16}, {16, 0}};

    /** How its face lies: as a board's that leans, moved to where the desk holds it. */
    static ReactorGauge.Frame frame(BlockState state) {
        Vector3f front = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).step();
        Vector3f normal = new Vector3f(front).mul(SIN).add(0, COS, 0), down = new Vector3f(front).mul(COS).add(0, -SIN, 0);
        return new ReactorGauge.Frame(normal, new Vector3f(normal).cross(down), down,
                new Vector3f(front).mul(0.428f / 16f).add(0, 2.9f / 16f, 0).add(new Vector3f(normal).mul(0.5f - MimicBoard.THICKNESS)));
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class DeskBlock extends MimicBoard.BoardBlock {
        public static final MapCodec<DeskBlock> CODEC = simpleCodec(DeskBlock::new);
        private static final Map<Integer, VoxelShape> SHAPES = new ConcurrentHashMap<>();

        public DeskBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        /** It stands on the floor only. */
        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, CORNER);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            BlockState corner = corner(context.getLevel(), context.getClickedPos(), context.getHorizontalDirection().getOpposite());
            return corner != null ? corner : defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        }

        /**
         * A desk put where two rows meet at right angles, one ending on each side of it, turns the
         * corner with them: one face for each row. Null if no two rows meet there. Those that face the
         * way the player looks come first.
         */
        BlockState corner(net.minecraft.world.level.BlockGetter level, BlockPos pos, Direction looking) {
            List<Direction> ways = new ArrayList<>(List.of(looking, looking.getClockWise(), looking.getCounterClockWise(), looking.getOpposite()));
            for (Direction way : ways)
                for (MimicBoard.Corner corner : new MimicBoard.Corner[]{MimicBoard.Corner.RIGHT, MimicBoard.Corner.LEFT}) {
                    BlockState first = defaultBlockState().setValue(FACING, way), state = first.setValue(CORNER, corner), second = MimicBoard.second(state);
                    BlockPos right = HeatDisplay.step(first, false), across = HeatDisplay.step(second, false);
                    boolean toRight = corner == MimicBoard.Corner.RIGHT;
                    if (MimicBoard.board(level, first, toRight ? pos.subtract(right) : pos.offset(right)) != null
                            && MimicBoard.board(level, second, toRight ? pos.offset(across) : pos.subtract(across)) != null) return state;
                }
            return null;
        }

        /**
         * A desk put to start a row at right angles to the end of another turns that end desk into a
         * corner, if nothing is set into it and its row does not run on past it.
         */
        @Override
        public void setPlacedBy(net.minecraft.world.level.Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
            super.setPlacedBy(level, pos, state, placer, stack);
            if (level.isClientSide() || MimicBoard.cornerOf(state) != MimicBoard.Corner.NONE) return;
            Direction facing = state.getValue(FACING);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos end = pos.relative(d);
                BlockState there = level.getBlockState(end);
                if (!there.is(this) || MimicBoard.cornerOf(there) != MimicBoard.Corner.NONE || there.getValue(FACING).getAxis() == facing.getAxis()
                        || !(level.getBlockEntity(end) instanceof MimicBoard.BoardBlockEntity board) || !board.contents().isEmpty()) continue;
                BlockState corner = corner(level, end, there.getValue(FACING));
                if (corner == null || !endsAt(level, end, corner)) continue;
                Direction one = corner.getValue(FACING), other = MimicBoard.second(corner).getValue(FACING);
                if (!(one == there.getValue(FACING) && other == facing || one == facing && other == there.getValue(FACING))) continue;
                level.setBlock(end, corner, Block.UPDATE_ALL);
                return;
            }
        }

        /** Whether neither row of a corner desk at pos would run on past it. */
        private boolean endsAt(BlockGetter level, BlockPos pos, BlockState corner) {
            BlockState first = MimicBoard.plain(corner), second = MimicBoard.second(corner);
            boolean toRight = MimicBoard.cornerOf(corner) == MimicBoard.Corner.RIGHT;
            BlockPos right = HeatDisplay.step(first, false), across = HeatDisplay.step(second, false);
            return MimicBoard.board(level, first, toRight ? pos.offset(right) : pos.subtract(right)) == null
                    && MimicBoard.board(level, second, toRight ? pos.subtract(across) : pos.offset(across)) == null;
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
            return state;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            int key = 0;
            if (level.getBlockEntity(pos) instanceof MimicBoard.BoardBlockEntity board) {
                // A panel over the whole face is one box, past the keys of the four quarters
                if (board.panel != null) key = PANEL + board.panel.kind().ordinal();
                else for (int i = 0; i < 4; i++) key = key * 4 + (board.gauges.slots[i] != null ? 1 : board.controls.slots[i] != null || board.quarters[i] != null ? 2 : board.halves[i / 2] != null ? 3 : 0);
            }
            return SHAPES.computeIfAbsent((key * 4 + state.getValue(FACING).get2DDataValue()) * 3 + state.getValue(CORNER).ordinal(), k -> new Shape(state, k / 12));
        }

        /** Two steps, the front one too high to walk up by accident. */
        @Override
        protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            BlockState second = MimicBoard.second(state);
            if (second != null) return Shapes.or(getCollisionShape(MimicBoard.plain(state), level, pos, context), getCollisionShape(second, level, pos, context));
            return switch (state.getValue(FACING)) {
                case SOUTH -> Shapes.or(Block.box(0, 0, 0, 16, 16, 8), Block.box(0, 0, 8, 16, 11, 16));
                case WEST -> Shapes.or(Block.box(8, 0, 0, 16, 16, 16), Block.box(0, 0, 0, 8, 11, 16));
                case EAST -> Shapes.or(Block.box(0, 0, 0, 8, 16, 16), Block.box(8, 0, 0, 16, 11, 16));
                default -> Shapes.or(Block.box(0, 0, 8, 16, 16, 16), Block.box(0, 0, 0, 16, 11, 8));
            };
        }

        /** Only the ends of a row are hidden by the next desk: its back stands higher than the front of one behind it. */
        @Override
        protected boolean skipRendering(BlockState state, BlockState other, Direction side) {
            return state == other && MimicBoard.second(state) == null && side.getAxis() != state.getValue(FACING).getAxis();
        }
    }

    // ── Its shape ─────────────────────────────────────────────────────────────

    /**
     * The desk as it is seen and clicked, with what is set into it. The game's own shapes are made
     * of upright boxes: a click on steps of those would land beside the point aimed at. This one is
     * hit on its true slope; only what asks for boxes gets steps.
     */
    /** The first shape key of a panel over the whole face: the quarters take those below it. */
    private static final int PANEL = 256;

    private static final class Shape extends VoxelShape {
        private static final DoubleList POINTS = new CubePointRange(16);

        /** A convex solid: the planes it lies behind, as a normal and a distance, from the middle of the block. */
        private record Solid(List<Vector3f> normals, List<Float> distances) {
            Solid() {
                this(new ArrayList<>(), new ArrayList<>());
            }

            /** Lies between two distances along a direction. */
            Solid between(Vector3f along, float from, float to) {
                return behind(along, to).behind(new Vector3f(along).negate(), -from);
            }

            Solid behind(Vector3f normal, float distance) {
                normals.add(normal);
                distances.add(distance);
                return this;
            }
        }

        private final List<Solid> solids = new ArrayList<>();
        /** The ends of each line of the outline, from the corner of the block. */
        private final List<Vector3f> edges = new ArrayList<>();

        Shape(BlockState state, int set) {
            super(steps(state));
            // A corner desk is both desks at once: what lies under either face
            BlockState second = MimicBoard.second(state);
            boolean corner = second != null;
            if (corner) {
                solids.addAll(new Shape(second, 0).solids);
                corner(state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).step(), second.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).step());
                state = MimicBoard.plain(state);
            }
            ReactorGauge.Frame f = frame(state);
            Vector3f front = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).step(), up = new Vector3f(0, 1, 0);
            float face = MimicBoard.THICKNESS - 0.5f, out = f.shift().dot(f.normal()) + face;
            solids.add(new Solid().behind(f.normal(), out).between(f.right(), -0.5f, 0.5f).between(front, -0.5f, 0.5f).between(up, -0.5f, 0.5f));
            solids.add(new Solid().between(f.right(), -0.5f, 0.5f).between(front, -0.5f, -0.5f + 1.5f / 16f).between(up, 0f, 0.5f));
            for (int i = 0; i < SIDE.length && !corner; i++) {
                Vector3f[] ends = new Vector3f[4];
                for (int k = 0; k < 4; k++) {
                    float[] p = SIDE[(i + k / 2) % SIDE.length];
                    ends[k] = new Vector3f(f.right()).mul(k % 2 == 0 ? -0.5f : 0.5f).add(new Vector3f(front).mul(0.5f - p[0] / 16f)).add(0, p[1] / 16f - 0.5f, 0);
                }
                edge(ends[0], ends[2]);
                edge(ends[1], ends[3]);
                edge(ends[0], ends[1]);
            }
            if (set >= PANEL) {
                box(f, out, face, -0.5f, -0.5f, 1f, 1f, FacePanel.Kind.values()[set - PANEL].create().top() / 16f);
                return;
            }
            for (int i = 3; i >= 0; i--, set /= 4) {
                int in = set % 4;
                // A panel over half the face is one box along its row, from its left quarter
                if (in == 0 || in == 3 && (i & 1) == 1) continue;
                float u = (i & 1) == 0 ? -0.5f : 0f, v = (i & 2) == 0 ? -0.5f : 0f;
                if (in == 3) box(f, out, face, -0.5f, v, 1f, 0.5f, 5f / 16f);
                else box(f, out, face, u, v, 0.5f, 0.5f, in == 1 ? ReactorGauge.THICKNESS : 5f / 16f);
            }
        }

        /** A box standing height out of the face, wide by long along it, from (u, v) from the middle. */
        private void box(ReactorGauge.Frame f, float out, float face, float u, float v, float wide, float tall, float height) {
            float du = f.shift().dot(f.right()), dv = f.shift().dot(f.down());
            solids.add(new Solid().between(f.normal(), out, out + height).between(f.right(), u + du, u + du + wide).between(f.down(), v + dv, v + dv + tall));
            Vector3f[] corners = new Vector3f[8];
            for (int k = 0; k < 8; k++) corners[k] = new Vector3f(f.shift()).add(new Vector3f(f.right()).mul(u + (k & 1) * wide))
                    .add(new Vector3f(f.down()).mul(v + (k >> 1 & 1) * tall)).add(new Vector3f(f.normal()).mul(face + (k >> 2) * height));
            for (int k = 0; k < 8; k++) for (int bit = 1; bit < 8; bit <<= 1) if ((k & bit) == 0) edge(corners[k], corners[k | bit]);
        }

        /** The outline of a corner desk: the ends of both rows, where the slopes meet, and its back. */
        private void corner(Vector3f a, Vector3f b) {
            for (int i = 0; i < SIDE.length; i++) {
                float[] p = SIDE[i], q = SIDE[(i + 1) % SIDE.length];
                edge(at(a, b, p[0], 0, p[1]), at(a, b, q[0], 0, q[1]));
                edge(at(a, b, 0, p[0], p[1]), at(a, b, 0, q[0], q[1]));
            }
            float back = SIDE[3][0], top = SIDE[3][1], low = SIDE[2][1], ledge = SIDE[2][0];
            edge(at(a, b, ledge, ledge, low), at(a, b, back, back, top));
            edge(at(a, b, ledge, 0, low), at(a, b, ledge, ledge, low));
            edge(at(a, b, 0, ledge, low), at(a, b, ledge, ledge, low));
            for (float y : new float[]{top, 16}) {
                edge(at(a, b, back, 0, y), at(a, b, back, back, y));
                edge(at(a, b, 0, back, y), at(a, b, back, back, y));
            }
            edge(at(a, b, back, back, top), at(a, b, back, back, 16));
            for (float y : new float[]{0, 16}) {
                edge(at(a, b, 16, 0, y), at(a, b, 16, 16, y));
                edge(at(a, b, 0, 16, y), at(a, b, 16, 16, y));
            }
            edge(at(a, b, 16, 16, 0), at(a, b, 16, 16, 16));
        }

        /** A point of a corner desk, from the middle of the block: so many pixels behind the front of each row, and so high. */
        private static Vector3f at(Vector3f a, Vector3f b, float behindA, float behindB, float high) {
            return new Vector3f(a).mul(0.5f - behindA / 16f).add(new Vector3f(b).mul(0.5f - behindB / 16f)).add(0, high / 16f - 0.5f, 0);
        }

        private void edge(Vector3f a, Vector3f b) {
            edges.add(new Vector3f(a).add(0.5f, 0.5f, 0.5f));
            edges.add(new Vector3f(b).add(0.5f, 0.5f, 0.5f));
        }

        private static DiscreteVoxelShape steps(BlockState state) {
            BitSetDiscreteVoxelShape steps = new BitSetDiscreteVoxelShape(16, 16, 16);
            BlockState second = MimicBoard.second(state);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                float behind = behind(state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING), x, z);
                if (second != null) behind = Math.max(behind, behind(second.getValue(FaceAttachedHorizontalDirectionalBlock.FACING), x, z));
                float height = behind > 14.5f ? 16 : 6.9f + (behind - 0.644f) * SIN / COS;
                for (int y = 0; y < Math.round(height); y++) steps.fill(x, y, z);
            }
            return steps;
        }

        /** How far behind the front of a desk facing this way a column of the block is, in pixels. */
        private static float behind(Direction facing, int x, int z) {
            return switch (facing) {
                case SOUTH -> 15.5f - z;
                case WEST -> x + 0.5f;
                case EAST -> 15.5f - x;
                default -> z + 0.5f;
            };
        }

        @Override
        public DoubleList getCoords(Direction.Axis axis) {
            return POINTS;
        }

        @Override
        public void forAllEdges(Shapes.DoubleLineConsumer lines) {
            for (int i = 0; i < edges.size(); i += 2) {
                Vector3f a = edges.get(i), b = edges.get(i + 1);
                lines.consume(a.x, a.y, a.z, b.x, b.y, b.z);
            }
        }

        @Override
        public BlockHitResult clip(Vec3 from, Vec3 to, BlockPos pos) {
            Vec3 start = from.subtract(pos.getCenter()), way = to.subtract(from);
            if (way.lengthSqr() < 1e-7) return null;
            double nearest = Double.MAX_VALUE;
            Vector3f side = null;
            for (Solid solid : solids) {
                double in = 0, out = 1;
                Vector3f through = null;
                for (int i = 0; i < solid.normals.size() && in <= out; i++) {
                    Vector3f n = solid.normals.get(i);
                    double off = start.x * n.x + start.y * n.y + start.z * n.z - solid.distances.get(i), toward = way.x * n.x + way.y * n.y + way.z * n.z;
                    if (Math.abs(toward) < 1e-9) {
                        if (off > 0) out = -1;
                    } else if (toward < 0) {
                        if (-off / toward > in) {
                            in = -off / toward;
                            through = n;
                        }
                    } else out = Math.min(out, -off / toward);
                }
                if (in > out) continue;
                if (through == null) return new BlockHitResult(from, Direction.getNearest(way).getOpposite(), pos.immutable(), true);
                if (in >= nearest) continue;
                nearest = in;
                side = through;
            }
            return side == null ? null : new BlockHitResult(from.add(way.scale(nearest)), Direction.getNearest(side.x, side.y, side.z), pos.immutable(), false);
        }
    }
}
