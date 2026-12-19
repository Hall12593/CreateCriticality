package dev.hall127.criticality;

import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * With a Trace Pen in hand: outlines in green the machines it holds and, while sneaking, the one
 * aimed at, by what a click would do. White takes it in, red lets go of it, and amber takes it in
 * place of those held, which are of another kind.
 */
final class PenSelection {

    private PenSelection() {}

    private static final int HELD = 0x62E05A, ADD = 0xFFFFFF, DROP = 0xE03020, SWAP = 0xFFB030;
    /** Ticks before the blocks of a machine are looked up again. */
    private static final int LOOK_AGAIN = 20;

    private record Drawn(int colour, long at) {}

    private static final Map<BlockPos, Drawn> DRAWN = new HashMap<>();
    private static ClientLevel drawnIn;

    static void show() {
        Minecraft mc = Minecraft.getInstance();
        ItemStack pen = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem().getItem() instanceof MimicBoard.PenItem
                ? mc.player.getMainHandItem() : mc.player.getOffhandItem();
        if (mc.level != drawnIn || !(pen.getItem() instanceof MimicBoard.PenItem)) {
            DRAWN.clear();
            drawnIn = mc.level;
        }
        if (mc.level == null || !(pen.getItem() instanceof MimicBoard.PenItem)) return;
        List<BlockPos> held = MimicBoard.PenItem.links(pen);
        Map<BlockPos, Integer> now = new HashMap<>();
        for (BlockPos p : held) if (mc.level.isLoaded(p)) now.put(CustomAnnunciator.canonical(mc.level, p), HELD);
        if (mc.player.isShiftKeyDown() && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && MimicLive.linkable(mc.level, hit.getBlockPos()) != null) {
            BlockPos one = CustomAnnunciator.canonical(mc.level, hit.getBlockPos());
            now.put(one, now.containsKey(one) ? DROP : held.isEmpty() || MimicBank.joins(mc.level, held, one) ? ADD : SWAP);
        }
        DRAWN.keySet().retainAll(now.keySet());
        long time = mc.level.getGameTime();
        now.forEach((at, colour) -> {
            String slot = "pen_machine" + at.asLong();
            Drawn old = DRAWN.get(at);
            // A tower has hundreds of blocks: its outline is worked out now and then, and only kept in between
            if (old != null && old.colour == colour && time >= old.at && time - old.at < LOOK_AGAIN) {
                Outliner.getInstance().keep(slot);
                return;
            }
            Collection<BlockPos> blocks = MimicBank.blocks(mc.level, at);
            Outliner.getInstance().showCluster(slot, blocks).colored(colour).lineWidth(1 / 16f);
            DRAWN.put(at, new Drawn(colour, time));
        });
    }
}
