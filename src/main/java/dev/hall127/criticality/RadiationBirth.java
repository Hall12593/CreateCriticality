package dev.hall127.criticality;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record RadiationBirth(
    UUID id,
    double px, double py, double pz,
    double vx, double vy, double vz,
    float r, float g, float b,
    float energy,
    int lifetime,
    long sourcePos,
    int type
) {

    public static final StreamCodec<FriendlyByteBuf, RadiationBirth> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeUUID(p.id);
            buf.writeDouble(p.px); buf.writeDouble(p.py); buf.writeDouble(p.pz);
            buf.writeDouble(p.vx); buf.writeDouble(p.vy); buf.writeDouble(p.vz);
            buf.writeFloat(p.r);   buf.writeFloat(p.g);   buf.writeFloat(p.b);
            buf.writeFloat(p.energy);
            buf.writeInt(p.lifetime);
            buf.writeLong(p.sourcePos);
            buf.writeByte(p.type);
        },
        buf -> new RadiationBirth(
            buf.readUUID(),
            buf.readDouble(), buf.readDouble(), buf.readDouble(),
            buf.readDouble(), buf.readDouble(), buf.readDouble(),
            buf.readFloat(),  buf.readFloat(),  buf.readFloat(),
            buf.readFloat(),
            buf.readInt(),
            buf.readLong(),
            buf.readByte()
        )
    );
}
