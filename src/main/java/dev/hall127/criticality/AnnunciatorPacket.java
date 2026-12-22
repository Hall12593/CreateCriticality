package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Picks the group an Annunciator Panel shows, for all of it or only the column of blocks at pos. */
public record AnnunciatorPacket(BlockPos pos, int group, boolean alone) implements CustomPacketPayload {
    public static final Type<AnnunciatorPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "annunciator_group"));
    public static final StreamCodec<FriendlyByteBuf, AnnunciatorPacket> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBlockPos(p.pos);
                buf.writeByte(p.group);
                buf.writeBoolean(p.alone);
            },
            buf -> new AnnunciatorPacket(buf.readBlockPos(), buf.readByte(), buf.readBoolean()));

    @Override
    public Type<AnnunciatorPacket> type() {
        return TYPE;
    }

    static void handle(AnnunciatorPacket p, IPayloadContext ctx) {
        handle(p, ctx.player());
    }

    static void handle(AnnunciatorPacket p, Player player) {
        if (p.group >= 0 && p.group < Annunciator.Group.values().length && player.level().isLoaded(p.pos) && player.mayBuild()
                && player.distanceToSqr(p.pos.getCenter()) <= 100) Annunciator.show(player.level(), p.pos, Annunciator.Group.values()[p.group], p.alone);
    }
}
