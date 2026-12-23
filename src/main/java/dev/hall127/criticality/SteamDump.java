package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * The Steam Dump Valve: a way round the turbine. It takes steam from the reactor's line and lets it
 * straight to the condensers as exhaust steam, so its water is not lost. On Signal Cable it opens by
 * itself when the pressure nears the SCRAM limit, and sooner when a turbine has tripped. It takes
 * two fifths of what an Industrial Pipe carries: enough to ride out a trip at low power.
 */
final class SteamDump {

    private SteamDump() {}

    static final int FULL_FLOW = IndustrialValve.FULL_FLOW * 2 / 5;
    /** Shares of the SCRAM limit it opens fully at: by itself, and with a turbine tripped. It shuts {@link #BAND} below. */
    static final float OPENS = 0.92f, OPENS_TRIPPED = 0.8f, BAND = 0.15f;
    /** Percent it moves each tick: from shut to open in a second. */
    private static final float STROKE = 5f;

    /** Faces the condensers. */
    static class DumpBlock extends DirectionalBlock implements EntityBlock, IWrenchable {
        static final MapCodec<DumpBlock> CODEC = simpleCodec(DumpBlock::new);
        private static final VoxelShape[] SHAPES = {
                Shapes.or(Block.box(3, 0, 3, 13, 16, 13), Block.box(5, 4, 0, 11, 12, 3)),
                Shapes.or(Block.box(3, 3, 0, 13, 13, 16), Block.box(4, 13, 4, 12, 16, 12)),
                Shapes.or(Block.box(0, 3, 3, 16, 13, 13), Block.box(4, 13, 4, 12, 16, 12))};

        DumpBlock(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
        }

        @Override
        protected MapCodec<? extends DirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            // In line with the pipes, the way the player looks; sneaking turns it round, as a Check Valve
            return defaultBlockState().setValue(FACING, Criticality.CHECK_VALVE.get().getStateForPlacement(context).getValue(FACING));
        }

        @Override
        public InteractionResult onWrenched(BlockState state, UseOnContext context) {
            Level level = context.getLevel();
            if (!level.isClientSide()) {
                level.setBlockAndUpdate(context.getClickedPos(), state.setValue(FACING, state.getValue(FACING).getOpposite()));
                IndustrialPipes.changed();
            }
            IWrenchable.playRotateSound(level, context.getClickedPos());
            return InteractionResult.SUCCESS;
        }

