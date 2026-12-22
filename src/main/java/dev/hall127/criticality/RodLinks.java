package dev.hall127.criticality;

import net.minecraft.world.level.Level;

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
 * The channels of a control rod block on Create's redstone link network: up, down and, on a
 * drive, hold. Each channel takes two frequency slots and is off while both are empty.
 */
final class RodLinks {

    /** A closed world's channels hold on to its blocks, and those to the whole world: let them go. */
    static void forget(Level level) {
        OWN.remove(level);
    }

    /**
     * The rod channels also form a network of their own: through Signal Cables, or with those not
     * required, over the air within rodLinkRange. Drives also listen on Create's redstone link
     * network (and levers send on it with cables not required); a channel takes the stronger.
     */
    private static final java.util.Map<Level, java.util.Map<Couple<Frequency>, java.util.Set<Channel>>> OWN =
            new java.util.WeakHashMap<>();

    private static java.util.Set<Channel> group(Level level, Couple<Frequency> key) {
        return OWN.computeIfAbsent(level, l -> new java.util.HashMap<>()).computeIfAbsent(key, k -> new java.util.HashSet<>());
    }

    /** Hands every listener on this frequency the strongest signal sent within range of it. */
    private static void refresh(Level level, Couple<Frequency> key) {
        java.util.Set<Channel> members = group(level, key);
        members.removeIf(c -> !c.isAlive());
        int range = Config.ROD_LINK_RANGE.get();
        boolean cables = SignalNetwork.required();
        for (Channel listener : members) {
            if (!listener.isListening()) continue;
            int power = 0;
            java.util.List<BlockPos> from = new java.util.ArrayList<>();
            for (Channel sender : members)
                if (!sender.isListening() && (cables ? SignalNetwork.reaches(level, sender.points(), listener.getLocation())
                        : range == 0 || sender.getLocation().closerThan(listener.getLocation(), range))) {
                    int strength = sender.getTransmittedStrength();
                    power = Math.max(power, strength);
                    if (strength > 0) from.add(sender.getLocation().immutable());
                }
            listener.ownStrength = power;
            if (power > 0) listener.ownFrom = from;
        }
    }

    /**
     * The strongest of Create's own transmitters on a listener's frequency (Redstone Links and the
     * like) that reach it our way: through Signal Cables, or within rodLinkRange without them. Create
     * itself stops at its linkRange, 256 blocks, too short for a control room across the site.
     */
    private static int fromCreate(Level level, Channel listener) {
        java.util.Set<com.simibubi.create.content.redstone.link.IRedstoneLinkable> senders =
                Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(listener.getNetworkKey());
        if (senders == null) return 0;
        int range = Config.ROD_LINK_RANGE.get();
        boolean cables = SignalNetwork.required();
        int power = 0;
        java.util.List<BlockPos> from = new java.util.ArrayList<>();
        for (var sender : senders) {
            if (sender instanceof Channel || sender.isListening() || !sender.isAlive()) continue;
            int strength = sender.getTransmittedStrength();
            if (strength <= 0) continue;
            if (cables ? SignalNetwork.reaches(level, sender.getLocation(), listener.getLocation())
                    : range == 0 || sender.getLocation().closerThan(listener.getLocation(), range)) {
                power = Math.max(power, strength);
                from.add(sender.getLocation().immutable());
            }
        }
        if (power > 0) listener.farFrom = from;
        return power;
    }

    /**
     * Whether what last sent this channel now lies in a chunk that is not loaded. Create takes an
     * unloaded transmitter off its network, which would read as the signal cut: a drive whose hold
     * comes from a control room the player has walked away from keeps its rods instead. A sender
     * that is loaded and stops, or is broken, still cuts it.
     */
    boolean senderAway(int channel) {
        Channel c = channels[channel];
        Level level = owner.getLevel();
        if (level == null) return false;
        for (BlockPos p : c.ownFrom) if (!level.isLoaded(p)) return true;
        for (BlockPos p : c.farFrom) if (!level.isLoaded(p)) return true;
        return false;
    }

    /** Looks again at Create's transmitters, which tell us nothing when they change. */
    void poll() {
        if (!joined) return;
        for (Channel c : channels)
            if (c.configured() && c.isListening()) c.farStrength = fromCreate(owner.getLevel(), c);
    }

    /** The signal network changed: every channel looks again at who reaches it. */
    static void refreshAll(Level level) {
        java.util.Map<Couple<Frequency>, java.util.Set<Channel>> groups = OWN.get(level);
        if (groups != null) for (Couple<Frequency> key : java.util.List.copyOf(groups.keySet())) refresh(level, key);
    }

