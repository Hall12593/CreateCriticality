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
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
            return state;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            int key = 0;
            if (level.getBlockEntity(pos) instanceof MimicBoard.BoardBlockEntity board)
                for (int i = 0; i < 4; i++) key = key * 3 + (board.gauges.slots[i] != null ? 1 : board.controls.slots[i] != null ? 2 : 0);
            return SHAPES.computeIfAbsent(key * 4 + state.getValue(FACING).get2DDataValue(), k -> new Shape(state, k / 4));
        }

        /** Two steps, the front one too high to walk up by accident. */
        @Override
        protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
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
            return state == other && side.getAxis() != state.getValue(FACING).getAxis();
        }
    }

    // ── Its shape ─────────────────────────────────────────────────────────────

    /**
     * The desk as it is seen and clicked, with what is set into it. The game's own shapes are made
     * of upright boxes: a click on steps of those would land beside the point aimed at. This one is
     * hit on its true slope; only what asks for boxes gets steps.
     */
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
            ReactorGauge.Frame f = frame(state);
            Vector3f front = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).step(), up = new Vector3f(0, 1, 0);
            float face = MimicBoard.THICKNESS - 0.5f, out = f.shift().dot(f.normal()) + face;
            solids.add(new Solid().behind(f.normal(), out).between(f.right(), -0.5f, 0.5f).between(front, -0.5f, 0.5f).between(up, -0.5f, 0.5f));
            solids.add(new Solid().between(f.right(), -0.5f, 0.5f).between(front, -0.5f, -0.5f + 1.5f / 16f).between(up, 0f, 0.5f));
            for (int i = 0; i < SIDE.length; i++) {
                Vector3f[] ends = new Vector3f[4];
                for (int k = 0; k < 4; k++) {
                    float[] p = SIDE[(i + k / 2) % SIDE.length];
                    ends[k] = new Vector3f(f.right()).mul(k % 2 == 0 ? -0.5f : 0.5f).add(new Vector3f(front).mul(0.5f - p[0] / 16f)).add(0, p[1] / 16f - 0.5f, 0);
                }
                edge(ends[0], ends[2]);
                edge(ends[1], ends[3]);
                edge(ends[0], ends[1]);
            }
            for (int i = 3; i >= 0; i--, set /= 3) {
                if (set % 3 == 0) continue;
                float height = set % 3 == 1 ? ReactorGauge.THICKNESS : 5f / 16f;
                float u = (i & 1) == 0 ? -0.5f : 0f, v = (i & 2) == 0 ? -0.5f : 0f;
                float du = f.shift().dot(f.right()), dv = f.shift().dot(f.down());
                solids.add(new Solid().between(f.normal(), out, out + height).between(f.right(), u + du, u + du + 0.5f).between(f.down(), v + dv, v + dv + 0.5f));
                Vector3f[] corners = new Vector3f[8];
                for (int k = 0; k < 8; k++) corners[k] = new Vector3f(f.shift()).add(new Vector3f(f.right()).mul(u + (k & 1) * 0.5f))
                        .add(new Vector3f(f.down()).mul(v + (k >> 1 & 1) * 0.5f)).add(new Vector3f(f.normal()).mul(face + (k >> 2) * height));
                for (int k = 0; k < 8; k++) for (int bit = 1; bit < 8; bit <<= 1) if ((k & bit) == 0) edge(corners[k], corners[k | bit]);
            }
        }

        private void edge(Vector3f a, Vector3f b) {
            edges.add(new Vector3f(a).add(0.5f, 0.5f, 0.5f));
            edges.add(new Vector3f(b).add(0.5f, 0.5f, 0.5f));
        }

        private static DiscreteVoxelShape steps(BlockState state) {
            BitSetDiscreteVoxelShape steps = new BitSetDiscreteVoxelShape(16, 16, 16);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                float behind = switch (state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING)) {
                    case SOUTH -> 15.5f - z;
                    case WEST -> x + 0.5f;
                    case EAST -> 15.5f - x;
                    default -> z + 0.5f;
                };
                float height = behind > 14.5f ? 16 : 6.9f + (behind - 0.644f) * SIN / COS;
                for (int y = 0; y < Math.round(height); y++) steps.fill(x, y, z);
            }
            return steps;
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
