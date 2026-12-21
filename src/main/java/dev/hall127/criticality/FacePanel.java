package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/**
 * A panel as big as a whole face, set onto a Control Desk or a Mimic Board in place of its four
 * quarters: it lies flat on the face, on a desk's slope as it is, and works as it does as a block of
 * its own, through the same logic. Clicks and the crosshair label go by where the player's line of
 * sight meets the tops of its controls, as on the block.
 */
abstract class FacePanel {

    enum Kind {
        MOTION;

        Item item() {
            return switch (this) {
                case MOTION -> Criticality.ROD_MOTION_CONTROLS_ITEM.get();
            };
        }

        FacePanel create() {
            return switch (this) {
                case MOTION -> new Motion();
            };
        }

        static Kind of(Item item) {
            for (Kind kind : values()) if (kind.item() == item) return kind;
            return null;
        }
    }

    abstract Kind kind();

    /** How far the tops of its controls stand out of the face, in pixels. */
    abstract float top();

    /** Server, every tick: true when what clients draw changed. */
    abstract boolean tick(MimicBoard.BoardBlockEntity host);

    /** Server: a player used it at a point of its surface, in pixels from the top left of the face. */
    abstract void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y);

    /** Client: the crosshair label at a point of its surface, or null. */
    abstract List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y);

    abstract void save(CompoundTag tag, boolean client);

    abstract void load(CompoundTag tag);

    ItemStack toStack() {
        return new ItemStack(kind().item());
    }

    CompoundTag save(boolean client) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Kind", kind().name());
        save(tag, client);
        return tag;
    }

    /** The panel saved in tag, or null. */
    static FacePanel read(CompoundTag tag) {
        if (!tag.contains("Kind")) return null;
        Kind kind;
        try {
            kind = Kind.valueOf(tag.getString("Kind"));
        } catch (IllegalArgumentException e) {
            return null;
        }
        FacePanel panel = kind.create();
        panel.load(tag);
        return panel;
    }

    /**
     * Where a line of sight from eye through hit meets a plane top pixels out of the face of state at
     * pos: pixels from the top left of the face, or null if it does not come down to it.
     */
    static float[] seen(BlockState state, BlockPos pos, Vec3 eye, Vec3 hit, float top) {
        ReactorGauge.Frame f = ReactorGauge.Frame.of(state);
        Vector3f e = eye.subtract(pos.getCenter()).toVector3f().sub(f.shift()), h = hit.subtract(pos.getCenter()).toVector3f().sub(f.shift());
        float plane = MimicBoard.THICKNESS - 0.5f + top / 16f, de = e.dot(f.normal()) - plane, dh = h.dot(f.normal()) - plane;
        if (de <= 0 || de - dh < 1e-5f) return null;
        Vector3f p = new Vector3f(h).sub(e).mul(de / (de - dh)).add(e);
        return new float[]{p.dot(f.right()) * 16f + 8f, p.dot(f.down()) * 16f + 8f};
    }

    /** The point of the panel seen, or null. */
    float[] seen(MimicBoard.BoardBlockEntity host, Vec3 eye, Vec3 hit) {
        return seen(host.getBlockState(), host.getBlockPos(), eye, hit, top());
    }

    // ── Setting one onto a face ───────────────────────────────────────────────

    /**
     * The item of a panel that can go onto a face: placed against the front of a Control Desk or a
     * Mimic Board with nothing set into it, it lies on the face; placed anywhere else it is a block.
     */
    static class PanelItem extends BlockItem {
        PanelItem(Block block, Properties properties) {
            super(block, properties);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            InteractionResult onto = onto(context);
            return onto != null ? onto : super.useOn(context);
        }

        /** Sets the panel onto the face clicked, or null where there is no face for it. */
        private InteractionResult onto(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Kind kind = Kind.of(this);
            if (kind == null || !(level.getBlockEntity(pos) instanceof MimicBoard.BoardBlockEntity board)) return null;
            BlockState state = level.getBlockState(pos);
            if (context.getClickedFace() != MimicBoard.front(MimicBoard.plain(state))) return null;
            // Not into the second face of a corner, nor onto a corner desk
            if (MimicBoard.secondFace(level, pos, context.getClickedFace()) || MimicBoard.second(state) != null) return InteractionResult.FAIL;
            if (board.panel != null) return InteractionResult.FAIL;
            for (int i = 0; i < 4; i++) if (board.taken(i)) {
                if (context.getPlayer() != null && !level.isClientSide())
                    context.getPlayer().displayClientMessage(Component.translatable("criticality.face_panel.taken")
                            .withStyle(net.minecraft.ChatFormatting.GOLD), true);
                return InteractionResult.FAIL;
            }
            if (!level.isClientSide()) {
                board.panel = kind.create();
                board.sync();
                level.updateNeighborsAt(pos, state.getBlock());
                if (context.getPlayer() == null || !context.getPlayer().isCreative()) context.getItemInHand().shrink(1);
                level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.8f, 1.1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
    }

    // ── The Rod Motion Controls ───────────────────────────────────────────────

    static final class Motion extends FacePanel {
        final RodSelect.Motion motion = new RodSelect.Motion();

        @Override
        Kind kind() {
            return Kind.MOTION;
        }

        @Override
        float top() {
            return RodSelect.MOTION_TOP;
        }

        private static ReactorControllerBlockEntity reactor(MimicBoard.BoardBlockEntity host) {
            return ControlRoom.reactor(host.getLevel(), host.points());
        }

        @Override
        boolean tick(MimicBoard.BoardBlockEntity host) {
            Level level = host.getLevel();
            boolean changed = motion.release(level.getGameTime());
            if (level.getGameTime() % 10 == Math.floorMod(host.getBlockPos().hashCode(), 10)) {
                boolean now = reactor(host) != null;
                changed |= now != motion.reached;
                motion.reached = now;
            }
            return changed;
        }

        @Override
        void use(MimicBoard.BoardBlockEntity host, Player player, float x, float y) {
            RodSelect.Control control = RodSelect.control(x, y);
            if (control == null) return;
            Level level = host.getLevel();
            motion.use(level, host.getBlockPos(), player, control, reactor(host), () -> ControlRoom.noReactor(level, host.points()), host::sync);
        }

        @Override
        List<Component> label(MimicBoard.BoardBlockEntity host, float x, float y) {
            return motion.label(RodSelect.control(x, y));
        }

        @Override
        void save(CompoundTag tag, boolean client) {
            if (client) motion.save(tag);
        }

        @Override
        void load(CompoundTag tag) {
            motion.load(tag);
        }
    }
}
