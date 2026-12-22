package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/** Picks what an Annunciator Panel shows. */
public class AnnunciatorScreen extends Screen {

    private static final int WIDTH = 190, STEP = 21;
    private static final int FRAME = 0xFF8A6A28, FRAME_LIGHT = 0xFFC8A040, PLATE = 0xFF4E5A54, INK = 0xFFF0ECDC;

    private final BlockPos pos;
    private final Annunciator.Group now;
    /** Whether the panel is several blocks wide, so that a column can be split off, and whether that is several high. */
    private final boolean joined, high;
    private boolean alone;

    private AnnunciatorScreen(BlockPos pos, Annunciator.Group now, boolean joined, boolean high) {
        super(Component.translatable("criticality.annunciator.group.title"));
        this.pos = pos;
        this.now = now;
        this.joined = joined;
        this.high = high;
    }

    static void open(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        BlockState state = mc.level.getBlockState(pos);
        if (!(state.getBlock() instanceof Annunciator.PanelBlock)) return;
        HeatDisplay.Screen panel = Annunciator.screen(mc.level, pos, state);
        mc.setScreen(new AnnunciatorScreen(pos, state.getValue(Annunciator.GROUP), panel.width() > 1, panel.height() > 1));
    }

    private int tall() {
        return 24 + Annunciator.Group.values().length * STEP + (joined ? STEP : 0) + 24;
    }

    private int x0() {
        return (width - WIDTH) / 2;
    }

    private int y0() {
        return (height - tall()) / 2;
    }

    @Override
    protected void init() {
        int x = x0() + 8, y = y0() + 22;
        for (Annunciator.Group group : Annunciator.Group.values()) {
            Button button = addRenderableWidget(Button.builder(Component.translatable(group.key()), b -> {
                PacketDistributor.sendToServer(new AnnunciatorPacket(pos, group.ordinal(), alone));
                onClose();
            }).bounds(x, y, WIDTH - 16, 19).tooltip(Tooltip.create(Component.translatable(group.key() + ".what"))).build());
            button.active = group != now;
            y += STEP;
        }
        if (joined) {
            addRenderableWidget(Checkbox.builder(Component.translatable(high ? "criticality.annunciator.group.column" : "criticality.annunciator.group.alone"), font).pos(x, y + 1).selected(alone)
                    .onValueChange((box, on) -> alone = on).build());
            y += STEP;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(x, y + 2, WIDTH - 16, 18).build());
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int x = x0(), y = y0(), tall = tall();
        graphics.fill(x - 2, y - 2, x + WIDTH + 2, y + tall + 2, FRAME);
        graphics.fill(x - 1, y - 1, x + WIDTH + 1, y + tall + 1, FRAME_LIGHT);
        graphics.fill(x, y, x + WIDTH, y + tall, PLATE);
        graphics.drawCenteredString(font, title, width / 2, y + 8, INK);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
