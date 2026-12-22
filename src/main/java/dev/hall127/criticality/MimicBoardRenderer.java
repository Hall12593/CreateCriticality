package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Matrix4f;

import static dev.hall127.criticality.ControlRoomRenderer.box;
import static dev.hall127.criticality.ControlRoomRenderer.quad;
import static dev.hall127.criticality.MimicBoard.N;

/** Draws what is on a Mimic Board, in pixels of its face from the top left (x right, y down, z out of the board). */
@EventBusSubscriber(modid = Criticality.MODID, value = Dist.CLIENT)
public class MimicBoardRenderer implements BlockEntityRenderer<MimicBoard.BoardBlockEntity> {

    private static final int BACK = 0xFF2B322F, PLATE = 0xFF1B1D1C;
    /** A meter's figures while its machine runs, and the count of a bank that runs in part. */
    private static final int READING = 0xFF9CF08C, PART = 0xFFFFB030;
    /** Half a trace's width. */
    private static final float WIDE = 0.45f;

    private final Font font;
    private final PanelMesh.Cache panels = new PanelMesh.Cache();
    private final SetpointKeypadRenderer keypads;
    private final ControlRoomRenderer linkedControls;
    private final Annunciator.ControlsRenderer annunciatorControls;
    private final ReactorGaugeRenderer gauges;
    private final PanelControlsRenderer controls;
    private final PanelMesh.Cache meshes = new PanelMesh.Cache();

