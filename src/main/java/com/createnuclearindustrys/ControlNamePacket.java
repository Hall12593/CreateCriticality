package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** A name a player wrote for one control on a panel, sent from the naming screen to the server. */
public record ControlNamePacket(BlockPos pos, int slot, String name) implements CustomPacketPayload {

    static final int MAX = 32;

    public static final Type<ControlNamePacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "control_name"));

    public static final StreamCodec<FriendlyByteBuf, ControlNamePacket> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBlockPos(p.pos);
                buf.writeVarInt(p.slot);
                buf.writeUtf(p.name, MAX * 4);
            },
            buf -> new ControlNamePacket(buf.readBlockPos(), buf.readVarInt(), buf.readUtf(MAX * 4)));

    @Override
    public Type<ControlNamePacket> type() {
        return TYPE;
    }

    /** On the server: names the control, if the player stands close enough to it. */
    static void handle(ControlNamePacket p, IPayloadContext ctx) {
        Player player = ctx.player();
        if (p.slot < 0 || p.slot > 3 || !player.level().isLoaded(p.pos)
                || player.distanceToSqr(p.pos.getCenter()) > 64) return;
        if (player.level().getBlockEntity(p.pos) instanceof PanelControls.PanelBlockEntity panel)
            panel.name(p.slot, p.name);
    }
}
