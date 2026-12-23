package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Turns steam (live or exhaust) back into exactly the water it was boiled from. On its own it barely
 * manages; it needs something to carry the heat away: air from Create fans blowing through it, or
 * cooling water, which leaves warm.
 *
 * <p>Condensers touching each other work as one, like Create's tanks: pipes on any of them reach all
 * of them, and a fan on any side of the group cools the whole group. Each block still keeps its own
 * share of the fluids, so breaking one loses only that block's share.
 */
public class CondenserBlockEntity extends BlockEntity implements IHaveGoggleInformation, Metered {

    private static final int STEAM_CAPACITY = 8000, WATER_CAPACITY = 4000, COOLANT_CAPACITY = 8000;
    /** Steam per tick condensed by still air alone, per block. */
    private static final int BARE = 10;
    /** Steam per tick each fan at full speed adds. */
    private static final int PER_FAN = 100;
    /** Fans count from up to this many blocks away, with nothing but air between. */
    static final int FAN_REACH = 4;
    private static final float FAN_FULL_SPEED = 256f;
    /** Steam per tick the cooling water can take at most, per block, and the cooling water each mB of steam warms. */
    private static final int COOLANT_MAX = 200, COOLANT_PER_STEAM = 2;
    /** The most condensers that join into one. */
    private static final int MAX_CLUSTER = 216;
    private static final int REPORT_TICKS = 20;

    private static int clusterVersion;

    private final FluidTank steamTank = new SteamFluid.MixTank(STEAM_CAPACITY, stack -> isSteam(stack.getFluid()));
    /** What the steam condenses into: water that has been through the reactor, or clean water where the steam was clean. */
    private final FluidTank waterTank = new SteamFluid.MixTank(WATER_CAPACITY,
            stack -> stack.getFluid() == Criticality.CONTAMINATED_WATER_STILL.get() || stack.getFluid() == Fluids.WATER);
    private final FluidTank coolantTank = new FluidTank(COOLANT_CAPACITY, stack -> stack.getFluid() == Fluids.WATER);
    private final FluidTank warmTank = new FluidTank(COOLANT_CAPACITY,
            stack -> stack.getFluid() == Criticality.WARM_WATER_STILL.get());

    /**
     * A group of joined condensers, shared by its blocks. The blocks are looked up once a tick: every
     * pump pushing into the group asks for them, many times a tick, and so does each block itself.
     */
    private static final class Group {
        final int version;
        final List<BlockPos> at;
        long tick = Long.MIN_VALUE;
        List<CondenserBlockEntity> blocks = List.of();

        Group(int version, List<BlockPos> at) {
            this.version = version;
            this.at = at;
        }
    }
    private Group group;
    private long changedAt = Long.MIN_VALUE;

    /** This block's share of the group's fans. */
    private float fanCooling, carry;
    private int condensedThisSecond, lastFlow, lastCapacity;
    /** Steam that came in this second, and per tick over the last one. */
    private int receivedThisSecond, lastReceived;
    /** The group's steam in, per tick over the last second, for a Machine Gauge; server only. */
    private int received;
    // The whole group, as the goggles show it
    private int flow, capacity, fans, size = 1;
    private boolean coolantFlowing;
    /** Whether this block itself had cooling water last second; the group's answer is coolantFlowing. */
    private boolean ownCoolant;
    /**
     * What holds the condensing back, worst first, so the goggles can say what to fix. The group shows
     * the worst any of its blocks has; each block works out its own once a second.
     */
    enum Limit {
        KEEPING_UP, NO_STEAM, AT_LIMIT, COOLANT_SHORT, WARM_FULL, WATER_FULL, COOLANT_FAR;
        String key() { return "limit." + name().toLowerCase(java.util.Locale.ROOT); }
    }
    private Limit limit = Limit.NO_STEAM, ownLimit = Limit.NO_STEAM;
    /** Whether steam was left waiting in the tank at some point this second. */
    private boolean steamWaited;

