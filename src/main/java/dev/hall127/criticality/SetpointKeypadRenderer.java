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

import static dev.hall127.criticality.ReactorGaugeRenderer.disc;
import static dev.hall127.criticality.ReactorGaugeRenderer.quad;
import static dev.hall127.criticality.ReactorGaugeRenderer.vertex;
import static dev.hall127.criticality.SetpointKeypad.*;

/**
 * Draws the Setpoint Keypad: a beige steel plate with two red LED readouts along the top (steam
 * made, and the target), the entry readout and the status under them on the left with the SET and
 * RESET buttons, and twelve keys on the right. Works in pixels of the face from its top left.
 */
public class SetpointKeypadRenderer implements BlockEntityRenderer<SetpointKeypad.KeypadBlockEntity> {

    private static final float DEPTH = SetpointKeypad.THICKNESS * 16f;
    private static final int PLATE = 0xFF8A8577, PLATE_EDGE = 0xFF5E5A50, WINDOW = 0xFF121212, WINDOW_RIM = 0xFF2E2E2E,
            LED = 0xFFFF3B24, LED_OFF = 0xFF3A1410, LABEL = 0xFF1C1C1C, LABEL_TEXT = 0xFFE8E8E0, KEY = 0xFFD2D0C8,
            KEY_EDGE = 0xFF6E6C66, KEY_TEXT = 0xFF1A1A1A, SET_BUTTON = 0xFF3A3A3A, SET_RING = 0xFF9A9A94,
            RESET_BUTTON = 0xFFC8261C, RESET_RING = 0xFF5A1410, AMBER = 0xFFFFB020, GREEN = 0xFF5CFF4A, GREY = 0xFF8A8A8A;

    private final Font font;
    private final PanelMesh.Cache meshes = new PanelMesh.Cache();

    public SetpointKeypadRenderer(BlockEntityRendererProvider.Context context) {
        this(context.getFont());
    }

    /** For keypads over the face of a desk or board. */
    SetpointKeypadRenderer(Font font) {
        this.font = font;
    }

    @Override
    public void render(SetpointKeypad.KeypadBlockEntity keypad, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        meshes.drawMoving(pose, buffers, (p, b) -> lay(keypad, p, b, light));
    }

    private void lay(SetpointKeypad.KeypadBlockEntity keypad, PoseStack pose, MultiBufferSource buffers, int light) {
        ReactorGauge.Frame frame = ReactorGauge.Frame.of(keypad.getBlockState());
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
        pose.last().pose().mul(new Matrix4f(
                frame.right().x, frame.right().y, frame.right().z, 0,
                frame.down().x, frame.down().y, frame.down().z, 0,
                frame.normal().x, frame.normal().y, frame.normal().z, 0,
                0, 0, 0, 1));
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        // From the top left corner, as the layout is given
        pose.translate(-8f, -8f, 0f);
        long now = keypad.getLevel() == null ? 0 : keypad.getLevel().getGameTime();
        drawPad(pose, buffers.getBuffer(RenderType.textBackground()), buffers, keypad.pad, now, light);
        pose.popPose();
    }

    /** Whether a key was pressed so lately that it is drawn pushed in. */
    static boolean down(SetpointKeypad.Pad keypad, int key, long now) {
        return keypad.pressed == key && now - keypad.pressedAt < 4;
    }

