package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Ticks the machines a Mimic Board symbol stands for: one, or a bank of one kind. */
public class MimicLinkScreen extends Screen {

    private static final int WIDTH = 220, HEIGHT = 200, ROWS = 10;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, WELL = 0xFF2B322F, INK = 0xFFF0ECDC;

    private final MimicLinkPacket.Open from;
    private final List<BlockPos> links;
    /** The machines in the order shown, as places in the list sent. */
    private final List<Integer> order = new ArrayList<>();
    private int scroll;

    private MimicLinkScreen(MimicLinkPacket.Open from, Component title) {
        super(title);
        this.from = from;
        links = new ArrayList<>(from.links());
        // Those it stands for already come first
        for (int i = 0; i < from.machines().size(); i++) order.add(i);
        order.sort(java.util.Comparator.comparing(i -> !links.contains(from.machines().get(i).at())));
    }

    static void open(MimicLinkPacket.Open from) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getBlockEntity(from.pos()) instanceof MimicBoard.BoardBlockEntity board)
                || !(board.at(from.x(), from.y()) instanceof MimicBoard.Mark mark)) return;
        Component name = mark.text.isEmpty() ? Component.translatable(mark.symbol.key()) : Component.literal(mark.text);
        mc.setScreen(new MimicLinkScreen(from, Component.translatable("criticality.mimic.machines", name)));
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
        for (int i = 0; i < Math.min(ROWS, order.size()); i++) addRenderableWidget(new Row(x, y + 19 + i * MachineRow.HIGH, i));
        int by = y + HEIGHT - 24;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            PacketDistributor.sendToServer(new MimicLinkPacket.Set(from.pos(), from.x(), from.y(), links));
            onClose();
        }).bounds(x, by, 100, 18).build());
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
        graphics.fill(x - 2, y - 2, x + WIDTH + 2, y + HEIGHT + 2, FRAME);
        graphics.fill(x - 1, y - 1, x + WIDTH + 1, y + HEIGHT + 1, FRAME_LIGHT);
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PLATE);
        graphics.drawCenteredString(font, title, width / 2, y + 6, INK);
        graphics.fill(x + 7, y + 18, x + WIDTH - 7, y + 20 + tall, WELL);
        if (order.isEmpty()) graphics.drawWordWrap(font, Component.translatable("criticality.mimic.no_machines"), x + 12, y + 24, in - 8, INK);
        if (order.size() > ROWS) {
            int bar = Math.max(8, tall * ROWS / order.size()), at = y + 19 + (tall - bar) * scroll / (order.size() - ROWS);
            graphics.fill(x + WIDTH - 11, at, x + WIDTH - 8, at + bar, FRAME_LIGHT);
        }
        graphics.drawWordWrap(font, Component.translatable(from.single() ? "criticality.mimic.tick_one" : "criticality.mimic.tick_bank"), x + 8, y + 153, in, INK);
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
            if (links.remove(at)) return;
            if (apart()) links.clear();
            if (links.size() < MimicBank.MOST) links.add(at);
        }
    }
}
