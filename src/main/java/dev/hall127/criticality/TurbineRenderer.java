package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.List;

/**
 * Draws the inside of a formed big turbine in place of its blade blocks: the rotor shaft, a hub
 * disc for each rotor stage with its blades standing round it, turning at the rotor's speed, and
 * the stator rings fixed to the casing between them, their vanes turned the other way. Each ring
 * has as many blades, and as long, as its blocks make it: short and close at the steam's inlet,
 * long at the far end where the steam has swollen. Seen through a window in the casing.
 */
public class TurbineRenderer extends ShaftRenderer<TurbineBearingBlockEntity> {

    static final ResourceLocation METAL = ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "block/turbine_rotor_metal");

    /** Rotor blades by tier: steel, machined bright, precision the warm tint of the alloy. */
    private static final int[] BLADES = {0xFFC9CED4, 0xFFF0F4F8, 0xFFE8CF92};
    private static final int VANE = 0xFF8D9DB3, HUB = 0xFFAEB5BD, SHAFT = 0xFF7D848C, BAND = 0xFF6F7C8E;
    private static final float SHAFT_RADIUS = 0.26f;
    /** Steps from root to tip of a blade, and round a cylinder. */
    private static final int STATIONS = 4, SIDES = 16;
    /** From this many blocks off its blades are drawn flat and in fewer steps. */
    private static final double FAR = 32;
    private static final int LIGHT_TICKS = 5;

    public TurbineRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(TurbineBearingBlockEntity be, float partialTick, PoseStack ms, MultiBufferSource buffer, int light, int overlay) {
        super.render(be, partialTick, ms, buffer, light, overlay);
        if (be.rings.isEmpty() || be.getLevel() == null) return;
        Direction in = be.getBlockState().getValue(BlockStateProperties.FACING).getOpposite();
        // Ponder's scenes lie nowhere in the world the camera is in
        boolean here = be.getLevel() == Minecraft.getInstance().level;
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        // Closed in on every side there is nothing to see, unless the camera is in there with it
        if (here && !be.windows && !getRenderBoundingBox(be).contains(eye)) return;
        TextureAtlasSprite sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(METAL);
        int length = be.interiorLength();
        if (!(be.drawing instanceof Drawing d) || d.rings != be.rings || d.sprite != sprite || d.length != length)
            be.drawing = new Drawing(be.rings, sprite, length);
        Drawing drawing = (Drawing) be.drawing;
        long now = be.getLevel().getGameTime();
        if (now - drawing.litAt >= LIGHT_TICKS || now < drawing.litAt) {
            drawing.litAt = now;
            for (int at = 1; at < drawing.lights.length; at++) drawing.lights[at] = ringLight(be, in, at);
        }
        BlockPos middle = be.getBlockPos().relative(in, length / 2);
        boolean far = here && middle.distToCenterSqr(eye) > FAR * FAR;
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        float spin = Mth.lerp(partialTick, be.lastAngle, be.angle) * in.getAxisDirection().getStep();

        ms.pushPose();
        ms.translate(0.5, 0.5, 0.5);
        // Local +Y runs down the shaft into the turbine
        ms.mulPose(in.getRotation());
        // A rotor running away shakes, harder the faster it goes
        float shake = Math.min(1f, (be.drawnRpm - TurbineBearingBlockEntity.TOP_SPEED - 8) / 60f) * 0.05f;
        if (shake > 0) {
            float t = now + partialTick;
            ms.translate(shake * Mth.sin(t * 5.3f), 0, shake * Mth.sin(t * 7.1f));
        }
        drawing.shape(false, far).draw(ms.last(), vc, drawing.lights);
        ms.mulPose(Axis.YP.rotationDegrees(spin));
        drawing.shape(true, far).draw(ms.last(), vc, drawing.lights);
        ms.popPose();
    }

    /**
     * A turbine's shapes, worked out once and kept on its bearing until its rings change: the part that
     * turns and the part that stands still, each with a simpler one for when it is far away.
     */
    private static final class Drawing {
        final List<TurbineStructure.Ring> rings;
        final TextureAtlasSprite sprite;
        final int length;
        /** The light at each ring, by how far along the shaft it is. */
        final int[] lights;
        long litAt = -LIGHT_TICKS;
        private final Shape[] shapes = new Shape[4];

        Drawing(List<TurbineStructure.Ring> rings, TextureAtlasSprite sprite, int length) {
            this.rings = rings;
            this.sprite = sprite;
            this.length = length;
            int most = length;
            for (TurbineStructure.Ring ring : rings) most = Math.max(most, ring.at());
            lights = new int[most + 1];
        }

        Shape shape(boolean rotor, boolean far) {
            int i = (rotor ? 1 : 0) + (far ? 2 : 0);
            if (shapes[i] == null) shapes[i] = rotor ? rotor(far) : stators(far);
            return shapes[i];
        }

        /** The shaft, and each rotor's hub and blades. */
        private Shape rotor(boolean far) {
            Shape out = new Shape(sprite);
            cylinder(out, SHAFT_RADIUS, 0.5f, length + 0.5f, 12, SHAFT, Math.max(1, length / 2), true);
            for (TurbineStructure.Ring ring : rings) {
                if (!ring.rotor()) continue;
                int at = ring.at();
                cylinder(out, TurbineStructure.HUB, at - 0.36f, at + 0.36f, SIDES, HUB, at, false);
                annulus(out, SHAFT_RADIUS, TurbineStructure.HUB, at - 0.36f, HUB, at, -1);
                annulus(out, SHAFT_RADIUS, TurbineStructure.HUB, at + 0.36f, HUB, at, 1);
                int count = Mth.clamp(Math.round(8 + 2.2f * ring.blocks()), 10, 72);
                blades(out, count, ring.inner() - 0.02f, ring.outer(), at, 0.52f, 0.34f, 28f, 62f, BLADES[ring.tier()], far);
            }
            return out.done();
        }

        /** The stator rings and their vanes. */
        private Shape stators(boolean far) {
            Shape out = new Shape(sprite);
            for (TurbineStructure.Ring ring : rings) {
                if (ring.rotor()) continue;
                int at = ring.at();
                cylinder(out, ring.inner(), at - 0.22f, at + 0.22f, SIDES, BAND, at, false);
                annulus(out, ring.inner() - 0.07f, ring.inner(), at - 0.22f, BAND, at, -1);
                annulus(out, ring.inner() - 0.07f, ring.inner(), at + 0.22f, BAND, at, 1);
                int count = Mth.clamp(Math.round(10 + 1.8f * ring.blocks()), 12, 64);
                blades(out, count, ring.inner(), ring.outer(), at, 0.5f, 0.46f, -38f, -56f, VANE, far);
            }
            return out.done();
        }
    }

    /** Quads kept as plain numbers, to be turned and handed to the buffer as fast as can be. */
    private static final class Shape {
        /** Numbers to a corner: position and texture; and to a quad, its normal. */
        private static final int CORNER = 5, NORMAL = 3;
        private final TextureAtlasSprite sprite;
        private float[] corners = new float[4096], normals = new float[1024];
        /** Two to a quad: its colour, and the ring it takes its light from. */
        private int[] tints = new int[512];
        private int quads;

        Shape(TextureAtlasSprite sprite) {
            this.sprite = sprite;
        }

        void normal(float nx, float ny, float nz, int colour, int ring) {
            if ((quads + 1) * NORMAL > normals.length) normals = Arrays.copyOf(normals, normals.length * 2);
            if ((quads + 1) * 2 > tints.length) tints = Arrays.copyOf(tints, tints.length * 2);
            if ((quads + 1) * 4 * CORNER > corners.length) corners = Arrays.copyOf(corners, corners.length * 2);
            int n = quads * NORMAL;
            normals[n] = nx;
            normals[n + 1] = ny;
            normals[n + 2] = nz;
            tints[quads * 2] = colour;
            tints[quads * 2 + 1] = ring;
            quads++;
        }

        /** Corner i of the quad whose normal was given last. */
        void corner(int i, float x, float y, float z, float u, float v) {
            int c = ((quads - 1) * 4 + i) * CORNER;
            corners[c] = x;
            corners[c + 1] = y;
            corners[c + 2] = z;
            corners[c + 3] = sprite.getU(u);
            corners[c + 4] = sprite.getV(v);
        }

        Shape done() {
            corners = Arrays.copyOf(corners, quads * 4 * CORNER);
            normals = Arrays.copyOf(normals, quads * NORMAL);
            tints = Arrays.copyOf(tints, quads * 2);
            return this;
        }

        void draw(PoseStack.Pose pose, VertexConsumer vc, int[] lights) {
            Matrix4f m = pose.pose();
            Matrix3f t = pose.normal();
            float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(),
                    m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
            for (int q = 0, c = 0; q < quads; q++) {
                float nx = normals[q * NORMAL], ny = normals[q * NORMAL + 1], nz = normals[q * NORMAL + 2];
                float tx = t.m00() * nx + t.m10() * ny + t.m20() * nz, ty = t.m01() * nx + t.m11() * ny + t.m21() * nz,
                        tz = t.m02() * nx + t.m12() * ny + t.m22() * nz;
                int colour = tints[q * 2], light = lights[tints[q * 2 + 1]];
                for (int i = 0; i < 4; i++, c += CORNER) {
                    float x = corners[c], y = corners[c + 1], z = corners[c + 2];
                    vc.addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                            colour, corners[c + 3], corners[c + 4], OverlayTexture.NO_OVERLAY, light, tx, ty, tz);
                }
            }
        }
    }

    /** The light in a ring: the best of the blocks round the shaft there, which are drawn invisible. */
    private static int ringLight(TurbineBearingBlockEntity be, Direction in, int at) {
        BlockPos centre = be.getBlockPos().relative(in, at);
        int block = 0, sky = 0;
        for (Direction d : Direction.values()) {
            if (d.getAxis() == in.getAxis()) continue;
            int packed = LevelRenderer.getLightColor(be.getLevel(), centre.relative(d));
            block = Math.max(block, LightTexture.block(packed));
            sky = Math.max(sky, LightTexture.sky(packed));
        }
        return LightTexture.pack(block, sky);
    }

    /**
     * {@code count} blades round the axis at height {@code y}, from radius {@code root} to {@code tip}.
     * Each is curved across its chord and twisted from root to tip: {@code twistRoot} and
     * {@code twistTip} are the angles of its chord from the axis, the sign giving the hand.
     */
    private static void blades(Shape out, int count, float root, float tip, int y, float chordRoot, float chordTip,
                               float twistRoot, float twistTip, int colour, boolean far) {
        if (tip - root < 0.05f) return;
        int stations = far ? STATIONS / 2 : STATIONS, across = far ? 2 : 1;
        float[][] px = new float[stations + 1][3], py = new float[stations + 1][3], pz = new float[stations + 1][3];
        for (int b = 0; b < count; b++) {
            double phi = 2 * Math.PI * b / count;
            float rx = (float) Math.cos(phi), rz = (float) Math.sin(phi), tx = -rz, tz = rx;
            for (int i = 0; i <= stations; i++) {
                float f = (float) i / stations;
                float r = Mth.lerp(f, root, tip), chord = Mth.lerp(f, chordRoot, chordTip);
                double theta = Math.toRadians(Mth.lerp(f, twistRoot, twistTip));
                float ca = (float) Math.cos(theta), sa = (float) Math.sin(theta);
                // Across the chord: along the axis and round it; the camber bows out along its normal
                for (int k = 0; k < 3; k++) {
                    float s = (k - 1) * chord / 2, bow = k == 1 ? 0.09f * chord : 0f;
                    float axial = s * ca - bow * sa, round = s * sa + bow * ca;
                    px[i][k] = rx * r + tx * round;
                    py[i][k] = y + axial;
                    pz[i][k] = rz * r + tz * round;
                }
            }
            for (int i = 0; i < stations; i++)
                for (int k = 0; k < 2; k += across) {
                    int n = k + across;
                    float v0 = (float) i / stations, v1 = (float) (i + 1) / stations;
                    quad(out, px[i][k], py[i][k], pz[i][k], k / 2f, v0,
                            px[i][n], py[i][n], pz[i][n], n / 2f, v0,
                            px[i + 1][n], py[i + 1][n], pz[i + 1][n], n / 2f, v1,
                            px[i + 1][k], py[i + 1][k], pz[i + 1][k], k / 2f, v1, colour, y);
                }
        }
    }

    /** The side of a cylinder round the axis, from {@code y0} to {@code y1}; with {@code long_} its texture runs along it. */
    private static void cylinder(Shape out, float r, float y0, float y1, int sides, int colour, int ring, boolean long_) {
        for (int i = 0; i < sides; i++) {
            double a0 = 2 * Math.PI * i / sides, a1 = 2 * Math.PI * (i + 1) / sides;
            float x0 = r * (float) Math.cos(a0), z0 = r * (float) Math.sin(a0), x1 = r * (float) Math.cos(a1), z1 = r * (float) Math.sin(a1);
            float u0 = (float) i / sides, u1 = (float) (i + 1) / sides;
            float va = 0f, vb = long_ ? Math.min(1f, (y1 - y0) / 8f) : 1f;
            quad(out, x0, y0, z0, u0, va, x1, y0, z1, u1, va, x1, y1, z1, u1, vb, x0, y1, z0, u0, vb, colour, ring);
        }
    }

    /** A flat ring across the axis at height {@code y}, between two radii, facing {@code side}. */
    private static void annulus(Shape out, float inner, float outer, float y, int colour, int ring, int side) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = 2 * Math.PI * i / SIDES, a1 = 2 * Math.PI * (i + 1) / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = (float) i / SIDES, u1 = (float) (i + 1) / SIDES;
            if (side > 0)
                quad(out, inner * c0, y, inner * s0, u0, 0, inner * c1, y, inner * s1, u1, 0,
                        outer * c1, y, outer * s1, u1, 1, outer * c0, y, outer * s0, u0, 1, colour, ring);
            else
                quad(out, outer * c0, y, outer * s0, u0, 1, outer * c1, y, outer * s1, u1, 1,
                        inner * c1, y, inner * s1, u1, 0, inner * c0, y, inner * s0, u0, 0, colour, ring);
        }
    }

    private static void quad(Shape out, float ax, float ay, float az, float au, float av, float bx, float by, float bz, float bu, float bv,
                             float cx, float cy, float cz, float cu, float cv, float dx, float dy, float dz, float du, float dv,
                             int colour, int ring) {
        // The normal from the diagonals, for the shading
        float ex = cx - ax, ey = cy - ay, ez = cz - az, fx = dx - bx, fy = dy - by, fz = dz - bz;
        float nx = ey * fz - ez * fy, ny = ez * fx - ex * fz, nz = ex * fy - ey * fx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6f) return;
        nx /= len;
        ny /= len;
        nz /= len;
        out.normal(nx, ny, nz, colour, ring);
        out.corner(0, ax, ay, az, au, av);
        out.corner(1, bx, by, bz, bu, bv);
        out.corner(2, cx, cy, cz, cu, cv);
        out.corner(3, dx, dy, dz, du, dv);
    }

    @Override
    public boolean shouldRenderOffScreen(TurbineBearingBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public AABB getRenderBoundingBox(TurbineBearingBlockEntity be) {
        Direction in = be.getBlockState().getValue(BlockStateProperties.FACING).getOpposite();
        BlockPos far = be.getBlockPos().relative(in, Math.max(1, be.interiorLength()));
        return new AABB(be.getBlockPos()).minmax(new AABB(far)).inflate(4);
    }
}
