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
    private static final int PLATE = 0xFF3E4246, RIM = 0xFF2A2D30, WHITE = 0xFFE8E4D6, BLACK = 0xFF151515,
            HANDLE = 0xFF1E1E1E, BRASS = 0xFFC8A040, BRASS_DARK = 0xFF8A6A28, GREEN = 0xFF5CFF4A, GREEN_OFF = 0xFF1E3A1C,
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
            key = PanelMesh.mix(key, (long) slot.kind.ordinal() << 32 | slot.state);
            key = PanelMesh.mix(key, (long) slot.paint << 32 | slot.position & 0xFFFFFFFFL);
            // A knob or button springs back for half a second after it was used
            float since = time - slot.movedAt;
            if (since >= 0 && since < 10) key = PanelMesh.mix(key, Float.floatToIntBits(time));
        }
        meshes.draw(panel, key, pose, buffers, (p, b) -> lay(panel, time, p, b, light));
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
                case SPEED_LEVER -> speedLever(pose, vc, slot, cx, cy, light);
                case SWITCH -> switchLever(pose, vc, slot, cx, cy, light);
                case KNOB -> knob(pose, vc, slot, cx, cy, time, light);
                case BUTTON -> button(pose, vc, slot, cx, cy, time, light);
            }
            if (slot.state != PanelControls.OK)
                text(pose, buffers, slot.state == PanelControls.NO_SIGNAL ? "NO SIGNAL" : "NOT LINKED", cx, cy + 2.9f, 0.045f, 6.4f,
                        1.05f, 0xFFE8402A, light);
        }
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
        Matrix4f m = pose.last().pose();
        boolean painted = slot.paint >= 0 && slot.kind != PanelControls.Kind.BUTTON;
        int face = painted ? mix(PLATE, DyeColor.byId(slot.paint).getTextureDiffuseColor(), 0.75f) : PLATE;
        box(m, vc, cx - 3.85f, cy - 3.85f, cx + 3.85f, cy + 3.85f, 0, 0.8f, RIM, light);
        box(m, vc, cx - 3.5f, cy - 3.5f, cx + 3.5f, cy + 3.5f, 0.8f, 1.0f, face, light);
    }

    /** A black T-handle swinging over a white scale of five notches, 0 at the left. */
    private void speedLever(PoseStack pose, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, int light) {
        Matrix4f m = pose.last().pose();
        float px = cx, py = cy + 1.4f;
        for (int n = 0; n <= PanelControls.NOTCHES; n++) {
            double a = Math.toRadians(-60 + 30 * n);
            float x = px + (float) Math.sin(a) * 3.0f, y = py - (float) Math.cos(a) * 3.0f;
            boolean at = n == slot.position;
            box(m, vc, x - 0.3f, y - 0.3f, x + 0.3f, y + 0.3f, 1.0f, 1.15f, at ? 0xFFFFD060 : WHITE, at ? FULL : light);
        }
        box(m, vc, px - 1.0f, py - 1.0f, px + 1.0f, py + 1.0f, 1.0f, 1.6f, 0xFF2E3034, light);
        pose.pushPose();
        pose.translate(px, py, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(-60 + 30 * slot.position));
        Matrix4f h = pose.last().pose();
        box(h, vc, -0.35f, -2.6f, 0.35f, 0f, 1.6f, 2.3f, HANDLE, light);
        box(h, vc, -1.3f, -3.1f, 1.3f, -2.4f, 1.6f, 2.6f, HANDLE, light);
        pose.popPose();
    }

    /** A green lamp (on) and a red lamp (off) over a toggle that tips up for on. */
    private void switchLever(PoseStack pose, VertexConsumer vc, PanelControls.Slot slot, float cx, float cy, int light) {
        Matrix4f m = pose.last().pose();
        boolean on = slot.position > 0;
        box(m, vc, cx - 2.6f, cy - 3.0f, cx - 1.0f, cy - 1.4f, 1.0f, 1.5f, on ? GREEN : GREEN_OFF, on ? FULL : light);
        box(m, vc, cx + 1.0f, cy - 3.0f, cx + 2.6f, cy - 1.4f, 1.0f, 1.5f, on ? RED_OFF : RED, on ? light : FULL);
        box(m, vc, cx - 1.6f, cy - 0.4f, cx + 1.6f, cy + 2.8f, 1.0f, 1.5f, 0xFF9DA3AA, light);
        box(m, vc, cx - 1.0f, cy + 0.2f, cx + 1.0f, cy + 2.2f, 1.5f, 1.8f, 0xFF5A6068, light);
        pose.pushPose();
        pose.translate(cx, cy + 1.2f, 1.8f);
        pose.mulPose(Axis.XP.rotationDegrees(on ? -35f : 35f));
        Matrix4f h = pose.last().pose();
        box(h, vc, -0.4f, -0.4f, 0.4f, 0.4f, 0f, 2.6f, HANDLE, light);
        box(h, vc, -0.7f, -0.7f, 0.7f, 0.7f, 2.6f, 3.3f, 0xFFB01E1A, light);
        pose.popPose();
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
