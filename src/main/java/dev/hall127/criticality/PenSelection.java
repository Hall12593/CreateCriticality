package dev.hall127.criticality;

import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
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
 *
 * <p>The same with a panel control in hand, for what it will work; and with a wrench, what the control
 * aimed at works.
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
        if (mc.level != drawnIn) {
            DRAWN.clear();
            drawnIn = mc.level;
        }
        if (mc.level == null || mc.player == null) return;
        Map<BlockPos, Integer> now = wanted(mc.level, mc.player, mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null);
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

    /** What to outline, with the colour of each. */
    private static Map<BlockPos, Integer> wanted(ClientLevel level, Player player, BlockHitResult hit) {
        Map<BlockPos, Integer> now = new HashMap<>();
        ItemStack pen = player.getMainHandItem().getItem() instanceof MimicBoard.PenItem ? player.getMainHandItem() : player.getOffhandItem();
        BlockPos at = hit == null ? null : hit.getBlockPos();
        if (pen.getItem() instanceof MimicBoard.PenItem) {
            List<BlockPos> held = MimicBoard.PenItem.links(pen);
            for (BlockPos p : held) if (level.isLoaded(p)) now.put(CustomAnnunciator.canonical(level, p), HELD);
            if (player.isShiftKeyDown() && at != null && MimicLive.linkable(level, at) != null) {
                BlockPos one = CustomAnnunciator.canonical(level, at);
                now.put(one, now.containsKey(one) ? DROP : held.isEmpty() || MimicBank.joins(level, held, one) ? ADD : SWAP);
            }
            return now;
        }
        ItemStack hand = player.getMainHandItem();
        if (hand.getItem() instanceof PanelControls.ControlItem) {
            for (BlockPos p : PanelControls.ControlItem.links(hand)) if (level.isLoaded(p)) now.put(p, HELD);
            if (player.isShiftKeyDown() && PanelControls.target(level, at) != null) now.put(at, now.containsKey(at) ? DROP : ADD);
        } else if (at != null && ControlRoom.isWrench(hand) && PanelControls.panel(level, at) instanceof PanelControls.PanelBlockEntity panel
                && panel.slots[PanelControls.aimed(level.getBlockState(at), at, hit)] instanceof PanelControls.Slot slot)
            for (BlockPos p : slot.at()) if (level.isLoaded(p)) now.put(p, HELD);
        return now;
    }
}
