package dev.hall127.criticality;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Sets up the reading of a Chart Recorder or of one drum: its name, limits and scale on the left, the machine on the right. */
public class RecorderScreen extends Screen {

    private static final int WIDTH = 312, HEIGHT = 196, LEFT = 140, RIGHT = 148, ROWS = 10, LIST = 34;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private final CustomAnnunciatorPacket.Open from;
    private final Recorder.Channel channel;
    private final List<CustomAnnunciator.Machine> machines;
    private final boolean chart;
    /** Low and high limit, start and end of the scale, as typed. */
    private final String[] typed;
    private int speed, scroll;

    private RecorderScreen(CustomAnnunciatorPacket.Open from, Component title, boolean chart) {
        super(title);
        this.from = from;
        this.chart = chart;
        channel = Recorder.Channel.settings(from.window());
        speed = Mth.clamp(from.window().getByte("Speed"), 0, Recorder.EVERY.length - 1);
        typed = new String[]{typed(channel.low), typed(channel.high), typed(channel.from), typed(channel.to)};
        machines = new ArrayList<>(from.machines());
        machines.sort(java.util.Comparator.comparing(m -> !m.at().equals(channel.link)));
    }

    private static String typed(float n) {
        return Float.isNaN(n) ? "" : CustomAnnunciator.figure(n);
    }

    static void open(CustomAnnunciatorPacket.Open from, Recorder.PanelBlockEntity panel) {
        Component name = panel.getBlockState().getBlock().getName();
        Minecraft.getInstance().setScreen(new RecorderScreen(from, panel.drums() ? Component.translatable("criticality.recorder.drum", name, from.index() + 1) : name, !panel.drums()));
    }

    private int x0() {
        return (width - WIDTH) / 2;
    }

    private int y0() {
        return (height - HEIGHT) / 2;
    }

