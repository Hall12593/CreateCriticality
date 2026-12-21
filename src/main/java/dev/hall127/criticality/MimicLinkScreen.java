package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Ticks the machines a Mimic Board symbol stands for, one or a bank of one kind, and sets from which reading on they count as running. */
public class MimicLinkScreen extends Screen {

    private static final int WIDTH = 220, ROWS = 10;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private final MimicLinkPacket.Open from;
    private final List<BlockPos> links;
    /** The machines in the order shown, as places in the list sent. */
    private final List<Integer> order = new ArrayList<>();
    private int scroll;
    /** The reading with the limit, by lang key, empty for none; and the limit as written. */
    private String limit, least;
    private Button reading;
    private EditBox figure;

    private MimicLinkScreen(MimicLinkPacket.Open from, Component title) {
        super(title);
        this.from = from;
        links = new ArrayList<>(from.links());
        limit = from.limit();
        least = from.least() > 0 ? MimicBoard.Mark.number(from.least()) : "";
        // Those it stands for already come first
        for (int i = 0; i < from.machines().size(); i++) order.add(i);
        order.sort(java.util.Comparator.comparing(i -> !links.contains(from.machines().get(i).at())));
    }

    static void open(MimicLinkPacket.Open from) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(MimicBoard.face(mc.level, from.pos(), from.face()) instanceof MimicBoard.BoardBlockEntity board)
                || !(board.at(from.x(), from.y()) instanceof MimicBoard.Mark mark)) return;
        Component name = mark.text.isEmpty() ? Component.translatable(mark.symbol.key()) : Component.literal(mark.text);
        mc.setScreen(new MimicLinkScreen(from, Component.translatable("criticality.mimic.machines", name)));
    }

    private int x0() {
        return (width - WIDTH) / 2;
    }

    private int tall() {
        return from.limits() ? 232 : 200;
    }

    private int y0() {
        return (height - tall()) / 2;
    }

    /** The first machine ticked that can be read, or null. */
    private CustomAnnunciator.Machine ticked() {
        for (CustomAnnunciator.Machine machine : from.machines()) if (links.contains(machine.at()) && !machine.lines().isEmpty()) return machine;
        return null;
    }

    /** The readings a limit can go by: those with a figure. Out of reach, only the one set before. */
    private List<String> readings() {
        CustomAnnunciator.Machine machine = ticked();
        List<String> all = new ArrayList<>();
        if (machine == null) {
            if (!links.isEmpty() && !limit.isEmpty()) all.add(limit);
            return all;
        }
        for (int i = 0; i + 1 < machine.lines().size(); i += 2) if (!Float.isNaN(CustomAnnunciator.number(machine.lines().get(i + 1)))) all.add(machine.lines().get(i));
        return all;
    }

    private String value() {
        return ticked() instanceof CustomAnnunciator.Machine machine && machine.value(limit) instanceof String value ? value : "";
    }

    /** Brings the limit in line with the machines ticked. */
    private void tell() {
        if (reading == null) return;
        if (!readings().contains(limit)) limit = "";
        boolean set = !limit.isEmpty();
        String now = value();
        reading.setMessage(!set ? Component.translatable("criticality.mimic.limit.none") : now.isEmpty() ? Component.translatable(limit)
                : Component.translatable("criticality.mimic.limit.reading", Component.translatable(limit), now));
        reading.active = !readings().isEmpty();
        figure.visible = set;
    }

    private void done() {
        float from = 0;
        try {
            if (!limit.isEmpty() && !least.isEmpty()) from = Float.parseFloat(least);
        } catch (NumberFormatException unfinished) {
            // A lone point: no limit
        }
        PacketDistributor.sendToServer(new MimicLinkPacket.Set(this.from.pos(), this.from.face(), this.from.x(), this.from.y(), links, from > 0 ? limit : "", from));
        onClose();
    }

    @Override
    protected void init() {
        int x = x0() + 8, y = y0();
        for (int i = 0; i < Math.min(ROWS, order.size()); i++) addRenderableWidget(new Row(x, y + 19 + i * MachineRow.HIGH, i));
        reading = null;
        if (from.limits()) {
            reading = addRenderableWidget(Button.builder(Component.empty(), b -> {
                List<String> all = readings();
                int next = all.indexOf(limit) + 1;
                limit = next < all.size() ? all.get(next) : "";
                tell();
            }).bounds(x, y + 184, 130, 18).tooltip(Tooltip.create(Component.translatable("criticality.mimic.limit.what"))).build());
            figure = addRenderableWidget(new EditBox(font, x + 135, y + 185, 46, 16, Component.translatable("criticality.mimic.limit")));
            figure.setMaxLength(9);
            figure.setFilter(s -> s.matches("\\d*\\.?\\d*"));
            figure.setValue(least);
            figure.setResponder(s -> least = s);
            tell();
        }
        int by = y + tall() - 24;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> done()).bounds(x, by, 100, 18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(x + WIDTH - 116, by, 100, 18).build());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        scroll = Mth.clamp(scroll - (int) Math.signum(dy), 0, Math.max(0, order.size() - ROWS));
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int x = x0(), y = y0(), in = WIDTH - 16, tall = ROWS * MachineRow.HIGH;
        graphics.fill(x - 2, y - 2, x + WIDTH + 2, y + tall() + 2, FRAME);
        graphics.fill(x - 1, y - 1, x + WIDTH + 1, y + tall() + 1, FRAME_LIGHT);
        graphics.fill(x, y, x + WIDTH, y + tall(), PLATE);
        graphics.drawCenteredString(font, title, width / 2, y + 6, INK);
        graphics.fill(x + 7, y + 18, x + WIDTH - 7, y + 20 + tall, WELL);
        if (order.isEmpty()) graphics.drawWordWrap(font, Component.translatable("criticality.mimic.no_machines"), x + 12, y + 24, in - 8, INK);
        if (order.size() > ROWS) {
            int bar = Math.max(8, tall * ROWS / order.size()), at = y + 19 + (tall - bar) * scroll / (order.size() - ROWS);
            graphics.fill(x + WIDTH - 11, at, x + WIDTH - 8, at + bar, FRAME_LIGHT);
        }
        graphics.drawWordWrap(font, Component.translatable(from.single() ? "criticality.mimic.tick_one" : "criticality.mimic.tick_bank"), x + 8, y + 153, in, INK);
        if (!from.limits()) return;
        graphics.drawString(font, Component.translatable("criticality.mimic.limit"), x + 8, y + 173, INK, false);
        if (!limit.isEmpty()) graphics.drawString(font, MimicBank.measure(value()), x + 193, y + 189, INK, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The kind of the machines ticked; -1 if they stand alone or none is ticked. */
    private int kind() {
        for (int i = 0; i < from.machines().size(); i++) if (from.kinds().get(i) >= 0 && links.contains(from.machines().get(i).at())) return from.kinds().get(i);
        return -1;
    }

    private final class Row extends MachineRow {
        private final int line;

        Row(int x, int y, int line) {
            super(x, y, WIDTH - 20);
            this.line = line;
            tell();
        }

        private int place() {
            return order.get(Math.min(line + scroll, order.size() - 1));
        }

        @Override
        protected CustomAnnunciator.Machine machine() {
            return from.machines().get(place());
        }

        @Override
        protected boolean ticked() {
            return links.contains(machine().at());
        }

        @Override
        protected boolean apart() {
            return !links.isEmpty() && !ticked() && (from.single() || from.kinds().get(place()) < 0 || from.kinds().get(place()) != kind());
        }

        @Override
        public void onPress() {
            BlockPos at = machine().at();
            if (!links.remove(at)) {
                if (apart()) links.clear();
                if (links.size() < MimicBank.MOST) links.add(at);
            }
            MimicLinkScreen.this.tell();
        }
    }
}
