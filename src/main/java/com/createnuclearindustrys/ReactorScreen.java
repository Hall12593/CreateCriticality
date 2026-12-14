package com.createnuclearindustrys;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reactor panel: the core seen from above (north up), every rod with how far it is in and
 * every fuel column coloured by temperature, next to the readings, gauges and a graph of the
 * last two minutes.
 */
public class ReactorScreen extends AbstractContainerScreen<ReactorMenu> {

    private static final int MAP = 190, PAD = 8, SIDE = 170, MODES = 20;
    private static final int BG = 0xF0101216, FRAME = 0xFF3A3F48, TEXT = 0xFFE6E6E6, DIM = 0xFF8C929C;
    private static final int WATER = 0xFF1D3F73, ROD_EMPTY = 0xFF2A2D33, ROD = 0xFF5B4BB5, AUTO = 0xFFFF3030, PLANNED = 0xFF5CEF5A;
    private static final int GRAPH_HEAT = 0xFFF0A020, GRAPH_FUEL = 0xFFE02424, GRAPH_PRESSURE = 0xFFC8CDD4, GRAPH_WATER = 0xFF3F76E4,
            GRAPH_XENON = 0xFFB26CF0;

    ReactorScreen(ReactorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = mapOnly() ? PAD * 2 + MAP : PAD * 3 + MAP + SIDE;
        imageHeight = PAD * 2 + 14 + MAP + (mapOnly() ? 0 : MODES);
    }

    /** Opened from a Rod Gauge: only the layout and the rods, with that rod picked out, and nothing to click. */
    private boolean mapOnly() {
        return menu.highlight >= 0 || picking();
    }

    /** Opened from an unlinked Rod Gauge: a click on a rod gives the gauge that rod. */
    private boolean picking() {
        return menu.highlight == ReactorMenu.PICK;
    }

