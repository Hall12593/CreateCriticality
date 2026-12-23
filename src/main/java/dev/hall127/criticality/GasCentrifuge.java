package dev.hall127.criticality;

import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.List;

/**
 * Spins uranium hexafluoride so fast that the heavier uranium-238 goes to the wall. The lighter gas
 * goes on through its front, a step more enriched, into the next centrifuge or a pipe; the rest stays
 * behind as Depleted Uranium.
 */
final class GasCentrifuge {

    private GasCentrifuge() {}

    /** Gas taken in per tick at full speed, in mB. */
    static final int FULL_FLOW = 8;
    static final float STRESS = 4f, FULL_SPEED = 256f;
    /** Below this the isotopes do not part at all. */
    static final float LEAST_SPEED = 128f;
    static final int TANK = 500;
    /** Gas left behind that makes one Depleted Uranium, in mB. */
    static final int PER_DEPLETED = 500;

    /** Gas it takes in at this speed, in mB per tick. */
    static int flowAt(float rpm) {
        return rpm < LEAST_SPEED ? 0 : Math.round(FULL_FLOW * Math.min(1f, rpm / FULL_SPEED));
    }

    public static class CentrifugeBlock extends HorizontalKineticBlock implements IBE<CentrifugeBlockEntity> {
        private static final VoxelShape SHAPE = Shapes.or(box(2, 0, 2, 14, 3, 14), box(3, 3, 3, 13, 14, 13), box(4, 14, 4, 12, 16, 12));
        private static final VoxelShape ALONG_Z = Shapes.or(SHAPE, box(4, 4, 0, 12, 12, 16));
        private static final VoxelShape ALONG_X = Shapes.or(SHAPE, box(0, 4, 4, 16, 12, 12));

        public CentrifugeBlock(Properties properties) {
            super(properties);
        }

        /** Its outlet away from the player, or towards them when sneaking, so a row is placed walking along it. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            Direction way = context.getHorizontalDirection();
            boolean back = context.getPlayer() != null && context.getPlayer().isShiftKeyDown();
            return defaultBlockState().setValue(HORIZONTAL_FACING, back ? way.getOpposite() : way);
        }

        @Override
        public Direction.Axis getRotationAxis(BlockState state) {
            return Direction.Axis.Y;
        }

        /** Right through it: from cogwheels under a row, or from another row on top. */
        @Override
        public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
            return face.getAxis() == Direction.Axis.Y;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return state.getValue(HORIZONTAL_FACING).getAxis() == Direction.Axis.X ? ALONG_X : ALONG_Z;
        }

