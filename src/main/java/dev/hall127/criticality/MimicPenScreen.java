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
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Where a player chooses what the Trace Pen draws and in which colour. */
public class MimicPenScreen extends Screen {

    private static final int WIDTH = 200, HEIGHT = 168, CELL = 32, SWATCH = 20;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private final InteractionHand hand;
    private int mode, colour;

    private MimicPenScreen(InteractionHand hand, int mode, int colour) {
        super(Component.translatable("criticality.mimic.choose"));
        this.hand = hand;
        this.mode = mode;
        this.colour = colour;
    }

    static void open(InteractionHand hand, int mode, int colour) {
        Minecraft.getInstance().setScreen(new MimicPenScreen(hand, mode, colour));
    }

    static void write(MimicBoard.Spot at, String old) {
        Minecraft.getInstance().setScreen(new Words(at, old));
    }

    @Override
    protected void init() {
        int left = (width - WIDTH) / 2, top = (height - HEIGHT) / 2;
        // The trace first, then every symbol, then moving
        for (int i = 0; i <= MimicBoard.PenItem.MOVE; i++)
            addRenderableWidget(new Choice(left + 4 + i % 6 * CELL, top + 18 + i / 6 * CELL, CELL, i, true));
        for (int i = 0; i < 16; i++)
            addRenderableWidget(new Choice(left + 20 + i % 8 * SWATCH, top + 122 + i / 8 * SWATCH, SWATCH, i, false));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = (width - WIDTH) / 2, top = (height - HEIGHT) / 2;
        graphics.fill(left - 2, top - 2, left + WIDTH + 2, top + HEIGHT + 2, FRAME);
        graphics.fill(left - 1, top - 1, left + WIDTH + 1, top + HEIGHT + 1, FRAME_LIGHT);
        graphics.fill(left, top, left + WIDTH, top + HEIGHT, PLATE);
        graphics.drawCenteredString(font, title, width / 2, top + 5, INK);
    }

    @Override
    public void removed() {
        PacketDistributor.sendToServer(new MimicPacket.Pen(hand == InteractionHand.OFF_HAND, mode, colour));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** One thing to draw, or one colour. */
    private final class Choice extends AbstractButton {
        private final int value;
        private final boolean thing;

        Choice(int x, int y, int size, int value, boolean thing) {
            super(x, y, size, size, Component.translatable(!thing ? "color.minecraft." + DyeColor.byId(value).getName()
                    : value == 0 ? "criticality.mimic.trace" : value == MimicBoard.PenItem.MOVE ? "criticality.mimic.move" : MimicBoard.Symbol.of(value - 1).key()));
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
        private final String old;
        private EditBox box;

        Words(MimicBoard.Spot at, String old) {
            super(Component.translatable("criticality.mimic.write"));
            this.at = at;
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
            PacketDistributor.sendToServer(new MimicPacket.Label(at.pos(), at.x(), at.y(), box.getValue().strip()));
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
