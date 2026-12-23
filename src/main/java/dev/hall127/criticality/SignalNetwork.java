package dev.hall127.criticality;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The plant's signal network: Signal Cables strung between Cable Hubs and the instruments. Rod
 * Levers reach their drives, and gauges, Core Heat Displays, alarms and Black Boxes away from the
 * reactor read it, only through it. Every cable has a hub at one end at least; an instrument
 * touching a hub (or fixed onto one) is on it without a cable, and hubs touching each other join.
 *
 * <p>The cables are kept for the whole dimension, not in the blocks, so a network still holds
 * where it runs through chunks that are not loaded.
 */
public final class SignalNetwork extends SavedData {

    /** Blocks a Signal Cable can be strung to. */
    static final TagKey<Block> DEVICES = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "signal_devices"));
    /** Cables a hub, and an instrument, can hold. */
    static final int HUB_CABLES = 16, DEVICE_CABLES = 4;
    /** Blocks of span one Signal Cable item makes. */
    static final int BLOCKS_PER_ITEM = 4;

    /** Each cable once, as its two ends with the lower one first. */
    record Wire(BlockPos a, BlockPos b) {
        static Wire of(BlockPos x, BlockPos y) {
            return x.asLong() <= y.asLong() ? new Wire(x.immutable(), y.immutable()) : new Wire(y.immutable(), x.immutable());
        }

        BlockPos other(BlockPos end) {
            return end.equals(a) ? b : a;
        }

        int cost() {
            return Math.max(1, (int) Math.ceil(Math.sqrt(a.distSqr(b)) / BLOCKS_PER_ITEM));
        }
    }

    private final Set<Wire> wires = new LinkedHashSet<>();
    /** Every hub, with the faces (bit per Direction) where an instrument or another hub touches it. */
    private final Map<BlockPos, Integer> hubs = new HashMap<>();
    /** Working radio masts, as their bases report them each second; not saved. */
    private final Map<BlockPos, Radio.Station> stations = new HashMap<>();
    /** High voltage breakers set as non-essential: the annunciator does not mind them standing open. */
    private final Set<BlockPos> quiet = new HashSet<>();
    /** What Mimic Boards call the machines drawn on them, as the boards report it; not saved. */
    private final Map<BlockPos, String> names = new HashMap<>();
    // Which network each position is on, worked out again after any change
    private Map<BlockPos, Integer> component;
    private Map<Integer, List<BlockPos>> members;
    private ServerLevel level;

    static SignalNetwork of(ServerLevel level) {
        SignalNetwork net = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(SignalNetwork::new,
                SignalNetwork::load, null), Criticality.MODID + "_signal");
        net.level = level;
        return net;
    }

    /** Whether instruments need the cables; off, everything works over the air as before. */
    static boolean required() {
        return Config.SIGNAL_CABLES_REQUIRED.get();
    }

    /**
     * Whether a and b are on one network (always true with cables not required). A reactor joins
     * the networks wired to its Data Ports and computers into one, as a hub would: a reactor's
     * ports all lead to the same control room.
     */
    static boolean connected(Level level, BlockPos a, BlockPos b) {
        if (!required()) return true;
        if (!(level instanceof ServerLevel server) || a == null || b == null) return false;
        Map<BlockPos, Integer> c = of(server).components();
        Integer x = c.get(a), y = c.get(b);
        if (x == null || y == null) return false;
        if (x.equals(y)) return true;
        List<ReactorControllerBlockEntity> mine = reactors(level, List.of(a));
        if (mine.isEmpty()) return false;
        for (ReactorControllerBlockEntity r : reactors(level, List.of(b))) if (mine.contains(r)) return true;
        return false;
    }

    /** Whether any of these positions (one instrument made of several blocks) reaches b. */
    static boolean connected(Level level, Collection<BlockPos> from, BlockPos b) {
        for (BlockPos a : from) if (connected(level, a, b)) return true;
        return false;
    }

    /** Everything on the network of pos, itself included; empty when it is on none. */
    static List<BlockPos> network(ServerLevel level, BlockPos pos) {
        SignalNetwork net = of(level);
        Integer id = net.components().get(pos);
        return id == null ? List.of() : net.members.get(id);
    }

    /** Every network, as the positions on it. */
    static Collection<List<BlockPos>> groups(ServerLevel level) {
        SignalNetwork net = of(level);
        net.components();
        return net.members.values();
    }

    /** Whether a cable comes to this block, or a hub touches it. */
    static boolean cabled(Level level, BlockPos pos) {
        return level instanceof ServerLevel server && of(server).components().containsKey(pos);
    }

    static boolean isDevice(BlockState state) {
        return state.is(DEVICES);
    }

    static boolean isHub(BlockState state) {
        return state.getBlock() instanceof HubBlock;
    }

    /** A block a cable may run to from an instrument: a hub, or a reactor's Data Port. */
    static boolean isJunction(BlockState state) {
        return isHub(state) || state.getBlock() instanceof DataPortBlock || state.getBlock() instanceof Radio.BaseBlock;
    }

    /** Where a reactor talks to the network: a Data Port in its wall, or one of its computers. */
    private static boolean dataPoint(Level level, ReactorControllerBlockEntity reactor, BlockPos pos) {
        return reactor.isWallBlock(pos) && (level.getBlockState(pos).getBlock() instanceof DataPortBlock || reactor.hasComputer(pos));
    }

    /** The reactors whose Data Port (or computer) is on the network of any of these positions. */
    static List<ReactorControllerBlockEntity> reactors(Level level, Collection<BlockPos> from) {
        List<ReactorControllerBlockEntity> found = new ArrayList<>();
        if (!(level instanceof ServerLevel server)) return found;
        SignalNetwork net = of(server);
        Map<BlockPos, Integer> ids = net.components();
        for (BlockPos a : from) {
            Integer id = ids.get(a);
            if (id == null) continue;
            for (ReactorControllerBlockEntity r : net.reactorsOn(id))
                if (!r.isRemoved() && r.formed() && !found.contains(r)) found.add(r);
        }
        return found;
    }

    /** The reactors on each network, looked up once a tick: every gauge and drive of a plant asks for them. */
    private final Map<Integer, List<ReactorControllerBlockEntity>> reactorsOn = new HashMap<>();
    private long reactorsAt = Long.MIN_VALUE;

    private List<ReactorControllerBlockEntity> reactorsOn(int id) {
        if (reactorsAt != level.getGameTime()) {
            reactorsAt = level.getGameTime();
            reactorsOn.clear();
        }
        List<ReactorControllerBlockEntity> known = reactorsOn.get(id);
        if (known != null) return known;
        List<ReactorControllerBlockEntity> found = new ArrayList<>();
        for (BlockPos p : members.get(id)) {
            if (!level.isLoaded(p)) continue;
            BlockState state = level.getBlockState(p);
            if (!(state.getBlock() instanceof DataPortBlock) && !(state.getBlock() instanceof ReactorComputerBlock)) continue;
            ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, p);
            if (reactor != null && !found.contains(reactor) && dataPoint(level, reactor, p)) found.add(reactor);
        }
        reactorsOn.put(id, found);
        return found;
    }

    /** The one reactor these positions' network reaches, or null for none or several. */
    static ReactorControllerBlockEntity onlyReactor(Level level, Collection<BlockPos> from) {
        List<ReactorControllerBlockEntity> found = reactors(level, from);
        return found.size() == 1 ? found.get(0) : null;
    }

    /**
     * Whether a signal from these positions gets to target: on the same network, or target is
     * part of a reactor (a drive, its computer) whose Data Port is on their network. Always
     * true with cables not required.
     */
    static boolean reaches(Level level, Collection<BlockPos> from, BlockPos target) {
        if (!required()) return true;
        if (target == null) return false;
        if (reachesAny(level, target, from)) return true;
        if (!level.isLoaded(target)) return false;
        ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, target);
        return reactor != null && reactors(level, from).contains(reactor);
    }

    static boolean reaches(Level level, BlockPos from, BlockPos target) {
        return reaches(level, List.of(from), target);
    }

    /**
     * Whether from is on one network with any of targets (the blocks of one machine), or joined to
     * it through a reactor as {@link #connected} allows. Each network is looked at once, so a big
     * condenser group costs little more than one block.
     */
    static boolean reachesAny(Level level, BlockPos from, Collection<BlockPos> targets) {
        if (!required()) return true;
        if (!(level instanceof ServerLevel server) || from == null) return false;
        Map<BlockPos, Integer> c = of(server).components();
        Integer mine = c.get(from);
        if (mine == null) return false;
        Map<Integer, BlockPos> others = new HashMap<>();
        for (BlockPos p : targets) {
            Integer id = c.get(p);
            if (id == null) continue;
            if (id.equals(mine)) return true;
            others.putIfAbsent(id, p);
        }
        if (others.isEmpty()) return false;
        List<ReactorControllerBlockEntity> reactors = reactors(level, List.of(from));
        if (reactors.isEmpty()) return false;
        for (BlockPos p : others.values())
            for (ReactorControllerBlockEntity r : reactors(level, List.of(p))) if (reactors.contains(r)) return true;
        return false;
    }

    // ── Changes ───────────────────────────────────────────────────────────────

    int cablesAt(BlockPos pos) {
        int count = 0;
        for (Wire w : wires) if (w.a().equals(pos) || w.b().equals(pos)) count++;
        return count;
    }

    boolean has(Wire wire) {
        return wires.contains(wire);
    }

    void add(Wire wire) {
        wires.add(wire);
        changed();
    }

    /** Takes away every cable ending at pos and gives back how many Signal Cable items they were. */
    int cut(BlockPos pos) {
        int items = 0;
        for (Wire w : List.copyOf(wires))
            if (w.a().equals(pos) || w.b().equals(pos)) {
                wires.remove(w);
                items += w.cost();
            }
        if (items > 0) changed();
        return items;
    }

    void hub(BlockPos pos, int touching) {
        Integer old = hubs.put(pos.immutable(), touching);
        if (old == null || old != touching) changed();
    }

    boolean quiet(BlockPos breaker) {
        return quiet.contains(breaker);
    }

    void quiet(BlockPos breaker, boolean set) {
        if (set ? quiet.add(breaker.immutable()) : quiet.remove(breaker)) setDirty();
    }

    /** A breaker's name from a Mimic Board, or its position. */
    String name(BlockPos breaker) {
        return names.getOrDefault(breaker, breaker.getX() + ", " + breaker.getY() + ", " + breaker.getZ());
    }

    /** A machine's name from a Mimic Board, or null. */
    String named(BlockPos machine) {
        return names.get(machine);
    }

    void name(BlockPos machine, String name) {
        name(machine, name, OWN);
    }

    void name(BlockPos machine, String name, int rank) {
        names.put(machine.immutable(), name);
        ranks.put(machine.immutable(), rank);
    }

    /** How much the name of a machine counts: a meter on it names it least, then a bank it is in, then a symbol of its own. */
    static final int METER = 0, BANK = 1, OWN = 2;
    private final Map<BlockPos, Integer> ranks = new java.util.HashMap<>();

    int rank(BlockPos machine) {
        return ranks.getOrDefault(machine, METER);
    }

    /** Sets or (null) clears what the radio mast standing on pos reaches. */
    void station(BlockPos pos, Radio.Station station) {
        Radio.Station old = station == null ? stations.remove(pos) : stations.put(pos.immutable(), station);
        if (!java.util.Objects.equals(old, station)) changed();
    }

    /** Whether two masts hear each other: one channel, and each within the other's range. */
    private static boolean hear(BlockPos a, Radio.Station x, BlockPos b, Radio.Station y) {
        if (a.equals(b) || x.channel() != y.channel()) return false;
        double r = Math.min(x.range(), y.range());
        return a.distSqr(b) <= r * r;
    }

    /**
     * Whether a receiver on channel at pos picks up a mast's broadcast that carries target's
     * signal: a working mast on that channel within its range of pos, whose network reaches target.
     */
    static boolean hears(Level level, BlockPos pos, int channel, BlockPos target) {
        if (!required()) return true;
        if (target == null) return false;
        for (Radio.Signal s : signals(level, pos, channel))
            if (reaches(level, s.base(), target)) return true;
        return false;
    }

    /** Every mast on channel a receiver at pos picks up, walls counted, strongest first. */
    static List<Radio.Signal> signals(Level level, BlockPos pos, int channel) {
        List<Radio.Signal> found = new ArrayList<>();
        if (!(level instanceof ServerLevel server)) return found;
        for (var e : of(server).stations.entrySet()) {
            if (e.getValue().channel() != channel) continue;
            Radio.Signal s = Radio.signal(level, pos, e.getKey(), e.getValue());
            if (s != null) found.add(s);
        }
        found.sort((a, b) -> Float.compare(b.strength(), a.strength()));
        return found;
    }

    /** How many other masts the one on pos hears. */
    int radioLinks(BlockPos pos) {
        Radio.Station self = stations.get(pos);
        if (self == null) return 0;
        int n = 0;
        for (var e : stations.entrySet()) if (hear(pos, self, e.getKey(), e.getValue())) n++;
        return n;
    }

    void unhub(BlockPos pos) {
        if (hubs.remove(pos) != null) changed();
    }

    /** Goes up with every change to any network, for those that keep where their cables are for a while. */
    static int changes;

    private void changed() {
        changes++;
        component = null;
        members = null;
        reactorsOn.clear();
        setDirty();
        if (level != null) {
            sync(level);
            RodLinks.refreshAll(level);
        }
    }

    private Map<BlockPos, Integer> components() {
        if (component != null) return component;
        // Union-find over cable ends and hubs with what touches them
        Map<BlockPos, BlockPos> parent = new HashMap<>();
        for (Wire w : wires) union(parent, w.a(), w.b());
        hubs.forEach((hub, touching) -> {
            find(parent, hub);
            for (Direction d : Direction.values())
                if ((touching & (1 << d.ordinal())) != 0) union(parent, hub, hub.relative(d));
        });
        List<Map.Entry<BlockPos, Radio.Station>> masts = List.copyOf(stations.entrySet());
        for (int i = 0; i < masts.size(); i++) {
            find(parent, masts.get(i).getKey());
            for (int j = i + 1; j < masts.size(); j++)
                if (hear(masts.get(i).getKey(), masts.get(i).getValue(), masts.get(j).getKey(), masts.get(j).getValue()))
                    union(parent, masts.get(i).getKey(), masts.get(j).getKey());
        }
        Map<BlockPos, Integer> ids = new HashMap<>();
        Map<Integer, List<BlockPos>> groups = new HashMap<>();
        Map<BlockPos, Integer> rootIds = new HashMap<>();
        for (BlockPos pos : parent.keySet()) {
            int id = rootIds.computeIfAbsent(find(parent, pos), r -> rootIds.size());
            ids.put(pos, id);
            groups.computeIfAbsent(id, k -> new ArrayList<>()).add(pos);
        }
        component = ids;
        members = groups;
        return ids;
    }

    private static BlockPos find(Map<BlockPos, BlockPos> parent, BlockPos pos) {
        BlockPos p = parent.computeIfAbsent(pos, k -> k);
        while (!p.equals(parent.get(p))) {
            BlockPos up = parent.get(parent.get(p));
            parent.put(p, up);
            p = up;
        }
        return p;
    }

    private static void union(Map<BlockPos, BlockPos> parent, BlockPos a, BlockPos b) {
        BlockPos ra = find(parent, a), rb = find(parent, b);
        if (!ra.equals(rb)) parent.put(ra, rb);
    }

    /** Faces of a hub where an instrument or another hub touches it. */
    static int touching(BlockGetter level, BlockPos hub) {
        int mask = 0;
        for (Direction d : Direction.values())
            if (isDevice(level.getBlockState(hub.relative(d)))) mask |= 1 << d.ordinal();
        return mask;
    }

    /**
     * Every two seconds, drops the cables of instruments no longer there (broken, blown up or
     * replaced), where their chunks are loaded.
     */
    private void validate() {
        Set<BlockPos> gone = new HashSet<>();
        for (Wire w : wires)
            for (BlockPos end : List.of(w.a(), w.b()))
                if (level.isLoaded(end) && !isDevice(level.getBlockState(end))) gone.add(end);
        for (BlockPos end : gone) drop(level, end, cut(end));
        for (BlockPos hub : List.copyOf(hubs.keySet()))
            if (level.isLoaded(hub) && !isHub(level.getBlockState(hub))) unhub(hub);
        for (BlockPos mast : List.copyOf(stations.keySet()))
            if (!level.isLoaded(mast) || !(level.getBlockState(mast).getBlock() instanceof Radio.BaseBlock)) station(mast, null);
    }

    static void drop(Level level, BlockPos at, int items) {
        while (items > 0) {
            int n = Math.min(64, items);
            Block.popResource(level, at, new ItemStack(Criticality.SIGNAL_CABLE.get(), n));
            items -= n;
        }
    }

    // ── Saving ────────────────────────────────────────────────────────────────

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        long[] ends = new long[wires.size() * 2];
        int i = 0;
        for (Wire w : wires) {
            ends[i++] = w.a().asLong();
            ends[i++] = w.b().asLong();
        }
        tag.putLongArray("Wires", ends);
        ListTag list = new ListTag();
        hubs.forEach((pos, touching) -> {
            CompoundTag hub = new CompoundTag();
            hub.putLong("Pos", pos.asLong());
            hub.putInt("Touching", touching);
            list.add(hub);
        });
        tag.put("Hubs", list);
        tag.putLongArray("QuietBreakers", quiet.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }

    private static SignalNetwork load(CompoundTag tag, HolderLookup.Provider registries) {
        SignalNetwork net = new SignalNetwork();
        long[] ends = tag.getLongArray("Wires");
        for (int i = 0; i + 1 < ends.length; i += 2) net.wires.add(Wire.of(BlockPos.of(ends[i]), BlockPos.of(ends[i + 1])));
        for (Tag t : tag.getList("Hubs", Tag.TAG_COMPOUND)) {
            CompoundTag hub = (CompoundTag) t;
            net.hubs.put(BlockPos.of(hub.getLong("Pos")), hub.getInt("Touching"));
        }
        for (long p : tag.getLongArray("QuietBreakers")) net.quiet.add(BlockPos.of(p));
        return net;
    }

    // ── Telling the clients where to draw cables ──────────────────────────────

    public record WiresPacket(List<Long> ends) implements CustomPacketPayload {
        public static final Type<WiresPacket> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "signal_wires"));
        public static final StreamCodec<FriendlyByteBuf, WiresPacket> STREAM_CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeVarInt(packet.ends().size());
                    for (long end : packet.ends()) buf.writeLong(end);
                },
                buf -> {
                    int n = buf.readVarInt();
                    List<Long> ends = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) ends.add(buf.readLong());
                    return new WiresPacket(ends);
                });

        @Override
        public Type<WiresPacket> type() {
            return TYPE;
        }
    }

    private WiresPacket packet() {
        List<Long> ends = new ArrayList<>(wires.size() * 2);
        for (Wire w : wires) {
            ends.add(w.a().asLong());
            ends.add(w.b().asLong());
        }
        return new WiresPacket(ends);
    }

    private static void sync(ServerLevel level) {
        WiresPacket packet = of(level).packet();
        for (ServerPlayer player : level.players())
            if (player.connection != null && player.connection.hasChannel(WiresPacket.TYPE)) PacketDistributor.sendToPlayer(player, packet);
    }

    @EventBusSubscriber(modid = Criticality.MODID)
    public static final class Events {
        private Events() {}

        @SubscribeEvent
        public static void onLevelUnload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
            if (event.getLevel() instanceof ServerLevel level) RodLinks.forget(level);
        }

        @SubscribeEvent
        public static void onLevelTick(LevelTickEvent.Post event) {
            if (event.getLevel() instanceof ServerLevel level && level.tickRateManager().runsNormally() && level.getGameTime() % 40 == 0) {
                SignalNetwork net = of(level);
                if (!net.wires.isEmpty() || !net.hubs.isEmpty() || !net.stations.isEmpty()) {
                    net.validate();
                    // Reactors form and break without the network changing: look again now and then
                    if (required()) RodLinks.refreshAll(level);
                }
            }
        }

        private static void send(net.minecraft.world.entity.player.Player player) {
            // Fake and test players have no channel for it
            if (player instanceof ServerPlayer sp && sp.connection != null && sp.connection.hasChannel(WiresPacket.TYPE))
                PacketDistributor.sendToPlayer(sp, of(sp.serverLevel()).packet());
        }

        @SubscribeEvent
        public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            send(event.getEntity());
        }

        @SubscribeEvent
        public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            send(event.getEntity());
        }

        @SubscribeEvent
        public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
            send(event.getEntity());
        }
    }

    // ── The Cable Hub ─────────────────────────────────────────────────────────

    /** A junction box: up to sixteen cables meet in it, and instruments fixed onto it join without one. */
    public static class HubBlock extends Block {
        private static final VoxelShape SHAPE = Block.box(3, 3, 3, 13, 13, 13);

        public HubBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (level instanceof ServerLevel server && !old.is(this)) of(server).hub(pos, touching(level, pos));
        }

        @Override
        protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
            super.neighborChanged(state, level, pos, block, from, moving);
            if (level instanceof ServerLevel server) of(server).hub(pos, touching(level, pos));
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (level instanceof ServerLevel server && !newState.is(this)) {
                SignalNetwork net = of(server);
                net.unhub(pos);
                drop(level, pos, net.cut(pos));
            }
            super.onRemove(state, level, pos, newState, moving);
        }
    }

    // ── The Reactor Data Port ─────────────────────────────────────────────────

    /**
     * Part of a reactor wall: the reactor's terminal on the signal network. Cables plug straight
     * into it, and through it the network reaches the reactor's drives and readings.
     */
    public static class DataPortBlock extends Block {
        public DataPortBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (level instanceof ServerLevel server && !newState.is(this)) drop(level, pos, of(server).cut(pos));
            super.onRemove(state, level, pos, newState, moving);
        }

        // The reactor takes a moment to see a new wall block: say how it went once it has
        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (!level.isClientSide() && !old.is(this)) level.scheduleTick(pos, this, 40);
        }

        @Override
        protected void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
            Player player = level.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 12, false);
            if (player != null) player.displayClientMessage(status(level, pos), true);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                                   net.minecraft.world.phys.BlockHitResult hit) {
            if (!level.isClientSide()) player.displayClientMessage(status(level, pos), true);
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        private static Component status(Level level, BlockPos pos) {
            ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(level, pos);
            return reactor != null
                    ? Component.translatable("criticality.data_port.connected", of((ServerLevel) level).cablesAt(pos))
                            .withStyle(ChatFormatting.GREEN)
                    : Component.translatable("criticality.data_port.not_in_face").withStyle(ChatFormatting.GOLD);
        }
    }

    // ── The Signal Cable ──────────────────────────────────────────────────────

    /**
     * Click one end, then the other: a hub and an instrument, or two hubs. A span takes one
     * cable per four blocks. Sneak-click a block to cut every cable from it.
     */
    public static class CableItem extends Item {
        public CableItem(Properties properties) {
            super(properties);
        }

        static BlockPos from(ItemStack stack) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            return tag.contains("From") ? BlockPos.of(tag.getLong("From")) : null;
        }

        private static void setFrom(ItemStack stack, BlockPos pos) {
            if (pos == null) CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove("From"));
            else CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putLong("From", pos.asLong()));
        }

        @Override
        public boolean isFoil(ItemStack stack) {
            return from(stack) != null;
        }

        // Before the block's own use: a lever, gauge panel or computer would otherwise take the click
        @Override
        public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Player player = context.getPlayer();
            BlockState state = level.getBlockState(pos);
            if (!isDevice(state)) return InteractionResult.PASS;
            if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
            SignalNetwork net = of(server);

            if (player != null && player.isShiftKeyDown()) {
                int items = net.cut(pos);
                setFrom(stack, null);
                if (items > 0) {
                    drop(level, pos, items);
                    level.playSound(null, pos, SoundEvents.SHEEP_SHEAR, SoundSource.BLOCKS, 0.8f, 1.2f);
                }
                tell(player, items > 0 ? "cut" : "nothing_to_cut", items > 0 ? ChatFormatting.YELLOW : ChatFormatting.GRAY);
                return InteractionResult.SUCCESS;
            }

            BlockPos from = from(stack);
            if (from == null || from.equals(pos) || !isDevice(level.getBlockState(from))) {
                if (net.cablesAt(pos) >= (isJunction(state) ? HUB_CABLES : DEVICE_CABLES)) {
                    tell(player, "full", ChatFormatting.RED);
                    return InteractionResult.FAIL;
                }
                setFrom(stack, pos);
                tell(player, "started", ChatFormatting.AQUA);
                return InteractionResult.SUCCESS;
            }

            Wire wire = Wire.of(from, pos);
            String problem = null;
            int span = Config.SIGNAL_CABLE_SPAN.get();
            if (!isJunction(state) && !isJunction(level.getBlockState(from))) problem = "needs_hub";
            else if (net.has(wire)) problem = "already";
            else if (from.distSqr(pos) > (double) span * span) problem = "too_far";
            else if (net.cablesAt(pos) >= (isJunction(state) ? HUB_CABLES : DEVICE_CABLES)) problem = "full";
            else if (player != null && !player.getAbilities().instabuild && stack.getCount() < wire.cost()) problem = "not_enough";
            if (problem != null) {
                if (problem.equals("too_far")) tell(player, problem, ChatFormatting.RED, span);
                else if (problem.equals("not_enough")) tell(player, problem, ChatFormatting.RED, wire.cost());
                else tell(player, problem, ChatFormatting.RED);
                if (!problem.equals("not_enough")) setFrom(stack, null);
                return InteractionResult.FAIL;
            }
            setFrom(stack, null);
            if (player == null || !player.getAbilities().instabuild) stack.shrink(wire.cost());
            net.add(wire);
            Milestones.reached(player, "cable");
            level.playSound(null, pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.8f, 1f);
            tell(player, "connected", ChatFormatting.GREEN, wire.cost());
            return InteractionResult.SUCCESS;
        }

        private static void tell(Player player, String key, ChatFormatting color, Object... args) {
            if (player != null) player.displayClientMessage(Component.translatable(
                    "criticality.signal_cable." + key, args).withStyle(color), true);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            BlockPos from = from(stack);
            if (from != null) tooltip.add(Component.translatable("criticality.signal_cable.from",
                    from.getX(), from.getY(), from.getZ()).withStyle(ChatFormatting.AQUA));
        }
    }
}