        /** An empty hand takes the Depleted Uranium out. */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!(level.getBlockEntity(pos) instanceof CentrifugeBlockEntity be) || be.depleted == 0) return InteractionResult.PASS;
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            ItemStack out = be.items.extractItem(0, 64, false);
            if (!out.isEmpty()) player.getInventory().placeItemBackInInventory(out);
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2f, 1f + level.random.nextFloat());
            return InteractionResult.SUCCESS;
        }

        @Override
        public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            IndustrialPipes.changed();
            // Turned with a wrench, its ends are elsewhere: pipes have to ask for them again
            if (old.is(this)) level.invalidateCapabilities(pos);
        }

        @Override
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            IBE.onRemove(state, level, pos, newState);
            IndustrialPipes.changed();
        }

        @Override
        public Class<CentrifugeBlockEntity> getBlockEntityClass() {
            return CentrifugeBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends CentrifugeBlockEntity> getBlockEntityType() {
            return Enrichment.GAS_CENTRIFUGE_BE.get();
        }
    }

    public static class CentrifugeBlockEntity extends KineticBlockEntity implements Metered, MotorSupply.Wired {
        final MotorSupply supply = MotorSupply.of(STRESS);
        final FluidTank in = new FluidTank(TANK, stack -> {
            int stage = Enrichment.stage(stack.getFluid());
            return stage >= 0 && stage < Enrichment.STAGES;
        });
        final FluidTank out = new FluidTank(TANK);
        /** Depleted Uranium lying in it. */
        int depleted;
        /** Gas not yet a whole mB on its way out, in hundredths of one, and left behind and not yet a whole Depleted Uranium. */
        private int light, heavy;
        /** Gas taken in per tick, over the last second. */
        int flow;
        private int spunThisSecond;
        private int sent;

        public CentrifugeBlockEntity(BlockPos pos, BlockState state) {
            super(Enrichment.GAS_CENTRIFUGE_BE.get(), pos, state);
        }

        private Direction front() {
            return getBlockState().getValue(HorizontalKineticBlock.HORIZONTAL_FACING);
        }

        @Override
        public MotorSupply supply() {
            return supply;
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null) return;
            if (level.isClientSide()) {
                if (supply != null) supply.spin();
                if (motorRpm() > 0f) CentrifugeSounds.update(this);
                return;
            }
            // Out before in: a row passes gas along at the pace of its slowest
            if (!out.isEmpty()) IndustrialPipes.push(level, IndustrialPipes.outlets(level, worldPosition, front()), outlet, out.getFluidAmount());
            spin();
            if (level.getGameTime() % 20 != 0) return;
            flow = Math.round(spunThisSecond / 20f);
            spunThisSecond = 0;
            int now = java.util.Objects.hash(flow, depleted, in.getFluidAmount(), out.getFluidAmount(), stageIn(), stageOut());
            if (now == sent) return;
            sent = now;
            sendData();
        }

        private void spin() {
            int stage = stageIn(), n = Math.min(flowAt(motorRpm()), in.getFluidAmount());
            if (n <= 0 || stage < 0 || depleted >= 64) return;
            // Gas of another enrichment still in the outlet has to leave first: they never mix
            if (!out.isEmpty() && stageOut() != stage + 1) return;
            int passes = Enrichment.passes(stage);
            n = Math.min(n, (out.getSpace() * 100 + 99 - light) / passes);
            if (n <= 0) return;
            in.drain(n, IFluidHandler.FluidAction.EXECUTE);
            light += n * passes;
            heavy += n * (100 - passes);
            if (light >= 100) out.fill(new FluidStack(Enrichment.gasAfter(stage + 1), light / 100), IFluidHandler.FluidAction.EXECUTE);
            light %= 100;
            if (heavy >= PER_DEPLETED * 100) {
                heavy -= PER_DEPLETED * 100;
                depleted++;
            }
            spunThisSecond += n;
            level.blockEntityChanged(worldPosition);
        }

        /** Centrifuges the gas at its inlet has been through; -1 for none there. */
        int stageIn() {
            return in.isEmpty() ? -1 : Enrichment.stage(in.getFluid().getFluid());
        }

        int stageOut() {
            return out.isEmpty() ? -1 : Enrichment.stage(out.getFluid().getFluid());
        }

        /** Gas goes in at the back and comes out at the front. */
        IFluidHandler handler(Direction side) {
            return side == front() ? outlet : side == front().getOpposite() ? inlet : null;
        }

        private final IFluidHandler inlet = new End(in, true), outlet = new End(out, false);

        /** One end of it: gas only goes in at one, and only comes out at the other. */
        private final class End implements IFluidHandler {
            private final FluidTank tank;
            private final boolean takes;

            private End(FluidTank tank, boolean takes) {
                this.tank = tank;
                this.takes = takes;
            }

            @Override public int getTanks() { return 1; }
            @Override public FluidStack getFluidInTank(int i) { return tank.getFluid(); }
            @Override public int getTankCapacity(int i) { return TANK; }
            @Override public boolean isFluidValid(int i, FluidStack stack) { return takes && tank.isFluidValid(stack); }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                return takes ? marked(tank.fill(resource, action), action) : 0;
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                FluidStack got = takes ? FluidStack.EMPTY : tank.drain(resource, action);
                marked(got.getAmount(), action);
                return got;
            }

            @Override
            public FluidStack drain(int most, FluidAction action) {
                FluidStack got = takes ? FluidStack.EMPTY : tank.drain(most, action);
                marked(got.getAmount(), action);
                return got;
            }

            private int marked(int moved, FluidAction action) {
                if (moved > 0 && action.execute() && level != null) level.blockEntityChanged(worldPosition);
                return moved;
            }
        }

        /** The Depleted Uranium, for funnels and arms: it only comes out. */
        final IItemHandler items = new IItemHandler() {
            @Override public int getSlots() { return 1; }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }

            @Override
            public ItemStack getStackInSlot(int slot) {
                return depleted == 0 ? ItemStack.EMPTY : new ItemStack(Criticality.DEPLETED_URANIUM.get(), depleted);
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                int n = Math.min(amount, depleted);
                if (n <= 0) return ItemStack.EMPTY;
                if (!simulate) {
                    depleted -= n;
                    setChanged();
                    sendData();
                }
                return new ItemStack(Criticality.DEPLETED_URANIUM.get(), n);
            }
        };

        @Override
        public void destroy() {
            super.destroy();
            if (depleted > 0) Block.popResource(level, worldPosition, new ItemStack(Criticality.DEPLETED_URANIUM.get(), depleted));
            depleted = 0;
        }

        // ── Reading it ───────────────────────────────────────────────────────

        @Override
        public boolean running() {
            return flowAt(motorRpm()) > 0;
        }

        @Override
        public boolean moving() {
            return flow > 0;
        }

        @Override
        public List<Meter> meters() {
            List<Meter> all = new java.util.ArrayList<>(List.of(Metered.rate("pump_flow", "FLOW", flow, FULL_FLOW, Scale.LOAD), Metered.rpm(motorRpm(), FULL_SPEED)));
            if (supply != null) all.addAll(supply.meters());
            return all;
        }

        @Override
        public Component meteredName() {
            return getBlockState().getBlock().getName();
        }

        private static Component line(String key, ChatFormatting colour, Object... args) {
            return Component.literal("    ").append(Component.translatable("criticality.gas_centrifuge." + key, args).withStyle(colour));
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
            if (in.isEmpty()) tooltip.add(line("empty", ChatFormatting.GRAY));
            else tooltip.add(line("in", ChatFormatting.GRAY, Enrichment.assay(stageIn()), in.getFluidAmount()));
            if (!out.isEmpty()) tooltip.add(line("out", ChatFormatting.GREEN, Enrichment.assay(stageOut()), out.getFluidAmount()));
            tooltip.add(line("flow", ChatFormatting.GRAY, flow, flowAt(motorRpm())));
            if (depleted > 0) tooltip.add(line("depleted", ChatFormatting.GRAY, depleted));
            // Why it stands still, the first reason that holds
            if (motorRpm() < LEAST_SPEED) tooltip.add(line("slow", ChatFormatting.GOLD, Math.round(LEAST_SPEED)));
            else if (depleted >= 64) tooltip.add(line("full", ChatFormatting.RED));
            else if (!in.isEmpty() && !out.isEmpty() && stageOut() != stageIn() + 1) tooltip.add(line("other", ChatFormatting.GOLD));
            else if (out.getSpace() == 0) tooltip.add(line("blocked", ChatFormatting.GOLD));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (supply != null) supply.write(tag, clientPacket);
            tag.put("In", in.writeToNBT(registries, new CompoundTag()));
            tag.put("Out", out.writeToNBT(registries, new CompoundTag()));
            tag.putInt("Depleted", depleted);
            tag.putInt("Light", light);
            tag.putInt("Heavy", heavy);
            if (clientPacket) tag.putInt("Flow", flow);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            if (supply != null) supply.read(tag, clientPacket);
            in.readFromNBT(registries, tag.getCompound("In"));
            out.readFromNBT(registries, tag.getCompound("Out"));
            depleted = tag.getInt("Depleted");
            light = tag.getInt("Light");
            heavy = tag.getInt("Heavy");
            if (clientPacket) flow = tag.getInt("Flow");
        }
    }
}
