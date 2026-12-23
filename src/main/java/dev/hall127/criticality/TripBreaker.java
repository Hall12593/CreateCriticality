package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Reactor Trip Breaker: the big switch the control rods' hold signal goes through, as in a
 * real plant, where the breakers feed the rods' electromagnets and a trip opens them.
 *
 * <p>It is wired to the reactor its Signal Cables reach, through its Data Port, and feeds every
 * one of that reactor's drives directly, however far: no frequency, no range. Breakers are in
 * series: while a reactor has any, its rods are held only while all of them are closed, whatever
 * other hold signal the drives get, and any one opening drops them. A SCRAM standing on the reactor its cables reach trips it open at once (the SCRAM Button, the
 * computer's automatic SCRAM, anything), and so does a redstone pulse or tripping it by hand
 * (sneak-right-click), which also trip a SCRAM. Open, it stays open: once the SCRAM is reset, it
 * is closed again by hand, with a right-click that winds its spring for a second before the
 * contacts slam shut. Its lamps show CLOSED and TRIPPED, and an annunciator window shows it open.
 */
public final class TripBreaker {

    private TripBreaker() {}

    public static final BooleanProperty CLOSED = BooleanProperty.create("closed");
    /** Ticks the spring takes to wind before it closes. */
    static final int CHARGE_TICKS = 20;

    public static class TripBreakerBlock extends ControlRoom.LinkedBlock {
        public static final MapCodec<TripBreakerBlock> CODEC = simpleCodec(TripBreakerBlock::new);

        public TripBreakerBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(CLOSED, false));
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING, CLOSED);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return ControlRoom.faceBox(state, -6, -7, 6, 7, 3);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new TripBreakerBlockEntity(Criticality.TRIP_BREAKER_BE.get(), pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(level.getBlockEntity(pos) instanceof TripBreakerBlockEntity be)) return InteractionResult.PASS;
            if (state.getValue(CLOSED)) {
                if (player.isShiftKeyDown()) {
                    LogRecorder.action(level, java.util.List.of(pos), player, LogRecorder.named(level, pos), Component.translatable("criticality.log.closed"), Component.translatable("criticality.log.opened"), null);
                    be.trip(true);
                    player.displayClientMessage(Component.translatable("criticality.trip_breaker.tripped_by_hand")
                            .withStyle(ChatFormatting.RED, ChatFormatting.BOLD), true);
                } else {
                    player.displayClientMessage(Component.translatable("criticality.trip_breaker.is_closed")
                            .withStyle(ChatFormatting.GRAY), true);
                }
                return InteractionResult.SUCCESS;
            }
            if (be.charge > 0) return InteractionResult.SUCCESS;
            ReactorControllerBlockEntity r = ControlRoom.reactor(level, pos);
            if (r != null && !r.scram.isEmpty()) {
                player.displayClientMessage(Component.translatable("criticality.trip_breaker.scram_standing")
                        .withStyle(ChatFormatting.GOLD), true);
                return InteractionResult.SUCCESS;
            }
            be.startCharge();
            LogRecorder.action(level, java.util.List.of(pos), player, LogRecorder.named(level, pos), Component.translatable("criticality.log.opened"), Component.translatable("criticality.log.closed"), null);
            return InteractionResult.SUCCESS;
        }

    }

    public static class TripBreakerBlockEntity extends ControlRoom.LinkedBlockEntity {
        /** Ticks the spring has been winding, 0 when it isn't. */
        int charge;
        private boolean redstone, primed;

        public TripBreakerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        boolean closed() {
            return getBlockState().getValue(CLOSED);
        }

        @Override
        void tick() {
            super.tick();
            if (level == null) return;
            if (level.isClientSide()) {
                if (charge > 0 && charge < CHARGE_TICKS) charge++;
                return;
            }
            boolean signal = level.hasNeighborSignal(worldPosition);
            // Just loaded, a signal already standing is not a new pulse: it would trip a SCRAM each
            // time the player came back to the control room
            if (!primed) {
                primed = true;
                redstone = signal;
            }
            boolean pulse = signal && !redstone;
            redstone = signal;
            long now = level.getGameTime();
            ReactorControllerBlockEntity r = now % 2 == 0 || pulse || charge > 0 ? ControlRoom.reactor(level, worldPosition) : null;
            if (charge > 0) {
                // A SCRAM while it winds lets the spring go: it stays open
                if (pulse || r != null && !r.scram.isEmpty()) {
                    charge = 0;
                    changed();
                } else if (++charge >= CHARGE_TICKS) {
                    charge = 0;
                    level.setBlock(worldPosition, getBlockState().setValue(CLOSED, true), Block.UPDATE_ALL);
                    level.playSound(null, worldPosition, Criticality.TRIP_BREAKER_CLOSE_SOUND.get(), SoundSource.BLOCKS, 1f, 1f);
                    // Holding at once; another breaker still open says so again within a few ticks
                    if (r != null) r.breakerReport(worldPosition, true);
                    changed();
                }
                return;
            }
            if (closed() && (pulse || r != null && !r.scram.isEmpty())) trip(pulse);
            // Tells the reactor where it stands, often enough that it never lapses
            if (now % 4 == 0) {
                if (r == null) r = ControlRoom.reactor(level, worldPosition);
                if (r != null) r.breakerReport(worldPosition, closed());
            }
        }

        void startCharge() {
            charge = 1;
            level.playSound(null, worldPosition, Criticality.TRIP_BREAKER_CHARGE_SOUND.get(), SoundSource.BLOCKS, 1f, 1f);
            changed();
        }

        /** Opens it. By hand or by redstone it is a reactor trip, so it trips a SCRAM too. */
        void trip(boolean scram) {
            if (level == null || !closed()) return;
            level.setBlock(worldPosition, getBlockState().setValue(CLOSED, false), Block.UPDATE_ALL);
            level.playSound(null, worldPosition, Criticality.TRIP_BREAKER_TRIP_SOUND.get(), SoundSource.BLOCKS, 1.2f, 1f);
            ReactorControllerBlockEntity r = ControlRoom.reactor(level, worldPosition);
            if (r != null) {
                r.breakerReport(worldPosition, false);
                if (scram) r.manualScram();
            }
            changed();
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            tag.putInt("Charge", charge);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            super.handleUpdateTag(tag, registries);
            charge = tag.getInt("Charge");
        }
    }
}
