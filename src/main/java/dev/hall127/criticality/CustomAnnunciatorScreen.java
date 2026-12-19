package dev.hall127.criticality;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Sets up one window of a Custom Annunciator: its words, colour and tone on the left, what lights it on the right. */
public class CustomAnnunciatorScreen extends Screen {

    private static final int WIDTH = 312, HEIGHT = 220, LEFT = 140, RIGHT = 148, ROW = 13;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private final CustomAnnunciatorPacket.Open from;
    private final CustomAnnunciator.Window window;
    private final List<CustomAnnunciator.Machine> machines;
    private EditBox top, bottom, limit;
    private String limitText;
    private int scroll;
    private SimpleSoundInstance heard;

    private CustomAnnunciatorScreen(CustomAnnunciatorPacket.Open from) {
        super(Component.translatable("criticality.custom_annunciator.title"));
        this.from = from;
        window = CustomAnnunciator.Window.load(from.window());
        limitText = CustomAnnunciator.figure(window.limit);
        // What it watches already comes first
        machines = new ArrayList<>(from.machines());
        machines.sort(java.util.Comparator.comparing(m -> !window.links.contains(m.at())));
    }

    static void open(CustomAnnunciatorPacket.Open from) {
        Minecraft.getInstance().setScreen(new CustomAnnunciatorScreen(from));
    }

    private int x0() {
        return (width - WIDTH) / 2;
    }

    private int y0() {
        return (height - HEIGHT) / 2;
    }

    private int listTop() {
        return y0() + (window.when == CustomAnnunciator.When.REDSTONE ? 42 : window.when.reads() ? 86 : 64);
    }

    private int rows() {
        return window.when == CustomAnnunciator.When.REDSTONE ? 0 : (y0() + 192 - listTop()) / ROW;
    }

