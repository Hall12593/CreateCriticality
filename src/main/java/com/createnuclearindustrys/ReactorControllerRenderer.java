package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.foundation.blockEntity.renderer.SafeBlockEntityRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;

/** The water inside the vessel, glowing blue (Cherenkov light) while the core runs. */
public class ReactorControllerRenderer extends SafeBlockEntityRenderer<ReactorControllerBlockEntity> {

    private static final int CALM = 0x3F76E4, GLOWING = 0x8FE8FF;

    public ReactorControllerRenderer(BlockEntityRendererProvider.Context context) {}

    private static final float INSET = 0.004f;

    @Override
    protected void renderSafe(ReactorControllerBlockEntity be, float partialTicks, PoseStack ms,
                              MultiBufferSource buffer, int light, int overlay) {
        if (!be.formed() || be.waterHeight <= 0.01f || be.getLevel() == null) return;
        TextureAtlasSprite sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(IClientFluidTypeExtensions.of(Fluids.WATER).getStillTexture());

        float glow = Mth.clamp((be.power + be.decay) / 60f, 0f, 1f);
        int rgb = lerp(CALM, GLOWING, glow);
        int color = (0xB0 << 24) | rgb;
        BlockPos min = be.min(), max = be.max(), origin = be.getBlockPos();
        int around = LevelRenderer.getLightColor(be.getLevel(), BlockPos.containing(
                (min.getX() + max.getX()) / 2.0, max.getY(), (min.getZ() + max.getZ()) / 2.0));
        int packed = LightTexture.pack(Math.max(LightTexture.block(around), Math.round(glow * 15)), LightTexture.sky(around));

        if (be.shaped()) {
            renderShaped(be, ms, buffer.getBuffer(ReactorRenderTypes.WATER), sprite, color, packed);
            return;
        }

        // Drawn a hair inside the walls: on their faces it would flicker against them
        float x0 = min.getX() - origin.getX() + INSET, y0 = min.getY() - origin.getY() + INSET, z0 = min.getZ() - origin.getZ() + INSET;
        float x1 = max.getX() + 1 - origin.getX() - INSET, z1 = max.getZ() + 1 - origin.getZ() - INSET;
        float y1 = y0 + Math.min(be.waterHeight, max.getY() - min.getY() + 1) - 0.01f;
        VertexConsumer vc = buffer.getBuffer(ReactorRenderTypes.WATER);
        PoseStack.Pose pose = ms.last();
        float w = x1 - x0, h = y1 - y0, d = z1 - z0;
        face(vc, pose, sprite, color, packed, x0, y1, z0, 0, 0, d, w, 0, 0, 0, 1, 0);   // up
        face(vc, pose, sprite, color, packed, x0, y0, z0, w, 0, 0, 0, 0, d, 0, -1, 0);  // down
        face(vc, pose, sprite, color, packed, x0, y0, z0, 0, h, 0, w, 0, 0, 0, 0, -1);  // north
        face(vc, pose, sprite, color, packed, x0, y0, z1, w, 0, 0, 0, h, 0, 0, 0, 1);   // south
        face(vc, pose, sprite, color, packed, x0, y0, z0, 0, 0, d, 0, h, 0, -1, 0, 0);  // west
        face(vc, pose, sprite, color, packed, x1, y0, z0, 0, h, 0, 0, 0, d, 1, 0, 0);   // east
    }