    /** The group's fluids, as Condenser Ports on any of its blocks see them. */
    private final IFluidHandler handler = new IFluidHandler() {
        @Override public int getTanks() { return 4; }

        @Override public FluidStack getFluidInTank(int tank) {
            FluidStack total = FluidStack.EMPTY;
            for (CondenserBlockEntity be : members()) {
                FluidStack in = be.tank(tank).getFluid();
                if (in.isEmpty()) continue;
                if (total.isEmpty()) total = in.copy();
                else if (FluidStack.isSameFluidSameComponents(total, in)) total.grow(in.getAmount());
            }
            return total;
        }

        @Override public int getTankCapacity(int tank) {
            return members().size() * tank(tank).getCapacity();
        }

        @Override public boolean isFluidValid(int tank, FluidStack stack) {
            return tank == 0 ? steamTank.isFluidValid(stack) : tank == 2 && coolantTank.isFluidValid(stack);
        }

        @Override public int fill(FluidStack resource, FluidAction action) {
            boolean steam = isSteam(resource.getFluid());
            Function<CondenserBlockEntity, FluidTank> which = steam ? be -> be.steamTank
                    : resource.getFluid() == Fluids.WATER ? be -> be.coolantTank : null;
            if (which == null || resource.isEmpty()) return 0;
            // Spread evenly, so every block gets its share to work on
            List<CondenserBlockEntity> all = members();
            int left = resource.getAmount();
            FluidStack part = resource.copy();
            for (int round = 0; round < 2 && left > 0; round++) {
                for (int i = 0; i < all.size() && left > 0; i++) {
                    int share = Math.max(1, Math.ceilDiv(left, all.size() - i));
                    CondenserBlockEntity be = all.get(i);
                    part.setAmount(Math.min(share, left));
                    int filled = which.apply(be).fill(part, action);
                    if (filled > 0 && action.execute()) {
                        be.changed();
                        if (steam) be.receivedThisSecond += filled;
                    }
                    left -= filled;
                }
            }
            return resource.getAmount() - left;
        }

        @Override public FluidStack drain(FluidStack resource, FluidAction action) {
            Function<CondenserBlockEntity, FluidTank> which = resource.getFluid() == contaminated() || resource.getFluid() == Fluids.WATER ? be -> be.waterTank
                    : resource.getFluid() == Criticality.WARM_WATER_STILL.get() ? be -> be.warmTank : null;
            if (which == null || resource.isEmpty()) return FluidStack.EMPTY;
            // Fullest first, so the blocks stay level: a block left full of warm water can't use its
            // cooling water, and one full of condensed water stops condensing
            List<CondenserBlockEntity> all = new ArrayList<>(members());
            all.sort(java.util.Comparator.comparingInt(be -> -which.apply(be).getFluidAmount()));
            int got = 0;
            for (CondenserBlockEntity be : all) {
                if (got >= resource.getAmount()) break;
                FluidStack drained = which.apply(be).drain(resource.copyWithAmount(resource.getAmount() - got), action);
                if (!drained.isEmpty() && action.execute()) be.changed();
                got += drained.getAmount();
            }
            return got == 0 ? FluidStack.EMPTY : resource.copyWithAmount(got);
        }

        @Override public FluidStack drain(int maxDrain, FluidAction action) {
            // Asked for no fluid in particular, it hands out condensed water and warm water in turn
            boolean warmFirst = level != null && level.getGameTime() % 2 == 0;
            Fluid warm = Criticality.WARM_WATER_STILL.get();
            FluidStack held = getFluidInTank(1);
            Fluid made = held.isEmpty() ? contaminated() : held.getFluid();
            Fluid first = warmFirst ? warm : made, second = warmFirst ? made : warm;
            FluidStack drained = drain(new FluidStack(first, maxDrain), action);
            return drained.isEmpty() ? drain(new FluidStack(second, maxDrain), action) : drained;
        }
    };

    public CondenserBlockEntity(BlockPos pos, BlockState state) {
        super(Criticality.CONDENSER_BLOCK_ENTITY.get(), pos, state);
    }

    /** Some group was searched only up to an unloaded chunk: searched again when chunks load. */
    private static volatile boolean cutShort;

    static void chunkLoaded() {
        if (!cutShort) return;
        cutShort = false;
        clusterChanged();
    }

    static void clusterChanged() {
        clusterVersion++;
    }

    private static Fluid contaminated() {
        return Criticality.CONTAMINATED_WATER_STILL.get();
    }

    static boolean isSteam(Fluid fluid) {
        return SteamFluid.live(fluid) || fluid == Criticality.EXHAUST_STEAM_STILL.get() || SteamFluid.clean(fluid);
    }

    private FluidTank tank(int index) {
        return switch (index) {
            case 0 -> steamTank;
            case 1 -> waterTank;
            case 2 -> coolantTank;
            default -> warmTank;
        };
    }

