package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** The reactor panel. It holds nothing: the screen reads the controller the client already has. */
public class ReactorMenu extends AbstractContainerMenu {

    final BlockPos pos;

    ReactorMenu(int id, BlockPos pos) {
        this(CreateNuclearIndustrys.REACTOR_MENU.get(), id, pos);
    }

    ReactorMenu(net.minecraft.world.inventory.MenuType<?> type, int id, BlockPos pos) {
        super(type, id);
        this.pos = pos;
    }

    /** The computer's settings, kept by the controller at {@code controller}. */
    static void openComputer(Player player, BlockPos controller) {
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new ReactorMenu(
                        CreateNuclearIndustrys.REACTOR_COMPUTER_MENU.get(), id, controller),
                CreateNuclearIndustrys.REACTOR_COMPUTER.get().getName()), buffer -> buffer.writeBlockPos(controller));
    }

    static void open(Player player, BlockPos pos) {
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new ReactorMenu(id, pos),
                player.level().getBlockState(pos).getBlock().getName()), buffer -> buffer.writeBlockPos(pos));
    }

    /** Buttons below ACTIONS are map columns: a click hands that rod to the computer or takes it back. */
    static final int ACTIONS = 10000;

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().getBlockEntity(pos) instanceof ReactorControllerBlockEntity be) {
            if (id < ACTIONS) be.toggleAutoRod(id);
            else be.computerAction(id - ACTIONS);
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockEntity(pos) instanceof ReactorControllerBlockEntity
                && player.distanceToSqr(pos.getCenter()) < 64 * 64;
    }
}