    /**
     * A round vessel: the water column by column, with a side face only where the next column is
     * outside the vessel, so it follows the curve of the wall.
     */
    private static void renderShaped(ReactorControllerBlockEntity be, PoseStack ms, VertexConsumer vc,
                                     TextureAtlasSprite sprite, int color, int packed) {
        BlockPos min = be.min(), max = be.max(), origin = be.getBlockPos();
        int nx = max.getX() - min.getX() + 1, nz = max.getZ() - min.getZ() + 1;
        PoseStack.Pose pose = ms.last();
        float y0 = min.getY() - origin.getY() + INSET;
        float h = Math.min(be.waterHeight, max.getY() - min.getY() + 1) - 0.01f - INSET;
        float y1 = y0 + h;
        for (int x = 0; x < nx; x++)
            for (int z = 0; z < nz; z++) {
                if (!be.insideColumn(x, z)) continue;
                boolean north = !be.insideColumn(x, z - 1) || z == 0, south = z == nz - 1 || !be.insideColumn(x, z + 1);
                boolean west = x == 0 || !be.insideColumn(x - 1, z), east = x == nx - 1 || !be.insideColumn(x + 1, z);
                // Pulled in a hair only where it meets a wall
                float cx0 = min.getX() + x - origin.getX() + (west ? INSET : 0), cx1 = min.getX() + x + 1 - origin.getX() - (east ? INSET : 0);
                float cz0 = min.getZ() + z - origin.getZ() + (north ? INSET : 0), cz1 = min.getZ() + z + 1 - origin.getZ() - (south ? INSET : 0);
                float w = cx1 - cx0, d = cz1 - cz0;
                face(vc, pose, sprite, color, packed, cx0, y1, cz0, 0, 0, d, w, 0, 0, 0, 1, 0);
                face(vc, pose, sprite, color, packed, cx0, y0, cz0, w, 0, 0, 0, 0, d, 0, -1, 0);
                if (north) face(vc, pose, sprite, color, packed, cx0, y0, cz0, 0, h, 0, w, 0, 0, 0, 0, -1);
                if (south) face(vc, pose, sprite, color, packed, cx0, y0, cz1, w, 0, 0, 0, h, 0, 0, 0, 1);
                if (west) face(vc, pose, sprite, color, packed, cx0, y0, cz0, 0, 0, d, 0, h, 0, -1, 0, 0);
                if (east) face(vc, pose, sprite, color, packed, cx1, y0, cz0, 0, h, 0, 0, 0, d, 1, 0, 0);
            }
    }

    /** A face from (x, y, z) along a then b, tiled one texture per block; a × b points outwards. */
    private static void face(VertexConsumer vc, PoseStack.Pose pose, TextureAtlasSprite sprite, int color, int light,
                             float x, float y, float z, float ax, float ay, float az, float bx, float by, float bz,
                             float nx, float ny, float nz) {
        float la = Math.abs(ax + ay + az), lb = Math.abs(bx + by + bz);
        for (float i = 0; i < la; i++) {
            float ia = Math.min(1f, la - i);
            for (float j = 0; j < lb; j++) {
                float jb = Math.min(1f, lb - j);
                float ox = x + (ax * i / la) + (bx * j / lb), oy = y + (ay * i / la) + (by * j / lb), oz = z + (az * i / la) + (bz * j / lb);
                float sax = ax / la * ia, say = ay / la * ia, saz = az / la * ia;
                float sbx = bx / lb * jb, sby = by / lb * jb, sbz = bz / lb * jb;
                vertex(vc, pose, sprite, color, light, ox, oy, oz, 0, 0, nx, ny, nz);
                vertex(vc, pose, sprite, color, light, ox + sax, oy + say, oz + saz, ia, 0, nx, ny, nz);
                vertex(vc, pose, sprite, color, light, ox + sax + sbx, oy + say + sby, oz + saz + sbz, ia, jb, nx, ny, nz);
                vertex(vc, pose, sprite, color, light, ox + sbx, oy + sby, oz + sbz, 0, jb, nx, ny, nz);
            }
        }
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, TextureAtlasSprite sprite, int color, int light,
                               float x, float y, float z, float u, float v, float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z).setColor(color).setUv(sprite.getU(u), sprite.getV(v)).setLight(light)
                .setNormal(pose, nx, ny, nz);
    }

    private static int lerp(int from, int to, float t) {
        int r = (int) Mth.lerp(t, from >> 16 & 255, to >> 16 & 255);
        int g = (int) Mth.lerp(t, from >> 8 & 255, to >> 8 & 255);
        int b = (int) Mth.lerp(t, from & 255, to & 255);
        return r << 16 | g << 8 | b;
    }

    @Override
    public boolean shouldRenderOffScreen(ReactorControllerBlockEntity be) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(ReactorControllerBlockEntity be) {
        return be.getRenderBoundingBox();
    }
}
