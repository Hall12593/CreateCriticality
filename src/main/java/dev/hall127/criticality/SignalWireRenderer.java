package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** Draws the Signal Cables the server says are strung, each sagging a little between its ends. */
@EventBusSubscriber(modid = Criticality.MODID, value = Dist.CLIENT)
public final class SignalWireRenderer {

    private SignalWireRenderer() {}

    private static final int SEGMENTS = 16;
    private static final float HALF_WIDTH = 0.03f;
    private static final double MAX_DISTANCE = 160;

    private static final RenderType WIRE = RenderType.create("criticality_signal_wire",
            DefaultVertexFormat.POSITION_COLOR_LIGHTMAP, VertexFormat.Mode.QUADS, 4096, false, false,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LEASH_SHADER)
                    .setTextureState(RenderStateShard.NO_TEXTURE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .createCompositeState(false));

    private static List<BlockPos[]> wires = List.of();
    // The camera, taken off in double precision so far from the origin the cables do not shake
    private static Vec3 origin = Vec3.ZERO;

    static void handle(SignalNetwork.WiresPacket packet) {
        List<BlockPos[]> list = new ArrayList<>();
        List<Long> ends = packet.ends();
        for (int i = 0; i + 1 < ends.size(); i += 2)
            list.add(new BlockPos[]{BlockPos.of(ends.get(i)), BlockPos.of(ends.get(i + 1))});
        wires = list;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        wires = List.of();
        CherenkovGlowRenderer.forget();
        TurbineSounds.forget();
    }

    /** Where a cable leaves a block: the point on its surface (or a hub's box) facing the other end. */
    private static Vec3 end(ClientLevel level, BlockPos pos, BlockPos other) {
        Vec3 c = Vec3.atCenterOf(pos);
        Vec3 d = Vec3.atCenterOf(other).subtract(c);
        double max = Math.max(Math.abs(d.x), Math.max(Math.abs(d.y), Math.abs(d.z)));
        if (max < 1e-6) return c;
        double half = SignalNetwork.isHub(level.getBlockState(pos)) ? 5 / 16.0 : 0.45;
        return c.add(d.scale(half / max));
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || wires.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(WIRE);
        PoseStack ms = event.getPoseStack();
        origin = cam;
        Matrix4f m = ms.last().pose();
        for (BlockPos[] w : wires) {
            // Cables too far off or out of view cost nothing more; one hangs at most 1.5 blocks under its ends
            AABB box = new AABB(w[0]).minmax(new AABB(w[1]));
            if (box.getCenter().distanceToSqr(cam) > MAX_DISTANCE * MAX_DISTANCE || !event.getFrustum().isVisible(box.expandTowards(0, -1.5, 0))) continue;
            Vec3 a = end(level, w[0], w[1]), b = end(level, w[1], w[0]);
            double length = a.distanceTo(b);
            double sag = Math.min(1.5, 0.04 * length);
            Vec3 prev = a;
            int prevLight = LevelRenderer.getLightColor(level, BlockPos.containing(a));
            for (int i = 1; i <= SEGMENTS; i++) {
                double t = i / (double) SEGMENTS;
                Vec3 p = a.lerp(b, t).subtract(0, sag * 4 * t * (1 - t), 0);
                int light = LevelRenderer.getLightColor(level, BlockPos.containing(p));
                // Alternate two dark greys a little so the cable reads as twisted insulation
                int shade = i % 2 == 0 ? 38 : 30;
                ribbon(out, m, prev, p, prevLight, light, shade);
                prev = p;
                prevLight = light;
            }
        }
        buffers.endBatch(WIRE);
    }

    /** One segment as two crossed strips, so it has width from any side. */
    private static void ribbon(VertexConsumer out, Matrix4f m, Vec3 a, Vec3 b, int la, int lb, int shade) {
        Vec3 dir = b.subtract(a);
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1e-8) side = new Vec3(1, 0, 0);
        side = side.normalize().scale(HALF_WIDTH);
        Vec3 up = side.cross(dir).normalize().scale(HALF_WIDTH);
        quad(out, m, a, b, side, la, lb, shade);
        quad(out, m, a, b, up, la, lb, shade + 6);
    }

    private static void quad(VertexConsumer out, Matrix4f m, Vec3 a, Vec3 b, Vec3 o, int la, int lb, int shade) {
        vertex(out, m, a.add(o), la, shade);
        vertex(out, m, a.subtract(o), la, shade);
        vertex(out, m, b.subtract(o), lb, shade);
        vertex(out, m, b.add(o), lb, shade);
    }

    private static void vertex(VertexConsumer out, Matrix4f m, Vec3 p, int light, int shade) {
        out.addVertex(m, (float) (p.x - origin.x), (float) (p.y - origin.y), (float) (p.z - origin.z)).setColor(shade, shade, shade + 4, 255).setLight(light);
    }
}
