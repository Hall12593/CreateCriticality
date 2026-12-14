package com.createnuclearindustrys;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A black box read out: why the reactor was destroyed and what led to it, the last six minutes
 * of readings as a graph (legend entries hide their line), and the log of what happened.
 */
public class BlackBoxScreen extends AbstractContainerScreen<BlackBox.Menu> {

    private static final int BG = 0xF0101216, FRAME = 0xFF3A3F48, TEXT = 0xFFE6E6E6, DIM = 0xFF8C929C, RED = 0xFFFF5555;
    private static final int PAD = 8, GRAPH_W = 210, LOG_W = 150;
    private static final int[] COLORS = {0xFFE02424, 0xFFC8CDD4, 0xFF3F76E4, 0xFFF0A020, 0xFFB26CF0, 0xFF55C46A};
    private static final Set<String> HIDDEN = new HashSet<>();

    private final Graphs.Legend legend = new Graphs.Legend();
    private final List<Graphs.Series> series = new ArrayList<>();
    private final List<Component> header = new ArrayList<>();
    private final List<int[]> headerColors = new ArrayList<>();
    private final List<Component> log = new ArrayList<>();
    private int scroll;
    private final int samples;

    BlackBoxScreen(BlackBox.Menu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = PAD * 3 + GRAPH_W + LOG_W;
        imageHeight = 230;
        CompoundTag record = menu.record;

        float[][] values = new float[BlackBox.CHANNELS.length][];
        int n = 0;
        for (int c = 0; c < values.length; c++) {
            int[] bits = record.getIntArray(BlackBox.CHANNELS[c]);
            values[c] = new float[bits.length];
            for (int i = 0; i < bits.length; i++) values[c][i] = Float.intBitsToFloat(bits[i]);
            n = Math.max(n, bits.length);
        }
        samples = n;
        if (n > 0) {
            String[] keys = {"fuel", "pressure", "water", "heat", "xenon", "rods"};
            float[] tops = {ReactorControllerBlockEntity.MELTDOWN_TEMP, 1.25f, 1f,
                    Graphs.max(values[BlackBox.HEAT], values[BlackBox.HEAT].length, 10f),
                    Graphs.max(values[BlackBox.XENON], values[BlackBox.XENON].length, 0.05f), 100f};
            for (int c = 0; c < keys.length; c++)
                series.add(new Graphs.Series(keys[c], Component.translatable("createnuclearindustrys.black_box.graph." + keys[c]),
                        COLORS[c], values[c], values[c].length, tops[c]));
        }

        if (record.contains("Cause")) {
            add(Component.translatable("createnuclearindustrys.black_box.cause." + record.getString("Cause"),
                    record.getString("CauseValue")), RED);
            ListTag factors = record.getList("Factors", Tag.TAG_COMPOUND);
            if (!factors.isEmpty()) add(Component.translatable("createnuclearindustrys.black_box.factors"), TEXT);
            for (int i = 0; i < factors.size(); i++)
                add(Component.literal(" • ").append(BlackBox.line(factors.getCompound(i))), 0xFFFFAA55);
        } else if (record.getBoolean("Linked")) {
            add(Component.translatable("createnuclearindustrys.black_box.recording"), 0xFF55C46A);
        } else {
            add(Component.translatable("createnuclearindustrys.black_box.idle"), DIM);
        }

        long end = record.getLong("End");
        ListTag events = record.getList("Events", Tag.TAG_COMPOUND);
        for (int i = events.size() - 1; i >= 0; i--) {
            CompoundTag event = events.getCompound(i);
            long ago = Math.max(0, (end - event.getLong("T")) / 20);
            log.add(Component.literal(String.format("-%d:%02d ", ago / 60, ago % 60)).withStyle(net.minecraft.ChatFormatting.DARK_GRAY)
                    .append(BlackBox.line(event).copy().withStyle(net.minecraft.ChatFormatting.GRAY)));
        }
    }

    private void add(Component line, int color) {
        header.add(line);
        headerColors.add(new int[]{color});
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos - 1, topPos - 1, leftPos + imageWidth + 1, topPos + imageHeight + 1, FRAME);
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, BG);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, PAD, PAD, TEXT, false);
        int y = PAD + 14;
        for (int i = 0; i < header.size(); i++)
            for (FormattedCharSequence part : font.split(header.get(i), GRAPH_W)) {
                graphics.drawString(font, part, PAD, y, headerColors.get(i)[0], false);
                y += 10;
            }
        y += 4;

        // The graph fills what is left of the left column
        int bottom = imageHeight - PAD;
        int rows = series.isEmpty() ? 1 : Graphs.legendRows(font, series, GRAPH_W);
        int h = bottom - y - rows * 10 - 2 - 10;
        if (samples > 1 && h >= 20) {
            // Drawn in screen coordinates, then shifted back
            graphics.pose().pushPose();
            graphics.pose().translate(-leftPos, -topPos, 0);
            Graphs.draw(graphics, font, series, HIDDEN, legend, leftPos + PAD, topPos + y + 10, GRAPH_W, h);
            graphics.pose().popPose();
            int seconds = samples * BlackBox.EVERY / 20;
            graphics.drawString(font, Component.translatable("createnuclearindustrys.black_box.span",
                    String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)),
                    PAD, y, DIM, false);
        } else {
            legend.boxes.clear();
            legend.keys.clear();
            graphics.drawString(font, Component.translatable("createnuclearindustrys.black_box.empty"), PAD, y, DIM, false);
        }

        // The log, newest first, on the right
        int lx = PAD * 2 + GRAPH_W, ly = PAD + 14;
        graphics.drawString(font, Component.translatable("createnuclearindustrys.black_box.log"), lx, ly, TEXT, false);
        ly += 12;
        graphics.fill(lx - 4, ly - 2, lx - 3, bottom, FRAME);
        if (log.isEmpty()) graphics.drawString(font, Component.translatable("createnuclearindustrys.black_box.no_events"), lx, ly, DIM, false);
        int skip = scroll;
        for (Component entry : log) {
            for (FormattedCharSequence part : font.split(entry, LOG_W - 4)) {
                if (skip > 0) {
                    skip--;
                    continue;
                }
                if (ly + 9 > bottom) return;
                graphics.drawString(font, part, lx, ly, 0xFFFFFFFF, false);
                ly += 10;
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        String line = button == 0 ? legend.at(mouseX, mouseY) : null;
        if (line != null && minecraft != null) {
            Graphs.toggle(HIDDEN, line);
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, scroll - (int) Math.signum(scrollY) * 2);
        return true;
    }
}
