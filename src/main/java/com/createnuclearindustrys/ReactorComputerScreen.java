package com.createnuclearindustrys;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;

/**
 * Reactor computer settings: whether it drives its rods, and the automatic SCRAM with what
 * trips it. The settings live in the controller; the mode is chosen on the controller panel.
 */
public class ReactorComputerScreen extends AbstractContainerScreen<ReactorMenu> {

    private static final int PAD = 8, ROW = 16;
    private static final int BG = 0xF0101216, FRAME = 0xFF3A3F48, TEXT = 0xFFE6E6E6, DIM = 0xFF8C929C, RED = 0xFFFF5555;
    private static final int ON = 0xFF2E9E5B, OFF = 0xFF3A3F48, BUTTON = 0xFF2A2D33, HOVER = 0xFF454A55;

    /** A clickable box and the action it sends. */
    record Button(int x, int y, int w, int h, int action) {
        boolean over(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }
    }

    private final List<Button> buttons = new ArrayList<>();

    ReactorComputerScreen(ReactorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 236;
    }

    @Override
    protected void init() {
        // Tall enough for every row and the hint however many lines it wraps to in this language
        int hint = font.split(Component.translatable("createnuclearindustrys.computer.hint"), imageWidth - PAD * 2).size();
        imageHeight = PAD + 16 + ROW * 10 + 4 + 2 + hint * font.lineHeight + PAD;
        super.init();
    }

    private ReactorControllerBlockEntity reactor() {
        return minecraft != null && minecraft.level != null
                && minecraft.level.getBlockEntity(menu.pos) instanceof ReactorControllerBlockEntity be ? be : null;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, PAD, PAD, TEXT, false);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos - 1, topPos - 1, leftPos + imageWidth + 1, topPos + imageHeight + 1, FRAME);
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, BG);
        buttons.clear();
        ReactorControllerBlockEntity be = reactor();
        if (be == null || !be.formed()) {
            graphics.drawWordWrap(font, Component.translatable("createnuclearindustrys.computer.no_reactor"),
                    leftPos + PAD, topPos + PAD + 16, imageWidth - PAD * 2, RED);
            return;
        }
        int x = leftPos + PAD, y = topPos + PAD + 16;

        graphics.drawString(font, Component.translatable("createnuclearindustrys.computer.mode",
                Component.translatable("createnuclearindustrys.mode." + be.mode)), x, y, DIM, false);
        y += ROW;
        if (be.scram.isEmpty()) {
            graphics.drawString(font, Component.translatable(be.autoScram
                    ? "createnuclearindustrys.computer.armed" : "createnuclearindustrys.computer.disarmed"),
                    x, y, be.autoScram ? DIM : 0xFFFFAA00, false);
        } else {
            graphics.drawString(font, Component.translatable("createnuclearindustrys.computer.tripped",
                    Component.translatable("createnuclearindustrys.scram." + be.scram)), x, y, RED, false);
            String reset = Component.translatable("createnuclearindustrys.computer.reset").getString();
            int w = font.width(reset) + 10;
            button(graphics, font, leftPos + imageWidth - PAD - w, y - 3, w, 14, 30, reset, 0xFF8A2020, mouseX, mouseY);
        }
        y += ROW + 4;

        y = toggle(graphics, x, y, 10, be.autoControl, "auto_control", mouseX, mouseY);
        // The steam the auto rods steer for in Running, or OFF to hold the power where it is
        limit(graphics, y, 22, be.powerTarget > 0 ? be.powerTarget + " mB" : Component.translatable(
                "createnuclearindustrys.computer.target_off").getString(), mouseX, mouseY);
        graphics.drawString(font, Component.translatable("createnuclearindustrys.computer.power_target"), x + 14, y + 2,
                be.powerTarget > 0 ? TEXT : DIM, false);
        y += ROW;
        // How close it must come: one percent of the target, down to 10 mB/t for the tightest plants
        limit(graphics, y, 24, be.targetBand > 0 ? "\u00b1" + be.targetBand + " mB" : Component.translatable(
                "createnuclearindustrys.computer.band_auto").getString(), mouseX, mouseY);
        graphics.drawString(font, Component.translatable("createnuclearindustrys.computer.target_band"), x + 26, y + 2,
                be.powerTarget > 0 ? TEXT : DIM, false);
        y += ROW;
        y = toggle(graphics, x, y, 11, be.autoScram, "auto_scram", mouseX, mouseY);
        int sub = x + 12;
        y = toggle(graphics, sub, y, 12, be.tripPrompt, "trip_prompt", mouseX, mouseY);
        limit(graphics, y, 14, be.fuelLimit + "°C", mouseX, mouseY);
        y = toggle(graphics, sub, y, 13, be.tripFuel, "trip_fuel", mouseX, mouseY);
        limit(graphics, y, 17, be.waterLimit + "%", mouseX, mouseY);
        y = toggle(graphics, sub, y, 16, be.tripWater, "trip_water", mouseX, mouseY);
        limit(graphics, y, 20, be.pressureLimit + "%", mouseX, mouseY);
        y = toggle(graphics, sub, y, 19, be.tripPressure, "trip_pressure", mouseX, mouseY);
        graphics.drawWordWrap(font, Component.translatable("createnuclearindustrys.computer.hint"), x, y + 2,
                imageWidth - PAD * 2, DIM);
    }

    private int toggle(GuiGraphics graphics, int x, int y, int action, boolean on, String key, int mouseX, int mouseY) {
        Button b = new Button(x, y, imageWidth - PAD - (x - leftPos) - 74, 12, action);
        buttons.add(b);
        graphics.fill(x, y + 1, x + 10, y + 11, b.over(mouseX, mouseY) ? HOVER : OFF);
        if (on) graphics.fill(x + 2, y + 3, x + 8, y + 9, ON);
        graphics.drawString(font, Component.translatable("createnuclearindustrys.computer." + key), x + 14, y + 2,
                on ? TEXT : DIM, false);
        return y + ROW;
    }

    /** A value with a minus button before it (action) and a plus button after it (action + 1). */
    private void limit(GuiGraphics graphics, int y, int action, String value, int mouseX, int mouseY) {
        int right = leftPos + imageWidth - PAD;
        button(graphics, font, right - 12, y, 12, 12, action + 1, "+", BUTTON, mouseX, mouseY);
        button(graphics, font, right - 70, y, 12, 12, action, "-", BUTTON, mouseX, mouseY);
        graphics.drawCenteredString(font, value, right - 35, y + 2, TEXT);
    }

    private void button(GuiGraphics graphics, Font font, int x, int y, int w, int h, int action, String label,
                        int color, int mouseX, int mouseY) {
        Button b = new Button(x, y, w, h, action);
        buttons.add(b);
        graphics.fill(x, y, x + w, y + h, b.over(mouseX, mouseY) ? HOVER : color);
        graphics.drawCenteredString(font, label, x + w / 2, y + (h - 8) / 2, TEXT);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && minecraft != null && minecraft.gameMode != null)
            for (Button b : buttons)
                if (b.over(mouseX, mouseY)) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, ReactorMenu.ACTIONS + b.action());
                    minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
                    return true;
                }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
