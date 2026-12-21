package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Where a player chooses what the Trace Pen draws and in which colour. */
public class MimicPenScreen extends Screen {

    private static final int WIDTH = 264, HEIGHT = 236, CELL = 32, SWATCH = 20, HELD = 182, ROWS = 4, ROW = 12;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private final InteractionHand hand;
    private int mode, colour;
    /** The machines the pen holds. */
    private final List<BlockPos> held;
    private int scroll;

    private MimicPenScreen(InteractionHand hand, int mode, int colour, List<BlockPos> held) {
        super(Component.translatable("criticality.mimic.choose"));
        this.hand = hand;
        this.mode = mode;
        this.colour = colour;
        this.held = new ArrayList<>(held);
    }

    static void open(InteractionHand hand, int mode, int colour, List<BlockPos> held) {
        Minecraft.getInstance().setScreen(new MimicPenScreen(hand, mode, colour, held));
    }

    static void write(MimicBoard.Spot at, net.minecraft.core.Direction face, String old) {
        Minecraft.getInstance().setScreen(new Words(at, face, old));
    }

    @Override
    protected void init() {
        int left = (width - WIDTH) / 2, top = (height - HEIGHT) / 2;
        // The trace first, then every symbol, then moving, editing and undo
        addRenderableWidget(new Undo(left + 4 + 7 * CELL, top + 18 + 2 * CELL));
        for (int i = 0; i <= MimicBoard.PenItem.EDIT; i++)
            addRenderableWidget(new Choice(left + 4 + i % 8 * CELL, top + 18 + i / 8 * CELL, CELL, i, true));
        for (int i = 0; i < 16; i++)
            addRenderableWidget(new Choice(left + 52 + i % 8 * SWATCH, top + 122 + i / 8 * SWATCH, SWATCH, i, false));
        if (held.isEmpty()) return;
        addRenderableWidget(Button.builder(Component.translatable("criticality.mimic.deselect_all"), b -> {
            held.clear();
            kept();
        }).bounds(left + WIDTH - 90, top + HELD - 17, 82, 15).build());
        scroll = Mth.clamp(scroll, 0, Math.max(0, held.size() - ROWS));
        for (int i = 0; i < Math.min(ROWS, held.size()); i++) addRenderableWidget(new Held(left + 8, top + HELD + 1 + i * ROW, i));
    }

    /** Tells the server which machines are left, and lays the list out again. */
    private void kept() {
        PacketDistributor.sendToServer(new MimicPacket.Keep(hand == InteractionHand.OFF_HAND, List.copyOf(held)));
        rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        scroll = Mth.clamp(scroll - (int) Math.signum(dy), 0, Math.max(0, held.size() - ROWS));
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = (width - WIDTH) / 2, top = (height - HEIGHT) / 2;
        graphics.fill(left - 2, top - 2, left + WIDTH + 2, top + HEIGHT + 2, FRAME);
        graphics.fill(left - 1, top - 1, left + WIDTH + 1, top + HEIGHT + 1, FRAME_LIGHT);
        graphics.fill(left, top, left + WIDTH, top + HEIGHT, PLATE);
        graphics.drawCenteredString(font, title, width / 2, top + 5, INK);
        graphics.drawString(font, Component.translatable("criticality.mimic.selected", held.size()), left + 8, top + HELD - 13, INK);
        graphics.fill(left + 7, top + HELD, left + WIDTH - 7, top + HELD + 2 + ROWS * ROW, WELL);
        if (held.isEmpty()) graphics.drawWordWrap(font, Component.translatable("criticality.mimic.select_how"), left + 12, top + HELD + 6, WIDTH - 24, 0xFFB8BCB2);
        if (held.size() > ROWS) {
            int tall = ROWS * ROW, bar = Math.max(8, tall * ROWS / held.size()), at = top + HELD + 1 + (tall - bar) * scroll / (held.size() - ROWS);
            graphics.fill(left + WIDTH - 11, at, left + WIDTH - 8, at + bar, FRAME_LIGHT);
        }
    }

