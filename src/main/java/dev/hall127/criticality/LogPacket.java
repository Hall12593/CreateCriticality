package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Reading a {@link LogRecorder}: to the player, all its lines; back, that they tear off the paper. */
public final class LogPacket {

    private LogPacket() {}

    public record Open(BlockPos pos, CompoundTag log) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "log_open"));
        public static final StreamCodec<FriendlyByteBuf, Open> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBlockPos(p.pos);
            buf.writeNbt(p.log);
        }, buf -> new Open(buf.readBlockPos(), buf.readNbt()));

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    public record Tear(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Tear> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "log_tear"));
        public static final StreamCodec<FriendlyByteBuf, Tear> STREAM_CODEC = StreamCodec.of((buf, p) -> buf.writeBlockPos(p.pos), buf -> new Tear(buf.readBlockPos()));

        @Override
        public Type<Tear> type() {
            return TYPE;
        }

        static void handle(Tear p, IPayloadContext ctx) {
            if (ctx.player() instanceof ServerPlayer player && !player.isSpectator() && player.level().isLoaded(p.pos)
                    && player.distanceToSqr(p.pos.getCenter()) <= 100) LogRecorder.tear(player, p.pos);
        }
    }
}
