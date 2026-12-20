package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/** Setting up a window of a Custom Annunciator, or a reading of a {@link Recorder}: to the player, its settings and the machines it can watch; back, what the player set. */
public final class CustomAnnunciatorPacket {

    private CustomAnnunciatorPacket() {}

    static void write(FriendlyByteBuf buf, CustomAnnunciator.Machine m) {
        buf.writeBlockPos(m.at());
        buf.writeUtf(m.name());
        buf.writeByte(m.status());
        buf.writeCollection(m.lines(), FriendlyByteBuf::writeUtf);
    }

    static CustomAnnunciator.Machine read(FriendlyByteBuf buf) {
        return new CustomAnnunciator.Machine(buf.readBlockPos(), buf.readUtf(), buf.readByte(), buf.readList(FriendlyByteBuf::readUtf));
    }

    public record Open(BlockPos pos, int index, CompoundTag window, List<CustomAnnunciator.Machine> machines) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "custom_annunciator_open"));
        public static final StreamCodec<FriendlyByteBuf, Open> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.pos);
                    buf.writeByte(p.index);
                    buf.writeNbt(p.window);
                    buf.writeCollection(p.machines, CustomAnnunciatorPacket::write);
                },
                buf -> new Open(buf.readBlockPos(), buf.readByte(), buf.readNbt(), buf.readList(CustomAnnunciatorPacket::read)));

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    public record Set(BlockPos pos, int index, CompoundTag window) implements CustomPacketPayload {
        public static final Type<Set> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "custom_annunciator_set"));
        public static final StreamCodec<FriendlyByteBuf, Set> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.pos);
                    buf.writeByte(p.index);
                    buf.writeNbt(p.window);
                },
                buf -> new Set(buf.readBlockPos(), buf.readByte(), buf.readNbt()));

        @Override
        public Type<Set> type() {
            return TYPE;
        }

        static void handle(Set p, IPayloadContext ctx) {
            Player player = ctx.player();
            if (p.window != null && player.level() instanceof ServerLevel level && level.isLoaded(p.pos) && player.mayBuild()
                    && player.distanceToSqr(p.pos.getCenter()) <= 100) {
                if (level.getBlockEntity(p.pos) instanceof Recorder.PanelBlockEntity recorder) Recorder.set(level, recorder, p.index, p.window);
                else CustomAnnunciator.set(level, p.pos, p.index, p.window);
            }
        }
    }
}