    @Override
    public void removed() {
        PacketDistributor.sendToServer(new MimicPacket.Pen(hand == InteractionHand.OFF_HAND, mode, colour));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** One machine the pen holds; a click lets go of it. */
    private final class Held extends AbstractButton {
        private final int line;

        Held(int x, int y, int line) {
            super(x, y, WIDTH - 20, ROW, Component.empty());
            this.line = line;
            setTooltip(Tooltip.create(Component.translatable("criticality.mimic.deselect")));
        }

        private BlockPos machine() {
            return held.get(Math.min(line + scroll, held.size() - 1));
        }

        @Override
        public Component getMessage() {
            if (held.isEmpty()) return Component.empty();
            var level = Minecraft.getInstance().level;
            Component name = level != null && level.isLoaded(machine()) ? MimicLive.linkable(level, machine()) : null;
            return name == null ? Component.translatable("criticality.custom_annunciator.away") : name;
        }

        @Override
        public void onPress() {
            held.remove(machine());
            kept();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            if (held.isEmpty()) return;
            int x = getX(), y = getY();
            boolean over = isHoveredOrFocused();
            if (over) graphics.fill(x, y, x + width, y + height, 0xFF44504A);
            BlockPos at = machine();
            String place = at.getX() + ", " + at.getY() + ", " + at.getZ(), name = getMessage().getString();
            int room = width - font.width(place) - 24;
            if (font.width(name) > room) name = font.plainSubstrByWidth(name, room - font.width("...")) + "...";
            graphics.drawString(font, name, x + 3, y + 2, INK, false);
            graphics.drawString(font, place, x + width - 14 - font.width(place), y + 2, 0xFFB8BCB2, false);
            graphics.drawString(font, "x", x + width - 8, y + 2, over ? 0xFFFF6050 : 0xFFB8BCB2, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** Takes back the last change, and shows the board again. */
    private final class Undo extends AbstractButton {
        Undo(int x, int y) {
            super(x, y, CELL, CELL, Component.translatable("criticality.mimic.undo"));
            setTooltip(Tooltip.create(Component.translatable("criticality.mimic.undo.what", MimicKeys.UNDO.getTranslatedKeyMessage())));
        }

        @Override
        public void onPress() {
            onClose();
            PacketDistributor.sendToServer(new MimicPacket.Undo());
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int x0 = getX() + 1, y0 = getY() + 1, x1 = getX() + width - 1, y1 = getY() + height - 1;
            graphics.fill(x0, y0, x1, y1, isHoveredOrFocused() ? FRAME_LIGHT : FRAME);
            graphics.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, WELL);
            // An arrow that turns back to the left
            for (int i = 0; i < 6; i++) graphics.fill(x0 + 5 + i, y0 + 10 - i, x0 + 6 + i, y0 + 11 + i, INK);
            graphics.fill(x0 + 10, y0 + 9, x0 + 21, y0 + 12, INK);
            graphics.fill(x0 + 21, y0 + 10, x0 + 24, y0 + 20, INK);
            graphics.fill(x0 + 9, y0 + 19, x0 + 22, y0 + 22, INK);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** One thing to draw, or one colour. */
    private final class Choice extends AbstractButton {
        private final int value;
        private final boolean thing;

        Choice(int x, int y, int size, int value, boolean thing) {
            super(x, y, size, size, Component.translatable(!thing ? "color.minecraft." + DyeColor.byId(value).getName()
                    : value == 0 ? "criticality.mimic.trace" : value == MimicBoard.PenItem.MOVE ? "criticality.mimic.move" : value == MimicBoard.PenItem.EDIT ? "criticality.mimic.edit" : MimicBoard.Symbol.of(value - 1).key()));
            this.value = value;
            this.thing = thing;
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override
        public void onPress() {
            if (thing) mode = value;
            else colour = value;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int x0 = getX() + 1, y0 = getY() + 1, x1 = getX() + width - 1, y1 = getY() + height - 1;
            boolean chosen = value == (thing ? mode : colour);
            graphics.fill(x0, y0, x1, y1, chosen ? INK : isHoveredOrFocused() ? FRAME_LIGHT : FRAME);
            graphics.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, thing ? WELL : MimicBoardRenderer.colour(value));
            if (!thing) return;
            int ink = MimicBoardRenderer.colour(colour);
            if (value == 0) {
                graphics.fill(x0 + 4, y0 + 8, x0 + 16, y0 + 11, ink);
                graphics.fill(x0 + 13, y0 + 11, x0 + 16, y0 + 19, ink);
                graphics.fill(x0 + 13, y0 + 19, x1 - 4, y0 + 22, ink);
                return;
            }
            if (value == MimicBoard.PenItem.MOVE) {
                // Arrows four ways from the middle
                int x = getX() + width / 2, y = getY() + height / 2;
                graphics.fill(x - 9, y - 1, x + 9, y + 1, INK);
                graphics.fill(x - 1, y - 9, x + 1, y + 9, INK);
                for (int i = 0; i < 4; i++) {
                    graphics.fill(x - 11 + i, y - 1 - i, x - 10 + i, y + 1 + i, INK);
                    graphics.fill(x + 10 - i, y - 1 - i, x + 11 - i, y + 1 + i, INK);
                    graphics.fill(x - 1 - i, y - 11 + i, x + 1 + i, y - 10 + i, INK);
                    graphics.fill(x - 1 - i, y + 10 - i, x + 1 + i, y + 11 - i, INK);
                }
                return;
            }
            if (value == MimicBoard.PenItem.EDIT) {
                // A trace with a piece slid up out of it, and a step rubbed out
                graphics.fill(x0 + 3, y0 + 19, x0 + 9, y0 + 22, ink);
                graphics.fill(x0 + 7, y0 + 8, x0 + 10, y0 + 22, ink);
                graphics.fill(x0 + 7, y0 + 8, x0 + 22, y0 + 11, INK);
                graphics.fill(x0 + 19, y0 + 11, x0 + 22, y0 + 14, ink);
                graphics.fill(x0 + 19, y0 + 18, x0 + 22, y0 + 22, ink);
                graphics.fill(x0 + 19, y0 + 19, x1 - 3, y0 + 22, ink);
                return;
            }
            graphics.pose().pushPose();
            graphics.pose().translate(getX() + width / 2f, getY() + height / 2f, 1f);
            float scale = value - 1 == MimicBoard.Symbol.LABEL.ordinal() ? 3f : 12f / MimicBoard.Symbol.of(value - 1).half;
            graphics.pose().scale(scale, scale, 1f);
            MimicBoardRenderer.symbol(graphics.pose().last().pose(), graphics.bufferSource().getBuffer(RenderType.gui()), MimicBoard.Symbol.of(value - 1),
                    ink, LightTexture.FULL_BRIGHT);
            graphics.pose().popPose();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** Where the words of a label, or under a symbol, are written. */
    private static final class Words extends Screen {
        private final MimicBoard.Spot at;
        private final net.minecraft.core.Direction face;
        private final String old;
        private EditBox box;

        Words(MimicBoard.Spot at, net.minecraft.core.Direction face, String old) {
            super(Component.translatable("criticality.mimic.write"));
            this.at = at;
            this.face = face;
            this.old = old;
        }

        @Override
        protected void init() {
            int x = width / 2 - 100, y = height / 2 - 20;
            box = new EditBox(font, x, y, 200, 20, title);
            box.setMaxLength(MimicBoard.MAX_TEXT);
            box.setValue(old);
            addRenderableWidget(box);
            setInitialFocus(box);
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> done()).bounds(x, y + 28, 98, 20).build());
            addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(x + 102, y + 28, 98, 20).build());
        }

        private void done() {
            PacketDistributor.sendToServer(new MimicPacket.Label(at.pos(), face.get3DDataValue(), at.x(), at.y(), box.getValue().strip()));
            onClose();
        }

        @Override
        public boolean keyPressed(int key, int scan, int modifiers) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                done();
                return true;
            }
            return super.keyPressed(key, scan, modifiers);
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, height / 2 - 36, 0xFFFFFF);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
