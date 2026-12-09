package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.SimpleContainer;

/** Four ghost slots choosing the up and down frequencies; no items are consumed. */
public class FrequencyMenu extends AbstractContainerMenu {

    private final SimpleContainer ghosts = new SimpleContainer(4);
    private final RodLinks links; // null on the client
    private final BlockPos pos;

    /** Client side. */
    FrequencyMenu(int id, Inventory inventory, BlockPos pos) {
        this(id, inventory, pos, null);
    }

    private FrequencyMenu(int id, Inventory inventory, BlockPos pos, RodLinks links) {
        super(CreateNuclearIndustrys.FREQUENCY_MENU.get(), id);
        this.pos = pos;
        this.links = links;
        for (int i = 0; i < 4; i++) {
            if (links != null) ghosts.setItem(i, links.get(i).copy());
            addSlot(new Slot(ghosts, i, i < 2 ? 44 : 116, 20 + (i % 2) * 18));
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(inventory, 9 + row * 9 + col, 8 + col * 18, 68 + row * 18));
        for (int col = 0; col < 9; col++)
            addSlot(new Slot(inventory, col, 8 + col * 18, 126));
    }

    static void open(Player player, BlockPos pos, RodLinks links) {
        MenuProvider provider = new SimpleMenuProvider(
                (id, inventory, p) -> new FrequencyMenu(id, inventory, pos, links),
                player.level().getBlockState(pos).getBlock().getName());
        player.openMenu(provider, pos);
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (slot >= 0 && slot < 4) {
            if (type == ClickType.PICKUP) setGhost(slot, getCarried());
            return;
        }
        super.clicked(slot, button, type, player);
    }

    /** Shift-click puts a copy into the first empty frequency slot. */
    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        if (slot < 4) {
            setGhost(slot, ItemStack.EMPTY);
        } else {
            for (int i = 0; i < 4; i++) {
                if (!ghosts.getItem(i).isEmpty()) continue;
                setGhost(i, slots.get(slot).getItem());
                break;
            }
        }
        return ItemStack.EMPTY;
    }

    private void setGhost(int slot, ItemStack stack) {
        ghosts.setItem(slot, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        if (links != null) links.set(slot, ghosts.getItem(slot));
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(pos.getCenter()) <= 64;
    }
}
