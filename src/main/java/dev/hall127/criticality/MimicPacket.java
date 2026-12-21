package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/** From the Trace Pen's screens to the server: what the pen draws from now on, or the words written at a point of a board. */
public final class MimicPacket {

    private MimicPacket() {}

    public record Pen(boolean offhand, int mode, int colour) implements CustomPacketPayload {
        public static final Type<Pen> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "mimic_pen"));
        public static final StreamCodec<FriendlyByteBuf, Pen> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeBoolean(p.offhand).writeByte(p.mode).writeByte(p.colour),
                buf -> new Pen(buf.readBoolean(), buf.readByte(), buf.readByte()));

        @Override
        public Type<Pen> type() {
            return TYPE;
        }

        static void handle(Pen p, IPayloadContext ctx) {
            ItemStack stack = ctx.player().getItemInHand(p.offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            if (stack.getItem() instanceof MimicBoard.PenItem) MimicBoard.PenItem.set(stack, p.mode, p.colour);
        }
    }

    /** Lets go of machines the pen holds: those left out. */
    public record Keep(boolean offhand, List<BlockPos> links) implements CustomPacketPayload {
        public static final Type<Keep> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "mimic_keep"));
        public static final StreamCodec<FriendlyByteBuf, Keep> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.offhand);
                    buf.writeCollection(p.links, (b, at) -> b.writeBlockPos(at));
                },
                buf -> new Keep(buf.readBoolean(), buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MimicBank.MOST), b -> b.readBlockPos())));

        @Override
        public Type<Keep> type() {
            return TYPE;
        }

        static void handle(Keep p, IPayloadContext ctx) {
            ItemStack stack = ctx.player().getItemInHand(p.offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            if (stack.getItem() instanceof MimicBoard.PenItem) MimicBoard.PenItem.keep(stack, p.links);
        }
    }

    /** Takes back the last change the player made with a pen. */
    public record Undo() implements CustomPacketPayload {
        public static final Type<Undo> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "mimic_undo"));
        public static final StreamCodec<FriendlyByteBuf, Undo> STREAM_CODEC = StreamCodec.unit(new Undo());

        @Override
        public Type<Undo> type() {
            return TYPE;
        }

        static void handle(IPayloadContext ctx) {
            Player player = ctx.player();
            ItemStack pen = player.getMainHandItem().getItem() instanceof MimicBoard.PenItem ? player.getMainHandItem() : player.getOffhandItem();
            if (!(pen.getItem() instanceof MimicBoard.PenItem) || !player.mayBuild()) return;
            player.displayClientMessage(MimicUndo.undo(player), true);
            MimicBoard.PenItem.letGo(pen);
        }
    }

    public record Label(BlockPos pos, int face, int x, int y, String text) implements CustomPacketPayload {
        public static final Type<Label> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "mimic_label"));
        public static final StreamCodec<FriendlyByteBuf, Label> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.pos);
                    buf.writeByte(p.face);
                    buf.writeByte(p.x);
                    buf.writeByte(p.y);
                    buf.writeUtf(p.text, MimicBoard.MAX_TEXT * 4);
                },
                buf -> new Label(buf.readBlockPos(), buf.readByte(), buf.readByte(), buf.readByte(), buf.readUtf(MimicBoard.MAX_TEXT * 4)));

        @Override
        public Type<Label> type() {
            return TYPE;
        }

        /** Names the symbol at the point, or writes a label there; no words take a label away again. */
        static void handle(Label p, IPayloadContext ctx) {
            Player player = ctx.player();
            if (p.x < 0 || p.y < 0 || p.x >= MimicBoard.N || p.y >= MimicBoard.N || !player.level().isLoaded(p.pos)
                    || player.distanceToSqr(p.pos.getCenter()) > 100 || !player.mayBuild()) return;
            ItemStack pen = player.getMainHandItem().getItem() instanceof MimicBoard.PenItem ? player.getMainHandItem() : player.getOffhandItem();
            if (!(pen.getItem() instanceof MimicBoard.PenItem) || !(MimicBoard.face(player.level(), p.pos, p.face) instanceof MimicBoard.BoardBlockEntity board)) return;
            BlockState state = board.getBlockState();
            try (MimicUndo.Recording change = MimicUndo.record(player)) {
                write(p, player, state, pen, board);
            }
        }

        private static void write(Label p, Player player, BlockState state, ItemStack pen, MimicBoard.BoardBlockEntity board) {
            MimicUndo.touch(board);
            String text = p.text.strip();
            if (text.length() > MimicBoard.MAX_TEXT) text = text.substring(0, MimicBoard.MAX_TEXT);
            MimicBoard.Mark mark = board.at(p.x, p.y);
            if (mark != null && mark.symbol != MimicBoard.Symbol.LABEL) mark.text = text;
            else if (text.isEmpty()) board.marks.remove(mark);
            else {
                MimicBoard.place(player.level(), state, new MimicBoard.Spot(p.pos, p.x, p.y), MimicBoard.Symbol.LABEL,
                        MimicBoard.PenItem.colour(pen), text, null);
                return;
            }
            board.sync();
        }
    }
}
