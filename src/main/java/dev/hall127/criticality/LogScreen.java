package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The paper of a Log Recorder, which goes on printing while it is read, or a Printout torn off one. */
public class LogScreen extends Screen {

    private static final int ROW = 11, HEAD = 20, FOOT = 26;
    private static final int FRAME = 0xFF1E2022, BODY = 0xFF4A5054, PAPER = 0xFFF0E9D2, BAND = 0xFFE2E8D2, DAY = 0xFF5A5340, BAR = 0xFF6E747A;

    /** Null for a Printout. */
    private final BlockPos pos;
    private final List<LogRecorder.Line> lines;
    /** What is shown now: a line, or null with the day in days where a new one begins. */
    private final List<LogRecorder.Line> rows = new ArrayList<>();
    private final List<Long> days = new ArrayList<>();
    /** The only kind shown, or null for all. */
    private LogRecorder.Kind only;
    private int scroll, seen = -1;

    private LogScreen(Component title, BlockPos pos, List<LogRecorder.Line> lines) {
        super(title);
        this.pos = pos;
        this.lines = lines;
    }

    static void open(LogPacket.Open packet) {
        show(Component.translatable("block.criticality.log_recorder"), packet.pos(), packet.log());
    }

    static void open(CompoundTag printout) {
        show(Component.translatable("item.criticality.log_printout"), null, printout);
    }

