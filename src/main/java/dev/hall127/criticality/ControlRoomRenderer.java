package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the SCRAM button and the switch panel out of small shaded boxes, in pixels of the face
 * from its centre (x right, y down, z out of the mount), and names the control under the crosshair.
 */
public class ControlRoomRenderer implements BlockEntityRenderer<ControlRoom.LinkedBlockEntity> {

    private static final int FULL = LightTexture.FULL_BRIGHT;

    private final net.minecraft.client.gui.Font font;
    private final PanelMesh.Cache meshes = new PanelMesh.Cache();

    public ControlRoomRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
    }

    @Override
    public void render(ControlRoom.LinkedBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        meshes.drawMoving(pose, buffers, (p, b) -> lay(be, partialTick, p, b, light));
    }

    private void lay(ControlRoom.LinkedBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        BlockState state = be.getBlockState();
        ReactorGauge.Frame frame = ReactorGauge.Frame.of(state);
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
        pose.last().pose().mul(new Matrix4f(
                frame.right().x, frame.right().y, frame.right().z, 0,
                frame.down().x, frame.down().y, frame.down().z, 0,
                frame.normal().x, frame.normal().y, frame.normal().z, 0,
                0, 0, 0, 1));
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
        if (be instanceof TripBreaker.TripBreakerBlockEntity breaker) breaker(pose, buffers, vc, breaker, partialTick, light);
        else if (be instanceof SourceRange.MonitorBlockEntity monitor) sourceRange(pose, buffers, vc, monitor, light);
        else if (state.getBlock() instanceof ControlRoom.ScramButtonBlock) button(pose, buffers, vc, be, state, light);
        else if (state.getBlock() instanceof ControlRoom.SwitchPanelBlock panel && panel.modes()) modes(pose, buffers, vc, be, light);
        else toggles(pose, buffers, vc, be, light);
        pose.popPose();
    }

    /**
     * A small red plate marked SCRAM with a square grey button in a black guard, under a clear
     * flip cover hinged along its top edge.
     */
    private void button(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, ControlRoom.LinkedBlockEntity be,
                        BlockState state, int light) {
        Matrix4f m = pose.last().pose();
        plate(m, vc, -3.5f, -4f, 3.5f, 4f, 0, 0.6f, 0xFFB01E1A, light);
        text(pose, buffers, "SCRAM", 0, -3.6f, 0.1f, 5.5f, 0.62f, 0xFFFFFFFF, light);
        box(m, vc, -2.6f, -2.2f, 2.6f, 3.4f, 0.6f, 1.1f, 0xFF1C1C1C, light);
        boolean pressed = state.getValue(ControlRoom.PRESSED);
        boolean lit = be.scram && (System.currentTimeMillis() / 500) % 2 == 0;
        float top = pressed ? 1.5f : 2.3f;
        box(m, vc, -1.9f, -1.5f, 1.9f, 2.7f, 1.1f, top, lit ? 0xFFFF5040 : 0xFF9EA39A, lit ? FULL : light);
        // The cover: a clear box hinged on the guard's top edge, swung up and back when open
        pose.pushPose();
        pose.translate(0, -2.4f, 1.1f);
        if (state.getValue(ControlRoom.COVER_OPEN)) pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-115f));
        pose.translate(0, 2.4f, -1.1f);
        Matrix4f c = pose.last().pose();
        int glass = 0x70C8E6FF, rim = 0xE0B8C4CC;
        box(c, vc, -2.8f, -2.4f, 2.8f, 3.6f, 3.0f, 3.3f, glass, light);
        box(c, vc, -2.8f, -2.4f, -2.5f, 3.6f, 1.1f, 3.0f, glass, light);
        box(c, vc, 2.5f, -2.4f, 2.8f, 3.6f, 1.1f, 3.0f, glass, light);
        box(c, vc, -2.5f, 3.3f, 2.5f, 3.6f, 1.1f, 3.0f, glass, light);
        box(c, vc, -2.5f, -2.4f, 2.5f, -2.1f, 1.1f, 3.0f, glass, light);
        box(c, vc, -2.8f, 3.3f, 2.8f, 3.6f, 3.0f, 3.4f, rim, light);
        pose.popPose();
    }

    /**
     * A grey-green steel cabinet with a name plate, a green CLOSED and a red TRIPPED lamp, and a
     * heavy black handle with a red grip, up when closed, down when open, rising while the spring winds.
     */
    private void breaker(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, TripBreaker.TripBreakerBlockEntity be,
                         float partialTick, int light) {
        Matrix4f m = pose.last().pose();
        box(m, vc, -6f, -7f, 6f, 7f, 0, 2.2f, 0xFF5C665A, light);
        plate(m, vc, -5.4f, -6.4f, 5.4f, 6.4f, 2.2f, 2.4f, 0xFF6A7468, light);
        // Rivets at the corners, a little rust round them
        for (float x : new float[]{-5f, 5f}) for (float y : new float[]{-6f, 6f})
            box(m, vc, x - 0.4f, y - 0.4f, x + 0.4f, y + 0.4f, 2.4f, 2.7f, 0xFF8A6A4A, light);
        box(m, vc, -4.6f, -6f, 4.6f, -4.3f, 2.4f, 2.6f, 0xFFE8E2CC, light);
        text(pose, buffers, "RX TRIP BKR", 0, -5.85f, 0.1f, 8.6f, 2.62f, 0xFF202020, light);
        boolean closed = be.closed() && be.charge == 0;
        boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
        // The lamps in black bezels, labelled under them
        box(m, vc, -4.4f, -3.8f, -1.6f, -1.0f, 2.4f, 2.8f, 0xFF1C1C1C, light);
        box(m, vc, -3.9f, -3.3f, -2.1f, -1.5f, 2.8f, 3.4f, closed ? 0xFF5CFF4A : 0xFF1E3A1A, closed ? FULL : light);
        box(m, vc, 1.6f, -3.8f, 4.4f, -1.0f, 2.4f, 2.8f, 0xFF1C1C1C, light);
        boolean tripped = !be.closed() && be.charge == 0 && blink;
        box(m, vc, 2.1f, -3.3f, 3.9f, -1.5f, 2.8f, 3.4f, tripped || !be.closed() && be.charge == 0 && !blink ? (tripped ? 0xFFFF3A2A : 0xFFB02818) : 0xFF3A1410,
                !be.closed() && be.charge == 0 ? FULL : light);
        text(pose, buffers, "CLOSED", -3f, -0.7f, 0.06f, 3.2f, 2.42f, 0xFFE8E2CC, light);
        text(pose, buffers, "TRIPPED", 3f, -0.7f, 0.06f, 3.2f, 2.42f, 0xFFE8E2CC, light);
        // The handle's pivot block, then the handle swung about it: up closed, down open
        box(m, vc, -2.2f, 1.2f, 2.2f, 4.6f, 2.4f, 3.6f, 0xFF2A2C2A, light);
        float wound = be.charge > 0 ? Math.min(1f, (be.charge + partialTick) / TripBreaker.CHARGE_TICKS) : be.closed() ? 1f : 0f;
        float angle = -40f + 80f * wound * wound;
        pose.pushPose();
        pose.translate(0, 2.9f, 3.6f);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(angle));
        Matrix4f h = pose.last().pose();
        box(h, vc, -0.7f, -0.7f, 0.7f, 0.7f, 0f, 4.5f, 0xFF161616, light);
        box(h, vc, -1.6f, -1.1f, 1.6f, 1.1f, 4.5f, 7.0f, 0xFFB01E1A, light);
        pose.popPose();
        // The trip pushbutton's guard, yellow and black, low down
        box(m, vc, -1.6f, 5.0f, 1.6f, 6.4f, 2.4f, 2.7f, 0xFFE0B020, light);
        text(pose, buffers, "TRIP", 0, 5.25f, 0.06f, 2.8f, 2.72f, 0xFF101010, light);
    }

    /**
     * The Source Range Monitor: an olive cabinet with two edgewise meters, the count rate on a log
     * scale over five decades and the startup rate from -1 to 5 decades a minute, then its HV and
     * ABOVE RANGE lamps and the speaker grille.
     */
    private void sourceRange(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, SourceRange.MonitorBlockEntity be, int light) {
        Matrix4f m = pose.last().pose();
        box(m, vc, -7f, -7f, 7f, 7f, 0, 2.2f, 0xFF4E5648, light);
        plate(m, vc, -6.5f, -6.5f, 6.5f, 6.5f, 2.2f, 2.35f, 0xFF5D6656, light);
        for (float x : new float[]{-6f, 6f}) for (float y : new float[]{-6f, 6f})
            box(m, vc, x - 0.35f, y - 0.35f, x + 0.35f, y + 0.35f, 2.35f, 2.6f, 0xFF8A6A4A, light);
        box(m, vc, -4.8f, -6.4f, 4.8f, -5.1f, 2.35f, 2.5f, 0xFFE8E2CC, light);
        text(pose, buffers, "SOURCE RANGE", 0, -6.3f, 0.08f, 9.2f, 2.52f, 0xFF202020, light);
        boolean live = be.reached && !be.aboveRange() && be.cps > 0f;
        // Count rate: log scale, 1 to 100,000 a second
        float count = be.reached ? (float) (Math.log10(Math.max(1f, Math.min(SourceRange.TOP * 1.2f, be.cps))) / SourceRange.TOP_DECADES) : 0f;
        be.shownCount = be.shownCount < 0 ? count : be.shownCount + (count - be.shownCount) * 0.15f;
        meter(pose, buffers, vc, -4.6f, "CPS", be.shownCount, new String[]{"1", "10", "100", "1K", "10K", "100K"}, -1, light);
        // Startup rate: -1 to 5 decades a minute, zero marked
        float rate = be.reached ? (Math.max(SourceRange.DPM_MIN, Math.min(SourceRange.DPM_MAX, be.dpm)) - SourceRange.DPM_MIN)
                / (SourceRange.DPM_MAX - SourceRange.DPM_MIN) : 1f / 6f;
        be.shownRate += (rate - be.shownRate) * 0.15f;
        meter(pose, buffers, vc, -0.4f, "DPM", be.shownRate, new String[]{"-1", "0", "1", "2", "3", "4", "5"}, 1, light);
        // Lamps
        boolean blink = (System.currentTimeMillis() / 400) % 2 == 0;
        lamp(m, vc, -5.2f, 3.3f, live ? 0xFF5CFF4A : 0xFF1E3A1A, live, light);
        text(pose, buffers, "HV", -5.2f, 4.5f, 0.05f, 2f, 2.42f, 0xFFE8E2CC, light);
        boolean above = be.reached && be.aboveRange();
        lamp(m, vc, -2.4f, 3.3f, above && blink ? 0xFFFFB020 : 0xFF3A2A10, above && blink, light);
        text(pose, buffers, "ABOVE", -2.4f, 4.5f, 0.045f, 2.6f, 2.42f, 0xFFE8E2CC, light);
        text(pose, buffers, "RANGE", -2.4f, 5.2f, 0.045f, 2.6f, 2.42f, 0xFFE8E2CC, light);
        // Speaker grille, and its switch: the toggle up for on, down for off
        box(m, vc, 0.4f, 2.4f, 4.2f, 6.1f, 2.35f, 2.5f, 0xFF2A2E28, light);
        for (int i = 0; i < 5; i++)
            box(m, vc, 0.9f, 2.8f + i * 0.7f, 3.7f, 3.15f + i * 0.7f, 2.5f, 2.55f, 0xFF0E0F0D, light);
        box(m, vc, 4.6f, 2.6f, 6.2f, 4.6f, 2.35f, 2.55f, 0xFF1C1C1C, light);
        float ty = be.speaker ? 2.9f : 3.7f;
        box(m, vc, 5.15f, ty, 5.65f, ty + 0.6f, 2.55f, 3.4f, 0xFFB8B8B0, light);
        text(pose, buffers, "SPKR", 5.4f, 5.2f, 0.04f, 2f, 2.42f, 0xFFE8E2CC, light);
    }

    private void lamp(Matrix4f m, VertexConsumer vc, float cx, float cy, int colour, boolean lit, int light) {
        box(m, vc, cx - 1f, cy - 1f, cx + 1f, cy + 1f, 2.35f, 2.6f, 0xFF1C1C1C, light);
        box(m, vc, cx - 0.65f, cy - 0.65f, cx + 0.65f, cy + 0.65f, 2.6f, 3.0f, colour, lit ? FULL : light);
    }

    /** An edgewise meter: a cream strip with its scale, a needle sliding along it, and a name. */
    private void meter(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, float top, String name, float at,
                       String[] marks, int zero, int light) {
        Matrix4f m = pose.last().pose();
        box(m, vc, -6f, top - 0.3f, 6f, top + 3.6f, 2.35f, 2.5f, 0xFF1C1C1C, light);
        box(m, vc, -5.6f, top, 5.6f, top + 3.3f, 2.5f, 2.55f, 0xFFE6E1CF, light);
        float x0 = -4.9f, x1 = 4.9f;
        for (int i = 0; i < marks.length; i++) {
            float x = x0 + (x1 - x0) * i / (marks.length - 1);
            box(m, vc, x - 0.08f, top + 0.2f, x + 0.08f, top + (i == zero ? 1.4f : 1.0f), 2.55f, 2.58f,
                    i == zero ? 0xFFC02A20 : 0xFF1A1A1A, light);
            if (!marks[i].isEmpty()) text(pose, buffers, marks[i], x, top + 1.25f, 0.04f, 1.6f, 2.58f, 0xFF1A1A1A, light);
        }
        text(pose, buffers, name, 0, top + 2.3f, 0.045f, 3f, 2.58f, 0xFF5A5A5A, light);
        float x = x0 + (x1 - x0) * Math.max(-0.02f, Math.min(1.02f, at));
        box(m, vc, x - 0.12f, top + 0.1f, x + 0.12f, top + 3.2f, 2.58f, 2.75f, 0xFFB01E1A, light);
    }

    /** Three push buttons between guard rails, a round lamp above each; the selected one stays pushed in. */
    private void modes(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, ControlRoom.LinkedBlockEntity be, int light) {
        Matrix4f m = pose.last().pose();
        plate(m, vc, -8f, -4.5f, 8f, 4.5f, 0, 0.8f, 0xFF6E7268, light);
        for (int i = 0; i <= 3; i++) {
            float x = -8f + i * ControlRoom.Switch.CELL;
            x = Math.max(-7.7f, Math.min(7.7f, x));
            box(m, vc, x - 0.3f, -4.2f, x + 0.3f, 4.2f, 0.8f, 3.2f, 0xFFC4C8CC, light);
        }
        String[] names = {"SHUT", "START", "RUN"};
        for (ControlRoom.Switch sw : new ControlRoom.Switch[]{ControlRoom.Switch.SHUTDOWN, ControlRoom.Switch.STARTUP, ControlRoom.Switch.RUNNING}) {
            float x = sw.x();
            boolean lit = sw.lit(be);
            box(m, vc, x - 0.9f, -3.6f, x + 0.9f, -1.8f, 0.8f, 1.2f, 0xFF2A2A2A, light);
            box(m, vc, x - 0.7f, -3.4f, x + 0.7f, -2.0f, 1.2f, 1.7f, lit ? 0xFFFF7A50 : 0xFF5A1E16, lit ? FULL : light);
            float top = sw.on(be) ? 1.5f : 2.4f;
            box(m, vc, x - 1.9f, -0.8f, x + 1.9f, 3.6f, 0.8f, top, 0xFF9EA39A, light);
            text(pose, buffers, names[sw.ordinal()], x, 1.0f, 0.075f, 3.4f, top + 0.05f, 0xFF202020, light);
        }
    }

    /** Three toggles in a row, each with its lamp above. */
    private void toggles(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, ControlRoom.LinkedBlockEntity be, int light) {
        Matrix4f m = pose.last().pose();
        plate(m, vc, -8f, -4.5f, 8f, 4.5f, 0, 0.8f, 0xFF2E3236, light);
        boolean blink = (System.currentTimeMillis() / 400) % 2 == 0;
        String[] names = {"AUTO", "SCRAM", "RESET"};
        for (ControlRoom.Switch sw : new ControlRoom.Switch[]{ControlRoom.Switch.AUTO_RODS, ControlRoom.Switch.AUTO_SCRAM, ControlRoom.Switch.RESET}) {
            float x = sw.x();
            boolean lit = sw.lit(be) && (sw != ControlRoom.Switch.RESET || blink);
            int off = 0xFF000000 | ((sw.lamp() >> 2) & 0x3F3F3F);
            box(m, vc, x - 0.8f, -3.8f, x + 0.8f, -2.2f, 0.8f, 1.6f, lit ? sw.lamp() : off, lit ? FULL : light);
            box(m, vc, x - 1.8f, -1.4f, x + 1.8f, 2.6f, 0.8f, 1.6f, 0xFF9DA3AA, light);
            box(m, vc, x - 1.2f, -0.8f, x + 1.2f, 2.0f, 1.6f, 1.8f, 0xFF5A6068, light);
            boolean up = sw.on(be);
            box(m, vc, x - 0.4f, up ? -0.6f : 0.6f, x + 0.4f, up ? 0.6f : 1.8f, 1.8f, 3.6f, 0xFFD5D9DE, light);
            text(pose, buffers, names[sw.ordinal() - 3], x, 3.1f, 0.07f, 4.6f, 0.85f, 0xFFD0D4D8, light);
        }
    }

    /** Small text centred on cx, its top at y, on the plane z; squeezed to fit width. */
    private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float y, float scale, float width,
                      float z, int colour, int light) {
        float w = font.width(s) * scale;
        if (w > width) scale *= width / w;
        pose.pushPose();
        pose.translate(cx, y, z);
        pose.scale(scale, scale, scale);
        font.drawInBatch(s, -font.width(s) / 2f, 0, colour, false, pose.last().pose(), buffers,
                net.minecraft.client.gui.Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }

    /** A box with its six faces, each a little darker or lighter so it reads as solid. */
    static void box(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z0, float z1, int c, int light) {
        flat(m, vc, x0, y0, x1, y1, z1, c, light);
        sides(m, vc, x0, y0, x1, y1, z0, z1, c, light);
    }

    /**
     * A sheet of metal as Create draws one, pixel by pixel: a frame a pixel wide, light at the top
     * and left and dark at the bottom and right, round a brushed surface that lies in its shadow.
     */
    static void plate(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z0, float z1, int c, int light) {
        sides(m, vc, x0, y0, x1, y1, z0, z1, c, light);
        int columns = Math.round(x1 - x0), rows = Math.round(y1 - y0);
        float w = (x1 - x0) / columns, h = (y1 - y0) / rows;
        for (int j = 0; j < rows; j++)
            for (int i = 0, n; i < columns; i += n) {
                float tone = tone(i, j, columns, rows);
                n = 1;
                while (i + n < columns && tone(i + n, j, columns, rows) == tone) n++;
                flat(m, vc, x0 + i * w, y0 + j * h, x0 + (i + n) * w, y0 + (j + 1) * h, z1, shade(c, tone), light);
            }
    }

    private static final float[] FRAME = {0f, 0.06f, -0.05f, 0.03f, -0.03f}, GRAIN = {0f, 0.07f, -0.06f, 0f, 0.04f, -0.08f, 0.02f};

    /** How light a pixel of such a sheet is. */
    private static float tone(int i, int j, int columns, int rows) {
        if (j == 0 || i == 0 && j < rows - 1) return 1.34f + FRAME[(i / 2 + j / 2) % FRAME.length];
        if (j == rows - 1 || i == columns - 1) return 0.68f + FRAME[(i / 3 + j / 2) % FRAME.length];
        if (j == 1 || i == 1) return 0.84f;
        return 1f + GRAIN[((i + j % 3) / 3 + j * 3) % GRAIN.length];
    }

    private static void flat(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int c, int light) {
        quad(m, vc, x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z, c, light);
    }

    private static void sides(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z0, float z1, int c, int light) {
        int side = shade(c, 0.8f), edge = shade(c, 0.65f);
        quad(m, vc, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, edge, light);
        quad(m, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, side, light);
        quad(m, vc, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, edge, light);
        quad(m, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, side, light);
        quad(m, vc, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, edge, light);
    }

    static int shade(int c, float f) {
        return c & 0xFF000000 | Math.min(255, (int) ((c >> 16 & 0xFF) * f)) << 16 | Math.min(255, (int) ((c >> 8 & 0xFF) * f)) << 8 | Math.min(255, (int) ((c & 0xFF) * f));
    }

    /** One quad, its corners clockwise as seen from the side it shows on; the other side is not drawn. */
    static void quad(Matrix4f m, VertexConsumer vc, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, int c, int light) {
        vc.addVertex(m, dx, dy, dz).setColor(c).setLight(light);
        vc.addVertex(m, cx, cy, cz).setColor(c).setLight(light);
        vc.addVertex(m, bx, by, bz).setColor(c).setLight(light);
        vc.addVertex(m, ax, ay, az).setColor(c).setLight(light);
    }

    // ── The name of the control under the crosshair ───────────────────────────

    /** Lines to show for what the player looks at, or null. */
    static List<Component> label() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockState state = mc.level.getBlockState(hit.getBlockPos());
        if (mc.level.getBlockEntity(hit.getBlockPos()) instanceof Plotter.PlotterBlockEntity plotter) return Plotter.label(plotter);
        if (mc.level.getBlockEntity(hit.getBlockPos()) instanceof Recorder.PanelBlockEntity recorder) return Recorder.label(recorder, state, hit);
        if (mc.level.getBlockEntity(hit.getBlockPos()) instanceof Annunciator.PanelBlockEntity panel) return Annunciator.label(panel, state, hit);
        if (mc.level.getBlockEntity(hit.getBlockPos()) instanceof CustomAnnunciator.PanelBlockEntity panel) return CustomAnnunciator.label(panel, state, hit);
        if (mc.level.getBlockEntity(hit.getBlockPos()) instanceof Annunciator.ControlsBlockEntity controls) return Annunciator.label(controls, state, hit);
        if (mc.level.getBlockEntity(hit.getBlockPos()) instanceof RodSelect.PanelBlockEntity panel) return RodSelect.label(panel, state, mc.player.getEyePosition(), hit);
        if (mc.level.getBlockEntity(hit.getBlockPos()) instanceof RodSelect.MotionBlockEntity controls) return RodSelect.label(controls, state, mc.player.getEyePosition(), hit);
        if (PanelControls.panel(mc.level, hit.getBlockPos()) instanceof PanelControls.PanelBlockEntity panel) {
            if (state.getBlock() instanceof MimicBoard.BoardBlock && !MimicBoard.onFace(state, hit.getBlockPos(), hit.getLocation())) return null;
            if (panel.board != null && panel.board.panel != null) {
                float[] at = panel.board.panel.seen(panel.board, mc.player.getEyePosition(), hit.getLocation());
                return at == null ? null : panel.board.panel.label(panel.board, at[0], at[1]);
            }
            List<Component> control = PanelControls.label(panel, state, hit);
            return control == null && state.getBlock() instanceof MimicBoard.BoardBlock ? MimicBoard.label(mc.level, state, hit) : control;
        }
        if (!(mc.level.getBlockEntity(hit.getBlockPos()) instanceof ControlRoom.LinkedBlockEntity be)) {
            if (state.getBlock() instanceof ControlRoom.TerminalBlock) return List.of(Component.translatable(
                    state.getValue(ControlRoom.OPEN) ? "criticality.terminal.open" : "criticality.terminal.closed"));
            return null;
        }
        List<Component> lines = new ArrayList<>();
        if (be instanceof TripBreaker.TripBreakerBlockEntity breaker) {
            lines.add(Component.translatable("block.criticality.trip_breaker").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            String key = breaker.charge > 0 ? "charging" : breaker.closed() ? "closed" : be.scram ? "open_scram" : "open";
            lines.add(Component.translatable("criticality.trip_breaker.state." + key)
                    .withStyle(breaker.closed() ? ChatFormatting.GREEN : ChatFormatting.RED));
        } else if (be instanceof SourceRange.MonitorBlockEntity monitor) {
            lines.add(Component.translatable("block.criticality.source_range_monitor").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            if (!monitor.reached) lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
            else if (monitor.aboveRange()) lines.add(Component.translatable("criticality.source_range.above").withStyle(ChatFormatting.GOLD));
            else lines.add(Component.translatable("criticality.source_range.reading",
                    monitor.cps < 10 ? String.format(java.util.Locale.ROOT, "%.1f", monitor.cps) : String.valueOf(Math.round(monitor.cps)),
                    String.format(java.util.Locale.ROOT, "%+.2f", monitor.dpm)).withStyle(ChatFormatting.GRAY));
        } else if (state.getBlock() instanceof ControlRoom.ScramButtonBlock) {
            lines.add(Component.translatable("block.criticality.scram_button").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
            lines.add(Component.translatable(state.getValue(ControlRoom.COVER_OPEN) ? "criticality.scram_button.armed"
                    : "criticality.scram_button.cover").withStyle(ChatFormatting.GRAY));
        } else {
            float[] at = ControlRoom.local(state, hit.getBlockPos(), hit.getLocation());
            ControlRoom.Switch sw = ControlRoom.Switch.at(at[0], at[1],
                    state.getBlock() instanceof ControlRoom.SwitchPanelBlock panel && panel.modes());
            if (sw == null) return null;
            lines.add(Component.translatable(sw.key()));
            if (sw == ControlRoom.Switch.RESET)
                lines.add(Component.translatable(be.scram ? "criticality.switch_panel.scram_standing"
                        : "criticality.switch_panel.no_scram").withStyle(be.scram ? ChatFormatting.RED : ChatFormatting.GRAY));
            else lines.add(Component.translatable(sw.on(be) ? "criticality.switch_panel.on" : "criticality.switch_panel.off")
                    .withStyle(sw.on(be) ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        }
        if (!be.reached) lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
        return lines;
    }

    /** Draws the label beside the crosshair, in a small box like Create's. */
    static void drawLabel(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null) return;
        List<Component> told = label();
        if (told == null || told.isEmpty()) return;
        int x = graphics.guiWidth() / 2 + 12;
        // Kept on the screen: long lines are broken, and a tall label moves up
        List<Component> lines = new ArrayList<>(told);
        GoggleText.wrap(lines, Math.max(60, graphics.guiWidth() - x - 8));
        int width = 0;
        for (Component line : lines) width = Math.max(width, mc.font.width(line));
        int h = lines.size() * 10 + 4, y = Math.max(4, Math.min(graphics.guiHeight() / 2 - 6, graphics.guiHeight() - h - 24));
        graphics.fill(x - 3, y - 3, x + width + 3, y + h - 3, 0xC0100010);
        graphics.fill(x - 3, y - 3, x + width + 3, y - 2, 0xFF5000FF);
        graphics.fill(x - 3, y + h - 4, x + width + 3, y + h - 3, 0xFF28007F);
        for (int i = 0; i < lines.size(); i++) graphics.drawString(mc.font, lines.get(i), x, y + i * 10, 0xFFFFFFFF);
    }
}