    public MimicBoardRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
        gauges = new ReactorGaugeRenderer(context);
        controls = new PanelControlsRenderer(context);
        keypads = new SetpointKeypadRenderer(font);
        linkedControls = new ControlRoomRenderer(context);
        annunciatorControls = new Annunciator.ControlsRenderer(context);
    }

    @Override
    public void render(MimicBoard.BoardBlockEntity board, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (board.getLevel() == null) return;
        // The second face of a corner board, on the other wall
        MimicBoard.BoardBlockEntity side = board.side();
        if (side != null) face(side, pose, buffers, light);
        BlockState state = board.getBlockState();
        // A trace into the next block shows only while that block is there
        boolean right = joined(board, false), down = joined(board, true);
        MimicLive.follow(board);
        long key = PanelMesh.mix(PanelMesh.mix(light, board.revision), (right ? 1 : 0) + (down ? 2 : 0) + (board.live ? 4 : 0));
        key = PanelMesh.mix(key, java.util.Arrays.hashCode(board.lit));
        int[] entering = entering(board);
        if (entering != null) key = PanelMesh.mix(key, java.util.Arrays.hashCode(entering));
        meshes.draw(board, key, pose, buffers, (p, b) -> lay(board, right, down, entering, p, b, light));
        ghosts(board, pose, buffers, light);
        // Gauges and controls stand on its face, as they would on a wall
        ReactorGauge.Frame frame = ReactorGauge.Frame.of(state);
        org.joml.Vector3f off = new org.joml.Vector3f(frame.normal()).mul(MimicBoard.THICKNESS).add(frame.shift());
        pose.pushPose();
        pose.translate(off.x, off.y, off.z);
        if (board.gauges.count() > 0) gauges.render(board.gauges, partialTick, pose, buffers, light, overlay);
        if (board.controls.count() > 0) controls.render(board.controls, partialTick, pose, buffers, light, overlay);
        if (board.panel instanceof FacePanel.Motion motion)
            panels.draw(board, PanelMesh.mix(light, motion.motion.pressed), pose, buffers, (p, b) -> onPanel(frame, p, b,
                    (q, vc) -> RodSelect.MotionRenderer.drawMotion(font, q, vc, b, motion.motion, 16f, light)));
        if (board.panel instanceof FacePanel.Keypad keypad) {
            SetpointKeypad.Pad pad = keypad.pad;
            long now = board.getLevel().getGameTime(), shown = PanelMesh.mix(light, (long) pad.state << 48 ^ (long) pad.status << 40 ^ pad.band);
            shown = PanelMesh.mix(shown, (long) pad.actual << 32 | pad.target & 0xFFFFFFFFL);
            shown = PanelMesh.mix(shown, (long) pad.entry.hashCode() << 8 | (now - pad.pressedAt < 4 ? pad.pressed + 2 : 0));
            panels.draw(board, shown, pose, buffers, (p, b) -> onPanel(frame, p, b, (q, vc) -> keypads.drawPad(q, vc, b, pad, now, light)));
        }
        for (FacePanel over : board.panels()) if (over instanceof FacePanel.Lever lever) lever(frame, lever, pose, buffers, light);
        for (FacePanel over : board.panels()) if (over instanceof FacePanel.Linked linked) {
            ControlRoom.LinkedBlockEntity look = linked.look(board);
            float middle = linked.kind().half() ? linked.row * 8f + 4f : 8f, scale = linked.scale();
            panels.drawMoving(pose, buffers, (p, b) -> onPanel(frame, p, b, (q, vc) -> {
                q.pushPose();
                q.translate(8f, middle, 0f);
                q.scale(scale, scale, scale);
                if (look instanceof Annunciator.ControlsBlockEntity controls) annunciatorControls.drawCentered(q, b, vc, controls, light);
                else linkedControls.drawCentered(q, b, vc, look, partialTick, light);
                q.popPose();
            }));
        }
        if (board.panel instanceof FacePanel.Select select) {
            // The top left face draws the keys over every face of the panel
            HeatDisplay.Screen screen = FacePanel.Select.group(board);
            if (screen.origin().equals(board.getBlockPos())) {
                RodSelect.Layout layout = select.layout(screen);
                boolean names = RodSelect.PanelRenderer.names(board.getLevel(), board.getBlockPos(), layout, screen.width(), screen.height());
                boolean blink = RodSelect.PanelRenderer.blink();
                long keys = RodSelect.PanelRenderer.meshKey(select.keys, light, screen.width(), screen.height(), names, blink);
                panels.draw(board, keys, pose, buffers, (p, b) -> onPanel(frame, p, b, (q, vc) -> RodSelect.PanelRenderer.drawKeys(font, q, vc, b,
                        select.keys, layout, screen.width(), screen.height(), names, blink, light)));
            }
        }
        pose.popPose();
    }

    /** A panel lying over the whole face: in pixels from the face's top left, x right, y down, z out of it. */
    private static void onPanel(ReactorGauge.Frame frame, PoseStack pose, MultiBufferSource buffers,
                                java.util.function.BiConsumer<PoseStack, VertexConsumer> drawing) {
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
        pose.last().pose().mul(new org.joml.Matrix4f(
                frame.right().x, frame.right().y, frame.right().z, 0,
                frame.down().x, frame.down().y, frame.down().z, 0,
                frame.normal().x, frame.normal().y, frame.normal().z, 0,
                0, 0, 0, 1));
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        pose.translate(-8f, -8f, 0f);
        drawing.accept(pose, buffers.getBuffer(net.minecraft.client.renderer.RenderType.textBackground()));
        pose.popPose();
    }

    /**
     * A Rod Lever in a quarter, drawn by its block model as it stands on a wall, a little smaller. The
     * face's own frame is mirrored, which would turn the model's faces away: this one is turned properly.
     */
    private static void lever(ReactorGauge.Frame frame, FacePanel.Lever lever, PoseStack pose, MultiBufferSource buffers, int light) {
        float cx = (lever.quarter & 1) == 0 ? 4f : 12f, cy = (lever.quarter & 2) == 0 ? 4f : 12f;
        org.joml.Vector3f normal = new org.joml.Vector3f(frame.normal()), up = new org.joml.Vector3f(frame.down()).negate();
        org.joml.Vector3f side = new org.joml.Vector3f(normal).cross(up);
        // The pose stands on the face already, as for the gauges
        org.joml.Vector3f at = new org.joml.Vector3f(0.5f, 0.5f, 0.5f).add(new org.joml.Vector3f(normal).mul(-0.5f))
                .add(new org.joml.Vector3f(frame.right()).mul(cx / 16f - 0.5f)).add(new org.joml.Vector3f(frame.down()).mul(cy / 16f - 0.5f));
        float s = FacePanel.Lever.SCALE;
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        pose.last().pose().mul(new org.joml.Matrix4f(side.x, side.y, side.z, 0, normal.x, normal.y, normal.z, 0, up.x, up.y, up.z, 0, 0, 0, 0, 1));
        pose.last().normal().mul(new org.joml.Matrix3f(side.x, side.y, side.z, normal.x, normal.y, normal.z, up.x, up.y, up.z));
        pose.scale(s, s, s);
        pose.translate(-0.5f, 0f, -0.5f);
        net.minecraft.client.Minecraft.getInstance().getBlockRenderer().renderSingleBlock(lever.state(), pose, buffers, light,
                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, net.neoforged.neoforge.client.model.data.ModelData.EMPTY, null);
        pose.popPose();
    }

    /** A face with no gauges or controls in it: the second one of a corner board. */
    private void face(MimicBoard.BoardBlockEntity board, PoseStack pose, MultiBufferSource buffers, int light) {
        boolean right = joined(board, false), down = joined(board, true);
        MimicLive.follow(board);
        long key = PanelMesh.mix(PanelMesh.mix(light, board.revision), (right ? 1 : 0) + (down ? 2 : 0) + (board.live ? 4 : 0));
        key = PanelMesh.mix(key, java.util.Arrays.hashCode(board.lit));
        meshes.draw(board, key, pose, buffers, (p, b) -> lay(board, right, down, null, p, b, light));
        ghosts(board, pose, buffers, light);
    }

    private static void ghosts(MimicBoard.BoardBlockEntity board, PoseStack pose, MultiBufferSource buffers, int light) {
        Ghosts ghosts = GHOSTS.get(key(board.getBlockPos(), board.getBlockState()));
        if (ghosts != null && board.getLevel() == Minecraft.getInstance().level) ghosts(ghosts, board.getBlockState(), pose, buffers, light);
    }

    /** Which face of which block: a corner board has two. */
    private static long key(BlockPos pos, BlockState state) {
        return pos.asLong() * 8 + MimicBoard.front(state).ordinal();
    }

    private static boolean joined(MimicBoard.BoardBlockEntity board, boolean down) {
        return MimicBoard.joins(board, MimicBoard.board(board.getLevel(), board.getBlockState(), board.getBlockPos().offset(HeatDisplay.step(board.getBlockState(), down))));
    }

    /** The traces that come down onto a desk from the board over it, by column; null for none. That board draws them only as far as the bend. */
    private static int[] entering(MimicBoard.BoardBlockEntity desk) {
        if (!MimicBoard.desk(desk.getBlockState())) return null;
        MimicBoard.BoardBlockEntity over = MimicBoard.board(desk.getLevel(), desk.getBlockState(), desk.getBlockPos().above());
        if (!MimicBoard.joins(over, desk)) return null;
        int[] all = new int[N];
        for (int x = 0; x < N; x++) all[x] = stretch(over, x, N - 1, true, true);
        return all;
    }

    /** Words and big symbols reach over the edge of their block. */
    @Override
    public AABB getRenderBoundingBox(MimicBoard.BoardBlockEntity board) {
        AABB box = new AABB(board.getBlockPos()).inflate(2);
        // A Rod Select Panel over many faces is drawn by its top left one
        if (board.panel instanceof FacePanel.Select) {
            HeatDisplay.Screen screen = FacePanel.Select.group(board);
            for (BlockPos p : screen.blocks(board.getBlockState())) box = box.minmax(new AABB(p).inflate(0.5));
        }
        return box;
    }

    /** Moves to the top left corner of a board's face, in its pixels. */
    private static void toFace(BlockState state, PoseStack pose) {
        ReactorGauge.Frame frame = ReactorGauge.Frame.of(state);
        pose.translate(frame.shift().x, frame.shift().y, frame.shift().z);
        float face = MimicBoard.THICKNESS - 0.5f;
        pose.translate(0.5f + frame.normal().x * face, 0.5f + frame.normal().y * face, 0.5f + frame.normal().z * face);
        pose.last().pose().mul(new Matrix4f(
                frame.right().x, frame.right().y, frame.right().z, 0,
                frame.down().x, frame.down().y, frame.down().z, 0,
                frame.normal().x, frame.normal().y, frame.normal().z, 0,
                0, 0, 0, 1));
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        pose.translate(-8f, -8f, 0f);
    }

    private void lay(MimicBoard.BoardBlockEntity board, boolean right, boolean down, int[] entering, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        toFace(board.getBlockState(), pose);
        VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
        Matrix4f m = pose.last().pose();
        for (int line = 0; line < N; line++) {
            runs(board, line, false, right, m, vc, light);
            runs(board, line, true, down, m, vc, light);
            if (entering != null && entering[line] != 0) bar(board, entering[line], line, -0.2f, 1 + WIDE, true, m, vc, light);
        }
        // On a corner desk, a trace that reaches the seam of its row runs on to the slant, where the other face takes it up
        if (MimicBoard.desk(board.getBlockState()) && board.twin() != null) {
            boolean toRight = MimicBoard.toRight(board);
            for (int row = 0; row < N; row++) {
                int c = MimicBoard.seam(board, row), colour = atSeam(board, c, row, toRight);
                if (colour == 0 || atSeam(board.twin(), N - 1 - c, row, !toRight) == 0) continue;
                float from = 2 * c + 1, to = toRight ? 16 - MimicBoard.slant(row) : MimicBoard.slant(row);
                bar(board, colour, row, Math.min(from, to), Math.max(from, to), false, m, vc, light);
            }
        }
        for (MimicBoard.Mark mark : board.marks) {
            float cx = 2 * mark.x + 1, cy = 2 * mark.y + 1;
            if (mark.symbol == MimicBoard.Symbol.LABEL) {
                words(pose, buffers, mark.text, cx, cy, light);
                continue;
            }
            pose.pushPose();
            pose.translate(cx, cy, 0.5f);
            if (mark.turn != 0) pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90 * mark.turn));
            boolean shows = mark.link != null || mark.symbol.driven && board.live;
            boolean on = mark.link != null ? mark.status == MimicLive.ON || mark.status == MimicLive.IDLE : shows && mark.fed;
            int c = colour(mark.colour);
            if (shows) c = on ? glow(c) : dead(c);
            if (mark.symbol == MimicBoard.Symbol.BREAKER) breaker(pose.last().pose(), vc, mark.status != MimicLive.OFF, c, on ? LightTexture.FULL_BRIGHT : light);
            else if (mark.symbol == MimicBoard.Symbol.CONTACTOR) contactor(pose.last().pose(), vc, mark.status != MimicLive.OFF, c, on ? LightTexture.FULL_BRIGHT : light);
            else if (mark.symbol == MimicBoard.Symbol.METER) meter(pose.last().pose(), vc, Math.max(0, mark.needle) / (float) MimicBoard.Mark.DIAL, c, on ? LightTexture.FULL_BRIGHT : light);
            else if (mark.symbol == MimicBoard.Symbol.TANK) tank(pose.last().pose(), vc, mark.link == null || mark.needle < 0 ? 0.5f : mark.needle / (float) MimicBoard.Mark.DIAL, c, on ? LightTexture.FULL_BRIGHT : light);
            else symbol(pose.last().pose(), vc, mark.symbol, c, on ? LightTexture.FULL_BRIGHT : light);
            // The tags on its corners stay where they are, however it is turned
            if (mark.turn != 0) pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-90 * mark.turn));
            // Linked, but its machine does not answer
            if (mark.link != null && mark.status <= MimicLive.LOST) flat(pose.last().pose(), vc, 1.2f, -2.2f, 2.2f, -1.2f, 0.4f, 0xFFE03020, LightTexture.FULL_BRIGHT);
            // No alarm when open: a pale tag on its lower corner, struck through
            if (mark.quiet) {
                flat(pose.last().pose(), vc, 1f, 1f, 2.6f, 2.6f, 0.4f, 0xFFD8D8CC, light);
                line(pose.last().pose(), vc, 1.2f, 2.4f, 2.4f, 1.2f, 0.4f, 0.5f, 0xFF303030, light);
            }
            pose.popPose();
            float below = cy + height(mark) + 1.1f;
            if (mark.symbol == MimicBoard.Symbol.METER) {
                words(pose, buffers, mark.value(), cx, below, on ? LightTexture.FULL_BRIGHT : light, on ? READING : 0xFF9AA29A);
                below += 2.1f;
            }
            if (!mark.text.isEmpty()) words(pose, buffers, mark.text, cx, below, light);
            // A bank: how many machines, or in amber how many of them run
            if (mark.total > 1) {
                boolean part = mark.on > 0 && mark.on < mark.total;
                String count = part ? mark.on + "/" + mark.total : "x" + mark.total;
                words(pose, buffers, count, cx + mark.symbol.half + 0.4f, cy - height(mark) - 0.2f, part ? LightTexture.FULL_BRIGHT : light, part ? PART : 0xFFF0ECDC);
            }
        }
        pose.popPose();
    }

    private static float height(MimicBoard.Mark mark) {
        return mark.symbol == MimicBoard.Symbol.TRANSFORMER && mark.turn == 0 ? 2.3f : mark.symbol.half;
    }

    static int colour(int dye) {
        return 0xFF000000 | DyeColor.byId(dye).getTextureDiffuseColor();
    }

    /** The traces along one row or column, each run of one colour as a single bar. */
    private static void runs(MimicBoard.BoardBlockEntity board, int line, boolean down, boolean joined, Matrix4f m, VertexConsumer vc, int light) {
        for (int i = 0; i < N; ) {
            int colour = stretch(board, line, i, down, joined), from = i++;
            if (colour == 0) continue;
            while (i < N && stretch(board, line, i, down, joined) == colour) i++;
            // Where it goes on in another colour, each stops at the point they share
            boolean before = from > 0 && stretch(board, line, from - 1, down, joined) != 0, after = i < N && stretch(board, line, i, down, joined) != 0;
            bar(board, colour, line, 2 * from + 1 - (before ? 0 : WIDE), 2 * i + 1 + (after ? 0 : WIDE), down, m, vc, light);
        }
    }

    /** One bar of a trace, from pixel to pixel along its row or column. */
    private static void bar(MimicBoard.BoardBlockEntity board, int colour, int line, float a, float b, boolean down, Matrix4f m, VertexConsumer vc, int light) {
        boolean lit = colour > 16;
        int shown = colour((colour - 1) % 16), lamp = lit ? LightTexture.FULL_BRIGHT : light, c = 2 * line + 1;
        if (board.live) shown = lit ? glow(shown) : dead(shown);
        // Level traces a hair over upright ones, and each colour at a height of its own, so those that cross or meet do not flicker
        float high = (down ? 0.3f : 0.34f) + colour * 0.001f;
        if (down) box(m, vc, c - WIDE, a, c + WIDE, b, 0f, high, shown, lamp);
        else box(m, vc, a, c - WIDE, b, c + WIDE, 0f, high, shown, lamp);
    }

    /** The colour of the trace that reaches a point of the seam on a corner desk's face: along its row first, else up or down; 16 more if live, 0 for none. */
    private static int atSeam(MimicBoard.BoardBlockEntity board, int x, int y, boolean toRight) {
        int[] tries = {toRight ? x - 1 : x, -1, -1};
        int[] at = {((y * N) + tries[0]) * 2, (y * N + x) * 2 + 1, ((y - 1) * N + x) * 2 + 1};
        boolean[] ok = {tries[0] >= 0 && tries[0] < N - (toRight ? 0 : 1), y < N - 1, y > 0};
        for (int i = 0; i < 3; i++) if (ok[i] && board.traces[at[i]] != 0) return board.traces[at[i]] + (board.lit[at[i]] ? 16 : 0);
        return 0;
    }

    /** A stretch's colour, 16 more if it is live; 0 for none. */
    private static int stretch(MimicBoard.BoardBlockEntity board, int line, int i, boolean down, boolean joined) {
        int at = (down ? i * N + line : line * N + i) * 2 + (down ? 1 : 0);
        return i == N - 1 && !joined || board.traces[at] == 0 ? 0 : board.traces[at] + (board.lit[at] ? 16 : 0);
    }

    /** The colour of a live trace or machine: a lamp behind it. */
    private static int glow(int c) {
        return mix(c, 0xFFFFFFFF, 0.22f);
    }

    /** The colour of one with nothing in it. */
    private static int dead(int c) {
        return mix(c, BACK, 0.62f);
    }

    private static int mix(int a, int b, float t) {
        int r = Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t), g = Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | Math.round((a & 255) * (1 - t) + (b & 255) * t);
    }

    /** White words on a small black plate. */
    private void words(PoseStack pose, MultiBufferSource buffers, String s, float cx, float cy, int light) {
        words(pose, buffers, s, cx, cy, light, 0xFFF0ECDC);
    }

    private void words(PoseStack pose, MultiBufferSource buffers, String s, float cx, float cy, int light, int ink) {
        float scale = 0.17f, half = font.width(s) * scale / 2f;
        box(pose.last().pose(), buffers.getBuffer(RenderType.textBackground()), cx - half - 0.5f, cy - 0.95f, cx + half + 0.4f, cy + 0.95f, 0f, 0.75f, PLATE, light);
        pose.pushPose();
        pose.translate(cx, cy - 0.65f, 0.8f);
        pose.scale(scale, scale, scale);
        font.drawInBatch(s, -font.width(s) / 2f, 0, ink, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }

    // ── Symbols ──────────────────────────────────────────────────────────────

    /** One symbol round the origin, lying along x. Also drawn on the pen's screen. */
    static void symbol(Matrix4f m, VertexConsumer vc, MimicBoard.Symbol symbol, int c, int light) {
        float z = 0.1f, w = 0.6f;
        switch (symbol) {
            case GENERATOR -> {
                disc(m, vc, 0, 0, 3f, 0, BACK, light);
                ring(m, vc, 0, 0, 2.4f, 3f, z, c, light);
                // One turn of alternating current
                for (int i = 0; i < 10; i++) {
                    float a = i / 10f, b = (i + 1) / 10f;
                    line(m, vc, -1.5f + 3 * a, wave(a), -1.5f + 3 * b, wave(b), 0.5f, z, c, light);
                }
            }
            case TRANSFORMER -> {
                disc(m, vc, -1.3f, 0, 2.2f, 0, BACK, light);
                disc(m, vc, 1.3f, 0, 2.2f, 0, BACK, light);
                ring(m, vc, -1.3f, 0, 1.65f, 2.2f, z, c, light);
                ring(m, vc, 1.3f, 0, 1.65f, 2.2f, z + 0.05f, c, light);
            }
            case BREAKER -> breaker(m, vc, true, c, light);
            case BATTERY -> {
                flat(m, vc, -2, -2.6f, 2, 2.6f, 0, BACK, light);
                line(m, vc, -3, 0, -1.6f, 0, w, z, c, light);
                line(m, vc, 1.6f, 0, 3, 0, w, z, c, light);
                for (int i = 0; i < 2; i++) {
                    float x = i * 2.1f;
                    line(m, vc, -1.5f + x, -2.4f, -1.5f + x, 2.4f, 0.5f, z, c, light);
                    line(m, vc, -0.6f + x, -1.2f, -0.6f + x, 1.2f, 0.8f, z, c, light);
                }
            }
            case PUMP -> {
                disc(m, vc, 0, 0, 3f, 0, BACK, light);
                ring(m, vc, 0, 0, 2.4f, 3f, z, c, light);
                quad(m, vc, -1.2f, -1.9f, z, 2.1f, 0, z, 2.1f, 0, z, -1.2f, 1.9f, z, c, light);
            }
            case VALVE -> {
                flat(m, vc, -2.8f, -1.8f, 2.8f, 1.8f, 0, BACK, light);
                quad(m, vc, -2.8f, -1.8f, z, 0, 0, z, 0, 0, z, -2.8f, 1.8f, z, c, light);
                quad(m, vc, 2.8f, -1.8f, z, 2.8f, 1.8f, z, 0, 0, z, 0, 0, z, c, light);
                line(m, vc, 0, 0, 0, -2.5f, 0.5f, z, c, light);
                line(m, vc, -1.2f, -2.5f, 1.2f, -2.5f, 0.6f, z, c, light);
            }
            case TURBINE -> {
                quad(m, vc, -5, -1.6f, 0, 5, -4.2f, 0, 5, 4.2f, 0, -5, 1.6f, 0, c, light);
                quad(m, vc, -4.4f, -1.2f, z, 4.4f, -3.45f, z, 4.4f, 3.45f, z, -4.4f, 1.2f, z, BACK, light);
                for (float x = -2.5f; x <= 3f; x += 1.75f)
                    line(m, vc, x, -1.5f - (x + 5) * 0.2f, x, 1.5f + (x + 5) * 0.2f, 0.45f, z * 2, c, light);
            }
            case REACTOR -> {
                // A tall vessel with a domed head, its core and one rod
                flat(m, vc, -3.2f, -3.6f, 3.2f, 5, 0, c, light);
                flat(m, vc, -2.2f, -4.4f, 2.2f, -3.6f, 0, c, light);
                flat(m, vc, -1.2f, -5, 1.2f, -4.4f, 0, c, light);
                flat(m, vc, -2.6f, -3, 2.6f, 4.4f, z, BACK, light);
                for (float x = -1.8f; x <= 2f; x += 1.2f) line(m, vc, x, 0, x, 3.6f, 0.55f, z * 2, c, light);
                line(m, vc, 0, -2.6f, 0, -0.6f, 0.5f, z * 2, c, light);
            }
            case CONDENSER -> {
                flat(m, vc, -4, -2.8f, 4, 2.8f, 0, c, light);
                flat(m, vc, -3.4f, -2.2f, 3.4f, 2.2f, z, BACK, light);
                float[] x = {-3.4f, -1.8f, -0.6f, 0.6f, 1.8f, 3.4f}, y = {0.9f, 0.9f, -1.2f, 1.2f, -0.9f, -0.9f};
                for (int i = 0; i < 5; i++) line(m, vc, x[i], y[i], x[i + 1], y[i + 1], 0.5f, z * 2, c, light);
            }
            case COOLING_TOWER -> {
                // Wide at the foot, drawn in below the rim, with steam over it
                float[] y = {5f, 1.6f, -0.6f, -2.2f}, half = {4.3f, 3.1f, 2.7f, 3f};
                for (int i = 0; i < 3; i++) {
                    float a = y[i], b = y[i + 1], p = half[i], q = half[i + 1];
                    quad(m, vc, -q, b, 0, q, b, 0, p, a, 0, -p, a, 0, c, light);
                    float foot = i == 0 ? a - 0.6f : a, rim = i == 2 ? b + 0.6f : b;
                    quad(m, vc, -q + 0.65f, rim, z, q - 0.65f, rim, z, p - 0.75f, foot, z, -p + 0.75f, foot, z, BACK, light);
                }
                for (float x = -1.5f; x <= 1.5f; x += 1.5f) {
                    line(m, vc, x, -2.9f, x + 0.5f, -3.7f, 0.45f, z, c, light);
                    line(m, vc, x + 0.5f, -3.7f, x, -4.5f, 0.45f, z, c, light);
                }
            }
            case TANK -> tank(m, vc, 0.5f, c, light);
            case VENT -> {
                // A stack with a flared top, and what it lets go
                flat(m, vc, -1.4f, -0.4f, 1.4f, 3.6f, 0, c, light);
                quad(m, vc, -2.5f, -1.5f, 0, 2.5f, -1.5f, 0, 1.4f, -0.4f, 0, -1.4f, -0.4f, 0, c, light);
                flat(m, vc, -0.8f, -0.6f, 0.8f, 3.6f, z, BACK, light);
                line(m, vc, 0, -2f, 0, -3.8f, w, z, c, light);
                line(m, vc, -1.5f, -2f, -2.6f, -3.4f, w, z, c, light);
                line(m, vc, 1.5f, -2f, 2.6f, -3.4f, w, z, c, light);
            }
            case INTAKE -> {
                // Open water, three waves deep
                flat(m, vc, -3.6f, -2.9f, 3.6f, 2.9f, 0, BACK, light);
                for (float y = -1.9f; y <= 2f; y += 1.9f)
                    for (int i = 0; i < 12; i++) {
                        float a = i / 12f, b = (i + 1) / 12f;
                        line(m, vc, -3.6f + 7.2f * a, y + 0.6f * wave(a * 2), -3.6f + 7.2f * b, y + 0.6f * wave(b * 2), 0.7f, z, c, light);
                    }
            }
            case LOAD -> {
                disc(m, vc, 0, 0, 3f, 0, BACK, light);
                ring(m, vc, 0, 0, 2.4f, 3f, z, c, light);
                line(m, vc, -1.8f, -1.8f, 1.8f, 1.8f, 0.6f, z, c, light);
                line(m, vc, -1.8f, 1.8f, 1.8f, -1.8f, 0.6f, z, c, light);
            }
            case MOTOR -> {
                disc(m, vc, 0, 0, 3f, 0, BACK, light);
                ring(m, vc, 0, 0, 2.4f, 3f, z, c, light);
                // An M
                flat(m, vc, -1.5f, -1.3f, -0.95f, 1.3f, z, c, light);
                flat(m, vc, 0.95f, -1.3f, 1.5f, 1.3f, z, c, light);
                line(m, vc, -1.2f, -1.1f, 0, 0.5f, 0.5f, z, c, light);
                line(m, vc, 0, 0.5f, 1.2f, -1.1f, 0.5f, z, c, light);
            }
            case GEARBOX -> {
                // A cogwheel on its shaft
                disc(m, vc, 0, 0, 2.3f, 0, BACK, light);
                ring(m, vc, 0, 0, 1.6f, 2.4f, z, c, light);
                disc(m, vc, 0, 0, 0.7f, z, c, light);
                for (int i = 0; i < 8; i++) {
                    float x = (float) Math.cos(Math.PI * i / 4), y = (float) Math.sin(Math.PI * i / 4);
                    line(m, vc, 2.2f * x, 2.2f * y, 3.2f * x, 3.2f * y, 1f, z, c, light);
                }
            }
            case CONTACTOR -> contactor(m, vc, false, c, light);
            case METER -> meter(m, vc, 0.65f, c, light);
            case LABEL -> {
                flat(m, vc, -4, -1.6f, 4, 1.6f, 0, PLATE, light);
                for (int i = 0; i < 3; i++) flat(m, vc, -2.9f + i * 2.1f, -0.6f, -1.3f + i * 2.1f, 0.6f, z, 0xFFF0ECDC, light);
            }
        }
    }

    /** A vessel, as full as its tank is. */
    private static void tank(Matrix4f m, VertexConsumer vc, float full, int c, int light) {
        flat(m, vc, -3.4f, -3.4f, 3.4f, 3.4f, 0, c, light);
        flat(m, vc, -2.4f, -4, 2.4f, 4, 0, c, light);
        flat(m, vc, -2.8f, -2.8f, 2.8f, 2.8f, 0.1f, BACK, light);
        flat(m, vc, -2.1f, -3.4f, 2.1f, 3.4f, 0.1f, BACK, light);
        if (full > 0) flat(m, vc, -2.2f, 2.3f - 4.6f * full, 2.2f, 2.3f, 0.2f, c, light);
    }

    /** A box with its contact along the trace when closed, and turned across it when open. */
    private static void breaker(Matrix4f m, VertexConsumer vc, boolean closed, int c, int light) {
        flat(m, vc, -2, -2, 2, 2, 0, c, light);
        flat(m, vc, -1.4f, -1.4f, 1.4f, 1.4f, 0.1f, BACK, light);
        if (closed) line(m, vc, -1.4f, 0, 1.4f, 0, 0.9f, 0.2f, c, light);
        else line(m, vc, 0, -1.1f, 0, 1.1f, 0.9f, 0.2f, c, light);
    }

    /** Two contacts: apart when it is open, touching when it is closed. */
    private static void contactor(Matrix4f m, VertexConsumer vc, boolean closed, int c, int light) {
        float at = closed ? 0.45f : 1.35f;
        flat(m, vc, -2, -2.4f, 2, 2.4f, 0, BACK, light);
        line(m, vc, -3, 0, -at, 0, 0.6f, 0.1f, c, light);
        line(m, vc, at, 0, 3, 0, 0.6f, 0.1f, c, light);
        line(m, vc, -at, -2.2f, -at, 2.2f, 0.9f, 0.15f, c, light);
        line(m, vc, at, -2.2f, at, 2.2f, 0.9f, 0.15f, c, light);
    }

    /** A round dial with its needle, three quarters of a turn from empty to full. */
    private static void meter(Matrix4f m, VertexConsumer vc, float part, int c, int light) {
        disc(m, vc, 0, 0, 3f, 0, BACK, light);
        ring(m, vc, 0, 0, 2.5f, 3f, 0.1f, c, light);
        for (int i = 0; i <= 4; i++) {
            double a = Math.PI * (0.75 + 1.5 * i / 4);
            line(m, vc, 1.9f * (float) Math.cos(a), 1.9f * (float) Math.sin(a), 2.5f * (float) Math.cos(a), 2.5f * (float) Math.sin(a), 0.35f, 0.1f, c, light);
        }
        double a = Math.PI * (0.75 + 1.5 * part);
        line(m, vc, -0.5f * (float) Math.cos(a), -0.5f * (float) Math.sin(a), 2f * (float) Math.cos(a), 2f * (float) Math.sin(a), 0.45f, 0.2f, 0xFFF0ECDC, light);
        disc(m, vc, 0, 0, 0.55f, 0.25f, c, light);
    }

    private static float wave(float t) {
        return (float) -Math.sin(t * Math.PI * 2) * 1.1f;
    }

    private static void flat(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int c, int light) {
        quad(m, vc, x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z, c, light);
    }

    private static void line(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float width, float z, int c, int light) {
        float dx = x1 - x0, dy = y1 - y0, k = width / 2f / (float) Math.sqrt(dx * dx + dy * dy), nx = dy * k, ny = -dx * k;
        quad(m, vc, x0 + nx, y0 + ny, z, x1 + nx, y1 + ny, z, x1 - nx, y1 - ny, z, x0 - nx, y0 - ny, z, c, light);
    }

    private static void ring(Matrix4f m, VertexConsumer vc, float cx, float cy, float in, float out, float z, int c, int light) {
        int parts = 16;
        for (int i = 0; i < parts; i++) {
            double a = Math.PI * 2 * i / parts, b = Math.PI * 2 * (i + 1) / parts;
            float ax = (float) Math.cos(a), ay = (float) Math.sin(a), bx = (float) Math.cos(b), by = (float) Math.sin(b);
            quad(m, vc, cx + ax * out, cy + ay * out, z, cx + bx * out, cy + by * out, z, cx + bx * in, cy + by * in, z, cx + ax * in, cy + ay * in, z, c, light);
        }
    }

    private static void disc(Matrix4f m, VertexConsumer vc, float cx, float cy, float r, float z, int c, int light) {
        ring(m, vc, cx, cy, 0f, r, z, c, light);
    }

    // ── What the pen would draw ──────────────────────────────────────────────

    /** The symbols and traces a click would put on a board. */
    private record Ghosts(java.util.List<MimicBoard.Mark> marks, java.util.Map<Integer, Integer> traces) {}

    private static final java.util.Map<Long, Ghosts> GHOSTS = new java.util.HashMap<>();

    /** The move last shown: for which points and drawing, what it would put where, and whether it cannot go there. */
    private static java.util.List<Object> planned;
    private static final java.util.Map<Long, Ghosts> PLANNED = new java.util.HashMap<>();
    private static boolean planBlocked;

    private static Ghosts ghosts(java.util.Map<Long, Ghosts> all, BlockPos at, BlockState state) {
        return all.computeIfAbsent(key(at, state), p -> new Ghosts(new java.util.ArrayList<>(), new java.util.HashMap<>()));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        GHOSTS.clear();
        MimicKeys.tick();
        PenSelection.show();
        preview();
    }

    /** Draws them half seen through, over whatever stands there now. */
    private static void ghosts(Ghosts ghosts, BlockState state, PoseStack pose, MultiBufferSource buffers, int light) {
        VertexConsumer vc = new Faint(buffers.getBuffer(RenderType.textBackground()));
        pose.pushPose();
        toFace(state, pose);
        ghosts.traces.forEach((index, colour) -> {
            float x = index / 2 % N * 2 + 1, y = index / 2 / N * 2 + 1;
            boolean down = index % 2 == 1;
            box(pose.last().pose(), vc, x - WIDE, y - WIDE, x + (down ? 0 : 2) + WIDE, y + (down ? 2 : 0) + WIDE, 0.4f, 0.6f, colour(colour - 1), light);
        });
        pose.popPose();
        for (MimicBoard.Mark mark : ghosts.marks) ghost(mark, state, pose, vc, light);
    }

    private static void ghost(MimicBoard.Mark ghost, BlockState state, PoseStack pose, VertexConsumer vc, int light) {
        pose.pushPose();
        toFace(state, pose);
        pose.translate(2 * ghost.x + 1, 2 * ghost.y + 1, 0.9f);
        if (ghost.symbol == MimicBoard.Symbol.LABEL) box(pose.last().pose(), vc, -3f, -0.95f, 3f, 0.95f, 0f, 0.1f, PLATE, light);
        else {
            if (ghost.turn != 0) pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90 * ghost.turn));
            symbol(pose.last().pose(), vc, ghost.symbol, colour(ghost.colour), light);
        }
        pose.popPose();
    }

    /** Passes shapes on with a little over half their colour. */
    private record Faint(VertexConsumer to) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r, g, b, a * 5 / 9);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }

    /** Outlines a symbol already there that a click would change. */
    private static void mark(BlockState state, MimicBoard.Found found, int colour) {
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        MimicBoard.Mark mark = found.mark();
        float high = (mark.symbol == MimicBoard.Symbol.LABEL ? 1.1f : mark.symbol.half + 0.3f) / 16f;
        float wide = mark.symbol == MimicBoard.Symbol.LABEL ? (Minecraft.getInstance().font.width(mark.text) * 0.085f + 0.6f) / 16f : high;
        Vec3 middle = new MimicBoard.Spot(found.board().getBlockPos(), mark.x, mark.y).at(state);
        Vec3 right = new Vec3(f.right()).scale(wide), down = new Vec3(f.down()).scale(high);
        Vec3[] corners = {middle.subtract(right).subtract(down), middle.add(right).subtract(down), middle.add(right).add(down), middle.subtract(right).add(down)};
        for (int i = 0; i < 4; i++)
            Outliner.getInstance().showLine("mimic_mark" + i, corners[i], corners[(i + 1) % 4]).colored(colour).lineWidth(1 / 48f);
    }

    /** The part picked up, where it would go and how the traces that lead out of it would run. */
    private static void move(net.minecraft.world.level.Level level, BlockState state, ItemStack pen, MimicBoard.Spot at, MimicBoard.Found found) {
        MimicBoard.Spot start = MimicBoard.PenItem.start(pen), end = MimicBoard.PenItem.end(pen);
        // A symbol or label held alone, over another wall
        MimicBoard.PenItem.Across across = MimicBoard.PenItem.across(level, pen, state, at, found);
        if (across != null) {
            MimicBoard.Mark ghost = across.mark().at(at);
            ghosts(GHOSTS, at.pos(), state).marks.add(ghost);
            mark(state, new MimicBoard.Found(across.to(), ghost), across.blocked() ? 0xFF4030 : 0x50D060);
            return;
        }
        if (start == null || !MimicBoard.PenItem.facing(pen, state) || MimicBoard.board(level, state, start.pos()) == null || MimicBoard.between(state, start, at) == null) {
            if (found != null) mark(state, found, 0xF0ECDC);
            return;
        }
        rectangle(state, "mimic_part", start, end == null ? at : end, 0, 0, 0xF0ECDC);
        int[] way = end == null ? null : MimicBoard.between(state, end, at);
        if (way == null || way[0] == 0 && way[1] == 0) return;
        // Worked out again only when something is different: a big part takes a while
        java.util.List<Object> now = java.util.List.of(level.dimension(), start, end, at, MimicLive.epoch());
        if (!now.equals(planned)) {
            planned = now;
            PLANNED.clear();
            MimicMove part = MimicMove.plan(level, state, start, end, way[0], way[1]);
            planBlocked = part == null || part.blocked;
            if (part != null) {
                part.marks().forEach((to, mark) -> ghosts(PLANNED, to.pos(), state).marks.add(mark.at(to)));
                part.drawn().forEach((stretch, colour) -> ghosts(PLANNED, stretch.from().pos(), state).traces.put(MimicBoard.index(stretch), colour));
            }
        }
        GHOSTS.putAll(PLANNED);
        rectangle(state, "mimic_to", start, end, way[0], way[1], planBlocked ? 0xFF4030 : 0x50D060);
    }

    /** The piece of trace a click would take hold of, where the one held would go, or the step that would be rubbed out. */
    private static void edit(net.minecraft.world.level.Level level, BlockState state, ItemStack pen, MimicBoard.Spot at, BlockHitResult hit, boolean rubs) {
        MimicBoard.Spot start = MimicBoard.PenItem.start(pen), end = MimicBoard.PenItem.end(pen);
        boolean held = start != null && end != null && MimicBoard.PenItem.facing(pen, state) && MimicBoard.board(level, state, start.pos()) != null && MimicBoard.between(state, start, at) != null;
        if (held && rubs) return;
        if (!held) {
            MimicBoard.Stretch near = MimicBoard.nearest(level, state, hit.getBlockPos(), hit.getLocation());
            if (near == null) return;
            start = near.from();
            end = near.to(state);
            if (rubs) {
                line("mimic_rub", state, start, end, 0xFF4030);
                return;
            }
        }
        java.util.List<Object> now = java.util.List.of(level.dimension(), start, end, held ? at : start, MimicLive.epoch());
        if (!now.equals(planned)) {
            planned = now;
            PLANNED.clear();
            slid = MimicEdit.plan(level, state, start, end, held ? at : start);
            if (slid != null) slid.drawn().forEach((stretch, colour) -> ghosts(PLANNED, stretch.from().pos(), state).traces.put(MimicBoard.index(stretch), colour));
        }
        if (slid == null) return;
        GHOSTS.putAll(PLANNED);
        line("mimic_piece", state, slid.ends(false)[0], slid.ends(false)[1], 0xF0ECDC);
        if (slid.by() != 0) line("mimic_slid", state, slid.ends(true)[0], slid.ends(true)[1], slid.blocked ? 0xFF4030 : 0x50D060);
    }

    private static MimicEdit slid;

    /** Draws a line from point to point, over the symbols and what is shown half seen through. */
    private static void line(String key, BlockState state, MimicBoard.Spot a, MimicBoard.Spot b, int colour) {
        int[] way = MimicBoard.between(state, a, b);
        if (way != null) bent(key, state, a, 0, 0, 2 * way[0], 2 * way[1], 0.07f, colour, 1 / 32f);
    }

    /** A place on a surface: which block's face it is on, and the pixel there. */
    record Place(BlockState state, BlockPos pos, double x, double y) {
        Vec3 at(float lift) {
            ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
            return pos.getCenter().add(new Vec3(f.shift())).add(new Vec3(f.normal()).scale(MimicBoard.THICKNESS - 0.49 + lift))
                    .add(new Vec3(f.right()).scale(x / 16 - 0.5)).add(new Vec3(f.down()).scale(y / 16 - 0.5));
        }
    }

    /** The place so many pixels right and down of a point, on the desk where the surface has bent forward by then. */
    static Place place(BlockState state, MimicBoard.Spot from, double dx, double dy) {
        var level = Minecraft.getInstance().level;
        // The state given may be that of the other face: the point lies on its own
        BlockState own = level.getBlockState(from.pos());
        if (own.getBlock() instanceof MimicBoard.BoardBlock && MimicBoard.kin(state, own)) state = own;
        double x = 2 * from.x() + 1 + dx, y = 2 * from.y() + 1 + dy;
        int c = net.minecraft.util.Mth.floor(x / 16), r = net.minecraft.util.Mth.floor(y / 16);
        BlockPos column = from.pos().offset(HeatDisplay.step(state, false).multiply(c)), down = HeatDisplay.step(state, true);
        if (!MimicBoard.desk(state) && state.getValue(MimicBoard.BoardBlock.FACE) != net.minecraft.world.level.block.state.properties.AttachFace.WALL)
            return new Place(state, column.offset(down.multiply(r)), x - 16 * c, y - 16 * r);
        // On a board or desk of the surface, the place is on its face, whatever lies under the point it is counted from
        BlockPos target = column.below(r);
        BlockState there = MimicBoard.facing(level.getBlockState(target), state);
        if (there != null && there.getBlock() instanceof MimicBoard.BoardBlock && MimicBoard.kin(state, there))
            return new Place(there, target, x - 16 * c, y - 16 * r);
        // A place just past the end of a row bends where the row does
        for (BlockPos side : new BlockPos[]{column, from.pos()})
            for (int k = Math.min(0, r); k <= Math.max(0, r); k++) {
                BlockState desk = level.getBlockState(side.below(k));
                if (!MimicBoard.desk(desk) || !MimicBoard.kin(state, desk)) continue;
                BlockState over = level.getBlockState(side.below(k - 1));
                if (r < k && MimicBoard.joins(desk, side.below(k), over, side.below(k - 1))) return new Place(over, column.below(r), x - 16 * c, y - 16 * r);
                return new Place(desk, column.below(k), x - 16 * c, y - 16 * k);
            }
        return new Place(state, column.below(r), x - 16 * c, y - 16 * r);
    }

    /** Draws a straight line between two places, in pixels from a point, in two parts where the surface bends between them. */
    private static void bent(String key, BlockState state, MimicBoard.Spot from, double x0, double y0, double x1, double y1, float lift, int colour, float width) {
        Place a = place(state, from, x0, y0), b = place(state, from, x1, y1);
        Vec3 start = a.at(lift), end = b.at(lift);
        if (a.state != b.state) {
            Place desk = MimicBoard.desk(a.state) ? a : b;
            Vec3 bend = new Place(desk.state, desk.pos, desk.x, 0).at(lift);
            Outliner.getInstance().showLine(key + "_bend", start, bend).colored(colour).lineWidth(width);
            start = bend;
        }
        Outliner.getInstance().showLine(key, start, end).colored(colour).lineWidth(width);
    }

    /** Outlines what lies between two corners, moved by so many points. */
    private static void rectangle(BlockState state, String key, MimicBoard.Spot a, MimicBoard.Spot b, int dx, int dy, int colour) {
        int[] way = MimicBoard.between(state, a, b);
        if (way == null) return;
        // A single symbol is outlined whole
        MimicBoard.BoardBlockEntity board = way[0] == 0 && way[1] == 0 ? MimicBoard.board(Minecraft.getInstance().level, state, a.pos()) : null;
        MimicBoard.Mark only = board == null ? null : board.at(a.x(), a.y());
        double pad = only == null ? 1 : only.symbol.half + 0.6;
        double x0 = 2 * (Math.min(0, way[0]) + dx) - pad, x1 = 2 * (Math.max(0, way[0]) + dx) + pad, y0 = 2 * (Math.min(0, way[1]) + dy) - pad, y1 = 2 * (Math.max(0, way[1]) + dy) + pad;
        double[][] corners = {{x0, y0}, {x1, y0}, {x1, y1}, {x0, y1}};
        for (int i = 0; i < 4; i++) {
            double[] p = corners[i], q = corners[(i + 1) % 4];
            bent(key + i, state, a, p[0], p[1], q[0], q[1], 0f, colour, 1 / 48f);
        }
    }

    /** With a pen in hand: shows the symbol a click would put down or change, or the way a trace would run. */
    private static void preview() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !(mc.hitResult instanceof BlockHitResult hit)) return;
        ItemStack pen = mc.player.getMainHandItem().getItem() instanceof MimicBoard.PenItem ? mc.player.getMainHandItem() : mc.player.getOffhandItem();
        if (!(pen.getItem() instanceof MimicBoard.PenItem)) return;
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (state.getBlock() instanceof MimicBoard.BoardBlock) state = MimicBoard.faceAt(state, pos, hit.getLocation(), hit.getDirection());
        if (!(state.getBlock() instanceof MimicBoard.BoardBlock) || hit.getDirection() == MimicBoard.front(state).getOpposite()
                || !MimicBoard.onFace(state, pos, hit.getLocation())) return;
        int colour = colour(MimicBoard.PenItem.colour(pen)) & 0xFFFFFF;
        MimicBoard.Spot at = MimicBoard.spot(state, pos, hit.getLocation());
        Vec3 here = at.at(state);
        Outliner.getInstance().showAABB("mimic_point", new AABB(here, here).inflate(0.03)).colored(colour).lineWidth(1 / 64f);
        int mode = MimicBoard.PenItem.mode(pen);
        MimicBoard.Found found = MimicBoard.find(mc.level, state, pos, hit.getLocation());
        if (mode == MimicBoard.PenItem.EDIT && (mc.player.isShiftKeyDown() || found == null || MimicBoard.PenItem.link(pen) == null || found.mark().symbol == MimicBoard.Symbol.LABEL)) {
            edit(mc.level, state, pen, at, hit, mc.player.isShiftKeyDown());
            return;
        }
        if (mc.player.isShiftKeyDown()) {
            if (found != null && (mode != MimicBoard.PenItem.MOVE || MimicBoard.PenItem.start(pen) == null)) mark(state, found, 0xE03020);
            return;
        }
        boolean label = mode == MimicBoard.Symbol.LABEL.ordinal() + 1;
        // A pen that holds a machine links the symbol clicked; words go to the symbol clicked
        if (found != null && (label || MimicBoard.PenItem.link(pen) != null && found.mark().symbol != MimicBoard.Symbol.LABEL)) {
            mark(state, found, label ? 0xF0ECDC : 0x50D060);
            return;
        }
        if (mode == MimicBoard.PenItem.MOVE) {
            move(mc.level, state, pen, at, found);
            return;
        }
        if (mode != MimicBoard.PenItem.TRACE) {
            MimicBoard.Symbol symbol = MimicBoard.Symbol.of(mode - 1);
            MimicBoard.Mark ghost = new MimicBoard.Mark(at.x(), at.y(), symbol, MimicBoard.PenItem.colour(pen));
            ghost.turn = MimicBoard.turn(mc.level, state, at, symbol);
            ghosts(GHOSTS, at.pos(), state).marks.add(ghost);
        }
        MimicBoard.Spot start = mode == MimicBoard.PenItem.TRACE ? MimicBoard.PenItem.start(pen) : null;
        if (start == null) return;
        if (!MimicBoard.PenItem.facing(pen, state)) {
            // Round the corner from the other wall
            BlockState from = MimicBoard.PenItem.held(mc.level, pen);
            MimicBoard.Round round = from == null ? null : MimicBoard.round(mc.level, from, start, state, at);
            if (round == null) return;
            int[] first = MimicBoard.between(from, start, MimicBoard.across(MimicBoard.board(mc.level, state, round.seam().pos()), round.seam())), then = MimicBoard.between(state, round.seam(), at);
            bent("mimic_c", from, start, 0, 0, 2 * first[0], 2 * first[1], 0f, colour, 1 / 24f);
            leg(state, round.seam(), then, colour);
            return;
        }
        if (start.equals(at)) return;
        int[] way = MimicBoard.between(state, start, at);
        if (way == null || MimicBoard.board(mc.level, state, start.pos()) == null) return;
        leg(state, start, way, MimicBoard.route(mc.level, state, start, at) == null ? 0xE03020 : colour);
    }

    /** The way a trace would run from a point, the longer way first. */
    private static void leg(BlockState state, MimicBoard.Spot start, int[] way, int colour) {
        boolean across = Math.abs(way[0]) >= Math.abs(way[1]);
        int x = across ? 2 * way[0] : 0, y = across ? 0 : 2 * way[1];
        bent("mimic_a", state, start, 0, 0, x, y, 0f, colour, 1 / 24f);
        bent("mimic_b", state, start, x, y, 2 * way[0], 2 * way[1], 0f, colour, 1 / 24f);
    }
}