    /** The keypad on a face, in pixels from its top left: x right, y down, z out of it. */
    void drawPad(PoseStack pose, VertexConsumer vc, MultiBufferSource buffers, SetpointKeypad.Pad keypad, long now, int light) {
        Matrix4f m = pose.last().pose();
        float z = DEPTH;

        // The plate, with its edges for some body
        quad(m, vc, 0, 0, 16, 16, z, PLATE, light);
        side(m, vc, 0, 0, 16, 0, light);
        side(m, vc, 16, 16, 0, 16, light);
        side(m, vc, 0, 16, 0, 0, light);
        side(m, vc, 16, 0, 16, 16, light);

        boolean ok = keypad.state == ReactorGauge.OK;
        int lit = LightTexture.FULL_BRIGHT;

        // Top readouts: steam made and the target
        label(pose, buffers, vc, Component.translatable("criticality.keypad.label_steam").getString(), 0.8f, 0.6f, 7.6f, light);
        label(pose, buffers, vc, Component.translatable("criticality.keypad.label_target").getString(), 8.4f, 0.6f, 15.2f, light);
        readout(pose, buffers, vc, ok ? String.valueOf(keypad.actual) : "", 0.8f, 1.7f, 7.6f, 4.4f, lit, light);
        readout(pose, buffers, vc, ok ? keypad.target > 0 ? String.valueOf(keypad.target) : "HOLD" : "", 8.4f, 1.7f, 15.2f, 4.4f,
                lit, light);

        // Entry readout and status
        label(pose, buffers, vc, Component.translatable("criticality.keypad.label_entry").getString(), 0.8f, 5.0f, 7.6f, light);
        readout(pose, buffers, vc, keypad.entry, 0.8f, 6.1f, 7.6f, 8.6f, lit, light);
        String status;
        int statusColour;
        if (!ok) {
            status = Component.translatable("criticality.gauge." + switch (keypad.state) {
                case ReactorGauge.NO_SIGNAL -> "no_signal";
                case ReactorGauge.NO_COMPUTER -> "screen_no_computer";
                default -> "not_linked";
            }).getString();
            statusColour = 0xFFFF4030;
        } else {
            String[] keys = {"tracking", "holding", "not_running", "manual"};
            status = Component.translatable("criticality.keypad.status." + keys[Math.floorMod(keypad.status, 4)]).getString();
            if (keypad.status == SetpointKeypad.TRACKING) status += " \u00b1" + keypad.band;
            statusColour = keypad.status == SetpointKeypad.TRACKING ? GREEN : keypad.status == SetpointKeypad.HOLDING ? AMBER : GREY;
        }
        quad(m, vc, 0.8f, 8.9f, 7.6f, 9.9f, z + 0.02f, WINDOW, light);
        text(pose, buffers, status, 4.2f, 9.1f, 0.075f, 6.4f, statusColour, ok ? lit : light);

        // SET and RESET, each a round button with a black label beside it
        boolean setDown = down(keypad, SetpointKeypad.SET, now), resetDown = down(keypad, SetpointKeypad.RESET, now);
        button(m, vc, BUTTON_X, SET_Y, SET_RING, SET_BUTTON, setDown, light);
        button(m, vc, BUTTON_X, RESET_Y, RESET_RING, RESET_BUTTON, resetDown, light);
        quad(m, vc, 3.5f, SET_Y - 0.9f, 7.6f, SET_Y + 0.9f, z + 0.02f, LABEL, light);
        quad(m, vc, 3.5f, RESET_Y - 0.9f, 7.6f, RESET_Y + 0.9f, z + 0.02f, LABEL, light);
        text(pose, buffers, Component.translatable("criticality.keypad.set_label").getString(), 5.55f, SET_Y - 0.7f,
                0.06f, 3.8f, LABEL_TEXT, light);
        text(pose, buffers, Component.translatable("criticality.keypad.set_label2").getString(), 5.55f, SET_Y + 0.05f,
                0.05f, 3.8f, LABEL_TEXT, light);
        text(pose, buffers, Component.translatable("criticality.keypad.reset_label").getString(), 5.55f, RESET_Y - 0.7f,
                0.06f, 3.8f, LABEL_TEXT, light);
        text(pose, buffers, Component.translatable("criticality.keypad.reset_label2").getString(), 5.55f, RESET_Y + 0.05f,
                0.05f, 3.8f, LABEL_TEXT, light);

        // The keys, a dark well round them
        quad(m, vc, KEY_X - 0.35f, KEY_Y - 0.3f, KEY_X + 3 * KEY_W + 2 * KEY_GAP_X + 0.35f, KEY_Y + 4 * KEY_H + 3 * KEY_GAP_Y + 0.3f,
                z + 0.01f, WINDOW_RIM, light);
        for (int i = 0; i < KEYS.length; i++) {
            float x0 = KEY_X + (i % 3) * (KEY_W + KEY_GAP_X), y0 = KEY_Y + (i / 3) * (KEY_H + KEY_GAP_Y);
            boolean down = down(keypad, i, now);
            float top = z + (down ? 0.08f : 0.3f);
            quad(m, vc, x0, y0, x0 + KEY_W, y0 + KEY_H, top - 0.12f, KEY_EDGE, light);
            quad(m, vc, x0 + 0.12f, y0 + 0.1f, x0 + KEY_W - 0.12f, y0 + KEY_H - 0.18f, top, KEY, light);
            text(pose, buffers, KEYS[i], x0 + KEY_W / 2f, y0 + KEY_H / 2f - 0.55f, KEYS[i].length() > 1 ? 0.075f : 0.13f,
                    KEY_W - 0.4f, KEY_TEXT, light, top + 0.05f);
        }
    }

