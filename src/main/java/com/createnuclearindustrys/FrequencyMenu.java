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

/** Ghost slots choosing two frequency items per channel; no items are consumed. */
public class FrequencyMenu extends AbstractContainerMenu {

    private final SimpleContainer ghosts;
    final int channels;
    private final RodLinks links; // null on the client
    private final BlockPos pos;

    /** Client side. */
    FrequencyMenu(int id, Inventory inventory, BlockPos pos, int channels) {
        this(id, inventory, pos, channels, null);
    }

    private FrequencyMenu(int id, Inventory inventory, BlockPos pos, int channels, RodLinks links) {
        super(CreateNuclearIndustrys.FREQUENCY_MENU.get(), id);
        this.pos = pos;
        this.links = links;
        this.channels = channels;
        ghosts = new SimpleContainer(channels * 2);
        for (int i = 0; i < channels * 2; i++) {
            if (links != null) ghosts.setItem(i, links.get(i).copy());
            addSlot(new Slot(ghosts, i, slotX(i / 2, channels), 28 + (i % 2) * 18) {
                // Ghost copies: never taken out, or they would be free items
                @Override public boolean mayPickup(Player player) { return false; }
                @Override public boolean mayPlace(ItemStack stack) { return false; }
            });
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(inventory, 9 + row * 9 + col, 8 + col * 18, 78 + row * 18));
        for (int col = 0; col < 9; col++)
            addSlot(new Slot(inventory, col, 8 + col * 18, 136));
    }

    static int slotX(int channel, int channels) {
        return 176 * (2 * channel + 1) / (2 * channels) - 8;
    }

    static void open(Player player, BlockPos pos, RodLinks links) {
        MenuProvider provider = new SimpleMenuProvider(
                (id, inventory, p) -> new FrequencyMenu(id, inventory, pos, links.channelCount(), links),
                player.level().getBlockState(pos).getBlock().getName());
        player.openMenu(provider, buffer -> {
            buffer.writeBlockPos(pos);
            buffer.writeVarInt(links.channelCount());
        });
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (slot >= 0 && slot < channels * 2) {
            if (type == ClickType.PICKUP) setGhost(slot, getCarried());
            return;
        }
        super.clicked(slot, button, type, player);
    }

    /** Double-click gathering a stack must not pull from the ghost slots. */
    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != ghosts && super.canTakeItemForPickAll(stack, slot);
    }

    /** Shift-click puts a copy into the first empty frequency slot. */
    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        if (slot < channels * 2) {
            setGhost(slot, ItemStack.EMPTY);
        } else {
            for (int i = 0; i < channels * 2; i++) {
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