    /** Every condenser joined to this one, this one included, lowest first. */
    private List<CondenserBlockEntity> members() {
        if (level == null) return List.of(this);
        if (group == null || group.version != clusterVersion) group = new Group(clusterVersion, search());
        Group g = group;
        if (g.tick != level.getGameTime()) {
            g.tick = level.getGameTime();
            // At the size limit the blocks don't all see the same group, so each keeps its own
            boolean shared = g.at.size() < MAX_CLUSTER;
            List<CondenserBlockEntity> out = new ArrayList<>(g.at.size());
            for (BlockPos pos : g.at)
                if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof CondenserBlockEntity be) {
                    out.add(be);
                    if (shared) be.group = g;
                }
            g.blocks = out.isEmpty() ? List.of(this) : out;
        }
        return g.blocks;
    }

    /** Marks it to be saved, once a tick at most. Not setChanged, which looks at every neighbour for a comparator. */
    private void changed() {
        if (level == null || changedAt == level.getGameTime()) return;
        changedAt = level.getGameTime();
        level.blockEntityChanged(worldPosition);
    }

    private List<BlockPos> search() {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(worldPosition);
        queue.add(worldPosition);
        while (!queue.isEmpty() && seen.size() < MAX_CLUSTER) {
            BlockPos at = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos next = at.relative(d);
                // Never into an unloaded chunk: the group ends there until it loads
                if (!level.isLoaded(next)) {
                    cutShort = true;
                    continue;
                }
                if (seen.size() < MAX_CLUSTER && !seen.contains(next)
                        && level.getBlockState(next).getBlock() instanceof CondenserBlock) {
                    seen.add(next);
                    queue.add(next);
                }
            }
        }
        List<BlockPos> sorted = new ArrayList<>(seen);
        sorted.sort(BlockPos::compareTo);
        return sorted;
    }

    public void tick() {
        if (level == null) return;
        List<CondenserBlockEntity> all = members();
        boolean leader = all.get(0) == this;
        if (leader && level.getGameTime() % REPORT_TICKS == 0) shareFans(all);

        float air = BARE + fanCooling;
        int byCoolant = Math.min(COOLANT_MAX, Math.min(coolantTank.getFluidAmount(),
                warmTank.getCapacity() - warmTank.getFluidAmount()) / COOLANT_PER_STEAM);
        // Only whole mB of water are made, ten steam each: what the cooling could do but didn't fill a
        // whole one carries over to the next tick, and leftover steam waits in the tank
        float budget = air + byCoolant + carry;
        int water = Math.min((int) Math.min(budget, steamTank.getFluidAmount()) / SteamFluid.STEAM_PER_WATER,
                WATER_CAPACITY - waterTank.getFluidAmount());
        int steam = water * SteamFluid.STEAM_PER_WATER;
        if (steamTank.getFluidAmount() - steam >= SteamFluid.STEAM_PER_WATER) steamWaited = true;
        carry = steamTank.getFluidAmount() - steam >= SteamFluid.STEAM_PER_WATER
                ? Math.min(budget - steam, SteamFluid.STEAM_PER_WATER) : 0f;
        if (water > 0) {
            FluidStack condensed = steamTank.drain(steam, IFluidHandler.FluidAction.EXECUTE);
            waterTank.fill(new FluidStack(SteamFluid.waterOf(condensed.getFluid()), water), IFluidHandler.FluidAction.EXECUTE);
            // Air takes the heat first, carried-over air included; the cooling water carries off the rest,
            // and only cooling water that was there comes out warm
            int warmed = Math.round(Math.max(0f, steam - air - Math.max(0f, budget - air - byCoolant)) * COOLANT_PER_STEAM);
            int used = coolantTank.drain(Math.min(warmed, byCoolant * COOLANT_PER_STEAM), IFluidHandler.FluidAction.EXECUTE).getAmount();
            if (used > 0)
                warmTank.fill(new FluidStack(Criticality.WARM_WATER_STILL.get(), used), IFluidHandler.FluidAction.EXECUTE);
            condensedThisSecond += steam;
            changed();
        }

        if (level.getGameTime() % REPORT_TICKS == 0) {
            lastFlow = Math.round(condensedThisSecond / (float) REPORT_TICKS);
            lastReceived = Math.round(receivedThisSecond / (float) REPORT_TICKS);
            receivedThisSecond = 0;
            lastCapacity = Math.round(air + byCoolant);
            ownLimit = limit(byCoolant);
            condensedThisSecond = 0;
            ownCoolant = byCoolant > 0;
            steamWaited = false;
        }
        // A tick later, so every block of the group has finished its own second first
        if (leader && level.getGameTime() % REPORT_TICKS == 1) report(all);
    }

    /**
     * Whether an Industrial Pump on a pipe line into one of the group's cooling water ports stands
     * outside the simulation distance, and so pumps nothing.
     */
    private boolean pumpAsleep(List<CondenserBlockEntity> all) {
        Set<BlockPos> ports = new HashSet<>();
        for (CondenserBlockEntity be : all)
            for (Direction d : Direction.values()) {
                BlockPos at = be.worldPosition.relative(d);
                BlockState state = level.getBlockState(at);
                if (state.getBlock() instanceof CondenserPortBlock && state.getValue(CondenserPortBlock.MODE) == CondenserPortBlock.Mode.COOLANT_IN)
                    ports.add(at);
            }
        for (BlockPos port : ports)
            for (IndustrialPipes.Outlet o : IndustrialPipes.outlets(level, port))
                if (level.isLoaded(o.pos()) && level.getBlockState(o.pos()).getBlock() instanceof IndustrialPumpBlock && !level.shouldTickBlocksAt(o.pos()))
                    return true;
        return false;
    }

    /** The leader finds the fans around the whole group and gives each block an equal share. */
    private void shareFans(List<CondenserBlockEntity> all) {
        Set<BlockPos> inGroup = new HashSet<>();
        for (CondenserBlockEntity be : all) inGroup.add(be.worldPosition);
        Set<BlockPos> counted = new HashSet<>();
        float cooling = 0;
        for (CondenserBlockEntity be : all) {
            for (Direction d : Direction.values()) {
                if (inGroup.contains(be.worldPosition.relative(d))) continue;
                for (int i = 1; i <= FAN_REACH; i++) {
                    BlockPos at = be.worldPosition.relative(d, i);
                    BlockState state = level.getBlockState(at);
                    if (level.getBlockEntity(at) instanceof EncasedFanBlockEntity fan) {
                        if (state.getValue(DirectionalKineticBlock.FACING).getAxis() == d.getAxis()
                                && fan.getSpeed() != 0 && counted.add(at))
                            cooling += PER_FAN * Math.min(1f, Math.abs(fan.getSpeed()) / FAN_FULL_SPEED);
                        break;
                    }
                    if (!state.isAir()) break;
                }
            }
        }
        for (CondenserBlockEntity be : all) be.fanCooling = cooling / all.size();
        fans = counted.size();
    }

    /** The leader adds up the group's last second and hands the totals to every block for the goggles. */
    private void report(List<CondenserBlockEntity> all) {
        int totalFlow = 0, totalCapacity = 0, totalIn = 0;
        boolean anyCoolant = false;
        Limit worst = Limit.KEEPING_UP;
        for (CondenserBlockEntity be : all) {
            totalIn += be.lastReceived;
            totalFlow += be.lastFlow;
            totalCapacity += be.lastCapacity;
            anyCoolant |= be.ownCoolant;
            if (be.ownLimit.ordinal() > worst.ordinal()) worst = be.ownLimit;
        }
        // A group with no steam at all isn't "keeping up", it's idle
        if (worst == Limit.KEEPING_UP && totalFlow == 0) worst = Limit.NO_STEAM;
        // Short of cooling water with a pump on its line that isn't running: that is likely why
        if (worst == Limit.COOLANT_SHORT && pumpAsleep(all)) worst = Limit.COOLANT_FAR;
        for (CondenserBlockEntity be : all) be.received = totalIn;
        for (CondenserBlockEntity be : all)
            be.show(totalFlow, totalCapacity, fans, all.size(), anyCoolant, worst);
    }

    private Limit limit(int byCoolant) {
        if (WATER_CAPACITY - waterTank.getFluidAmount() < 1) return Limit.WATER_FULL;
        boolean coolantWaiting = coolantTank.getFluidAmount() >= COOLANT_PER_STEAM;
        if (coolantWaiting && warmTank.getCapacity() - warmTank.getFluidAmount() < COOLANT_PER_STEAM) return Limit.WARM_FULL;
        if (!steamWaited) return condensedThisSecond > 0 ? Limit.KEEPING_UP : Limit.NO_STEAM;
        // Steam is waiting: the cooling is the limit, either for want of water or at its most
        if (byCoolant < COOLANT_MAX) return Limit.COOLANT_SHORT;
        return Limit.AT_LIMIT;
    }

    private void show(int flow, int capacity, int fans, int size, boolean coolant, Limit limit) {
        if (flow == this.flow && capacity == this.capacity && fans == this.fans && size == this.size
                && coolant == this.coolantFlowing && limit == this.limit) return;
        this.limit = limit;
        this.flow = flow;
        this.capacity = capacity;
        this.fans = fans;
        this.size = size;
        this.coolantFlowing = coolant;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    public IFluidHandler getFluidHandler() { return handler; }

    /**
     * For a Machine Gauge, the whole group: steam coming in and condensed against what it can
     * condense, the cooling water waiting and the warm water and condensed water backing up.
     */
    @Override
    public boolean running() {
        return flow > 0;
    }

    @Override
    public List<Meter> meters() {
        float most = Math.max(1, capacity);
        return List.of(
                Metered.rate("condenser_steam_in", "STEAM", received, most, Metered.Scale.LOAD),
                Metered.rate("condenser_condensed", "COND", flow, most, Metered.Scale.LOAD),
                Metered.tank("condenser_cold", "COLD", handler, 2, Metered.Scale.SUPPLY),
                Metered.tank("condenser_warm", "WARM", handler, 3, Metered.Scale.BUILDUP),
                Metered.tank("condenser_water", "H2O", handler, 1, Metered.Scale.BUILDUP),
                Metered.tank("condenser_waiting", "WAIT", handler, 0, Metered.Scale.BUILDUP));
    }

    @Override
    public java.util.Collection<BlockPos> signalPoints() {
        return members().stream().map(BlockEntity::getBlockPos).toList();
    }

    @Override
    public Component meteredName() {
        return Component.translatable(size > 1 ? "criticality.condenser.title_group"
                : "criticality.condenser.title", size);
    }

    /** The group's tanks to look at, for Jade and the like: nothing goes in or out this way. */
    public IFluidHandler getReadOnlyHandler() {
        return new IFluidHandler() {
            @Override public int getTanks() { return handler.getTanks(); }
            @Override public FluidStack getFluidInTank(int tank) { return handler.getFluidInTank(tank); }
            @Override public int getTankCapacity(int tank) { return handler.getTankCapacity(tank); }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return false; }
            @Override public int fill(FluidStack resource, FluidAction action) { return 0; }
            @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
            @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
        };
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        tooltip.add(Component.literal("    ").append(Component.translatable(size > 1
                ? "criticality.condenser.title_group" : "criticality.condenser.title", size)));
        tooltip.add(line("flow", ChatFormatting.GRAY, flow, capacity));
        tooltip.add(line(fans > 0 ? "fans" : "no_fans", fans > 0 ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY, fans));
        tooltip.add(line(coolantFlowing ? "coolant" : "no_coolant",
                coolantFlowing ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY, COOLANT_PER_STEAM));
        tooltip.add(line(limit.key(), switch (limit) {
            case KEEPING_UP -> ChatFormatting.GREEN;
            case NO_STEAM -> ChatFormatting.DARK_GRAY;
            case AT_LIMIT, COOLANT_SHORT, COOLANT_FAR -> ChatFormatting.GOLD;
            case WARM_FULL, WATER_FULL -> ChatFormatting.RED;
        }));
        return GoggleText.wrap(tooltip);
    }

    private static Component line(String key, ChatFormatting color, Object... args) {
        return Component.literal("    ").append(Component.translatable("criticality.condenser." + key, args)
                .withStyle(color));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("steamTank", steamTank.writeToNBT(registries, new CompoundTag()));
        tag.put("waterTank", waterTank.writeToNBT(registries, new CompoundTag()));
        tag.put("coolantTank", coolantTank.writeToNBT(registries, new CompoundTag()));
        tag.put("warmTank", warmTank.writeToNBT(registries, new CompoundTag()));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("steamTank")) steamTank.readFromNBT(registries, tag.getCompound("steamTank"));
        if (tag.contains("waterTank")) {
            // Condensers saved before contaminated water existed hold plain water here
            FluidTank old = new FluidTank(WATER_CAPACITY);
            old.readFromNBT(registries, tag.getCompound("waterTank"));
            waterTank.setFluid(old.isEmpty() ? FluidStack.EMPTY : new FluidStack(contaminated(), old.getFluidAmount()));
        }
        if (tag.contains("coolantTank")) coolantTank.readFromNBT(registries, tag.getCompound("coolantTank"));
        if (tag.contains("warmTank")) warmTank.readFromNBT(registries, tag.getCompound("warmTank"));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putInt("Flow", flow);
        tag.putInt("Capacity", capacity);
        tag.putInt("Fans", fans);
        tag.putInt("Size", size);
        tag.putBoolean("Coolant", coolantFlowing);
        tag.putInt("Limit", limit.ordinal());
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        flow = tag.getInt("Flow");
        capacity = tag.getInt("Capacity");
        fans = tag.getInt("Fans");
        size = Math.max(1, tag.getInt("Size"));
        coolantFlowing = tag.getBoolean("Coolant");
        limit = Limit.values()[Math.floorMod(tag.getInt("Limit"), Limit.values().length)];
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        handleUpdateTag(packet.getTag(), registries);
    }
}