    /** A black LED window with its unlit segments, and the number in red over them, set to the right. */
    private void readout(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, String value, float x0, float y0, float x1,
                         float y1, int lit, int light) {
        Matrix4f m = pose.last().pose();
        quad(m, vc, x0, y0, x1, y1, DEPTH + 0.01f, WINDOW_RIM, light);
        quad(m, vc, x0 + 0.2f, y0 + 0.2f, x1 - 0.2f, y1 - 0.2f, DEPTH + 0.02f, WINDOW, light);
        String dim = "8".repeat(DIGITS);
        float scale = (y1 - y0 - 0.7f) / 7f;
        float width = font.width(dim) * scale;
        float available = x1 - x0 - 0.7f;
        if (width > available) scale *= available / width;
        float right = x1 - 0.35f, y = y0 + (y1 - y0 - 7f * scale) / 2f + 0.05f;
        draw(pose, buffers, dim, right - font.width(dim) * scale, y, scale, LED_OFF, light, DEPTH + 0.05f);
        if (!value.isEmpty()) draw(pose, buffers, value, right - font.width(value) * scale, y, scale, LED, lit, DEPTH + 0.08f);
    }

    private void label(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, String s, float x0, float y0, float x1, int light) {
        text(pose, buffers, s, (x0 + x1) / 2f, y0 + 0.1f, 0.06f, x1 - x0, LABEL, light);
    }

    private static void button(Matrix4f m, VertexConsumer vc, float cx, float cy, int ring, int cap, boolean down, int light) {
        disc(m, vc, cx, cy, BUTTON_R, DEPTH + 0.02f, ring, light);
        disc(m, vc, cx, cy, BUTTON_R - 0.22f, DEPTH + (down ? 0.06f : 0.25f), cap, light);
        // A highlight, so it reads as round
        disc(m, vc, cx - 0.25f, cy - 0.25f, 0.22f, DEPTH + (down ? 0.07f : 0.26f), mix(cap, 0xFFFFFFFF, 0.25f), light);
    }

    private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float y, float scale, float width, int colour,
                      int light) {
        text(pose, buffers, s, cx, y, scale, width, colour, light, DEPTH + 0.1f);
    }

    private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float y, float scale, float width, int colour,
                      int light, float z) {
        if (s.isEmpty()) return;
        float w = font.width(s) * scale;
        if (w > width) scale *= width / w;
        draw(pose, buffers, s, cx - font.width(s) * scale / 2f, y, scale, colour, light, z);
    }

    private void draw(PoseStack pose, MultiBufferSource buffers, String s, float x, float y, float scale, int colour, int light, float z) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.scale(scale, scale, scale);
        font.drawInBatch(s, 0, 0, colour, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }

    private static void side(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, int light) {
        vertex(m, vc, x0, y0, 0, PLATE_EDGE, light);
        vertex(m, vc, x0, y0, DEPTH, PLATE_EDGE, light);
        vertex(m, vc, x1, y1, DEPTH, PLATE_EDGE, light);
        vertex(m, vc, x1, y1, 0, PLATE_EDGE, light);
    }

    private static int mix(int a, int b, float t) {
        int r = (int) ((a >> 16 & 0xFF) + ((b >> 16 & 0xFF) - (a >> 16 & 0xFF)) * t);
        int g = (int) ((a >> 8 & 0xFF) + ((b >> 8 & 0xFF) - (a >> 8 & 0xFF)) * t);
        int bl = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }
}