    /** Whether this channel goes on Create's redstone link network too. */
    private boolean onCreate(Channel c) {
        return c.isListening() || alwaysOnCreate || !SignalNetwork.required();
    }

    /** Sends on Create's redstone link network even with cables required: a Panel Relay's bridge to Create. */
    private boolean alwaysOnCreate;

    RodLinks onCreate() {
        alwaysOnCreate = true;
        return this;
    }

    static final int UP = 0, DOWN = 1, HOLD = 2;

    private final BlockEntity owner;
    /** Set for one lying on a desk or board: the blocks whose cables it sends by. */
    java.util.function.Supplier<java.util.List<BlockPos>> points;
    private final NonNullList<ItemStack> items;
    private final Channel[] channels;
    private boolean joined;

    /** One channel per output; a transmitter where the output is given, otherwise a receiver. */
    RodLinks(BlockEntity owner, IntSupplier... outputs) {
        this.owner = owner;
        items = NonNullList.withSize(outputs.length * 2, ItemStack.EMPTY);
        channels = new Channel[outputs.length];
        for (int i = 0; i < outputs.length; i++) channels[i] = new Channel(i, outputs[i]);
    }

    int channelCount() {
        return channels.length;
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

    /** Whether a channel has a frequency set at all. */
    boolean configured(int channel) {
        return channels[channel].configured();
    }

    boolean received(int channel) {
        Channel c = channels[channel];
        return Math.max(c.strength, Math.max(c.ownStrength, c.farStrength)) > 0;
    }

    void join() {
        if (joined || owner.getLevel() == null || owner.getLevel().isClientSide()) return;
        joined = true;
        for (Channel c : channels)
            if (c.configured()) {
                c.onCreate = onCreate(c);
                if (c.onCreate) Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(owner.getLevel(), c);
                Couple<Frequency> key = c.getNetworkKey();
                group(owner.getLevel(), key).add(c);
                refresh(owner.getLevel(), key);
            }
    }

    void leave() {
        if (!joined) return;
        joined = false;
        for (Channel c : channels) {
            if (c.configured()) {
                if (c.onCreate) Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(owner.getLevel(), c);
                Couple<Frequency> key = c.getNetworkKey();
                group(owner.getLevel(), key).remove(c);
                refresh(owner.getLevel(), key);
            }
            c.strength = 0;
            c.ownStrength = 0;
            c.farStrength = 0;
        }
    }

    /** Call after a transmitter's output changed. */
    void transmit() {
        if (!joined) return;
        for (Channel c : channels)
            if (c.configured()) {
                if (c.onCreate) Create.REDSTONE_LINK_NETWORK_HANDLER.updateNetworkOf(owner.getLevel(), c);
                refresh(owner.getLevel(), c.getNetworkKey());
            }
    }

    void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("Links", ContainerHelper.saveAllItems(new CompoundTag(), items, registries));
        // Where each channel was last heard from, so a sender still unloaded after a world load is known
        for (Channel c : channels) {
            if (!c.isListening() || (c.ownFrom.isEmpty() && c.farFrom.isEmpty())) continue;
            long[] at = new long[c.ownFrom.size() + c.farFrom.size()];
            int i = 0;
            for (BlockPos p : c.ownFrom) at[i++] = p.asLong();
            for (BlockPos p : c.farFrom) at[i++] = p.asLong();
            tag.putLongArray("HeardFrom" + c.index, at);
        }
    }

    void load(CompoundTag tag, HolderLookup.Provider registries) {
        items.clear();
        ContainerHelper.loadAllItems(tag.getCompound("Links"), items, registries);
        for (Channel c : channels) {
            java.util.List<BlockPos> heard = new java.util.ArrayList<>();
            for (long at : tag.getLongArray("HeardFrom" + c.index)) heard.add(BlockPos.of(at));
            c.ownFrom = heard;
            c.farFrom = java.util.List.of();
        }
    }

    private final class Channel implements IRedstoneLinkable {
        private final int index;
        private final IntSupplier output;
        private int strength, ownStrength, farStrength;
        private boolean onCreate;
        /** Where the signal was last heard from, while it was on; kept when it goes off. */
        private java.util.List<BlockPos> ownFrom = java.util.List.of(), farFrom = java.util.List.of();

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

        /** The blocks it sends from by cable. */
        java.util.List<BlockPos> points() {
            return RodLinks.this.points != null ? RodLinks.this.points.get() : java.util.List.of(getLocation());
        }

        @Override
        public Couple<Frequency> getNetworkKey() {
            return Couple.create(Frequency.of(items.get(index * 2)), Frequency.of(items.get(index * 2 + 1)));
        }
    }
}