    private ReactorControllerBlockEntity reactor() {
        return minecraft != null && minecraft.level != null
                && minecraft.level.getBlockEntity(menu.pos) instanceof ReactorControllerBlockEntity be ? be : null;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        ReactorControllerBlockEntity be = reactor();
        if (be != null) mapTooltip(graphics, be, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos - 1, topPos - 1, leftPos + imageWidth + 1, topPos + imageHeight + 1, FRAME);
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, BG);
        ReactorControllerBlockEntity be = reactor();
        if (be == null) return;
        drawMap(graphics, be, mouseX, mouseY);
        if (mapOnly()) return;
        drawModes(graphics, be, mouseX, mouseY);
        drawSide(graphics, be);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, PAD, PAD, TEXT, false);
    }

    // ── Map ──────────────────────────────────────────────────────────────────

    private int cell(ReactorControllerBlockEntity be) {
        return Math.max(1, Math.min(24, MAP / Math.max(1, Math.max(be.mapWidth, be.mapDepth))));
    }

    private int mapX(ReactorControllerBlockEntity be) {
        return leftPos + PAD + (MAP - cell(be) * be.mapWidth) / 2;
    }

    private int mapY(ReactorControllerBlockEntity be) {
        return topPos + PAD + 14 + (MAP - cell(be) * be.mapDepth) / 2;
    }

    private void drawMap(GuiGraphics graphics, ReactorControllerBlockEntity be, int mouseX, int mouseY) {
        int x0 = leftPos + PAD, y0 = topPos + PAD + 14;
        graphics.fill(x0, y0, x0 + MAP, y0 + MAP, 0xFF0A0B0E);
        if (!be.formed() || be.mapKind.length != be.mapWidth * be.mapDepth) {
            graphics.drawWordWrap(font, be.status(), x0 + 6, y0 + 6, MAP - 12, 0xFFFF5555);
            return;
        }
        int size = cell(be), mx = mapX(be), my = mapY(be);
        int gap = size >= 6 ? 1 : 0;
        for (int x = 0; x < be.mapWidth; x++)
            for (int z = 0; z < be.mapDepth; z++) {
                int column = x * be.mapDepth + z;
                int cx = mx + x * size, cz = my + z * size;
                int x1 = cx + size - gap, z1 = cz + size - gap;
                switch (be.mapKind[column]) {
                    case ReactorControllerBlockEntity.MAP_FUEL -> {
                        int temp = column < be.mapTemp.length ? be.mapTemp[column] : 20;
                        graphics.fill(cx, cz, x1, z1, mapOnly() ? FUEL_PLAIN : heatColor(temp));
                    }
                    case ReactorControllerBlockEntity.MAP_ROD -> {
                        graphics.fill(cx, cz, x1, z1, ROD_EMPTY);
                        int in = Mth.clamp(be.mapRod[column], 0, 100);
                        // Filled from the top as far as the rod reaches into the fuel
                        graphics.fill(cx, cz, x1, cz + (z1 - cz) * in / 100, ROD);
                        if (be.autoRods.contains(column)) graphics.renderOutline(cx, cz, x1 - cx, z1 - cz, AUTO);
                    }
                    // Outside a round vessel: left as the background
                    case ReactorControllerBlockEntity.MAP_OUTSIDE -> {}
                    default -> graphics.fill(cx, cz, x1, z1, WATER);
                }
                // Marked for a Fuel Handling Machine to load
                if (be.fuelPlan.contains(column) && be.mapKind[column] != ReactorControllerBlockEntity.MAP_OUTSIDE) {
                    graphics.renderOutline(cx, cz, x1 - cx, z1 - cz, PLANNED);
                    // How many rods go in, when the cell is big enough to say
                    if (size >= 10) {
                        String n = String.valueOf(be.fuelHeight(column));
                        graphics.drawString(font, n, cx + (x1 - cx - font.width(n)) / 2 + 1, cz + (z1 - cz - 8) / 2 + 1,
                                be.fuelHeight.containsKey(column) ? 0xFFFFFFFF : 0xFF9FE79D, false);
                    }
                }
            }
        // The rod a Rod Gauge was clicked for, blinking
        if (menu.highlight >= 0 && menu.highlight < be.mapKind.length && (System.currentTimeMillis() / 400) % 2 == 0) {
            int hx = menu.highlight / be.mapDepth, hz = menu.highlight % be.mapDepth;
            int cx = mx + hx * size, cz = my + hz * size;
            graphics.renderOutline(cx - 2, cz - 2, size + 3, size + 3, 0xFFFFE040);
            graphics.renderOutline(cx - 1, cz - 1, size + 1, size + 1, 0xFFFFE040);
        }
        int[] hovered = hovered(be, mouseX, mouseY);
        if (hovered != null) {
            int cx = mx + hovered[0] * size, cz = my + hovered[1] * size;
            graphics.renderOutline(cx - 1, cz - 1, size + 1, size + 1, 0xFFFFFFFF);
        }
        graphics.drawString(font, "N \u2191", x0 + MAP - font.width("N \u2191"), y0 - 10, DIM, false);
        // A breached vessel says so over the map, blinking, with where the first hole is
        if (be.breachCount > 0 && (System.currentTimeMillis() / 500) % 2 == 0) {
            int lines = font.split(be.status(), MAP - 12).size();
            graphics.fill(x0, y0 + MAP - 8 - lines * 9, x0 + MAP, y0 + MAP, 0xE0200808);
            graphics.drawWordWrap(font, be.status(), x0 + 6, y0 + MAP - 4 - lines * 9, MAP - 12, 0xFFFF5555);
        }
    }

    private int[] hovered(ReactorControllerBlockEntity be, int mouseX, int mouseY) {
        if (!be.formed() || be.mapWidth == 0) return null;
        int size = cell(be);
        int x = Math.floorDiv(mouseX - mapX(be), size), z = Math.floorDiv(mouseY - mapY(be), size);
        if (x < 0 || z < 0 || x >= be.mapWidth || z >= be.mapDepth) return null;
        int column = x * be.mapDepth + z;
        if (column < be.mapKind.length && be.mapKind[column] == ReactorControllerBlockEntity.MAP_OUTSIDE) return null;
        return new int[]{x, z};
    }

    // ── Modes ────────────────────────────────────────────────────────────────

    /** The mode buttons below the map, or the box they would be in: x, y, width of one, height. */
    private int[] modeBox() {
        int w = (MAP - 8) / 3;
        return new int[]{leftPos + PAD, topPos + PAD + 14 + MAP + 4, w, 14};
    }

    private void drawModes(GuiGraphics graphics, ReactorControllerBlockEntity be, int mouseX, int mouseY) {
        int[] box = modeBox();
        if (be.computers == 0 || !be.formed()) {
            // Kept under the map: wider, it runs into the graph's legend
            Component text = Component.translatable("createnuclearindustrys.panel.no_computer");
            int lines = font.split(text, MAP).size();
            graphics.drawWordWrap(font, text, box[0], lines > 1 ? box[1] - 1 : box[1] + 3, MAP, DIM);
            return;
        }
        for (int mode = 0; mode < 3; mode++) {
            int x = box[0] + mode * (box[2] + 4), y = box[1];
            boolean active = be.mode == mode;
            boolean locked = !be.scram.isEmpty() && mode != ReactorControllerBlockEntity.MODE_SHUTDOWN;
            boolean over = mouseX >= x && mouseY >= y && mouseX < x + box[2] && mouseY < y + box[3];
            int color = active ? MODE_COLORS[mode] : over && !locked ? 0xFF454A55 : 0xFF2A2D33;
            graphics.fill(x, y, x + box[2], y + box[3], color);
            graphics.drawCenteredString(font, Component.translatable("createnuclearindustrys.mode." + mode),
                    x + box[2] / 2, y + 3, locked ? DIM : TEXT);
        }
    }

    private static final int FUEL_PLAIN = 0xFF4E7A3A;

    private static final int[] MODE_COLORS = {0xFF5B4BB5, 0xFFB5822B, 0xFF2E9E5B};

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        ReactorControllerBlockEntity be = reactor();
        String line = mapOnly() || button != 0 ? null : legend.at(mouseX, mouseY);
        if (line != null && minecraft != null) {
            Graphs.toggle(HIDDEN, line);
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
            return true;
        }
        if (be != null && picking() && button == 0 && minecraft != null && minecraft.gameMode != null) {
            int[] at = hovered(be, (int) mouseX, (int) mouseY);
            if (at != null && be.mapKind.length == be.mapWidth * be.mapDepth) {
                int column = at[0] * be.mapDepth + at[1];
                if (be.mapKind[column] == ReactorControllerBlockEntity.MAP_ROD) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, column);
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
                    return true;
                }
            }
        }
        // A water or fuel column: mark it for fuel, or take the mark off
        if (be != null && !picking() && !mapOnly() && button == 0 && minecraft != null && minecraft.gameMode != null) {
            int[] at = hovered(be, (int) mouseX, (int) mouseY);
            if (at != null && be.mapKind.length == be.mapWidth * be.mapDepth) {
                int column = at[0] * be.mapDepth + at[1];
                if (be.mapKind[column] == ReactorControllerBlockEntity.MAP_WATER || be.mapKind[column] == ReactorControllerBlockEntity.MAP_FUEL
                        || be.fuelPlan.contains(column)) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, column);
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
                    return true;
                }
            }
        }
        if (be != null && !mapOnly() && button == 0 && be.computers > 0 && minecraft != null && minecraft.gameMode != null) {
            int[] box = modeBox();
            for (int mode = 0; mode < 3; mode++) {
                int x = box[0] + mode * (box[2] + 4);
                if (mouseX >= x && mouseY >= box[1] && mouseX < x + box[2] && mouseY < box[1] + box[3]) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, ReactorMenu.ACTIONS + mode);
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
                    return true;
                }
            }
            int[] at = hovered(be, (int) mouseX, (int) mouseY);
            if (at != null && be.mapKind.length == be.mapWidth * be.mapDepth) {
                int column = at[0] * be.mapDepth + at[1];
                if (be.mapKind[column] == ReactorControllerBlockEntity.MAP_ROD) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, column);
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // Over a marked column: how many rods go in
        ReactorControllerBlockEntity be = reactor();
        if (be != null && !picking() && !mapOnly() && scrollY != 0 && minecraft != null && minecraft.gameMode != null) {
            int[] at = hovered(be, (int) mouseX, (int) mouseY);
            if (at != null && be.mapKind.length == be.mapWidth * be.mapDepth) {
                int column = at[0] * be.mapDepth + at[1];
                if (be.fuelPlan.contains(column)) {
                    int ny = be.max().getY() - be.min().getY() + 1;
                    int now = be.fuelHeight.getOrDefault(column, 0);
                    // Down from automatic starts at its height; up past the vessel goes back to automatic
                    int next = now == 0 ? be.autoFuelHeight + (scrollY > 0 ? 1 : -1) : now + (scrollY > 0 ? 1 : -1);
                    if (next < 1 || next > ny) next = 0;
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                            ReactorControllerBlockEntity.FUEL_HEIGHT_ACTION + column * 32 + next);
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.4f));
                    return true;
                }
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void mapTooltip(GuiGraphics graphics, ReactorControllerBlockEntity be, int mouseX, int mouseY) {
        int[] at = hovered(be, mouseX, mouseY);
        if (at == null || be.mapKind.length != be.mapWidth * be.mapDepth) return;
        int column = at[0] * be.mapDepth + at[1];
        if (be.mapKind[column] == ReactorControllerBlockEntity.MAP_OUTSIDE) return;
        List<Component> lines = new ArrayList<>();
        switch (be.mapKind[column]) {
            case ReactorControllerBlockEntity.MAP_FUEL -> lines.add(mapOnly()
                    ? Component.translatable("createnuclearindustrys.panel.fuel_plain").withStyle(ChatFormatting.GREEN)
                    : Component.translatable(
                    "createnuclearindustrys.panel.fuel", column < be.mapTemp.length ? be.mapTemp[column] : 20)
                    .withStyle(ChatFormatting.GREEN));
            case ReactorControllerBlockEntity.MAP_ROD -> {
                lines.add(Component.literal(be.rodName(column)).withStyle(ChatFormatting.WHITE));
                lines.add(Component.translatable("createnuclearindustrys.panel.rod", be.mapRod[column], 100 - be.mapRod[column])
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
                if (be.autoRods.contains(column))
                    lines.add(Component.translatable(mapOnly() ? "createnuclearindustrys.panel.auto_rod_view"
                            : "createnuclearindustrys.panel.auto_rod").withStyle(ChatFormatting.RED));
                else if (be.computers > 0 && !mapOnly())
                    lines.add(Component.translatable("createnuclearindustrys.panel.auto_click",
                            be.autoRods.size(), be.maxAutoRods()).withStyle(ChatFormatting.GRAY));
            }
            default -> lines.add(Component.translatable("createnuclearindustrys.panel.water").withStyle(ChatFormatting.AQUA));
        }
        if (be.fuelPlan.contains(column)) {
            lines.add(Component.translatable("createnuclearindustrys.panel.fuel_planned").withStyle(ChatFormatting.GREEN));
            lines.add(Component.translatable(be.fuelHeight.containsKey(column) ? "createnuclearindustrys.panel.fuel_height"
                    : "createnuclearindustrys.panel.fuel_height_auto", be.fuelHeight(column)).withStyle(ChatFormatting.WHITE));
            if (!mapOnly())
                lines.add(Component.translatable("createnuclearindustrys.panel.fuel_height_scroll").withStyle(ChatFormatting.GRAY));
        }
        else if ((be.mapKind[column] == ReactorControllerBlockEntity.MAP_WATER || be.mapKind[column] == ReactorControllerBlockEntity.MAP_FUEL) && !mapOnly())
            lines.add(Component.translatable("createnuclearindustrys.panel.fuel_plan_click").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("createnuclearindustrys.panel.position",
                be.min().getX() + at[0], be.min().getZ() + at[1]).withStyle(ChatFormatting.DARK_GRAY));
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    /** Blue-green when cold, through yellow and orange, to red near melting. */
    static int heatColor(float temp) {
        float t = Mth.clamp((temp - 20f) / (ReactorControllerBlockEntity.MELTDOWN_TEMP - 20f), 0f, 1f);
        int[][] stops = {{0x2E, 0xA0, 0x6A}, {0xE8, 0xD2, 0x3A}, {0xF0, 0x80, 0x20}, {0xE0, 0x24, 0x24}};
        float scaled = t * (stops.length - 1);
        int i = Math.min(stops.length - 2, (int) scaled);
        float f = scaled - i;
        int r = (int) Mth.lerp(f, stops[i][0], stops[i + 1][0]);
        int g = (int) Mth.lerp(f, stops[i][1], stops[i + 1][1]);
        int b = (int) Mth.lerp(f, stops[i][2], stops[i + 1][2]);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    // ── Readings ─────────────────────────────────────────────────────────────

    private void drawSide(GuiGraphics graphics, ReactorControllerBlockEntity be) {
        int x = leftPos + PAD * 2 + MAP, y = topPos + PAD + 14;
        if (!be.formed()) return;
        int kColor = be.k > 1f + be.promptCritical() ? 0xFFFF5555 : be.k >= 0.999f ? 0xFFFFAA00 : TEXT;
        fit(graphics, Component.translatable("createnuclearindustrys.reactor.k", String.format("%.4f", be.k)), x, y, kColor, false);
        fit(graphics, Component.translatable("createnuclearindustrys.reactor.power",
                String.format("%.1f", be.power + be.decay)), x, y + 11, TEXT, false);
        fit(graphics, Component.translatable("createnuclearindustrys.panel.boiling",
                Math.round(be.steamRate)), x, y + 22, TEXT, false);
        fit(graphics, Component.translatable(be.fuelBlocks > 0 ? "createnuclearindustrys.panel.rods"
                : "createnuclearindustrys.panel.rods_no_fuel", averageRod(be)), x, y + 33, be.fuelBlocks > 0 ? DIM : 0xFFFFAA00, false);

        fit(graphics, Component.translatable("createnuclearindustrys.reactor.flow", Math.round(be.flow * 100),
                be.pumpsRunning, be.pumpCount), x, y + 44, be.pumpsRunning < be.pumpCount ? 0xFFFFAA00 : DIM, false);
        float xenon = be.xenonWorth() * 100f;
        fit(graphics, Component.translatable("createnuclearindustrys.panel.xenon", String.format("%.2f", xenon),
                Component.translatable("createnuclearindustrys.panel.xenon." + (be.xenonTrend > 0 ? "rising" : be.xenonTrend < 0 ? "falling" : "steady"))),
                x, y + 55, xenon >= 4f ? 0xFFFF5555 : xenon >= 2f ? 0xFFFFAA00 : DIM, false);
        y += 11;
        if (be.computers > 0 && !be.scram.isEmpty()) {
            fit(graphics, Component.translatable("createnuclearindustrys.panel.scram",
                            Component.translatable("createnuclearindustrys.scram." + be.scram)), x, y + 55, 0xFFFF5555, false);
            y += 11;
        } else if (be.computers > 0) {
            String state = !be.autoControl ? "off" : be.autoRods.isEmpty() ? "idle" : be.autoStuck ? "limit"
                    : switch (be.mode) {
                        case ReactorControllerBlockEntity.MODE_SHUTDOWN -> be.autoCommand != 0 ? "parking" : "parked";
                        case ReactorControllerBlockEntity.MODE_STARTUP -> be.autoCommand != 0 ? "withdrawing" : "withdrawn";
                        default -> be.autoCommand > 0 ? "lowering" : be.autoCommand < 0 ? "raising" : "holding";
                    };
            fit(graphics, Component.translatable("createnuclearindustrys.panel.auto",
                            be.autoRods.size(), be.maxAutoRods(), Component.translatable("createnuclearindustrys.panel.auto." + state)),
                    x, y + 55, be.autoStuck ? 0xFFFF5555 : be.autoRods.isEmpty() || !be.autoControl ? DIM : 0xFFFF7070, false);
            y += 11;
        }

        y += 59;
        y = gauge(graphics, x, y, Component.translatable("createnuclearindustrys.panel.fuel_temp", Math.round(be.fuelTemp)),
                be.fuelTemp / ReactorControllerBlockEntity.MELTDOWN_TEMP, heatColor(be.fuelTemp));
        y = gauge(graphics, x, y, Component.translatable("createnuclearindustrys.panel.water_level",
                        (int) (be.water / 1000f), be.waterCapacity() / 1000, Math.round(be.waterTemp)),
                be.waterCapacity() > 0 ? be.water / be.waterCapacity() : 0f, 0xFF3F76E4);
        float pressure = be.pressure();
        y = gauge(graphics, x, y, Component.translatable("createnuclearindustrys.panel.pressure", Math.round(pressure * 100)),
                pressure / 1.25f, pressure > 1f ? 0xFFE02424 : pressure > 0.6f ? 0xFFF08020 : 0xFF9AA3AD);

        graph(graphics, be, x, y + 4, SIDE - 4, topPos + imageHeight - PAD - (y + 4) - 10);
    }

    private int gauge(GuiGraphics graphics, int x, int y, Component label, float fraction, int color) {
        fit(graphics, label, x, y, TEXT, false);
        int w = SIDE - 4;
        graphics.fill(x, y + 10, x + w, y + 15, 0xFF24272D);
        graphics.fill(x, y + 10, x + Math.round(w * Mth.clamp(fraction, 0f, 1f)), y + 15, color);
        return y + 21;
    }

    /** A line of the readings column, shrunk to fit its width when it would run past the panel. */
    private void fit(GuiGraphics graphics, Component text, int x, int y, int color, boolean shadow) {
        int width = font.width(text);
        if (width <= SIDE) {
            graphics.drawString(font, text, x, y, color, shadow);
            return;
        }
        float scale = (float) SIDE / width;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y + (1f - scale) * font.lineHeight / 2f, 0);
        graphics.pose().scale(scale, scale, 1f);
        graphics.drawString(font, text, 0, 0, color, shadow);
        graphics.pose().popPose();
    }

    /** Lines switched off by clicking their legend entry; kept while the game runs. */
    private static final Set<String> HIDDEN = new HashSet<>();
    private final Graphs.Legend legend = new Graphs.Legend();

    private void graph(GuiGraphics graphics, ReactorControllerBlockEntity be, int x, int y, int w, int h) {
        int n = be.historyCount;
        int H = ReactorControllerBlockEntity.HISTORY;
        float maxHeat = Graphs.max(be.heatHistory, n, 10f);
        // Water against the full vessel, pressure against the point where it bursts, xenon
        // against 5% k or its highest
        List<Graphs.Series> series = List.of(
                new Graphs.Series("heat", Component.translatable("createnuclearindustrys.panel.graph.heat"), GRAPH_HEAT, be.heatHistory, n, maxHeat),
                new Graphs.Series("fuel", Component.translatable("createnuclearindustrys.panel.graph.fuel"), GRAPH_FUEL, be.tempHistory, n, ReactorControllerBlockEntity.MELTDOWN_TEMP),
                new Graphs.Series("pressure", Component.translatable("createnuclearindustrys.panel.graph.pressure"), GRAPH_PRESSURE, be.pressureHistory, n, 1.25f),
                new Graphs.Series("water", Component.translatable("createnuclearindustrys.panel.graph.water"), GRAPH_WATER, be.waterHistory, n, 1f),
                new Graphs.Series("xenon", Component.translatable("createnuclearindustrys.panel.graph.xenon"), GRAPH_XENON, be.xenonHistory, n,
                        Graphs.max(be.xenonHistory, n, 0.05f)));
        h -= (Graphs.legendRows(font, series, w) - 1) * 10;
        if (h < 20) return;
        // Drawn back to front: heat last, on top
        List<Graphs.Series> order = List.of(series.get(3), series.get(2), series.get(4), series.get(1), series.get(0));
        Graphs.draw(graphics, font, order, HIDDEN, legend, x, y, w, h);
        if (!HIDDEN.contains("heat")) graphics.drawString(font, String.format("%.0f", maxHeat), x + 2, y + 2, GRAPH_HEAT, false);
    }

    private static int averageRod(ReactorControllerBlockEntity be) {
        int sum = 0, count = 0;
        for (int i = 0; i < be.mapKind.length; i++)
            if (be.mapKind[i] == ReactorControllerBlockEntity.MAP_ROD) {
                sum += be.mapRod[i];
                count++;
            }
        return count == 0 ? 0 : Math.round((float) sum / count);
    }
}
