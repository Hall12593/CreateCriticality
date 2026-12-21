package dev.hall127.criticality;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Takes back what a player did with the Trace Pen, the last change first. Each change keeps the
 * boards it touched as they were before and after it. Only what still is as the change left it goes
 * back, so whatever was drawn over it since, by anyone, stays. Kept until the player leaves.
 */
@EventBusSubscriber(modid = Criticality.MODID)
public final class MimicUndo {

    private MimicUndo() {}

    /** Changes kept for each player. */
    static final int MOST = 32;
    /** Furthest a board may be from the player to be changed back, in blocks. */
    private static final double FAR = 64;

    /** A board's drawing: its traces, and what stands at each point. */
    private record Drawing(byte[] traces, Map<Integer, CompoundTag> marks) {
        static Drawing of(MimicBoard.BoardBlockEntity board) {
            Map<Integer, CompoundTag> marks = new HashMap<>();
            for (MimicBoard.Mark mark : board.marks) marks.put(mark.y * MimicBoard.N + mark.x, mark.save());
            return new Drawing(board.traces.clone(), marks);
        }

        boolean same(Drawing other) {
            return Arrays.equals(traces, other.traces) && marks.equals(other.marks);
        }
    }

    /** A face of a board: its block, and the way it looks, as a corner board has two. */
    private record Face(BlockPos pos, int way) {
        static Face of(MimicBoard.BoardBlockEntity board) {
            return new Face(board.getBlockPos().immutable(), MimicBoard.way(board));
        }

        MimicBoard.BoardBlockEntity in(Level level) {
            MimicBoard.BoardBlockEntity board = MimicBoard.face(level, pos, way);
            return board != null && MimicBoard.way(board) == way ? board : null;
        }
    }

    private static final class Step {
        final ResourceKey<Level> level;
        final Map<Face, Drawing> before = new LinkedHashMap<>(), after = new HashMap<>();
        /** Part of a trace being rubbed out: the rest of the stroke belongs to it. */
        boolean stroke;

        Step(ResourceKey<Level> level) {
            this.level = level;
        }
    }

    private static final Map<UUID, Deque<Step>> STEPS = new HashMap<>();
    /** The change being made. By thread: Ponder draws on boards of its own. */
    private static final ThreadLocal<Recording> NOW = new ThreadLocal<>();

    /** Keeps what is done to the boards until it is closed as one change of this player's. */
    static Recording record(Player player) {
        Recording now = new Recording(player);
        NOW.set(now);
        return now;
    }

    static final class Recording implements AutoCloseable {
        private final Player player;
        private final Step step;

        private Recording(Player player) {
            this.player = player;
            step = new Step(player.level().dimension());
        }

        @Override
        public void close() {
            NOW.remove();
            step.before.entrySet().removeIf(e -> {
                if (!(e.getKey().in(player.level()) instanceof MimicBoard.BoardBlockEntity board)) return true;
                Drawing now = Drawing.of(board);
                step.after.put(e.getKey(), now);
                return now.same(e.getValue());
            });
            if (step.before.isEmpty()) return;
            Deque<Step> steps = STEPS.computeIfAbsent(player.getUUID(), id -> new ArrayDeque<>());
            steps.addLast(step);
            if (steps.size() > MOST) steps.removeFirst();
        }
    }

    /** To be called before a board is changed. */
    static void touch(MimicBoard.BoardBlockEntity board) {
        Recording now = NOW.get();
        if (now != null && board.getLevel() == now.player.level()) now.step.before.computeIfAbsent(Face.of(board), p -> Drawing.of(board));
    }

    /** The change being made is part of a stroke: one that goes on joins what was rubbed out before. */
    static void stroke(boolean goesOn) {
        Recording now = NOW.get();
        if (now == null) return;
        now.step.stroke = true;
        Deque<Step> steps = STEPS.get(now.player.getUUID());
        if (steps == null || steps.isEmpty() || !steps.getLast().stroke) return;
        if (goesOn) now.step.before.putAll(steps.removeLast().before);
        else steps.getLast().stroke = false;
    }

    /** How many changes can be taken back. */
    static int count(Player player) {
        Deque<Step> steps = STEPS.get(player.getUUID());
        return steps == null ? 0 : steps.size();
    }

    /** Takes back the player's last change; returns what to tell them. */
    static Component undo(Player player) {
        Deque<Step> steps = STEPS.get(player.getUUID());
        if (steps == null || steps.isEmpty()) return Component.translatable("criticality.mimic.undo_none").withStyle(ChatFormatting.GRAY);
        Step step = steps.getLast();
        Level level = player.level();
        if (!step.level.equals(level.dimension()) || step.before.keySet().stream().map(Face::pos).anyMatch(p -> !level.isLoaded(p) || player.distanceToSqr(p.getCenter()) > FAR * FAR
                || !level.mayInteract(player, p))) return Component.translatable("criticality.mimic.undo_far").withStyle(ChatFormatting.RED);
        steps.removeLast();
        boolean whole = true;
        for (Face f : step.before.keySet()) {
            if (f.in(level) instanceof MimicBoard.BoardBlockEntity board) {
                whole &= back(board, step.before.get(f), step.after.get(f));
                board.sync();
                board.readNow();
                level.playSound(null, f.pos(), SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.BLOCKS, 0.3f, 0.9f);
            } else whole = false;
        }
        return Component.translatable(whole ? "criticality.mimic.undone" : "criticality.mimic.undone_part").withStyle(whole ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
    }

    /** Puts back what is still as the change left it; false if something is not. */
    private static boolean back(MimicBoard.BoardBlockEntity board, Drawing before, Drawing after) {
        boolean whole = true;
        for (int i = 0; i < board.traces.length; i++) {
            if (before.traces[i] == after.traces[i]) continue;
            if (board.traces[i] == after.traces[i]) board.traces[i] = before.traces[i];
            else whole = false;
        }
        Set<Integer> places = new HashSet<>(before.marks.keySet());
        places.addAll(after.marks.keySet());
        for (int at : places) {
            CompoundTag was = before.marks.get(at), then = after.marks.get(at);
            if (Objects.equals(was, then)) continue;
            MimicBoard.Mark now = board.at(at % MimicBoard.N, at / MimicBoard.N);
            if (now == null ? then != null : then == null || !now.symbol.name().equals(then.getString("Symbol"))) {
                whole = false;
                continue;
            }
            board.marks.remove(now);
            if (was == null) continue;
            CompoundTag tag = was;
            if (then != null && was.getString("Symbol").equals(then.getString("Symbol"))) {
                // Turned or given a limit since: only what the change itself did goes back
                tag = now.save();
                Set<String> keys = new HashSet<>(was.getAllKeys());
                keys.addAll(then.getAllKeys());
                for (String key : keys) {
                    if (Objects.equals(was.get(key), then.get(key))) continue;
                    if (was.contains(key)) tag.put(key, was.get(key).copy());
                    else tag.remove(key);
                }
            }
            board.marks.add(MimicBoard.Mark.load(tag));
        }
        return whole;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        STEPS.remove(event.getEntity().getUUID());
        MimicEdit.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STEPS.clear();
    }
}
