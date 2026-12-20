package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.world.chunk.TicketController;

import java.util.List;

/**
 * The Plant Anchor: while it turns, it keeps the chunks around it running with no player near, so
 * a cooling tower or a pump far from where the player stands goes on working. It costs stress
 * like any machine, and the area it holds is set in the config (3 x 3 chunks by default). The
 * chunks stay held across a restart: the anchor lets them go only after it has stood still for a
 * few seconds, so a network still starting up after loading does not drop them.
 */
public final class PlantAnchor {

    private PlantAnchor() {}

    /** Ticks an anchor must stand still before it lets its chunks go. */
    private static final int RELEASE_AFTER = 100;

    /**
     * Holds the chunks. Tickets left from before a restart are kept only where an anchor still
     * stands; it lets them go itself if it no longer turns.
     */
    static final TicketController TICKETS = new TicketController(
            ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "plant_anchor"),
            (level, helper) -> {
                for (BlockPos pos : List.copyOf(helper.getBlockTickets().keySet()))
                    if (!(level.getBlockState(pos).getBlock() instanceof AnchorBlock)) helper.removeAllTickets(pos);
            });

    public static class AnchorBlock extends DirectionalKineticBlock implements IBE<AnchorBlockEntity> {

        public AnchorBlock(Properties properties) {
            super(properties);
        }

        @Override
        public Direction.Axis getRotationAxis(BlockState state) {
            return state.getValue(FACING).getAxis();
        }

        @Override
        public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
            return face == state.getValue(FACING);
        }

        @Override
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            // Broken or replaced, not unloaded: its chunks go free at once
            if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof AnchorBlockEntity anchor)
                anchor.release();
            super.onRemove(state, level, pos, newState, moving);
        }

        @Override
        public Class<AnchorBlockEntity> getBlockEntityClass() {
            return AnchorBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends AnchorBlockEntity> getBlockEntityType() {
            return Criticality.PLANT_ANCHOR_BE.get();
        }
    }

    public static class AnchorBlockEntity extends KineticBlockEntity implements IHaveGoggleInformation, MotorSupply.Wired {
        /** The radius the chunks are held at, or -1 while none are. */
        private int held = -1;
        private int still;
        /** Whether the chunks are known to be held from here: not yet after loading, or after being moved. */
        private boolean claimed;

        final MotorSupply supply = MotorSupply.of(16f, 32f);

        @Override
        public MotorSupply supply() {
            return supply;
        }

        public AnchorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        private boolean turning() {
            return motorRpm() > 0f;
        }

        @Override
        public void tick() {
            super.tick();
            if (supply != null && level != null && level.isClientSide()) supply.spin();
            if (!(level instanceof ServerLevel server) || level.getGameTime() % 20 != 0) return;
            boolean on = Config.PLANT_ANCHOR_ENABLED.get() && turning();
            still = on ? 0 : still + 20;
            int radius = Config.PLANT_ANCHOR_RADIUS.get();
            if (!claimed) {
                claimed = true;
                // A contraption carries the saved radius along but not the chunks, which were let go
                // when the anchor was picked up. Holding one twice does nothing
                if (held >= 0) force(server, held, true);
            }
            if (on && held != radius) {
                release();
                force(server, radius, true);
                held = radius;
                setChanged();
                sendData();
            } else if (!on && held >= 0 && (still >= RELEASE_AFTER || !Config.PLANT_ANCHOR_ENABLED.get())) {
                release();
                sendData();
            }
        }

        private void force(ServerLevel server, int radius, boolean add) {
            int cx = worldPosition.getX() >> 4, cz = worldPosition.getZ() >> 4;
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++)
                    TICKETS.forceChunk(server, worldPosition, cx + x, cz + z, add, true);
        }

        void release() {
            if (held >= 0 && level instanceof ServerLevel server) force(server, held, false);
            held = -1;
            setChanged();
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.plant_anchor")));
            int size = held * 2 + 1;
            Component line = held >= 0
                    ? Component.translatable("criticality.plant_anchor.holding", size, size).withStyle(ChatFormatting.GREEN)
                    : Component.translatable(Config.PLANT_ANCHOR_ENABLED.get() ? "criticality.plant_anchor.idle"
                            : "criticality.plant_anchor.disabled").withStyle(ChatFormatting.GOLD);
            tooltip.add(Component.literal("    ").append(line));
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (supply != null) supply.write(tag, clientPacket);
            tag.putInt("Held", held);
            tag.putInt("Still", still);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            if (supply != null) supply.read(tag, clientPacket);
            held = tag.contains("Held") ? tag.getInt("Held") : -1;
            still = tag.getInt("Still");
        }
    }
}
