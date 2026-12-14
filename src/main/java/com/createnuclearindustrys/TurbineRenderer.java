package com.createnuclearindustrys;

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

/**
 * Draws the inside of a formed big turbine in place of its blade blocks: the rotor shaft, a hub
 * disc for each rotor stage with its blades standing round it, turning at the rotor's speed, and
 * the stator rings fixed to the casing between them, their vanes turned the other way. Each ring
 * has as many blades, and as long, as its blocks make it: short and close at the steam's inlet,
 * long at the far end where the steam has swollen. Seen through a window in the casing.
 */
public class TurbineRenderer extends ShaftRenderer<TurbineBearingBlockEntity> {

    static final ResourceLocation METAL = ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "block/turbine_rotor_metal");

    /** Rotor blades by tier: steel, machined bright, precision the warm tint of the alloy. */
    private static final int[] BLADES = {0xFFC9CED4, 0xFFF0F4F8, 0xFFE8CF92};
    private static final int VANE = 0xFF8D9DB3, HUB = 0xFFAEB5BD, SHAFT = 0xFF7D848C, BAND = 0xFF6F7C8E;
    private static final float SHAFT_RADIUS = 0.26f;
    /** Steps from root to tip of a blade, and round a cylinder. */
    private static final int STATIONS = 4, SIDES = 16;

    public TurbineRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(TurbineBearingBlockEntity be, float partialTick, PoseStack ms, MultiBufferSource buffer, int light, int overlay) {
        super.render(be, partialTick, ms, buffer, light, overlay);
        if (be.rings.isEmpty() || be.getLevel() == null) return;
        Direction in = be.getBlockState().getValue(BlockStateProperties.FACING).getOpposite();
        TextureAtlasSprite sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(METAL);
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        int length = be.interiorLength();
        float spin = Mth.lerp(partialTick, be.lastAngle, be.angle) * in.getAxisDirection().getStep();

        ms.pushPose();
        ms.translate(0.5, 0.5, 0.5);
        // Local +Y runs down the shaft into the turbine
        ms.mulPose(in.getRotation());

        // The shaft, turning, and each rotor's hub
        ms.pushPose();
        ms.mulPose(Axis.YP.rotationDegrees(spin));
        PoseStack.Pose rotor = ms.last();
        cylinder(rotor, vc, sprite, SHAFT_RADIUS, 0.5f, length + 0.5f, 12, SHAFT, ringLight(be, in, Math.max(1, length / 2)), true);
        for (TurbineStructure.Ring ring : be.rings) {
            if (!ring.rotor()) continue;
            int l = ringLight(be, in, ring.at());
            float y = ring.at();
            cylinder(rotor, vc, sprite, TurbineStructure.HUB, y - 0.36f, y + 0.36f, SIDES, HUB, l, false);
            annulus(rotor, vc, sprite, SHAFT_RADIUS, TurbineStructure.HUB, y - 0.36f, HUB, l, -1);
            annulus(rotor, vc, sprite, SHAFT_RADIUS, TurbineStructure.HUB, y + 0.36f, HUB, l, 1);
            int count = Mth.clamp(Math.round(8 + 2.2f * ring.blocks()), 10, 72);
            blades(rotor, vc, sprite, count, ring.inner() - 0.02f, ring.outer(), y, 0.52f, 0.34f, 28f, 62f, BLADES[ring.tier()], l);
        }
        ms.popPose();

        // The stators, standing still
        PoseStack.Pose still = ms.last();
        for (TurbineStructure.Ring ring : be.rings) {
            if (ring.rotor()) continue;
            int l = ringLight(be, in, ring.at());
            float y = ring.at();
            cylinder(still, vc, sprite, ring.inner(), y - 0.22f, y + 0.22f, SIDES, BAND, l, false);
            annulus(still, vc, sprite, ring.inner() - 0.07f, ring.inner(), y - 0.22f, BAND, l, -1);
            annulus(still, vc, sprite, ring.inner() - 0.07f, ring.inner(), y + 0.22f, BAND, l, 1);
            int count = Mth.clamp(Math.round(10 + 1.8f * ring.blocks()), 12, 64);
            blades(still, vc, sprite, count, ring.inner(), ring.outer(), y, 0.5f, 0.46f, -38f, -56f, VANE, l);
        }
        ms.popPose();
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
    private static void blades(PoseStack.Pose pose, VertexConsumer vc, TextureAtlasSprite sprite, int count, float root, float tip,
                               float y, float chordRoot, float chordTip, float twistRoot, float twistTip, int colour, int light) {
        if (tip - root < 0.05f) return;
        float[][] px = new float[STATIONS + 1][3], py = new float[STATIONS + 1][3], pz = new float[STATIONS + 1][3];
        for (int b = 0; b < count; b++) {
            double phi = 2 * Math.PI * b / count;
            float rx = (float) Math.cos(phi), rz = (float) Math.sin(phi), tx = -rz, tz = rx;
            for (int i = 0; i <= STATIONS; i++) {
                float f = (float) i / STATIONS;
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
            for (int i = 0; i < STATIONS; i++)
                for (int k = 0; k < 2; k++) {
                    float v0 = (float) i / STATIONS, v1 = (float) (i + 1) / STATIONS;
                    quad(pose, vc, sprite,
                            px[i][k], py[i][k], pz[i][k], k / 2f, v0,
                            px[i][k + 1], py[i][k + 1], pz[i][k + 1], (k + 1) / 2f, v0,
                            px[i + 1][k + 1], py[i + 1][k + 1], pz[i + 1][k + 1], (k + 1) / 2f, v1,
                            px[i + 1][k], py[i + 1][k], pz[i + 1][k], k / 2f, v1, colour, light);
                }
        }
    }

    /** The side of a cylinder round the axis, from {@code y0} to {@code y1}; with {@code long_} its texture runs along it. */
    private static void cylinder(PoseStack.Pose pose, VertexConsumer vc, TextureAtlasSprite sprite, float r, float y0, float y1,
                                 int sides, int colour, int light, boolean long_) {
        for (int i = 0; i < sides; i++) {
            double a0 = 2 * Math.PI * i / sides, a1 = 2 * Math.PI * (i + 1) / sides;
            float x0 = r * (float) Math.cos(a0), z0 = r * (float) Math.sin(a0), x1 = r * (float) Math.cos(a1), z1 = r * (float) Math.sin(a1);
            float u0 = (float) i / sides, u1 = (float) (i + 1) / sides;
            float va = 0f, vb = long_ ? Math.min(1f, (y1 - y0) / 8f) : 1f;
            quad(pose, vc, sprite, x0, y0, z0, u0, va, x1, y0, z1, u1, va, x1, y1, z1, u1, vb, x0, y1, z0, u0, vb, colour, light);
        }
    }

    /** A flat ring across the axis at height {@code y}, between two radii, facing {@code side}. */
    private static void annulus(PoseStack.Pose pose, VertexConsumer vc, TextureAtlasSprite sprite, float inner, float outer, float y,
                                int colour, int light, int side) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = 2 * Math.PI * i / SIDES, a1 = 2 * Math.PI * (i + 1) / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = (float) i / SIDES, u1 = (float) (i + 1) / SIDES;
            if (side > 0)
                quad(pose, vc, sprite, inner * c0, y, inner * s0, u0, 0, inner * c1, y, inner * s1, u1, 0,
                        outer * c1, y, outer * s1, u1, 1, outer * c0, y, outer * s0, u0, 1, colour, light);
            else
                quad(pose, vc, sprite, outer * c0, y, outer * s0, u0, 1, outer * c1, y, outer * s1, u1, 1,
                        inner * c1, y, inner * s1, u1, 0, inner * c0, y, inner * s0, u0, 0, colour, light);
        }
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vc, TextureAtlasSprite sprite,
                             float ax, float ay, float az, float au, float av, float bx, float by, float bz, float bu, float bv,
                             float cx, float cy, float cz, float cu, float cv, float dx, float dy, float dz, float du, float dv,
                             int colour, int light) {
        // The normal from the diagonals, for the shading
        float ex = cx - ax, ey = cy - ay, ez = cz - az, fx = dx - bx, fy = dy - by, fz = dz - bz;
        float nx = ey * fz - ez * fy, ny = ez * fx - ex * fz, nz = ex * fy - ey * fx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6f) return;
        nx /= len;
        ny /= len;
        nz /= len;
        vertex(pose, vc, sprite, ax, ay, az, au, av, colour, light, nx, ny, nz);
        vertex(pose, vc, sprite, bx, by, bz, bu, bv, colour, light, nx, ny, nz);
        vertex(pose, vc, sprite, cx, cy, cz, cu, cv, colour, light, nx, ny, nz);
        vertex(pose, vc, sprite, dx, dy, dz, du, dv, colour, light, nx, ny, nz);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer vc, TextureAtlasSprite sprite, float x, float y, float z,
                               float u, float v, int colour, int light, float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z).setColor(colour).setUv(sprite.getU(u), sprite.getV(v))
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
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
