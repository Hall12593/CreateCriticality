package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * Steam Vent: an exhaust stack that dumps steam to the sky. Pipe steam (or anything lighter than
 * air) into its bottom or sides and it lets it all go, up to its full flow, in a roaring white
 * jet. Its damper is a panel-control target: a lever sets how far it opens, a switch opens or
 * shuts it, a knob a tenth at a time, a button toggles. Behind a valve on a reactor's steam line
 * it is a relief system: open it and the pressure falls.
 */
public final class SteamVent {

    private SteamVent() {}

    /** The most it lets go each tick, fully open. */
    static final int FULL_FLOW = 4000;

    public static class VentBlock extends Block implements IBE<VentBlockEntity> {
        private static final VoxelShape SHAPE = Shapes.or(Block.box(1, 0, 1, 15, 6, 15), Block.box(3, 6, 3, 13, 16, 13));

        public VentBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (!old.is(this)) IndustrialPipes.changed();
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            IBE.onRemove(state, level, pos, newState);
            if (!newState.is(this)) IndustrialPipes.changed();
        }

        @Override
        public Class<VentBlockEntity> getBlockEntityClass() {
            return VentBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends VentBlockEntity> getBlockEntityType() {
            return Criticality.STEAM_VENT_BE.get();
        }
    }

    public static class VentBlockEntity extends SmartBlockEntity implements PanelControls.Target, IHaveGoggleInformation, Metered {
        int setting = 100;
        /** Let go per tick over the last half second; the client draws and plays it. */
        int flow;
        private long tick = -1;
        private int taken, takenRecently;
        private final IFluidHandler handler = new Intake();

        public VentBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        IFluidHandler handler(Direction side) {
            return side == Direction.UP ? null : handler;
        }

        int capacity() {
            return FULL_FLOW * setting / 100;
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null) return;
            if (level.isClientSide()) {
                if (flow > 0) {
                    puff(level, worldPosition, flow, level.random);
                    SteamVentSounds.update(this);
                }
                return;
            }
            if (level.getGameTime() % 10 == 0) {
                int f = Math.round(takenRecently / 10f);
                takenRecently = 0;
                if (f != flow) {
                    flow = f;
                    sendData();
                }
            }
        }

        /** A white jet out of the top, thicker and faster with the flow. */
        static void puff(Level level, BlockPos pos, int flow, RandomSource random) {
            float share = Math.min(1f, flow / (float) FULL_FLOW);
            int count = 1 + Math.round(share * 5);
            for (int i = 0; i < count; i++) {
                double up = 0.4 + share * 1.0 + random.nextDouble() * 0.3;
                level.addParticle(Criticality.STEAM_JET_PARTICLE.get(),
                        pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.4, pos.getY() + 1.05,
                        pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.4,
                        (random.nextDouble() - 0.5) * 0.06, up, (random.nextDouble() - 0.5) * 0.06);
            }
        }

        @Override
        public void invalidate() {
            if (level != null && level.isClientSide()) SteamVentSounds.stop(this);
            super.invalidate();
        }

        @Override
        public void set(int percent) {
            setting = Math.max(0, Math.min(100, percent));
            setChanged();
            sendData();
        }

        @Override
        public void step(int direction) {
            set((Math.round(setting / 10f) + direction) * 10);
        }

        @Override
        public void press() {
            set(setting > 0 ? 0 : 100);
        }

        @Override
        public boolean on() {
            return setting > 0;
        }

        @Override
        public Component targetName() {
            return Component.translatable("block.criticality.steam_vent");
        }

        @Override
        public boolean running() {
            return flow > 0;
        }

        @Override
        public List<Meter> meters() {
            return List.of(Metered.rate("vent_flow", "VENT", flow, FULL_FLOW, Metered.Scale.LOAD),
                    Metered.percent("damper", "DAMPR", setting, Metered.Scale.PLAIN));
        }

        @Override
        public Component meteredName() {
            return targetName();
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.steam_vent")));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.vent.damper", setting))
                    .withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.vent.flow", flow, capacity()))
                    .withStyle(ChatFormatting.GRAY));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            tag.putInt("Setting", setting);
            if (clientPacket) tag.putInt("Flow", flow);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            setting = tag.contains("Setting") ? tag.getInt("Setting") : 100;
            if (clientPacket) flow = tag.getInt("Flow");
        }

        /** Takes any gas, up to the damper's share of the full flow each tick, and lets it go. */
        private final class Intake implements IFluidHandler {
            @Override
            public int getTanks() {
                return 1;
            }

            @Override
            public FluidStack getFluidInTank(int tank) {
                return FluidStack.EMPTY;
            }

            @Override
            public int getTankCapacity(int tank) {
                return FULL_FLOW;
            }

            @Override
            public boolean isFluidValid(int tank, FluidStack stack) {
                return stack.getFluid().getFluidType().isLighterThanAir();
            }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                if (level == null || resource.isEmpty() || !isFluidValid(0, resource)) return 0;
                long now = level.getGameTime();
                if (now != tick) {
                    tick = now;
                    taken = 0;
                }
                int amount = Math.max(0, Math.min(resource.getAmount(), capacity() - taken));
                if (action.execute()) {
                    taken += amount;
                    takenRecently += amount;
                }
                return amount;
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                return FluidStack.EMPTY;
            }

            @Override
            public FluidStack drain(int maxDrain, FluidAction action) {
                return FluidStack.EMPTY;
            }
        }
    }
}