    @Override
    protected void init() {
        int x = x0() + 8, y = y0(), r = x0() + WIDTH - 8 - RIGHT;
        top = words(x, y + 56, window.top, "criticality.custom_annunciator.top");
        bottom = words(x, y + 76, window.bottom, "criticality.custom_annunciator.bottom");
        for (int i = 0; i < CustomAnnunciator.COLOURS_COUNT; i++) addRenderableWidget(new Swatch(x + i * 28, y + 98, i));
        button(x, y + 120, LEFT, Component.translatable("criticality.custom_annunciator." + (window.status ? "status" : "alarm")),
                "criticality.custom_annunciator." + (window.status ? "status" : "alarm") + ".what", () -> window.status = !window.status);
        if (!window.status) button(x, y + 142, LEFT, Component.translatable("criticality.custom_annunciator.tone", tone()), "criticality.custom_annunciator.tone.what", () -> {
            window.tone = (window.tone + (hasShiftDown() ? CustomAnnunciator.TONES : 1)) % (CustomAnnunciator.TONES + 1);
            hear();
        });
        button(r, y + 18, RIGHT, Component.translatable(window.when.key()), window.when.key() + ".what", () -> {
            window.when = CustomAnnunciator.When.of(window.when.ordinal() + (hasShiftDown() ? -1 : 1));
            scroll = 0;
        });
        if (window.when != CustomAnnunciator.When.REDSTONE) {
            button(r, y + 40, RIGHT, Component.translatable(window.all ? "criticality.custom_annunciator.all" : "criticality.custom_annunciator.any"), "criticality.custom_annunciator.any.what", () -> window.all = !window.all);
            if (window.when.reads()) {
                List<String> choices = meters();
                if (!choices.contains(window.meter) && !choices.isEmpty()) window.meter = choices.getFirst();
                Button meter = button(r, y + 62, 94, choices.isEmpty() ? Component.translatable("criticality.custom_annunciator.no_meter") : Component.translatable(window.meter),
                        "criticality.custom_annunciator.meter.what", () -> window.meter = choices.get(Math.floorMod(choices.indexOf(window.meter) + (hasShiftDown() ? -1 : 1), choices.size())));
                meter.active = choices.size() > 1;
                limit = new EditBox(font, r + 98, y + 62, RIGHT - 98, 20, Component.translatable("criticality.custom_annunciator.limit"));
                limit.setMaxLength(9);
                limit.setFilter(s -> s.matches("-?\\d*\\.?\\d*"));
                limit.setValue(limitText);
                limit.setResponder(s -> limitText = s);
                limit.setTooltip(Tooltip.create(Component.translatable("criticality.custom_annunciator.limit.what")));
                addRenderableWidget(limit);
            }
            scroll = Mth.clamp(scroll, 0, Math.max(0, machines.size() - rows()));
            for (int i = 0; i < Math.min(rows(), machines.size()); i++) addRenderableWidget(new Row(r, listTop() + i * ROW, i));
        }
        int by = y + HEIGHT - 24;
        addRenderableWidget(Button.builder(Component.translatable("criticality.custom_annunciator.clear"), b -> {
            PacketDistributor.sendToServer(new CustomAnnunciatorPacket.Set(from.pos(), from.index(), new CustomAnnunciator.Window().save()));
            onClose();
        }).tooltip(Tooltip.create(Component.translatable("criticality.custom_annunciator.clear.what"))).bounds(x, by, 70, 18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> done()).bounds(r, by, 72, 18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(r + 76, by, 72, 18).build());
    }

    private EditBox words(int x, int y, String value, String hint) {
        EditBox box = new EditBox(font, x, y, LEFT, 16, Component.translatable(hint));
        box.setMaxLength(CustomAnnunciator.MAX_TEXT);
        box.setValue(value);
        box.setHint(Component.translatable(hint).withStyle(ChatFormatting.DARK_GRAY));
        box.setResponder(s -> {
            window.top = top == null ? window.top : top.getValue();
            window.bottom = bottom == null ? window.bottom : bottom.getValue();
        });
        return addRenderableWidget(box);
    }

    /** A button that changes something, then lays the screen out again. */
    private Button button(int x, int y, int w, Component text, String what, Runnable press) {
        return addRenderableWidget(Button.builder(text, b -> {
            press.run();
            again();
        }).tooltip(Tooltip.create(Component.translatable(what))).bounds(x, y, w, 20).build());
    }

    /** Lays the screen out again, keeping the place of the keyboard. */
    private void again() {
        int at = getFocused() == null ? -1 : children().indexOf(getFocused());
        rebuildWidgets();
        if (at >= 0 && at < children().size()) setFocused(children().get(at));
    }

    private Component tone() {
        return Component.translatable("criticality.custom_annunciator.tone." + window.tone);
    }

    private void hear() {
        var sounds = Minecraft.getInstance().getSoundManager();
        if (heard != null) sounds.stop(heard);
        heard = window.tone < CustomAnnunciator.TONES ? SimpleSoundInstance.forUI(Criticality.ANNUNCIATOR_SOUNDS.get(window.tone).get(), 1f, 0.5f) : null;
        if (heard != null) sounds.play(heard);
    }

    /** The readings with a number in them that the chosen machines have. */
    private List<String> meters() {
        List<String> found = new ArrayList<>();
        for (CustomAnnunciator.Machine m : machines) {
            if (!window.links.contains(m.at())) continue;
            for (int i = 0; i + 1 < m.lines().size(); i += 2)
                if (!Float.isNaN(CustomAnnunciator.number(m.lines().get(i + 1))) && !found.contains(m.lines().get(i))) found.add(m.lines().get(i));
        }
        // Out of reach now, it keeps the one it had
        if (found.isEmpty() && !window.meter.isEmpty()) found.add(window.meter);
        return found;
    }

    private void done() {
        try {
            window.limit = Float.parseFloat(limitText);
        } catch (NumberFormatException unfinished) {
            window.limit = 0;
        }
        PacketDistributor.sendToServer(new CustomAnnunciatorPacket.Set(from.pos(), from.index(), window.save()));
        onClose();
    }

    @Override
    public void removed() {
        if (heard != null) Minecraft.getInstance().getSoundManager().stop(heard);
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
        int next = Mth.clamp(scroll - (int) Math.signum(dy), 0, Math.max(0, machines.size() - rows()));
        if (next != scroll && mouseX >= x0() + WIDTH - 8 - RIGHT) {
            scroll = next;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, dx, dy);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int x = x0(), y = y0(), r = x + WIDTH - 8 - RIGHT;
        graphics.fill(x - 2, y - 2, x + WIDTH + 2, y + HEIGHT + 2, FRAME);
        graphics.fill(x - 1, y - 1, x + WIDTH + 1, y + HEIGHT + 1, FRAME_LIGHT);
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PLATE);
        graphics.drawCenteredString(font, title, width / 2, y + 5, INK);
        // The window as it will look, lit
        graphics.fill(x + 8, y + 18, x + 8 + LEFT, y + 52, 0xFF16181A);
        graphics.fill(x + 10, y + 20, x + 6 + LEFT, y + 50, CustomAnnunciator.COLOURS[window.colour]);
        boolean both = !window.top.isEmpty() && !window.bottom.isEmpty();
        engrave(graphics, window.top, x + 8 + LEFT / 2, y + (both ? 25 : 31));
        engrave(graphics, window.bottom, x + 8 + LEFT / 2, y + (both ? 37 : 31));
        if (window.when == CustomAnnunciator.When.REDSTONE) return;
        graphics.fill(r - 1, listTop() - 1, r + RIGHT + 1, listTop() + rows() * ROW + 1, WELL);
        if (machines.isEmpty()) graphics.drawWordWrap(font, Component.translatable("criticality.custom_annunciator.no_machines"), r + 4, listTop() + 4, RIGHT - 8, INK);
        if (machines.size() > rows()) {
            int tall = rows() * ROW, bar = Math.max(8, tall * rows() / machines.size()), at = listTop() + (tall - bar) * scroll / (machines.size() - rows());
            graphics.fill(r + RIGHT - 3, at, r + RIGHT, at + bar, FRAME_LIGHT);
        }
    }

