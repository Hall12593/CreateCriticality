package com.createnuclearindustrys;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/** The alarm's settings: what it watches, what it plays, a test and a silence button, and its frequency. */
public class AlarmScreen extends AbstractContainerScreen<ReactorAlarm.AlarmMenu> {

    AlarmScreen(ReactorAlarm.AlarmMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = 200;
        inventoryLabelY = 107;
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos, y = topPos;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> press(ReactorAlarm.AlarmMenu.PREV_TRIGGER)).bounds(x + 8, y + 18, 14, 14).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> press(ReactorAlarm.AlarmMenu.NEXT_TRIGGER)).bounds(x + 154, y + 18, 14, 14).build());
        addRenderableWidget(Button.builder(Component.literal("<"), b -> press(ReactorAlarm.AlarmMenu.PREV_TONE)).bounds(x + 8, y + 40, 14, 14).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> press(ReactorAlarm.AlarmMenu.NEXT_TONE)).bounds(x + 154, y + 40, 14, 14).build());
        addRenderableWidget(Button.builder(Component.translatable("createnuclearindustrys.alarm.test"), b -> press(ReactorAlarm.AlarmMenu.TEST))
                .bounds(x + 8, y + 60, 78, 16).build());
        addRenderableWidget(Button.builder(Component.translatable("createnuclearindustrys.alarm.silence"), b -> press(ReactorAlarm.AlarmMenu.SILENCE))
                .bounds(x + 90, y + 60, 78, 16).build());
    }

    private void press(int id) {
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFFC6C6C6);
        graphics.fill(leftPos + 24, topPos + 18, leftPos + 152, topPos + 32, 0xFF373737);
        graphics.fill(leftPos + 24, topPos + 40, leftPos + 152, topPos + 54, 0xFF373737);
        for (Slot slot : menu.slots) {
            int sx = leftPos + slot.x, sy = topPos + slot.y;
            graphics.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFF373737);
            graphics.fill(sx, sy, sx + 16, sy + 16, 0xFF8B8B8B);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        ReactorAlarm.Trigger trigger = menu.linked() ? menu.trigger() : ReactorAlarm.Trigger.REDSTONE;
        Component t = Component.translatable(trigger.key());
        Component s = Component.translatable(menu.tone().key());
        graphics.drawString(font, t, 88 - font.width(t) / 2, 21, 0xFFFFFF, false);
        graphics.drawString(font, s, 88 - font.width(s) / 2, 43, 0xFFFFFF, false);
        Component state = Component.translatable(menu.active() ? "createnuclearindustrys.alarm.sounding" : "createnuclearindustrys.alarm.quiet");
        graphics.drawString(font, state, 8, 84, menu.active() ? 0xB02020 : 0x1E6B1E, false);
        Component link = Component.translatable(menu.linked() ? "createnuclearindustrys.alarm.screen_linked" : "createnuclearindustrys.alarm.screen_unlinked");
        graphics.drawString(font, link, 8, 95, 0x404040, false);
        Component freq = Component.translatable("createnuclearindustrys.alarm.frequency");
        graphics.drawString(font, freq, 151 - font.width(freq) / 2, 74, 0x404040, false);
    }
}
