package com.createnuclearindustrys;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Line graphs with a legend whose entries hide or show their line when clicked. Client side. */
final class Graphs {

    private Graphs() {}

    /** One line: values oldest first, the last {@code count} of them filled; drawn against 0..top. */
    record Series(String key, Component label, int color, float[] values, int count, float top) {}

    /** Where each legend entry was drawn, to find which one a click lands on. */
    static final class Legend {
        final List<int[]> boxes = new ArrayList<>();
        final List<String> keys = new ArrayList<>();

        /** The key of the entry under the mouse, or null. */
        String at(double mouseX, double mouseY) {
            for (int i = 0; i < boxes.size(); i++) {
                int[] b = boxes.get(i);
                if (mouseX >= b[0] && mouseY >= b[1] && mouseX < b[0] + b[2] && mouseY < b[1] + b[3]) return keys.get(i);
            }
            return null;
        }
    }

    /** Rows the legend takes at this width. */
    static int legendRows(Font font, List<Series> series, int w) {
        int rows = 1, lx = 0;
        for (Series s : series) {
            int width = font.width(s.label());
            if (lx > 0 && lx + width > w) {
                rows++;
                lx = 0;
            }
            lx += width + 8;
        }
        return rows;
    }

    /**
     * The graph at x, y (w by h) with its legend underneath, rows of 10 pixels. Hidden lines
     * are left out and their legend entries greyed and struck through.
     */
    static void draw(GuiGraphics graphics, Font font, List<Series> series, Set<String> hidden, Legend legend,
                     int x, int y, int w, int h) {
        graphics.fill(x, y, x + w, y + h, 0xFF0A0B0E);
        for (Series s : series)
            if (!hidden.contains(s.key())) line(graphics, s.values(), s.top(), s.count(), x, y, w, h, s.color());
        legend.boxes.clear();
        legend.keys.clear();
        int lx = x, ly = y + h + 2;
        for (Series s : series) {
            boolean off = hidden.contains(s.key());
            Component label = off ? s.label().copy().withStyle(Style.EMPTY.withStrikethrough(true)) : s.label();
            int width = font.width(label);
            if (lx > x && lx + width > x + w) {
                lx = x;
                ly += 10;
            }
            graphics.drawString(font, label, lx, ly, off ? 0xFF4A4E56 : s.color(), false);
            legend.boxes.add(new int[]{lx - 2, ly - 1, width + 4, 10});
            legend.keys.add(s.key());
            lx += width + 8;
        }
    }

    static void toggle(Set<String> hidden, String key) {
        if (!hidden.remove(key)) hidden.add(key);
    }

    static void line(GuiGraphics graphics, float[] values, float top, int count, int x, int y, int w, int h, int color) {
        int history = values.length;
        int last = -1;
        for (int px = 0; px < w; px++) {
            int i = history - 1 - (w - 1 - px) * history / w;
            if (i < history - count) continue;
            int py = y + h - 1 - Math.round((h - 2) * Mth.clamp(values[i] / top, 0f, 1f));
            int from = last < 0 ? py : last;
            graphics.fill(x + px, Math.min(from, py), x + px + 1, Math.max(from, py) + 1, color);
            last = py;
        }
    }

    /** The highest of the last count values, at least floor. */
    static float max(float[] values, int count, float floor) {
        float max = floor;
        for (int i = values.length - count; i < values.length; i++) if (i >= 0) max = Math.max(max, values[i]);
        return max;
    }
}
