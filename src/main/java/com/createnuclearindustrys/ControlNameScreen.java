package com.createnuclearindustrys;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Where a player writes a name for one control on a panel. Empty clears it. */
public class ControlNameScreen extends Screen {
    private final BlockPos pos;
    private final int slot;
    private final String old;
    private EditBox box;

    private ControlNameScreen(BlockPos pos, int slot, String old) {
        super(Component.translatable("createnuclearindustrys.control.name_title"));
        this.pos = pos;
        this.slot = slot;
        this.old = old;
    }

    static void open(BlockPos pos, int slot, String old) {
        Minecraft.getInstance().setScreen(new ControlNameScreen(pos, slot, old));
    }

    @Override
    protected void init() {
        int x = width / 2 - 100, y = height / 2 - 20;
        box = new EditBox(font, x, y, 200, 20, title);
        box.setMaxLength(ControlNamePacket.MAX);
        box.setValue(old);
        addRenderableWidget(box);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> done()).bounds(x, y + 28, 98, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(x + 102, y + 28, 98, 20).build());
    }

    private void done() {
        PacketDistributor.sendToServer(new ControlNamePacket(pos, slot, box.getValue().trim()));
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            done();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 36, 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