    private static void show(Component title, BlockPos pos, CompoundTag log) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && log != null) mc.setScreen(new LogScreen(title, pos, LogRecorder.lines(log, mc.level.registryAccess())));
    }

    private int wide() {
        return Math.min(420, width - 12);
    }

    private int high() {
        return Math.min(HEAD + FOOT + 18 * ROW, height - 12);
    }

    private int x0() {
        return (width - wide()) / 2;
    }

    private int y0() {
        return (height - high()) / 2;
    }

    private int fits() {
        return (high() - HEAD - FOOT) / ROW;
    }

    private int most() {
        return Math.max(0, rows.size() - fits());
    }

    @Override
    protected void init() {
        int y = y0() + high() - 22, x = x0() + 6, each = Math.min(58, (wide() - 100) / 4);
        LogRecorder.Kind[] kinds = {null, LogRecorder.Kind.ACTION, LogRecorder.Kind.ALARM, LogRecorder.Kind.EVENT};
        for (int i = 0; i < kinds.length; i++) {
            LogRecorder.Kind kind = kinds[i];
            String key = "criticality.log.show." + (kind == null ? "all" : kind.name().toLowerCase(java.util.Locale.ROOT));
            addRenderableWidget(Button.builder(Component.translatable(key), b -> {
                only = kind;
                lay();
                scroll = most();
                rebuildWidgets();
            }).bounds(x + i * (each + 2), y, each, 18).build()).active = only != kind;
        }
        if (pos != null) addRenderableWidget(Button.builder(Component.translatable("criticality.log.tear"), b -> PacketDistributor.sendToServer(new LogPacket.Tear(pos)))
                .tooltip(Tooltip.create(Component.translatable("criticality.log.tear.what"))).bounds(x0() + wide() - 86, y, 80, 18).build()).active = !lines.isEmpty();
        boolean opened = rows.isEmpty();
        lay();
        scroll = opened ? most() : Mth.clamp(scroll, 0, most());
    }

    private void lay() {
        rows.clear();
        days.clear();
        long day = Long.MIN_VALUE;
        for (LogRecorder.Line line : lines) {
            if (only != null && line.kind() != only) continue;
            if (LogRecorder.day(line.time()) != day) {
                day = LogRecorder.day(line.time());
                rows.add(null);
                days.add(day);
            }
            rows.add(line);
            days.add(day);
        }
    }

    /** Takes over what was printed since: the recorder sends its last lines to everyone near by. */
    @Override
    public void tick() {
        if (pos == null || minecraft == null || minecraft.level == null) return;
        if (!(minecraft.level.getBlockEntity(pos) instanceof LogRecorder.PanelBlockEntity be) || minecraft.player == null || minecraft.player.distanceToSqr(pos.getCenter()) > 100) {
            onClose();
            return;
        }
        if (be.revision == seen) return;
        seen = be.revision;
        boolean atEnd = scroll >= most(), had = !lines.isEmpty();
        for (LogRecorder.Line line : be.lines) {
            while (!lines.isEmpty() && lines.getLast().number() >= line.number()) {
                LogRecorder.Line last = lines.removeLast();
                if (last.number() == line.number()) break;
            }
            lines.add(line);
        }
        while (lines.size() > LogRecorder.KEPT) lines.removeFirst();
        lay();
        scroll = atEnd ? most() : Mth.clamp(scroll, 0, most());
        if (!had && !lines.isEmpty()) rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        scroll = Mth.clamp(scroll - (int) Math.signum(dy) * 3, 0, most());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        int by = switch (key) {
            case GLFW.GLFW_KEY_UP -> -1;
            case GLFW.GLFW_KEY_DOWN -> 1;
            case GLFW.GLFW_KEY_PAGE_UP -> -fits();
            case GLFW.GLFW_KEY_PAGE_DOWN -> fits();
            case GLFW.GLFW_KEY_HOME -> -rows.size();
            case GLFW.GLFW_KEY_END -> rows.size();
            default -> 0;
        };
        if (by == 0) return super.keyPressed(key, scan, modifiers);
        scroll = Mth.clamp(scroll + by, 0, most());
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int x = x0(), y = y0(), w = wide(), top = y + HEAD, fits = fits();
        g.fill(x - 2, y - 2, x + w + 2, y + high() + 2, FRAME);
        g.fill(x, y, x + w, y + high(), BODY);
        g.drawCenteredString(font, title, width / 2, y + 6, 0xFFF0ECDC);
        g.fill(x + 6, top, x + w - 6, top + fits * ROW, PAPER);
        if (rows.isEmpty()) {
            Component none = Component.translatable(only == null ? "criticality.log.empty" : "criticality.log.none");
            g.drawString(font, none, (width - font.width(none)) / 2, top + fits * ROW / 2 - 4, DAY, false);
        }
        int left = x + 10, right = x + w - 14, name = left + 52, what = name + (right - name) * 22 / 100, detail = what + (right - what) * 45 / 100;
        for (int i = 0; i < fits && i + scroll < rows.size(); i++) {
            LogRecorder.Line line = rows.get(i + scroll);
            int at = top + i * ROW;
            if (line == null) {
                Component day = Component.translatable("criticality.log.day", days.get(i + scroll));
                g.fill(left, at + 5, right, at + 6, 0xFFB9AF93);
                int half = font.width(day) / 2;
                g.fill(width / 2 - half - 4, at, width / 2 + half + 4, at + ROW, PAPER);
                g.drawString(font, day, width / 2 - half, at + 2, DAY, false);
                continue;
            }
            if (Math.floorMod(line.number(), 2) == 0) g.fill(x + 6, at, x + w - 6, at + ROW, BAND);
            int ink = LogRecorder.ink(line.kind());
            g.drawString(font, LogRecorder.clock(line.time(), true), left, at + 2, ink, false);
            boolean cut = part(g, line.who().isEmpty() ? "-" : line.who(), name, what - 4, at, ink);
            cut |= part(g, line.what().getString(), what, detail - 4, at, ink);
            cut |= part(g, line.detail(), detail, right, at, ink);
            if (cut && mouseX >= left && mouseX < right && mouseY >= at && mouseY < at + ROW) {
                List<FormattedCharSequence> whole = new ArrayList<>();
                whole.add(line.what().getVisualOrderText());
                whole.addAll(font.split(Component.literal(line.detail()), 240));
                if (!line.who().isEmpty()) whole.add(Component.literal(line.who()).withStyle(net.minecraft.ChatFormatting.GRAY).getVisualOrderText());
                setTooltipForNextRenderPass(whole);
            }
        }
        if (most() > 0) {
            int tall = fits * ROW, bar = Math.max(10, tall * fits / rows.size()), at = top + (tall - bar) * scroll / most();
            g.fill(x + w - 10, at, x + w - 7, at + bar, BAR);
        }
    }

    /** Writes what fits between two columns; true if that was not all of it. */
    private boolean part(GuiGraphics g, String s, int from, int to, int y, int ink) {
        boolean cut = font.width(s) > to - from;
        g.drawString(font, cut ? font.plainSubstrByWidth(s, to - from - font.width("..")) + ".." : s, from, y + 2, ink, false);
        return cut;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
