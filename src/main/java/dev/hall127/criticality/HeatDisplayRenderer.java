package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;

/**
 * Draws this block's part of a Core Heat Display's screen. Works in pixels of the screen, from its
 * top left corner, x to the right, y down; each block is 16 by 16 of them.
 */
public class HeatDisplayRenderer implements BlockEntityRenderer<HeatDisplay.DisplayBlockEntity> {

    private static final int BEZEL = 0xFF2E333A, GLASS = 0xFF0B0E12, EMPTY = 0xFF161B21, INK = 0xFF101010,
            WARN = 0xFFD8402A;
    private static final float MARGIN = 1.25f, GAP = 0.35f;

    private final Font font;
    private final PanelMesh.Cache meshes = new PanelMesh.Cache();

    public HeatDisplayRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
    }

    @Override
    public void render(HeatDisplay.DisplayBlockEntity display, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        if (display.getLevel() == null) return;
        HeatDisplay.Screen screen = HeatDisplay.Screen.of(display.getLevel(), display.getBlockPos(), display.getBlockState());
        int[] place = screen.place(display.getBlockState(), display.getBlockPos());
        if (place == null) return;
        HeatDisplay.DisplayBlockEntity data = display.getLevel().getBlockEntity(screen.origin()) instanceof HeatDisplay.DisplayBlockEntity o ? o : display;
        long key = PanelMesh.mix(light, (long) data.columns << 32 | data.rows);
        key = PanelMesh.mix(key, (long) java.util.Arrays.hashCode(data.temps) << 32 | data.state);
        key = PanelMesh.mix(key, (long) place[0] << 48 | (long) place[1] << 32 | screen.width() << 16 | screen.height());
        meshes.draw(display, key, pose, buffers, (p, b) -> lay(display, data, screen, place, p, b, light));
    }

    private void lay(HeatDisplay.DisplayBlockEntity display, HeatDisplay.DisplayBlockEntity data, HeatDisplay.Screen screen, int[] place,
                     PoseStack pose, MultiBufferSource buffers, int light) {
        ReactorGauge.Frame frame = ReactorGauge.Frame.of(display.getBlockState());
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.translate(frame.normal().x * 0.5f, frame.normal().y * 0.5f, frame.normal().z * 0.5f);
        pose.last().pose().mul(new Matrix4f(
                frame.right().x, frame.right().y, frame.right().z, 0,
                frame.down().x, frame.down().y, frame.down().z, 0,
                frame.normal().x, frame.normal().y, frame.normal().z, 0,
                0, 0, 0, 1));
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        // From here on, screen pixels: this block covers x0..x0+16, y0..y0+16
        float x0 = place[0] * 16f, y0 = place[1] * 16f;
        pose.translate(-8f - x0, -8f - y0, 0f);
        VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
        Matrix4f m = pose.last().pose();
        int glow = LightTexture.FULL_BRIGHT;
        float w = screen.width() * 16f, h = screen.height() * 16f;
        Clip clip = new Clip(x0, y0, x0 + 16f, y0 + 16f);

        clip.quad(m, vc, 0, 0, w, h, 0.01f, BEZEL, light);
        clip.quad(m, vc, MARGIN, MARGIN, w - MARGIN, h - MARGIN, 0.02f, GLASS, glow);

        if (data.state != HeatDisplay.OK || data.columns == 0 || data.rows == 0) {
            if (clip.contains(w / 2f, h / 2f)) {
                String[] words = Component.translatable(HeatDisplay.DisplayBlockEntity.problemKey(data.state)).getString().split(" ", 2);
                text(pose, buffers, words[0], w / 2f, h / 2f - (words.length > 1 ? 2.2f : 1f), 0.12f, w - 4f, WARN, glow);
                if (words.length > 1) text(pose, buffers, words[1], w / 2f, h / 2f + 0.4f, 0.12f, w - 4f, WARN, glow);
            }
            pose.popPose();
            return;
        }

        float cw = (w - 2 * MARGIN) / data.columns, ch = (h - 2 * MARGIN) / data.rows;
        for (int r = 0; r < data.rows; r++)
            for (int c = 0; c < data.columns; c++) {
                int i = r * data.columns + c;
                int temp = i < data.temps.length ? data.temps[i] : -1;
                float ax = MARGIN + c * cw + GAP, ay = MARGIN + r * ch + GAP, bx = MARGIN + (c + 1) * cw - GAP, by = MARGIN + (r + 1) * ch - GAP;
                clip.quad(m, vc, ax, ay, bx, by, 0.03f, temp < 0 ? EMPTY : ReactorScreen.heatColor(temp), glow);
                if (temp >= 0 && clip.contains((ax + bx) / 2f, (ay + by) / 2f))
                    text(pose, buffers, temp + "°", (ax + bx) / 2f, (ay + by) / 2f - (by - ay) * 0.18f,
                            Math.min(0.14f, (by - ay) * 0.035f), (bx - ax) * 0.85f, INK, glow);
            }
        pose.popPose();
    }

    private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float y, float scale, float width,
                      int colour, int light) {
        float tw = font.width(s) * scale;
        if (tw > width) scale *= width / tw;
        pose.pushPose();
        pose.translate(cx, y, 0.05f);
        pose.scale(scale, scale, scale);
        font.drawInBatch(s, -font.width(s) / 2f, 0, colour, false, pose.last().pose(), buffers,
                Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }

    /** Draws only what falls on this block, so neighbouring blocks don't draw over each other. */
    private record Clip(float x0, float y0, float x1, float y1) {
        boolean contains(float x, float y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }

        void quad(Matrix4f m, VertexConsumer vc, float ax, float ay, float bx, float by, float z, int colour, int light) {
            ax = Math.max(ax, x0);
            ay = Math.max(ay, y0);
            bx = Math.min(bx, x1);
            by = Math.min(by, y1);
            if (ax >= bx || ay >= by) return;
            vertex(m, vc, ax, ay, z, colour, light);
            vertex(m, vc, ax, by, z, colour, light);
            vertex(m, vc, bx, by, z, colour, light);
            vertex(m, vc, bx, ay, z, colour, light);
        }
    }

    private static void vertex(Matrix4f m, VertexConsumer vc, float x, float y, float z, int colour, int light) {
        vc.addVertex(m, x, y, z).setColor(colour).setLight(light);
    }
}
