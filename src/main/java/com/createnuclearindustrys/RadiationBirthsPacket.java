package com.createnuclearindustrys;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** All the particles born near one player during a tick. */
public record RadiationBirthsPacket(List<RadiationBirth> births) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<RadiationBirthsPacket> TYPE =
        new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "radiation_births"));

    public static final StreamCodec<FriendlyByteBuf, RadiationBirthsPacket> STREAM_CODEC =
        RadiationBirth.STREAM_CODEC.apply(ByteBufCodecs.<FriendlyByteBuf, RadiationBirth>list())
            .map(RadiationBirthsPacket::new, RadiationBirthsPacket::births);

    @Override
    public CustomPacketPayload.Type<RadiationBirthsPacket> type() {
        return TYPE;
    }
}
