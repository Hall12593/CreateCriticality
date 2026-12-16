package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The drawing of one control room panel, kept between frames. A panel is drawn into it once, in
 * the block's own space, and copied to the screen's buffers from then on until its key changes:
 * a wall of gauges is far too many dials and letters to lay out again every frame.
 *
 * <p>It hands out one consumer for each render type and copies them one after the other, so shapes
 * and text may be drawn in turn without closing each other's batch.
 */
final class PanelMesh implements MultiBufferSource {

    /** Draws a panel, with the pose at the block's corner. */
    interface Drawing {
        void draw(PoseStack pose, MultiBufferSource buffers);
    }

    /** The meshes of one renderer. Resource reloads make new renderers, so old letters go with them. */
    static final class Cache {
        private final Map<BlockEntity, PanelMesh> meshes = new WeakHashMap<>();
        private final PanelMesh scratch = new PanelMesh();

        /** Draws the panel, laying it out again only if the key is not the one it was laid out with. */
        void draw(BlockEntity be, long key, PoseStack pose, MultiBufferSource buffers, Drawing drawing) {
            // Turned by a wrench, the block keeps its entity but not its state
            key = mix(key, be.getBlockState().hashCode());
            PanelMesh mesh = meshes.computeIfAbsent(be, b -> new PanelMesh());
            if (!mesh.built || mesh.key != key) {
                mesh.build(drawing);
                mesh.key = key;
            }
            mesh.copyTo(pose, buffers);
        }

        /** For panels that move every frame: laid out each time, but still copied in whole batches. */
        void drawMoving(PoseStack pose, MultiBufferSource buffers, Drawing drawing) {
            scratch.build(drawing);
            scratch.copyTo(pose, buffers);
        }
    }

    private final List<Part> parts = new ArrayList<>();
    private boolean built;
    private long key;

    private PanelMesh() {}

    /** Adds a value to a key. */
    static long mix(long key, long value) {
        key = (key ^ value) * 0x9E3779B97F4A7C15L;
        return key ^ key >>> 32;
    }

    private void build(Drawing drawing) {
        built = false;
        for (Part part : parts) part.count = 0;
        drawing.draw(new PoseStack(), this);
        built = true;
    }

    private void copyTo(PoseStack pose, MultiBufferSource buffers) {
        Matrix4f m = pose.last().pose();
        for (Part part : parts) if (part.count > 0) part.copyTo(m, buffers.getBuffer(part.type));
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        for (Part part : parts) if (part.type == type) return part;
        Part part = new Part(type);
        parts.add(part);
        return part;
    }

    /** The vertices of one render type. */
    private static final class Part implements VertexConsumer {
        private final RenderType type;
        /** Five for each vertex: x, y, z, u, v. */
        private float[] at = new float[5 * 64];
        /** Two for each vertex: colour, light. */
        private int[] look = new int[2 * 64];
        private int count;

        Part(RenderType type) {
            this.type = type;
        }

        void copyTo(Matrix4f m, VertexConsumer out) {
            for (int i = 0, a = 0, l = 0; i < count; i++, a += 5, l += 2) {
                float x = at[a], y = at[a + 1], z = at[a + 2];
                out.addVertex(m.m00() * x + m.m10() * y + m.m20() * z + m.m30(),
                                m.m01() * x + m.m11() * y + m.m21() * z + m.m31(),
                                m.m02() * x + m.m12() * y + m.m22() * z + m.m32())
                        .setColor(look[l]).setUv(at[a + 3], at[a + 4]).setLight(look[l + 1]);
            }
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (count * 2 == look.length) {
                at = Arrays.copyOf(at, at.length * 2);
                look = Arrays.copyOf(look, look.length * 2);
            }
            int a = count * 5;
            at[a] = x;
            at[a + 1] = y;
            at[a + 2] = z;
            count++;
            return this;
        }

        @Override
        public VertexConsumer setColor(int argb) {
            look[count * 2 - 2] = argb;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return setColor(a << 24 | r << 16 | g << 8 | b);
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            at[count * 5 - 2] = u;
            at[count * 5 - 1] = v;
            return this;
        }

        @Override
        public VertexConsumer setLight(int light) {
            look[count * 2 - 1] = light;
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return setLight(u & 0xFFFF | v << 16);
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }
}
