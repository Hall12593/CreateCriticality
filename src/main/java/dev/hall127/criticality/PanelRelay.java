package dev.hall127.criticality;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;

/**
 * Panel Relay: turns a panel control into redstone, so a control room can work anything, from
 * Create's clutches and gearshifts to a door. A lever sets its output (a Speed Lever 0 to 15, a
 * Switch Lever off or full), a knob steps it one up or down, a button pulses it full for half a
 * second. It puts the output out on every side, and with a wrench it can also send it on a Create
 * redstone link frequency.
 */
public final class PanelRelay {

    private PanelRelay() {}

    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    private static final int PULSE_TICKS = 10;

    /** Tells the blocks round a relay, and those round them, that its signal changed. */
    private static void around(Level level, BlockPos pos, Block relay) {
        level.updateNeighborsAt(pos, relay);
        for (Direction d : Direction.values())
            level.updateNeighborsAtExceptFromFacing(pos.relative(d), relay, d.getOpposite());
    }

    public static class RelayBlock extends Block implements IBE<RelayBlockEntity> {
        public RelayBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(POWERED, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(POWERED);
        }

        @Override
        protected boolean isSignalSource(BlockState state) {
            return true;
        }

        @Override
        protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
            return level.getBlockEntity(pos) instanceof RelayBlockEntity be ? be.output() : 0;
        }

        @Override
        protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
            return getSignal(state, level, pos, direction);
        }

        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                  Player player, InteractionHand hand, BlockHitResult hit) {
            if (!ControlRoom.isWrench(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (!level.isClientSide()) withBlockEntityDo(level, pos, be -> FrequencyMenu.open(player, pos, be.links));
            return ItemInteractionResult.sidedSuccess(level.isClientSide());
        }

        @Override
        protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            withBlockEntityDo(level, pos, RelayBlockEntity::endPulse);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            IBE.onRemove(state, level, pos, newState);
            // It powers the blocks it touches strongly, so what is behind them has to hear of it too
            if (!state.is(newState.getBlock()) && state.getValue(POWERED)) around(level, pos, this);
        }

        @Override
        public Class<RelayBlockEntity> getBlockEntityClass() {
            return RelayBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends RelayBlockEntity> getBlockEntityType() {
            return Criticality.PANEL_RELAY_BE.get();
        }
    }

    public static class RelayBlockEntity extends SmartBlockEntity implements PanelControls.Target {
        final RodLinks links = new RodLinks(this, this::output).onCreate();
        int level;
        boolean pulse;

        public RelayBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        int output() {
            return pulse ? 15 : level;
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        @Override
        public void initialize() {
            super.initialize();
            links.join();
            if (getLevel() == null || getLevel().isClientSide()) return;
            // The tick that ends a pulse does not come along when the relay is moved
            if (pulse && !getLevel().getBlockTicks().hasScheduledTick(worldPosition, getBlockState().getBlock()))
                getLevel().scheduleTick(worldPosition, getBlockState().getBlock(), PULSE_TICKS);
            if (getBlockState().getValue(POWERED) != output() > 0) changed();
        }

        @Override
        public void invalidate() {
            links.leave();
            super.invalidate();
        }

        @Override
        public void set(int percent) {
            output(Math.round(percent * 15 / 100f));
        }

        void output(int level) {
            this.level = Math.max(0, Math.min(15, level));
            changed();
        }

        @Override
        public void step(int direction) {
            output(level + direction);
        }

        @Override
        public void press() {
            pulse = true;
            changed();
            getLevel().scheduleTick(worldPosition, getBlockState().getBlock(), PULSE_TICKS);
        }

        void endPulse() {
            if (!pulse) return;
            pulse = false;
            changed();
        }

        @Override
        public boolean on() {
            return output() > 0;
        }

        @Override
        public boolean toggles() {
            return false;
        }

        @Override
        public Component targetName() {
            return Component.translatable("block.criticality.panel_relay");
        }

        private void changed() {
            Level world = getLevel();
            if (world == null || world.isClientSide()) return;
            boolean on = output() > 0;
            if (getBlockState().getValue(POWERED) != on) world.setBlock(worldPosition, getBlockState().setValue(POWERED, on), Block.UPDATE_ALL);
            around(world, worldPosition, getBlockState().getBlock());
            links.transmit();
            setChanged();
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            tag.putInt("Level", level);
            tag.putBoolean("Pulse", pulse);
            links.save(tag, registries);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            level = tag.getInt("Level");
            pulse = tag.getBoolean("Pulse");
            links.load(tag, registries);
        }
    }
}