    private void engrave(GuiGraphics graphics, String s, int cx, int y) {
        graphics.drawString(font, s, cx - font.width(s) / 2, y, 0xFF101010, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** One of the window's colours. */
    private final class Swatch extends AbstractButton {
        private final int colour;

        Swatch(int x, int y, int colour) {
            super(x, y, 28, 18, Component.translatable("criticality.custom_annunciator.colour." + colour));
            this.colour = colour;
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override
        public void onPress() {
            window.colour = colour;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1, window.colour == colour ? INK : isHoveredOrFocused() ? FRAME_LIGHT : FRAME);
            graphics.fill(getX() + 3, getY() + 3, getX() + width - 3, getY() + height - 3, CustomAnnunciator.COLOURS[colour]);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** One machine of the list, ticked if the window watches it. */
    private final class Row extends AbstractButton {
        private final int line;
        private CustomAnnunciator.Machine told;

        Row(int x, int y, int line) {
            super(x, y, RIGHT - 4, ROW, Component.empty());
            this.line = line;
            tell();
        }

        private CustomAnnunciator.Machine machine() {
            return machines.get(Math.min(line + scroll, machines.size() - 1));
        }

        /** The name and tooltip of the machine scrolled to here. */
        private void tell() {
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
        public void onPress() {
            CustomAnnunciator.Machine m = machine();
            if (!window.links.remove(m.at()) && window.links.size() < CustomAnnunciator.MAX_LINKS) window.links.add(m.at());
            if (window.when.reads()) again();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            tell();
            CustomAnnunciator.Machine m = machine();
            int x = getX(), y = getY();
            if (isHoveredOrFocused()) graphics.fill(x, y, x + width, y + height, 0xFF44504A);
            graphics.fill(x + 2, y + 2, x + 11, y + 11, FRAME_LIGHT);
            graphics.fill(x + 3, y + 3, x + 10, y + 10, WELL);
            if (window.links.contains(m.at())) graphics.fill(x + 4, y + 4, x + 9, y + 9, 0xFF62E05A);
            String value = window.when.reads() ? m.value(window.meter) : null;
            int wide = value == null ? 0 : font.width(value) + 4;
            if (value != null) graphics.drawString(font, value, x + width - wide, y + 3, 0xFF9FE08A, false);
            else {
                // Running or closed, stopped or open, out of reach
                graphics.fill(x + width - 7, y + 4, x + width - 2, y + 9, m.status() >= MimicLive.ON ? 0xFF62E05A : m.status() == MimicLive.OFF ? 0xFF8A8F8C : 0xFFE03020);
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
}