    @Override
    protected void init() {
        int x = x0() + 8, y = y0(), r = x0() + WIDTH - 8 - RIGHT, by = y + HEIGHT - 24;
        EditBox name = addRenderableWidget(new EditBox(font, x, y + 20, LEFT, 16, Component.translatable("criticality.recorder.name")));
        name.setMaxLength(Recorder.MAX_NAME);
        name.setValue(channel.name);
        name.setHint(Component.translatable("criticality.recorder.name").withStyle(ChatFormatting.DARK_GRAY));
        name.setResponder(s -> channel.name = s);
        List<String> meters = meters();
        if (!meters.contains(channel.meter) && !meters.isEmpty()) channel.meter = meters.getFirst();
        addRenderableWidget(Button.builder(meters.isEmpty() ? Component.translatable("criticality.custom_annunciator.no_meter") : Component.translatable(channel.meter), b -> {
            channel.meter = meters.get(Math.floorMod(meters.indexOf(channel.meter) + (hasShiftDown() ? -1 : 1), meters.size()));
            again();
        }).tooltip(Tooltip.create(Component.translatable("criticality.recorder.meter.what"))).bounds(x, y + 40, LEFT, 20).build()).active = meters.size() > 1;
        for (int i = 0; i < 4; i++) number(x + (i % 2) * 72, y + 76 + (i / 2) * 32, i);
        if (chart) addRenderableWidget(Button.builder(Component.translatable("criticality.recorder.speed." + speed), b -> {
            speed = (speed + 1) % Recorder.EVERY.length;
            b.setMessage(Component.translatable("criticality.recorder.speed." + speed));
        }).tooltip(Tooltip.create(Component.translatable("criticality.recorder.speed.what"))).bounds(x, y + 130, LEFT, 20).build());
        scroll = Mth.clamp(scroll, 0, Math.max(0, machines.size() - ROWS));
        for (int i = 0; i < Math.min(ROWS, machines.size()); i++) addRenderableWidget(new Row(r, y + LIST + i * MachineRow.HIGH, i));
        addRenderableWidget(Button.builder(Component.translatable("criticality.custom_annunciator.clear"), b -> {
            PacketDistributor.sendToServer(new CustomAnnunciatorPacket.Set(from.pos(), from.index(), new CompoundTag()));
            onClose();
        }).tooltip(Tooltip.create(Component.translatable("criticality.recorder.clear.what"))).bounds(x, by, 70, 18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> done()).bounds(r, by, 72, 18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(r + 76, by, 72, 18).build());
    }

    private void number(int x, int y, int i) {
        String key = "criticality.recorder." + new String[]{"low", "high", "from", "to"}[i];
        EditBox box = addRenderableWidget(new EditBox(font, x, y, 68, 16, Component.translatable(key)));
        box.setMaxLength(9);
        box.setFilter(s -> s.matches("-?\\d*\\.?\\d*"));
        box.setValue(typed[i]);
        box.setHint(Component.translatable(i < 2 ? "criticality.recorder.none" : "criticality.recorder.auto").withStyle(ChatFormatting.DARK_GRAY));
        box.setResponder(s -> typed[i] = s);
        box.setTooltip(Tooltip.create(Component.translatable(key + ".what")));
    }

    /** Lays the screen out again, keeping the place of the keyboard. */
    private void again() {
        int at = getFocused() == null ? -1 : children().indexOf(getFocused());
        rebuildWidgets();
        if (at >= 0 && at < children().size()) setFocused(children().get(at));
    }

    /** The readings with a number in them that the ticked machine has. */
    private List<String> meters() {
        List<String> found = new ArrayList<>();
        for (CustomAnnunciator.Machine m : machines)
            if (m.at().equals(channel.link)) for (int i = 0; i + 1 < m.lines().size(); i += 2)
                if (!Float.isNaN(CustomAnnunciator.number(m.lines().get(i + 1)))) found.add(m.lines().get(i));
        // Out of reach now, or showing a word for the moment, it keeps the one it had
        if (channel.link != null && channel.link.equals(had()) && !channel.meter.isEmpty() && !found.contains(channel.meter)) found.add(channel.meter);
        return found;
    }

    private net.minecraft.core.BlockPos had() {
        return from.window().contains("Link") ? net.minecraft.core.BlockPos.of(from.window().getLong("Link")) : null;
    }

    private void done() {
        float[] n = new float[4];
        for (int i = 0; i < 4; i++)
            try {
                n[i] = Float.parseFloat(typed[i]);
            } catch (NumberFormatException blank) {
                n[i] = Float.NaN;
            }
        channel.low = n[0];
        channel.high = n[1];
        channel.from = n[2];
        channel.to = n[3];
        CompoundTag tag = channel.save(false);
        tag.putByte("Speed", (byte) speed);
        PacketDistributor.sendToServer(new CustomAnnunciatorPacket.Set(from.pos(), from.index(), tag));
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && getFocused() instanceof EditBox) {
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
        int x = x0(), y = y0(), r = x + WIDTH - 8 - RIGHT, tall = ROWS * MachineRow.HIGH;
        graphics.fill(x - 2, y - 2, x + WIDTH + 2, y + HEIGHT + 2, FRAME);
        graphics.fill(x - 1, y - 1, x + WIDTH + 1, y + HEIGHT + 1, FRAME_LIGHT);
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PLATE);
        graphics.drawCenteredString(font, title, width / 2, y + 6, INK);
        graphics.drawString(font, Component.translatable("criticality.recorder.limits"), x + 8, y + 65, INK, false);
        graphics.drawString(font, Component.translatable("criticality.recorder.scale"), x + 8, y + 97, INK, false);
        graphics.drawString(font, Component.translatable("criticality.recorder.machine"), r, y + LIST - 12, INK, false);
        graphics.fill(r - 1, y + LIST - 1, r + RIGHT + 1, y + LIST + tall + 1, WELL);
        if (machines.isEmpty()) graphics.drawWordWrap(font, Component.translatable("criticality.custom_annunciator.no_machines"), r + 4, y + LIST + 4, RIGHT - 8, INK);
        if (machines.size() > ROWS) {
            int bar = Math.max(8, tall * ROWS / machines.size()), at = y + LIST + (tall - bar) * scroll / (machines.size() - ROWS);
            graphics.fill(r + RIGHT - 3, at, r + RIGHT, at + bar, FRAME_LIGHT);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** One machine of the list: ticking it unticks the one before. */
    private final class Row extends MachineRow {
        private final int line;

        Row(int x, int y, int line) {
            super(x, y, RIGHT - 4);
            this.line = line;
            tell();
        }

        @Override
        protected CustomAnnunciator.Machine machine() {
            return machines.get(Math.min(line + scroll, machines.size() - 1));
        }

        @Override
        protected boolean ticked() {
            return machine().at().equals(channel.link);
        }

        @Override
        protected String value() {
            return ticked() ? machine().value(channel.meter) : null;
        }

        @Override
        public void onPress() {
            channel.link = ticked() ? null : machine().at();
            again();
        }
    }
}
