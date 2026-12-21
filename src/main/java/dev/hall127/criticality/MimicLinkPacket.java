package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/** Choosing the machines a Mimic Board symbol stands for: to the player, those it can; back, those chosen. */
public final class MimicLinkPacket {

    private MimicLinkPacket() {}

    /** Longest lang key of a reading. */
    private static final int MOST_KEY = 128;

    /** Machines with the same number in kinds can share a symbol; those with -1 stand alone. */
    public record Open(BlockPos pos, int face, int x, int y, boolean single, boolean limits, String limit, float least, List<BlockPos> links,
                       List<CustomAnnunciator.Machine> machines, List<Integer> kinds) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "mimic_link_open"));
        public static final StreamCodec<FriendlyByteBuf, Open> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.pos).writeByte(p.face).writeByte(p.x).writeByte(p.y).writeBoolean(p.single).writeBoolean(p.limits);
                    buf.writeUtf(p.limit, MOST_KEY).writeFloat(p.least);
                    buf.writeCollection(p.links, (b, at) -> b.writeBlockPos(at));
                    buf.writeCollection(p.machines, CustomAnnunciatorPacket::write);
                    buf.writeCollection(p.kinds, FriendlyByteBuf::writeVarInt);
                },
                buf -> new Open(buf.readBlockPos(), buf.readByte(), buf.readByte(), buf.readByte(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(MOST_KEY), buf.readFloat(),
                        buf.readList(b -> b.readBlockPos()),
                        buf.readList(CustomAnnunciatorPacket::read), buf.readList(FriendlyByteBuf::readVarInt)));

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    public record Set(BlockPos pos, int face, int x, int y, List<BlockPos> links, String limit, float least) implements CustomPacketPayload {
        public static final Type<Set> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "mimic_link_set"));
        public static final StreamCodec<FriendlyByteBuf, Set> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.pos).writeByte(p.face).writeByte(p.x).writeByte(p.y);
                    buf.writeCollection(p.links, (b, at) -> b.writeBlockPos(at));
                    buf.writeUtf(p.limit, MOST_KEY).writeFloat(p.least);
                },
                buf -> new Set(buf.readBlockPos(), buf.readByte(), buf.readByte(), buf.readByte(),
                        buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MimicBank.MOST), b -> b.readBlockPos()), buf.readUtf(MOST_KEY), buf.readFloat()));

        @Override
        public Type<Set> type() {
            return TYPE;
        }

        static void handle(Set p, IPayloadContext ctx) {
            Player player = ctx.player();
            if (player.level() instanceof ServerLevel level && level.isLoaded(p.pos) && player.mayBuild() && player.distanceToSqr(p.pos.getCenter()) <= 100)
                set(level, p);
        }
    }

    /** Server: shows the player the machines a symbol can stand for. */
    static void open(ServerPlayer player, MimicBoard.BoardBlockEntity board, MimicBoard.Mark mark) {
        if (!player.mayBuild() || !(board.getLevel() instanceof ServerLevel level)) return;
        List<BlockPos> links = mark.all().stream().map(p -> CustomAnnunciator.canonical(level, p)).toList();
        List<CustomAnnunciator.Machine> machines = CustomAnnunciator.machines(level, board.points(), board.getBlockPos(), links);
        List<Object> seen = new ArrayList<>();
        List<Integer> kinds = new ArrayList<>();
        for (CustomAnnunciator.Machine machine : machines) {
            Object kind = MimicBank.kind(level, machine.at());
            if (kind != null && !seen.contains(kind)) seen.add(kind);
            kinds.add(kind == null ? -1 : seen.indexOf(kind));
        }
        PacketDistributor.sendToPlayer(player, new Open(board.getBlockPos(), MimicBoard.way(board), mark.x, mark.y, mark.symbol.single(), mark.symbol.limits(), mark.limit, mark.least, links, machines, kinds));
    }

    static void set(ServerLevel level, Set p) {
        if (!(MimicBoard.face(level, p.pos, p.face) instanceof MimicBoard.BoardBlockEntity board)) return;
        MimicBoard.Mark mark = board.at(p.x, p.y);
        if (mark == null || mark.symbol == MimicBoard.Symbol.LABEL) return;
        List<BlockPos> links = new ArrayList<>();
        for (BlockPos sent : p.links) {
            BlockPos at = CustomAnnunciator.canonical(level, sent);
            if (links.contains(at)) continue;
            boolean kept = mark.all().stream().anyMatch(q -> CustomAnnunciator.canonical(level, q).equals(at));
            // One out of reach now stays if it was there before
            if (!kept && (!level.isLoaded(at) || MimicLive.linkable(level, at) == null)) continue;
            if (links.isEmpty() || !mark.symbol.single() && (kept || MimicBank.joins(level, links, at))) links.add(at);
        }
        mark.limit(p.limit, p.least);
        board.link(mark, links);
    }
}
