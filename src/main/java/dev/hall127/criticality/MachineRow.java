package dev.hall127.criticality;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** One line of a list of machines to tick: its name, how it is, and on hover where it stands and what it reads. */
abstract class MachineRow extends AbstractButton {

    static final int HIGH = 13;
    private static final int FRAME_LIGHT = 0xFFC8A040, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private CustomAnnunciator.Machine told;

    MachineRow(int x, int y, int width) {
        super(x, y, width, HIGH, Component.empty());
    }

    /** The machine scrolled to here. */
    protected abstract CustomAnnunciator.Machine machine();

    protected abstract boolean ticked();

    /** What to show in place of its lamp, or null. */
    protected String value() {
        return null;
    }

    /** Whether ticking it would untick the others. */
    protected boolean apart() {
        return false;
    }

    protected final void tell() {
        CustomAnnunciator.Machine m = machine();
        if (m == told) return;
        told = m;
        setMessage(CustomAnnunciator.shown(m.name(), false));
        MutableComponent more = CustomAnnunciator.shown(m.name(), false).withStyle(ChatFormatting.GOLD)
                .append(Component.literal("\n" + m.at().getX() + ", " + m.at().getY() + ", " + m.at().getZ()).withStyle(ChatFormatting.GRAY));
        if (m.status() <= MimicLive.LOST) more.append("\n").append(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.RED));
        for (int i = 0; i + 1 < m.lines().size(); i += 2)
            more.append("\n").append(Component.translatable(m.lines().get(i)).append(": ").withStyle(ChatFormatting.GRAY)).append(Component.literal(m.lines().get(i + 1)).withStyle(ChatFormatting.WHITE));
        setTooltip(Tooltip.create(more));
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        tell();
        Font font = Minecraft.getInstance().font;
        CustomAnnunciator.Machine m = machine();
        int x = getX(), y = getY();
        if (isHoveredOrFocused()) graphics.fill(x, y, x + width, y + height, 0xFF44504A);
        graphics.fill(x + 2, y + 2, x + 11, y + 11, apart() ? 0xFF6E6244 : FRAME_LIGHT);
        graphics.fill(x + 3, y + 3, x + 10, y + 10, WELL);
        if (ticked()) graphics.fill(x + 4, y + 4, x + 9, y + 9, 0xFF62E05A);
        String value = value();
        int wide = value == null ? 0 : font.width(value) + 4;
        if (value != null) graphics.drawString(font, value, x + width - wide, y + 3, 0xFF9FE08A, false);
        else {
            // Coasting, running or closed, stopped or open, out of reach
            graphics.fill(x + width - 7, y + 4, x + width - 2, y + 9, m.status() >= MimicLive.LOW ? 0xFFF0B429 : m.status() >= MimicLive.ON ? 0xFF62E05A : m.status() == MimicLive.OFF ? 0xFF8A8F8C : 0xFFE03020);
            wide = 9;
        }
        String name = getMessage().getString();
        int room = width - 16 - wide;
        if (font.width(name) > room) name = font.plainSubstrByWidth(name, room - font.width("...")) + "...";
        graphics.drawString(font, name, x + 14, y + 3, m.name().indexOf('\t') < 0 ? INK : 0xFFB8BCB2, false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