        @Override
        protected BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }

        @Override
        protected BlockState mirror(BlockState state, Mirror mirror) {
            return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPES[switch (state.getValue(FACING).getAxis()) {
                case Y -> 0;
                case Z -> 1;
                case X -> 2;
            }];
        }

        @Override
        protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
            super.neighborChanged(state, level, pos, block, from, moving);
            if (!level.isClientSide() && level.getBlockEntity(pos) instanceof DumpBlockEntity be) be.redstone = level.getBestNeighborSignal(pos);
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (old.is(this)) return;
            IndustrialPipes.changed();
            if (level.getBlockEntity(pos) instanceof DumpBlockEntity be) be.redstone = level.getBestNeighborSignal(pos);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            super.onRemove(state, level, pos, newState, moving);
            if (!newState.is(this)) IndustrialPipes.changed();
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new DumpBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return (l, p, s, be) -> {
                if (be instanceof DumpBlockEntity dump) dump.tick();
            };
        }
    }

    static class DumpBlockEntity extends SmartBlockEntity implements PanelControls.Target, IHaveGoggleInformation, Metered {
        /** Where a control holds it open by hand, and where it stands, in percent. */
        int setting;
        float opening;
        int redstone;
        /** What it opens to by itself, and whether it reads a reactor at all (synced). */
        private int auto;
        private boolean latched, reads;
        /** Looks in a row that found no reactor. Just loaded, it stays as it was until the reactor is there too. */
        private int blind;
        private long tick = -1;
        private int passed, movedLately, flow;
        private boolean forwarding;

        DumpBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.STEAM_DUMP_BE.get(), pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        IFluidHandler handler(Direction side) {
            Direction way = getBlockState().getValue(DirectionalBlock.FACING);
            return side == null || side.getAxis() != way.getAxis() ? null : new End(side != way);
        }

        int target() {
            return Math.max(auto, Math.max(setting, Math.round(redstone * 100 / 15f)));
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null || level.isClientSide()) return;
            long now = level.getGameTime();
            if (now % 5 == 0) sense();
            int target = target();
            if (opening != target) {
                if (opening == 0) level.playSound(null, worldPosition, Criticality.VALVE_MOTOR_SOUND.get(), SoundSource.BLOCKS, 1f, 1.4f);
                opening = opening < target ? Math.min(target, opening + STROKE) : Math.max(target, opening - STROKE);
                setChanged();
                if (opening == target || now % 5 == 0) sendData();
            }
            if (now % 10 == 0) {
                int f = Math.round(movedLately / 10f);
                movedLately = 0;
                if (f != flow) {
                    flow = f;
                    sendData();
                }
            }
        }

        /** Reads the reactors its cables reach: the one nearest its limit says how far to open. */
        private void sense() {
            List<ReactorControllerBlockEntity> reactors;
            boolean tripped = false;
            if (SignalNetwork.required()) {
                reactors = SignalNetwork.reactors(level, List.of(worldPosition));
                if (!reactors.isEmpty()) for (BlockPos p : SignalNetwork.network((ServerLevel) level, worldPosition))
                    tripped |= level.isLoaded(p) && level.getBlockEntity(p) instanceof TurbineBearingBlockEntity turbine && turbine.trip.tripped();
            } else {
                ReactorControllerBlockEntity near = ReactorControllerBlockEntity.nearest(level, worldPosition, 128);
                reactors = near == null ? List.of() : List.of(near);
            }
            if (!reactors.isEmpty()) blind = 0;
            else if (++blind < 20) return;
            float most = 0;
            for (ReactorControllerBlockEntity r : reactors) most = Math.max(most, r.pressure() * 100f / Math.max(1, r.pressureLimit));
            float opens = tripped ? OPENS_TRIPPED : OPENS;
            if (most >= opens) latched = true;
            else if (most <= opens - BAND) latched = false;
            auto = latched ? Mth.clamp(Math.round((most - opens + BAND) / BAND * 100), 0, 100) : 0;
            if (reads != !reactors.isEmpty()) {
                reads = !reads;
                sendData();
            }
        }

        private int pass(FluidStack resource, IFluidHandler.FluidAction action) {
            if (level == null || level.isClientSide() || resource.getFluid() != Criticality.STEAM_STILL.get() || forwarding) return 0;
            long now = level.getGameTime();
            if (now != tick) {
                tick = now;
                passed = 0;
            }
            int amount = Math.min(Math.round(FULL_FLOW * opening / 100f) - passed, resource.getAmount());
            if (amount <= 0) return 0;
            List<IndustrialPipes.Outlet> out = IndustrialPipes.outlets(level, worldPosition, getBlockState().getValue(DirectionalBlock.FACING));
            forwarding = true;
            try {
                int moved = IndustrialPipes.through(level, out, new FluidStack(Criticality.EXHAUST_STEAM_STILL.get(), amount), action);
                if (action.execute()) {
                    passed += moved;
                    movedLately += moved;
                }
                return moved;
            } finally {
                forwarding = false;
            }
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
        public boolean working() {
            return running();
        }

        @Override
        public Component targetName() {
            return Component.translatable("block.criticality.steam_dump_valve");
        }

        @Override
        public Component meteredName() {
            return targetName();
        }

        @Override
        public boolean running() {
            return opening > 0;
        }

        @Override
        public List<Meter> meters() {
            return List.of(Metered.percent("valve_open", "OPEN", opening, Metered.Scale.PLAIN), Metered.rate("valve_flow", "FLOW", flow, FULL_FLOW, Metered.Scale.LOAD));
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(targetName()));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.valve.opening", Math.round(opening), Math.max(auto, target()))).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.valve.flow", flow, Math.round(FULL_FLOW * opening / 100f))).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.steam_dump." + (reads ? "auto" : "blind"))).withStyle(reads ? ChatFormatting.GREEN : ChatFormatting.GOLD));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            tag.putInt("Setting", setting);
            tag.putFloat("Opening", opening);
            tag.putInt("Redstone", redstone);
            tag.putInt("Auto", auto);
            tag.putBoolean("Latched", latched);
            if (!clientPacket) return;
            tag.putInt("Flow", flow);
            tag.putBoolean("Reads", reads);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            setting = tag.getInt("Setting");
            opening = tag.getFloat("Opening");
            redstone = tag.getInt("Redstone");
            auto = tag.getInt("Auto");
            latched = tag.getBoolean("Latched");
            if (!clientPacket) return;
            flow = tag.getInt("Flow");
            reads = tag.getBoolean("Reads");
        }

        private final class End implements IFluidHandler {
            private final boolean in;

            End(boolean in) {
                this.in = in;
            }

            @Override public int getTanks() { return 1; }
            @Override public FluidStack getFluidInTank(int tank) { return FluidStack.EMPTY; }
            @Override public int getTankCapacity(int tank) { return FULL_FLOW; }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return in && stack.getFluid() == Criticality.STEAM_STILL.get(); }
            @Override public int fill(FluidStack resource, FluidAction action) { return in ? pass(resource, action) : 0; }
            @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
            @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
        }
    }
}
