package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/**
 * A vertex consumer that asks the buffers for its render type at every vertex. Renderers that
 * draw boxes and text in turn need it: drawing text takes another buffer, and a buffer source
 * that holds one batch at a time (Ponder's) closes the boxes' buffer when it does, so a consumer
 * kept from before would throw "Not building!" and the block would not be drawn at all.
 */
final class RefetchingConsumer implements VertexConsumer {
    private final MultiBufferSource buffers;
    private final RenderType type;

    private RefetchingConsumer(MultiBufferSource buffers, RenderType type) {
        this.buffers = buffers;
        this.type = type;
    }

    static VertexConsumer of(MultiBufferSource buffers, RenderType type) {
        return new RefetchingConsumer(buffers, type);
    }

    private VertexConsumer current() {
        return buffers.getBuffer(type);
    }

    @Override public VertexConsumer addVertex(float x, float y, float z) { return current().addVertex(x, y, z); }
    @Override public VertexConsumer setColor(int r, int g, int b, int a) { return current().setColor(r, g, b, a); }
    @Override public VertexConsumer setUv(float u, float v) { return current().setUv(u, v); }
    @Override public VertexConsumer setUv1(int u, int v) { return current().setUv1(u, v); }
    @Override public VertexConsumer setUv2(int u, int v) { return current().setUv2(u, v); }
    @Override public VertexConsumer setNormal(float x, float y, float z) { return current().setNormal(x, y, z); }
}
