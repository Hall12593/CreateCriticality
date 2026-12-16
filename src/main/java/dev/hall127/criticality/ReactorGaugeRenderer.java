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
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import org.joml.Matrix4f;

/**
 * Draws a gauge panel: up to four small round dials, each on its own steel plate. Works in pixels
 * of the face from its centre, x to the right, y down, z out of the wall.
 */
public class ReactorGaugeRenderer implements BlockEntityRenderer<ReactorGauge.PanelBlockEntity> {

    private static final float DEPTH = ReactorGauge.THICKNESS * 16f;
    /** The needle sweeps 270 degrees, from bottom left round the top to bottom right. */
    private static final float START = 135f, SWEEP = 270f;
    private static final int PLATE = 0xFF59606A, PLATE_EDGE = 0xFF3C4148, FACE = 0xFFE6E1CF, INK = 0xFF1A1A1A,
            NEEDLE = 0xFF1E1E1E, CAP = 0xFF2B2B2B, BEZEL_READING = 0xFF26282C, BEZEL_ROD = 0xFFA9AEB5,
            WARN = 0xFFD8402A, LAMP_GREEN = 0xFF5CFF4A, LAMP_GREEN_OFF = 0xFF1E3A1C, LAMP_RED = 0xFFFF3A2A,
            LAMP_RED_OFF = 0xFF441A16, AUTO = 0xFFFFAA00, ROD_BAND = 0xFF8C7CE0, MOVING = 0xFF3FE6F2,
            MOVING_DIM = 0xFF1C5A60;

    private final Font font;
    private final PanelMesh.Cache meshes = new PanelMesh.Cache();

