package com.createnuclearindustrys;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * One step of a reactor blowing up, told to every player who will see or hear it, however far:
 * the warning glow, the vessel bursting, the blast. The client times the sound by its own
 * distance (light first, then the ground shaking, then the sound) and plays it at the listener,
 * so neither Minecraft's sound range nor the walls of the vessel cut it short.
 */
public record BlastPacket(double x, double y, double z, double top, float radius, float hear, byte stage, short warnTicks,
                          boolean meltdown) implements CustomPacketPayload {

    static final byte WARN = 0, STEAM = 1, BLAST = 2;

    public static final Type<BlastPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "reactor_blast"));

    public static final StreamCodec<FriendlyByteBuf, BlastPacket> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeDouble(p.x).writeDouble(p.y).writeDouble(p.z).writeDouble(p.top);
                buf.writeFloat(p.radius).writeFloat(p.hear).writeByte(p.stage).writeShort(p.warnTicks).writeBoolean(p.meltdown);
            },
            buf -> new BlastPacket(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(),
                    buf.readFloat(), buf.readByte(), buf.readShort(), buf.readBoolean()));

    @Override
    public Type<BlastPacket> type() {
        return TYPE;
    }

    Vec3 at() {
        return new Vec3(x, y, z);
    }

    /** How far a blast of this radius is heard: the size of the crater times a lot, up to the config. */
    static float hearing(float radius, boolean meltdown) {
        return Math.min(Config.MELTDOWN_HEARING_RANGE.get(), radius * (meltdown ? 32f : 14f));
    }

    void send(ServerLevel level) {
        Vec3 at = at();
        for (ServerPlayer player : level.players())
            if (player.position().distanceTo(at) <= hear + 32 && player.connection != null && player.connection.hasChannel(TYPE))
                PacketDistributor.sendToPlayer(player, this);
    }
}
