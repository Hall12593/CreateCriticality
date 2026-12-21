package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import org.joml.Matrix4f;

import static dev.hall127.criticality.ControlRoomRenderer.box;

/**
 * Draws a control panel: up to four controls, each on its own dark steel plate, out of small
 * shaded boxes, in pixels of the face from its centre (x right, y down, z out of the mount).
 */
public class PanelControlsRenderer implements BlockEntityRenderer<PanelControls.PanelBlockEntity> {

    private static final int FULL = LightTexture.FULL_BRIGHT;
    private static final int PLATE = 0xFF3E4246, WHITE = 0xFFE8E4D6, BLACK = 0xFF151515,
            HANDLE = 0xFF26272A, BRASS = 0xFFC8A040, BRASS_DARK = 0xFF8A6A28, GREEN = 0xFF5CFF4A, GREEN_OFF = 0xFF1E3A1C,
            RED = 0xFFFF3A2A, RED_OFF = 0xFF441A16, CAP = 0xFF9EA39A, GUARD = 0xFF1C1C1C;

    private final Font font;
    private final PanelMesh.Cache meshes = new PanelMesh.Cache();

    public PanelControlsRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
    }

    @Override
    public void render(PanelControls.PanelBlockEntity panel, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        float time = Minecraft.getInstance().level == null ? 0 : Minecraft.getInstance().level.getGameTime() + partialTick;
        long key = light;
        for (PanelControls.Slot slot : panel.slots) {
            key = PanelMesh.mix(key, slot == null ? 0 : 1);
            if (slot == null) continue;
            key = PanelMesh.mix(key, (long) slot.kind.ordinal() << 32 | slot.reached << 8 | slot.state);
            key = PanelMesh.mix(key, (long) slot.paint << 32 | slot.position & 0xFFFFFFFFL);
            key = PanelMesh.mix(key, (long) slot.working << 32 | (slot.emergency ? 1 : 0) | (slot.open ? 2 : 0) | (slot.swapped ? 4 : 0) | (dark(slot, time) ? 8 : 0)
                    | (flashing(slot, time) ? 16 : 0));
            // A knob or button springs back for half a second after it was used
            float since = time - slot.movedAt;
            if (since >= 0 && since < 20) key = PanelMesh.mix(key, Float.floatToIntBits(time));
        }
        meshes.draw(panel, key, pose, buffers, (p, b) -> lay(panel, time, p, b, light));
    }

    /** Whether a SCRAM Button's cap is lit just now: it flashes while a SCRAM stands. */
    private static boolean flashing(PanelControls.Slot slot, float time) {
        return slot.kind == PanelControls.Kind.SCRAM && slot.working > 0 && (long) time / 10 % 2 == 0;
    }

    /** Whether the lamp of a lever that its machines are out of step with is dark just now: it blinks. */
    private static boolean dark(PanelControls.Slot slot, float time) {
        return slot.astray > 0 && (long) time / 10 % 2 == 1;
    }

    private void lay(PanelControls.PanelBlockEntity panel, float time, PoseStack pose, MultiBufferSource buffers, int light) {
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
            PanelControls.Slot slot = panel.slots[i];
            if (slot == null) continue;
            float cx = (i & 1) == 0 ? -4f : 4f, cy = (i & 2) == 0 ? -4f : 4f;
            plate(pose, vc, cx, cy, slot, light);
            switch (slot.kind) {
                case SPEED_LEVER -> speedLever(pose, vc, slot, cx, cy, time, light);
                case SWITCH -> switchLever(pose, vc, slot, cx, cy, time, light);
                case KNOB -> knob(pose, vc, slot, cx, cy, time, light);
                case BUTTON -> button(pose, vc, slot, cx, cy, time, light);
                case BREAKER -> breaker(pose, vc, slot, cx, cy, time, light);
                case SCRAM -> scram(pose, buffers, vc, slot, cx, cy, time, light);
            }
            if (slot.state != PanelControls.OK) {
                String wrong = slot.state == PanelControls.NO_SIGNAL ? "NO SIGNAL" : slot.state == PanelControls.PARTLY ? slot.reached + " OF " + slot.links.size() : "NOT LINKED";
                // On the dark part of a knob or a button's guard, which would hide it on the plate
                switch (slot.kind) {
                    case KNOB -> text(pose, buffers, wrong, cx, cy + 1.1f, 0.06f, 3.0f, 2.85f, 0xFFE8402A, light);
                    case BUTTON -> text(pose, buffers, wrong, cx, cy + 2.2f, 0.06f, 4.6f, 2.85f, 0xFFE8402A, light);
                    default -> text(pose, buffers, wrong, cx, cy + 2.9f, 0.045f, 6.4f, 1.2f, 0xFFE8402A, light);
                }
            }
        }
        // Glass last, over everything it covers
        for (int i = 0; i < 4; i++)
            if (panel.slots[i] != null && panel.slots[i].kind == PanelControls.Kind.SCRAM) scramCover(pose, vc, (i & 1) == 0 ? -4f : 4f, (i & 2) == 0 ? -4f : 4f, panel.slots[i].open, light);
            else if (panel.slots[i] != null && panel.slots[i].emergency) cover(pose, vc, (i & 1) == 0 ? -4f : 4f, (i & 2) == 0 ? -4f : 4f, panel.slots[i].open, light);
        pose.popPose();
    }

    private static int mix(int a, int b, float t) {
        int r = (int) Mth.lerp(t, a >> 16 & 0xFF, b >> 16 & 0xFF);
        int g = (int) Mth.lerp(t, a >> 8 & 0xFF, b >> 8 & 0xFF);
        int bl = (int) Mth.lerp(t, a & 0xFF, b & 0xFF);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    /** The steel plate, painted with the dye if it has one (a button keeps its plate dark: the dye goes on its cap). */
    private void plate(PoseStack pose, VertexConsumer vc, float cx, float cy, PanelControls.Slot slot, int light) {
        ControlRoomRenderer.plate(pose.last().pose(), vc, cx - 3.9f, cy - 3.9f, cx + 3.9f, cy + 3.9f, 0, 1.0f, face(slot), light);
    }

    private static int face(PanelControls.Slot slot) {
        if (slot.kind == PanelControls.Kind.SCRAM) return 0xFFB01E1A;
        if (slot.emergency) return 0xFF7E1F1A;
        return slot.paint >= 0 && slot.kind != PanelControls.Kind.BUTTON ? mix(PLATE, DyeColor.byId(slot.paint).getTextureDiffuseColor(), 0.75f) : PLATE;
    }

    /** White for the scale of a lever, or near black on a light plate. */
    private static int ink(PanelControls.Slot slot) {
        int c = face(slot);
        return (c >> 16 & 0xFF) * 3 + (c >> 8 & 0xFF) * 6 + (c & 0xFF) > 1500 ? 0xFF222326 : WHITE;
    }

    /** A painted arc round a lever's hub, in half pixels, so many degrees to either side of straight up. */
    private static void arc(Matrix4f m, VertexConsumer vc, float px, float py, float radius, float to, int c, int light) {
        for (int i = -8; i <= 8; i++)
            for (int j = -8; j <= 0; j++) {
                float x = i * 0.5f, y = j * 0.5f, d = Mth.sqrt(x * x + y * y);
                if (Math.abs(d - radius) >= 0.26f || Math.abs(Math.toDegrees(Math.atan2(x, -y))) > to) continue;
                box(m, vc, px + x - 0.25f, py + y - 0.25f, px + x + 0.25f, py + y + 0.25f, 1.0f, 1.06f, c, light);
            }
    }

    /** A lever's square hub and its thick black handle with a white mark at the tip, turned so far from straight up. */
    private static void handle(PoseStack pose, VertexConsumer vc, float px, float py, float length, float degrees, int light) {
        pose.pushPose();
        pose.translate(px, py, 0);
        box(pose.last().pose(), vc, -1.2f, -1.2f, 1.2f, 1.2f, 1.0f, 1.5f, 0xFF5A6068, light);
        pose.mulPose(Axis.ZP.rotationDegrees(degrees));
        Matrix4f h = pose.last().pose();
        box(h, vc, -0.75f, -length, 0.75f, 0.75f, 1.5f, 2.4f, HANDLE, light);
        box(h, vc, -0.75f, -length, 0.75f, -0.1f, 2.4f, 3.0f, 0xFF34353A, light);
        box(h, vc, -0.2f, -length + 0.25f, 0.2f, -length + 1.25f, 3.0f, 3.06f, WHITE, light);
        pose.popPose();
    }

    /** A handle over a curved scale of five notches, 0 at the left; the one it stands at is lit. */
    private void speedLever(PoseStack pose, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, float time, int light) {
        Matrix4f m = pose.last().pose();
        float py = cy + 1.5f;
        arc(m, vc, cx, py, 2.2f, 64f, ink(slot), light);
        for (int n = 0; n <= PanelControls.NOTCHES; n++) {
            double a = Math.toRadians(-60 + 30 * n);
            float x = cx + Math.round(Math.sin(a) * 3.2 * 2) / 2f, y = py - Math.round(Math.cos(a) * 3.6 * 2) / 2f;
            boolean at = n == slot.position && !dark(slot, time);
            box(m, vc, x - 0.35f, y - 0.35f, x + 0.35f, y + 0.35f, 1.0f, 1.15f, at ? 0xFFFFD060 : ink(slot), at ? FULL : light);
        }
        handle(pose, vc, cx, py, 2.95f, -60 + 30 * slot.position, light);
    }

    /** A green lamp (on) and a red lamp (off) over a handle that points to the one that is lit. It blinks while a machine does otherwise. */
    private void switchLever(PoseStack pose, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, float time, int light) {
        Matrix4f m = pose.last().pose();
        boolean on = slot.position > 0;
        boolean dark = dark(slot, time);
        lamps(m, vc, slot, cx, cy, on && !dark, !on && !dark, light);
        arc(m, vc, cx, cy + 1.75f, 2.5f, 46f, ink(slot), light);
        handle(pose, vc, cx, cy + 1.75f, 2.7f, on ? -45f : 45f, light);
    }

    /** A clear cover hinged along its top edge, swung up and back when open. */
    private static void cover(PoseStack pose, VertexConsumer vc, float cx, float cy, boolean open, int light) {
        pose.pushPose();
        pose.translate(cx, cy - 3.6f, 1.0f);
        // Lifted, only the lid is drawn: its sides would hide the control above
        if (open) pose.mulPose(Axis.XP.rotationDegrees(110f));
        Matrix4f m = pose.last().pose();
        int glass = 0x50C8E6FF, rim = 0xFFC8A040;
        float front = open ? 0.3f : 3.0f;
        box(m, vc, -3.6f, 0f, 3.6f, 7.2f, front - 0.2f, front, glass, light);
        if (!open) {
            box(m, vc, -3.6f, 0f, -3.4f, 7.2f, 0f, 2.8f, glass, light);
            box(m, vc, 3.4f, 0f, 3.6f, 7.2f, 0f, 2.8f, glass, light);
        }
        box(m, vc, -3.6f, -0.2f, 3.6f, 0.3f, front - 0.4f, front + 0.1f, rim, light);
        box(m, vc, -3.6f, 6.8f, 3.6f, 7.3f, front - 0.4f, front + 0.1f, rim, light);
        pose.popPose();
    }

    /** Two lamps for how the machines stand, both lit if they differ, over a button to close or start (I) and one to open or stop (O). */
    private void breaker(PoseStack pose, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, float time, int light) {
        Matrix4f m = pose.last().pose();
        lamps(m, vc, slot, cx, cy, slot.working > 0, slot.working < slot.reached, light);
        float since = time - slot.movedAt;
        for (int s = -1; s <= 1; s += 2) {
            float x = cx + s * 1.6f, y = cy + 1.2f, top = since >= 0 && since < 6 && slot.moved == -s ? 1.4f : 2.2f;
            box(m, vc, x - 1.45f, y - 1.6f, x + 1.45f, y + 1.6f, 1.0f, 1.2f, GUARD, light);
            box(m, vc, x - 1.15f, y - 1.3f, x + 1.15f, y + 1.3f, 1.2f, top, s < 0 != slot.swapped ? 0xFF2F7040 : 0xFF9A2C24, light);
            if (s < 0) box(m, vc, x - 0.2f, y - 0.7f, x + 0.2f, y + 0.7f, top, top + 0.06f, WHITE, light);
            else for (int k = -1; k <= 1; k += 2) {
                box(m, vc, x + k * 0.5f - 0.15f, y - 0.65f, x + k * 0.5f + 0.15f, y + 0.65f, top, top + 0.06f, WHITE, light);
                box(m, vc, x - 0.35f, y + k * 0.5f - 0.15f, x + 0.35f, y + k * 0.5f + 0.15f, top, top + 0.06f, WHITE, light);
            }
        }
    }

    /** The lamp for closed or running at the left, the one for open or stopped at the right. */
    private static void lamps(Matrix4f m, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, boolean on, boolean off, int light) {
        lamp(m, vc, cx - 1.8f, cy - 2.0f, slot.swapped ? on ? RED : RED_OFF : on ? GREEN : GREEN_OFF, on, light);
        lamp(m, vc, cx + 1.8f, cy - 2.0f, slot.swapped ? off ? GREEN : GREEN_OFF : off ? RED : RED_OFF, off, light);
    }

    private static void lamp(Matrix4f m, VertexConsumer vc, float x, float y, int c, boolean lit, int light) {
        box(m, vc, x - 1.0f, y - 1.0f, x + 1.0f, y + 1.0f, 1.0f, 1.25f, 0xFF1C1C1C, light);
        box(m, vc, x - 0.75f, y - 0.75f, x + 0.75f, y + 0.75f, 1.25f, 1.6f, c, lit ? FULL : light);
        box(m, vc, x - 0.75f, y - 0.75f, x - 0.25f, y - 0.25f, 1.6f, 1.64f, mix(c, 0xFFFFFFFF, lit ? 0.7f : 0.2f), lit ? FULL : light);
    }

    /** A black pointer knob in a brass ring, turning a little one way or the other and springing back. */
    private void knob(PoseStack pose, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, float time, int light) {
        Matrix4f m = pose.last().pose();
        for (int k = 0; k < 12; k++) {
            double a = Math.PI * 2 * k / 12;
            float x = cx + (float) Math.cos(a) * 2.6f, y = cy + 0.4f + (float) Math.sin(a) * 2.6f;
            box(m, vc, x - 0.6f, y - 0.6f, x + 0.6f, y + 0.6f, 1.0f, 1.4f, k % 2 == 0 ? BRASS : BRASS_DARK, light);
        }
        // Up and down marks, left and right of the top
        for (int s = -1; s <= 1; s += 2) {
            double a = Math.toRadians(45 * s);
            float x = cx + (float) Math.sin(a) * 3.3f, y = cy + 0.4f - (float) Math.cos(a) * 3.3f;
            box(m, vc, x - 0.25f, y - 0.25f, x + 0.25f, y + 0.25f, 1.0f, 1.15f, WHITE, light);
        }
        float since = time - slot.movedAt;
        float turn = since >= 0 && since < 10 ? slot.moved * 45f * (since < 3 ? 1f : 1f - (since - 3) / 7f) : 0f;
        pose.pushPose();
        pose.translate(cx, cy + 0.4f, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(turn));
        Matrix4f h = pose.last().pose();
        box(h, vc, -1.7f, -1.7f, 1.7f, 1.7f, 1.0f, 2.2f, BLACK, light);
        box(h, vc, -0.6f, -2.3f, 0.6f, 0.3f, 1.0f, 2.8f, BLACK, light);
        box(h, vc, -0.2f, -2.1f, 0.2f, -0.6f, 2.8f, 2.9f, WHITE, light);
        pose.popPose();
    }

    /** A round-ish cap in a black guard ring, pressed in for a moment when pushed. */
    private void button(PoseStack pose, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, float time, int light) {
        Matrix4f m = pose.last().pose();
        int cap = slot.paint < 0 ? CAP : DyeColor.byId(slot.paint).getTextureDiffuseColor() | 0xFF000000;
        box(m, vc, cx - 2.8f, cy - 2.4f, cx + 2.8f, cy + 2.4f, 1.0f, 1.8f, GUARD, light);
        box(m, vc, cx - 2.4f, cy - 2.8f, cx + 2.4f, cy + 2.8f, 1.0f, 1.8f, GUARD, light);
        float since = time - slot.movedAt;
        float top = since >= 0 && since < 6 ? 2.0f : 2.8f;
        box(m, vc, cx - 2.0f, cy - 1.6f, cx + 2.0f, cy + 1.6f, 1.8f, top, cap, light);
        box(m, vc, cx - 1.6f, cy - 2.0f, cx + 1.6f, cy + 2.0f, 1.8f, top, cap, light);
        box(m, vc, cx - 1.2f, cy - 1.2f, cx + 0.4f, cy - 0.6f, top, top + 0.05f, mix(cap, 0xFFFFFFFF, 0.35f), light);
    }

    /**
     * The SCRAM Button as it is on a wall: marked SCRAM, a square grey cap in a black guard, red
     * while a SCRAM stands. Its cover is its own, over the guard only, so the marks stay in sight.
     */
    private void scram(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy,
                       float time, int light) {
        Matrix4f m = pose.last().pose();
        text(pose, buffers, "SCRAM", cx, cy - 3.55f, 0.09f, 5.0f, 1.2f, WHITE, light);
        box(m, vc, cx - 2.5f, cy - 2.6f, cx + 2.5f, cy + 2.6f, 1.0f, 1.5f, GUARD, light);
        boolean lit = flashing(slot, time);
        float since = time - slot.movedAt;
        float top = since >= 0 && since < 20 ? 1.8f : 2.4f;
        int cap = lit ? 0xFFFF5040 : CAP;
        box(m, vc, cx - 1.8f, cy - 2.0f, cx + 1.8f, cy + 2.0f, 1.5f, top, cap, lit ? FULL : light);
        box(m, vc, cx - 1.4f, cy - 1.6f, cx - 0.2f, cy - 1.1f, top, top + 0.05f, mix(cap, 0xFFFFFFFF, 0.35f), lit ? FULL : light);
    }

    /** The SCRAM Button's clear cover, hinged on the guard's top edge, swung up and back when open. */
    private static void scramCover(PoseStack pose, VertexConsumer vc, float cx, float cy, boolean open, int light) {
        pose.pushPose();
        pose.translate(cx, cy - 2.7f, 1.5f);
        if (open) pose.mulPose(Axis.XP.rotationDegrees(115f));
        Matrix4f c = pose.last().pose();
        int glass = 0x70C8E6FF, rim = 0xE0B8C4CC;
        box(c, vc, -2.7f, 0f, 2.7f, 5.45f, 1.6f, 1.9f, glass, light);
        box(c, vc, -2.7f, 0f, -2.4f, 5.45f, 0f, 1.6f, glass, light);
        box(c, vc, 2.4f, 0f, 2.7f, 5.45f, 0f, 1.6f, glass, light);
        box(c, vc, -2.4f, 5.15f, 2.4f, 5.45f, 0f, 1.6f, glass, light);
        box(c, vc, -2.4f, 0f, 2.4f, 0.3f, 0f, 1.6f, glass, light);
        box(c, vc, -2.7f, 5.15f, 2.7f, 5.45f, 1.6f, 2.0f, rim, light);
        pose.popPose();
    }

    private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float y, float scale, float width,
                      float z, int colour, int light) {
        float w = font.width(s) * scale;
        if (w > width) scale *= width / w;
        pose.pushPose();
        pose.translate(cx, y, z);
        pose.scale(scale, scale, scale);
        font.drawInBatch(s, -font.width(s) / 2f, 0, colour, false, pose.last().pose(), buffers,
                Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }
}
