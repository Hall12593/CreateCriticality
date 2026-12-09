package com.createnuclearindustrys;

import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.function.IntSupplier;

/**
 * The "up" and "down" channels of a control rod block on Create's redstone link network.
 * Slots 0 and 1 are the up frequency, 2 and 3 the down one. A channel left empty is off.
 */
final class RodLinks {

    static final int UP = 0, DOWN = 1;

    private final BlockEntity owner;
    private final NonNullList<ItemStack> items = NonNullList.withSize(4, ItemStack.EMPTY);
    private final Channel[] channels;
    private boolean joined;

    /** A transmitter when {@code output} is given, otherwise a receiver. */
    RodLinks(BlockEntity owner, IntSupplier upOutput, IntSupplier downOutput) {
        this.owner = owner;
        channels = new Channel[]{new Channel(UP, upOutput), new Channel(DOWN, downOutput)};
    }

    ItemStack get(int slot) {
        return items.get(slot);
    }

    void set(int slot, ItemStack stack) {
        boolean rejoin = joined;
        leave();
        items.set(slot, stack.copyWithCount(1));
        if (rejoin) join();
        owner.setChanged();
    }

    boolean received(int channel) {
        return channels[channel].strength > 0;
    }

    void join() {
        if (joined || owner.getLevel() == null || owner.getLevel().isClientSide()) return;
        joined = true;
        for (Channel c : channels)
            if (c.configured()) Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(owner.getLevel(), c);
    }

    void leave() {
        if (!joined) return;
        joined = false;
        for (Channel c : channels) {
            if (c.configured()) Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(owner.getLevel(), c);
            c.strength = 0;
        }
    }

    /** Call after a transmitter's output changed. */
    void transmit() {
        if (!joined) return;
        for (Channel c : channels)
            if (c.configured()) Create.REDSTONE_LINK_NETWORK_HANDLER.updateNetworkOf(owner.getLevel(), c);
    }

    void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("Links", ContainerHelper.saveAllItems(new CompoundTag(), items, registries));
    }

    void load(CompoundTag tag, HolderLookup.Provider registries) {
        items.clear();
        ContainerHelper.loadAllItems(tag.getCompound("Links"), items, registries);
    }

    private final class Channel implements IRedstoneLinkable {
        private final int index;
        private final IntSupplier output;
        private int strength;

        private Channel(int index, IntSupplier output) {
            this.index = index;
            this.output = output;
        }

        private boolean configured() {
            return !items.get(index * 2).isEmpty() || !items.get(index * 2 + 1).isEmpty();
        }

        @Override public int getTransmittedStrength() { return output == null ? 0 : output.getAsInt(); }
        @Override public void setReceivedStrength(int power) { strength = power; }
        @Override public boolean isListening() { return output == null; }
        @Override public boolean isAlive() { return !owner.isRemoved(); }
        @Override public BlockPos getLocation() { return owner.getBlockPos(); }

        @Override
        public Couple<Frequency> getNetworkKey() {
            return Couple.create(Frequency.of(items.get(index * 2)), Frequency.of(items.get(index * 2 + 1)));
        }
    }
}
