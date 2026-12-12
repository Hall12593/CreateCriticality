package com.createnuclearindustrys;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

public class FrequencyScreen extends AbstractContainerScreen<FrequencyMenu> {

    FrequencyScreen(FrequencyMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = 160;
        inventoryLabelY = 66;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFFC6C6C6);
        for (Slot slot : menu.slots) {
            int x = leftPos + slot.x, y = topPos + slot.y;
            graphics.fill(x - 1, y - 1, x + 17, y + 17, 0xFF373737);
            graphics.fill(x, y, x + 16, y + 16, 0xFF8B8B8B);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        // A single channel is a Panel Relay's output
        String[] names = menu.channels == 1 ? new String[]{"out"} : new String[]{"up", "down", "hold"};
        int[] colors = menu.channels == 1 ? new int[]{0x8B1E1E} : new int[]{0x1E6B1E, 0x8B1E1E, 0x1E3C8B};
        for (int c = 0; c < menu.channels; c++) {
            Component label = Component.translatable("createnuclearindustrys.frequency." + names[c]);
            graphics.drawString(font, label, FrequencyMenu.slotX(c, menu.channels) + 8 - font.width(label) / 2, 17, colors[c], false);
        }
    }
}