    public ReactorGaugeRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
    }

    @Override
    public void render(ReactorGauge.PanelBlockEntity panel, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        long key = light;
        for (ReactorGauge.Slot slot : panel.slots) {
            key = PanelMesh.mix(key, slot == null ? 0 : 1);
            if (slot == null) continue;
            // Eases the needle toward the reading instead of jumping, and lets it rest once it is there
            float target = Mth.clamp(slot.fraction, 0f, 1f), off = target - slot.shown;
            slot.shown = slot.shown < 0f || Math.abs(off) < 0.001f ? target : slot.shown + off * 0.12f;
            key = PanelMesh.mix(key, Float.floatToIntBits(slot.shown));
            key = PanelMesh.mix(key, (slot.rod ? 1 : 0) | (slot.machine ? 2 : 0) | (slot.green ? 4 : 0) | (slot.red ? 8 : 0)
                    | (slot.auto ? 16 : 0) | (slot.moving ? blink() ? 32 : 64 : 0) | (slot.fraction >= 0f ? 128 : 0) | slot.state << 8 | slot.scale << 16);
            key = PanelMesh.mix(key, (long) slot.paint << 32 | slot.face & 0xFFFFFFFFL);
            key = PanelMesh.mix(key, (long) slot.title.hashCode() << 32 | slot.value.hashCode() & 0xFFFFFFFFL);
            key = PanelMesh.mix(key, slot.reading.ordinal());
        }
        meshes.draw(panel, key, pose, buffers, (p, b) -> lay(panel, p, b, light));
    }

    /** The blinking lamp of a moving rod. */
    private static boolean blink() {
        return (System.currentTimeMillis() / 300) % 2 == 0;
    }

    private void lay(ReactorGauge.PanelBlockEntity panel, PoseStack pose, MultiBufferSource buffers, int light) {
        ReactorGauge.Frame frame = ReactorGauge.Frame.of(panel.getBlockState());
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
        for (int i = 0; i < 4; i++) {
            ReactorGauge.Slot slot = panel.slots[i];
            if (slot == null) continue;
            float cx = (i & 1) == 0 ? -4f : 4f, cy = (i & 2) == 0 ? -4f : 4f;
            plate(pose, vc, cx, cy, slot.paint, light);
            if (slot.rod) drawRod(pose, buffers, vc, slot, cx, cy, light);
            else drawReading(pose, buffers, vc, slot, cx, cy, light);
        }
        pose.popPose();
    }

    private void plate(PoseStack pose, VertexConsumer vc, float cx, float cy, int paint, int light) {
        float h = 3.85f;
        Matrix4f m = pose.last().pose();
        // Paint shows as the dye's colour over the steel, a little dulled so the dial still stands out
        int face = paint < 0 ? PLATE : mix(PLATE, DyeColor.byId(paint).getTextureDiffuseColor(), 0.8f);
        int edge = paint < 0 ? PLATE_EDGE : mix(face, 0xFF000000, 0.3f);
        quad(m, vc, cx - h, cy - h, cx + h, cy + h, DEPTH, face, light);
        // The edges, so the plate has some body from the side
        side(m, vc, cx - h, cy - h, cx + h, cy - h, edge, light);
        side(m, vc, cx + h, cy + h, cx - h, cy + h, edge, light);
        side(m, vc, cx - h, cy + h, cx - h, cy - h, edge, light);
        side(m, vc, cx + h, cy - h, cx + h, cy + h, edge, light);
    }

    private static int mix(int a, int b, float t) {
        int r = (int) Mth.lerp(t, a >> 16 & 0xFF, b >> 16 & 0xFF);
        int g = (int) Mth.lerp(t, a >> 8 & 0xFF, b >> 8 & 0xFF);
        int bl = (int) Mth.lerp(t, a & 0xFF, b & 0xFF);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private void drawReading(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, ReactorGauge.Slot slot,
                             float cx, float cy, int light) {
        Matrix4f m = pose.last().pose();
        float z = DEPTH;
        disc(m, vc, cx, cy, 3.45f, z + 0.02f, BEZEL_READING, light);
        disc(m, vc, cx, cy, 3.0f, z + 0.04f, slot.face != 0 && slot.state == ReactorGauge.OK ? slot.face : FACE, light);
        if (slot.state != ReactorGauge.OK) {
            warning(pose, buffers, slot, cx, cy, light);
            return;
        }
        if (slot.fraction >= 0f) {
            // The scale is coloured as the reading would be at each point of it
            int steps = 18;
            for (int s = 0; s < steps; s++) {
                float f0 = s / (float) steps, f1 = (s + 1) / (float) steps;
                arc(m, vc, cx, cy, 2.2f, 2.75f, angle(f0), angle(f1), z + 0.06f,
                        (slot.machine ? Metered.Scale.of(slot.scale).colour((f0 + f1) / 2f)
                                : slot.reading.colour((f0 + f1) / 2f)) | 0xFF000000, light);
            }
            for (int t = 0; t <= 5; t++) {
                float a = angle(t / 5f);
                // The end marks stop at the band, clear of the reading under them, so they don't
                // turn a 3 into an 8
                arc(m, vc, cx, cy, t == 0 || t == 5 ? 2.3f : 1.85f, 2.75f, a - 2.5f, a + 2.5f, z + 0.07f, INK, light);
            }
            needle(m, vc, cx, cy, angle(slot.shown), 2.55f, z + 0.1f, NEEDLE, light);
            disc(m, vc, cx, cy, 0.42f, z + 0.12f, CAP, light);
        }
        text(pose, buffers, slot.title, cx, cy - 1.45f, 0.085f, 2.6f, INK, light);
        text(pose, buffers, slot.value, cx, cy + 1.05f, 0.1f, 3.0f, INK, light);
    }

    private void drawRod(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, ReactorGauge.Slot slot,
                         float cx, float cy, int light) {
        Matrix4f m = pose.last().pose();
        float z = DEPTH, dy = cy - 0.75f;
        disc(m, vc, cx, dy, 2.85f, z + 0.02f, BEZEL_ROD, light);
        disc(m, vc, cx, dy, 2.45f, z + 0.04f, FACE, light);
        boolean ok = slot.state == ReactorGauge.OK;
        if (ok) {
            arc(m, vc, cx, dy, 1.8f, 2.25f, angle(0f), angle(1f), z + 0.06f, ROD_BAND, light);
            for (int t = 0; t <= 4; t++) {
                float a = angle(t / 4f);
                arc(m, vc, cx, dy, 1.5f, 2.25f, a - 3f, a + 3f, z + 0.07f, INK, light);
            }
            needle(m, vc, cx, dy, angle(slot.shown), 2.1f, z + 0.1f, NEEDLE, light);
            disc(m, vc, cx, dy, 0.36f, z + 0.12f, CAP, light);
            text(pose, buffers, slot.title.replace("ROD ", ""), cx, dy - 1.2f, 0.085f, 2.2f, INK, light);
            text(pose, buffers, slot.value, cx, dy + 0.85f, 0.085f, 2.2f, INK, light);
            if (slot.auto) disc(m, vc, cx + 3.1f, cy - 3.1f, 0.4f, z + 0.02f, AUTO, LightTexture.FULL_BRIGHT);
            // Blinks while the rod moves, so you can see which ones are
            if (slot.moving) {
                boolean on = blink();
                disc(m, vc, cx - 3.1f, cy - 3.1f, 0.4f, z + 0.02f, on ? MOVING : MOVING_DIM, on ? LightTexture.FULL_BRIGHT : light);
            }
        } else {
            warning(pose, buffers, slot, cx, dy, light);
        }
        // The lamps: green fully in, red fully out
        int lampLight = LightTexture.FULL_BRIGHT;
        disc(m, vc, cx - 1.3f, cy + 3.0f, 0.72f, z + 0.02f, PLATE_EDGE, light);
        disc(m, vc, cx + 1.3f, cy + 3.0f, 0.72f, z + 0.02f, PLATE_EDGE, light);
        disc(m, vc, cx - 1.3f, cy + 3.0f, 0.55f, z + 0.04f, ok && slot.green ? LAMP_GREEN : LAMP_GREEN_OFF,
                ok && slot.green ? lampLight : light);
        disc(m, vc, cx + 1.3f, cy + 3.0f, 0.55f, z + 0.04f, ok && slot.red ? LAMP_RED : LAMP_RED_OFF,
                ok && slot.red ? lampLight : light);
    }

    private void warning(PoseStack pose, MultiBufferSource buffers, ReactorGauge.Slot slot, float cx, float cy, int light) {
        String key = switch (slot.state) {
            case ReactorGauge.NO_SIGNAL -> "no_signal";
            case ReactorGauge.NO_COMPUTER -> "screen_no_computer";
            default -> "not_linked";
        };
        String[] words = Component.translatable("criticality.gauge." + key).getString().split(" ", 2);
        text(pose, buffers, words[0], cx, cy - (words.length > 1 ? 0.75f : 0.35f), 0.09f, 3.6f, WARN, light);
        if (words.length > 1) text(pose, buffers, words[1], cx, cy + 0.15f, 0.09f, 3.6f, WARN, light);
    }

    private static float angle(float fraction) {
        return START + SWEEP * Mth.clamp(fraction, 0f, 1f);
    }

    // ── Shapes ────────────────────────────────────────────────────────────────

    private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float y, float scale, float width,
                      int colour, int light) {
        if (s.isEmpty()) return;
        float w = font.width(s) * scale;
        if (w > width) scale *= width / w;
        pose.pushPose();
        pose.translate(cx, y, DEPTH + 0.15f);
        pose.scale(scale, scale, scale);
        font.drawInBatch(s, -font.width(s) / 2f, 0, colour, false, pose.last().pose(), buffers,
                Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }

    private static final int SIDES = 24;
    private static final float[] COS = new float[SIDES], SIN = new float[SIDES];
    static {
        for (int i = 0; i < SIDES; i++) {
            COS[i] = (float) Math.cos(Math.PI * 2 * i / SIDES);
            SIN[i] = (float) Math.sin(Math.PI * 2 * i / SIDES);
        }
    }

    /** A filled circle: a fan of quads, each two of its sides wide, with half the sides for a small one. */
    static void disc(Matrix4f m, VertexConsumer vc, float cx, float cy, float r, float z, int colour, int light) {
        int step = r < 1f ? 2 : 1;
        for (int i = 0; i < SIDES; i += 2 * step) {
            int mid = i + step, end = (i + 2 * step) % SIDES;
            face(m, vc, cx, cy, cx + COS[end] * r, cy + SIN[end] * r, cx + COS[mid] * r, cy + SIN[mid] * r,
                    cx + COS[i] * r, cy + SIN[i] * r, z, colour, light);
        }
    }

    /** A ring segment between two radii and two angles (degrees, clockwise from the right). */
    static void arc(Matrix4f m, VertexConsumer vc, float cx, float cy, float r0, float r1, float a0, float a1,
                            float z, int colour, int light) {
        int steps = Math.max(1, (int) Math.ceil((a1 - a0) / 15f));
        for (int s = 0; s < steps; s++) {
            double b0 = Math.toRadians(a0 + (a1 - a0) * s / steps), b1 = Math.toRadians(a0 + (a1 - a0) * (s + 1) / steps);
            float c0 = (float) Math.cos(b0), s0 = (float) Math.sin(b0), c1 = (float) Math.cos(b1), s1 = (float) Math.sin(b1);
            face(m, vc, cx + c0 * r0, cy + s0 * r0, cx + c1 * r0, cy + s1 * r0, cx + c1 * r1, cy + s1 * r1,
                    cx + c0 * r1, cy + s0 * r1, z, colour, light);
        }
    }

    private static void needle(Matrix4f m, VertexConsumer vc, float cx, float cy, float degrees, float length, float z,
                               int colour, int light) {
        double a = Math.toRadians(degrees);
        float dx = (float) Math.cos(a), dy = (float) Math.sin(a), w = 0.16f;
        float tx = cx + dx * length, ty = cy + dy * length, bx = cx - dx * 0.5f, by = cy - dy * 0.5f;
        face(m, vc, bx - dy * w, by + dx * w, tx - dy * w * 0.3f, ty + dx * w * 0.3f, tx + dy * w * 0.3f,
                ty - dx * w * 0.3f, bx + dy * w, by - dx * w, z, colour, light);
    }

    static void quad(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int colour,
                             int light) {
        face(m, vc, x0, y0, x0, y1, x1, y1, x1, y0, z, colour, light);
    }

    /** A wall of the plate from the mounting surface out to its front, between two points clockwise round the plate. */
    private static void side(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, int colour, int light) {
        vertex(m, vc, x0, y0, 0, colour, light);
        vertex(m, vc, x0, y0, DEPTH, colour, light);
        vertex(m, vc, x1, y1, DEPTH, colour, light);
        vertex(m, vc, x1, y1, 0, colour, light);
    }

    /** One flat quad facing out of the wall, its corners counterclockwise as the reader sees them. */
    static void face(Matrix4f m, VertexConsumer vc, float ax, float ay, float bx, float by, float cx, float cy,
                             float dx, float dy, float z, int colour, int light) {
        vertex(m, vc, ax, ay, z, colour, light);
        vertex(m, vc, bx, by, z, colour, light);
        vertex(m, vc, cx, cy, z, colour, light);
        vertex(m, vc, dx, dy, z, colour, light);
    }

    static void vertex(Matrix4f m, VertexConsumer vc, float x, float y, float z, int colour, int light) {
        vc.addVertex(m, x, y, z).setColor(colour).setLight(light);
    }
}
