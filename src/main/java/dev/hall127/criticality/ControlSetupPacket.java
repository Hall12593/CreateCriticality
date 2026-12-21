package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

/** Setting up one control on a panel: to the player, its name and what it can work; back, what the player wrote and ticked. */
public final class ControlSetupPacket {

    private ControlSetupPacket() {}

    /** Longest name of a control, and the most things listed. */
    static final int MAX = 32, MOST_LISTED = 256;

    public record Open(BlockPos pos, int slot, String name, boolean emergency, boolean swapped, List<BlockPos> links, List<CustomAnnunciator.Machine> machines) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "control_setup_open"));
        public static final StreamCodec<FriendlyByteBuf, Open> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.pos).writeByte(p.slot);
                    buf.writeUtf(p.name, MAX * 4).writeBoolean(p.emergency).writeBoolean(p.swapped);
                    buf.writeCollection(p.links, (b, at) -> b.writeBlockPos(at));
                    buf.writeCollection(p.machines, CustomAnnunciatorPacket::write);
                },
                buf -> new Open(buf.readBlockPos(), buf.readByte(), buf.readUtf(MAX * 4), buf.readBoolean(), buf.readBoolean(), buf.readList(b -> b.readBlockPos()), buf.readList(CustomAnnunciatorPacket::read)));

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    public record Set(BlockPos pos, int slot, String name, boolean emergency, boolean swapped, List<BlockPos> links) implements CustomPacketPayload {
        public static final Type<Set> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "control_setup_set"));
        public static final StreamCodec<FriendlyByteBuf, Set> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.pos).writeByte(p.slot);
                    buf.writeUtf(p.name, MAX * 4).writeBoolean(p.emergency).writeBoolean(p.swapped);
                    buf.writeCollection(p.links, (b, at) -> b.writeBlockPos(at));
                },
                buf -> new Set(buf.readBlockPos(), buf.readByte(), buf.readUtf(MAX * 4), buf.readBoolean(), buf.readBoolean(),
                        buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, PanelControls.MOST), b -> b.readBlockPos())));

        @Override
        public Type<Set> type() {
            return TYPE;
        }

        static void handle(Set p, IPayloadContext ctx) {
            Player player = ctx.player();
            if (p.slot >= 0 && p.slot < 4 && player.level() instanceof ServerLevel level && level.isLoaded(p.pos) && player.mayBuild()
                    && player.distanceToSqr(p.pos.getCenter()) <= 100) set(level, p);
        }
    }

    /** Server: shows the player the name of a control and all it can work. */
    static void open(ServerPlayer player, PanelControls.PanelBlockEntity panel, int index) {
        if (!player.mayBuild() || !(panel.getLevel() instanceof ServerLevel level)) return;
        PanelControls.Slot slot = panel.slots[index];
        PacketDistributor.sendToPlayer(player, new Open(panel.getBlockPos(), index, slot.name, slot.emergency, slot.swapped, slot.at(),
                slot.kind == PanelControls.Kind.SCRAM ? List.of() : machines(level, panel.points(), panel.getBlockPos(), slot.at())));
    }

    /** Everything a control at these blocks can work, with what it works already. */
    static List<CustomAnnunciator.Machine> machines(ServerLevel level, List<BlockPos> from, BlockPos near, List<BlockPos> chosen) {
        java.util.Set<BlockPos> places = new LinkedHashSet<>(chosen);
        List<BlockPos> network = new ArrayList<>();
        if (SignalNetwork.required()) {
            List<ReactorControllerBlockEntity> reactors = SignalNetwork.reactors(level, from);
            for (List<BlockPos> group : SignalNetwork.groups(level))
                if (group.stream().anyMatch(p -> from.contains(p) || reactors.stream().anyMatch(r -> r.isWallBlock(p)))) network.addAll(group);
            // What is built into a reactor's wall is reached through its Data Port, without a cable of its own
            for (ReactorControllerBlockEntity reactor : reactors) around(level, reactor.getBlockPos(), 1).stream().filter(reactor::isWallBlock).forEach(network::add);
        } else network.addAll(around(level, near, 4));
        for (BlockPos p : network) if (places.size() < MOST_LISTED && PanelControls.target(level, p) != null) places.add(p.immutable());
        List<CustomAnnunciator.Machine> found = new ArrayList<>();
        for (BlockPos p : places) {
            PanelControls.Target target = PanelControls.target(level, p);
            found.add(target == null || Metered.at(level, p) != null ? CustomAnnunciator.read(level, from, p, true)
                    : new CustomAnnunciator.Machine(p, CustomAnnunciator.called(level, p), !SignalNetwork.reaches(level, from, p) ? MimicLive.LOST : target.on() ? MimicLive.ON : MimicLive.OFF, List.of()));
        }
        found.sort(Comparator.<CustomAnnunciator.Machine>comparingInt(m -> m.name().indexOf('\t') < 0 ? 0 : 1).thenComparing(CustomAnnunciator.Machine::name, String.CASE_INSENSITIVE_ORDER));
        return found;
    }

    /** Every block entity in the loaded chunks so far around. */
    private static Collection<BlockPos> around(ServerLevel level, BlockPos pos, int chunks) {
        List<BlockPos> all = new ArrayList<>();
        ChunkPos middle = new ChunkPos(pos);
        for (int x = -chunks; x <= chunks; x++)
            for (int z = -chunks; z <= chunks; z++)
                if (level.getChunkSource().getChunkNow(middle.x + x, middle.z + z) instanceof LevelChunk chunk) all.addAll(chunk.getBlockEntities().keySet());
        return all;
    }

    static void set(ServerLevel level, Set p) {
        if (!(PanelControls.panel(level, p.pos) instanceof PanelControls.PanelBlockEntity panel) || panel.slots[p.slot] == null) return;
        panel.name(p.slot, p.name);
        panel.options(p.slot, p.emergency, p.swapped);
        List<BlockPos> had = panel.slots[p.slot].at();
        // One out of reach now stays if it was there before
        panel.link(p.slot, p.links.stream().map(BlockPos::immutable).distinct()
                .filter(at -> had.contains(at) || PanelControls.target(level, at) != null && SignalNetwork.reaches(level, panel.points(), at)).toList());
    }
}
