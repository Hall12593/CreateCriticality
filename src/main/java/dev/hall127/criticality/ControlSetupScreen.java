package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Names one control on a panel, and ticks everything it works. */
public class ControlSetupScreen extends Screen {

    private static final int WIDTH = 220, HEIGHT = 204, ROWS = 9, LIST = 40;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private final ControlSetupPacket.Open from;
    private final List<BlockPos> links;
    /** What can be ticked, what it works already first. */
    private final List<CustomAnnunciator.Machine> machines;
    private String name;
    private int scroll;

    private ControlSetupScreen(ControlSetupPacket.Open from, Component title) {
        super(title);
        this.from = from;
        name = from.name();
        links = new ArrayList<>(from.links());
        machines = new ArrayList<>(from.machines());
        machines.sort(java.util.Comparator.comparing(m -> !links.contains(m.at())));
    }

    static void open(ControlSetupPacket.Open from) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(PanelControls.panel(mc.level, from.pos()) instanceof PanelControls.PanelBlockEntity panel) || panel.slots[from.slot()] == null) return;
        mc.setScreen(new ControlSetupScreen(from, Component.translatable(panel.slots[from.slot()].kind.item().getDescriptionId())));
    }

    private int x0() {
        return (width - WIDTH) / 2;
    }

    private int y0() {
        return (height - HEIGHT) / 2;
    }

    @Override
    protected void init() {
        int x = x0() + 8, y = y0();
        EditBox box = addRenderableWidget(new EditBox(font, x + 34, y + 19, WIDTH - 51, 16, Component.translatable("criticality.control.name")));
        box.setMaxLength(ControlSetupPacket.MAX);
        box.setValue(name);
        box.setResponder(s -> name = s);
        for (int i = 0; i < Math.min(ROWS, machines.size()); i++) addRenderableWidget(new Row(x, y + LIST + 1 + i * MachineRow.HIGH, i));
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> done()).bounds(x, y + HEIGHT - 24, 100, 18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(x + WIDTH - 116, y + HEIGHT - 24, 100, 18).build());
        setInitialFocus(box);
    }

    private void done() {
        PacketDistributor.sendToServer(new ControlSetupPacket.Set(from.pos(), from.slot(), name.trim(), links));
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (getFocused() instanceof EditBox && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            done();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        scroll = Mth.clamp(scroll - (int) Math.signum(dy), 0, Math.max(0, machines.size() - ROWS));
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int x = x0(), y = y0(), tall = ROWS * MachineRow.HIGH;
        graphics.fill(x - 2, y - 2, x + WIDTH + 2, y + HEIGHT + 2, FRAME);
        graphics.fill(x - 1, y - 1, x + WIDTH + 1, y + HEIGHT + 1, FRAME_LIGHT);
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PLATE);
        graphics.drawCenteredString(font, title, width / 2, y + 6, INK);
        graphics.drawString(font, Component.translatable("criticality.control.name"), x + 8, y + 23, INK, false);
        graphics.fill(x + 7, y + LIST, x + WIDTH - 7, y + LIST + 2 + tall, WELL);
        if (machines.isEmpty()) graphics.drawWordWrap(font, Component.translatable("criticality.control.no_machines"), x + 12, y + LIST + 5, WIDTH - 24, INK);
        if (machines.size() > ROWS) {
            int bar = Math.max(8, tall * ROWS / machines.size()), at = y + LIST + 1 + (tall - bar) * scroll / (machines.size() - ROWS);
            graphics.fill(x + WIDTH - 11, at, x + WIDTH - 8, at + bar, FRAME_LIGHT);
        }
        Component below = links.size() >= PanelControls.MOST ? Component.translatable("criticality.control.full", PanelControls.MOST)
                : links.size() > 1 ? Component.translatable("criticality.control.item_linked", links.size()) : Component.translatable("criticality.control.list");
        graphics.drawString(font, below, x + 8, y + LIST + tall + 7, INK, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private final class Row extends MachineRow {
        private final int line;

        Row(int x, int y, int line) {
            super(x, y, WIDTH - 20);
            this.line = line;
            tell();
        }

        @Override
        protected CustomAnnunciator.Machine machine() {
            return machines.get(Math.min(line + scroll, machines.size() - 1));
        }

        @Override
        protected boolean ticked() {
            return links.contains(machine().at());
        }

        @Override
        public void onPress() {
            BlockPos at = machine().at();
            if (!links.remove(at) && links.size() < PanelControls.MOST) links.add(at);
        }
    }
}
