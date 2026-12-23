package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.util.List;
import java.util.Locale;

/**
 * The way out of a controlled area: a shower that washes radioactive dust off whoever walks through,
 * and a monitor that tells whether they are clean. Both are booths two blocks high, open at front and back.
 */
final class Decontamination {

    private Decontamination() {}

    // ── The booth ─────────────────────────────────────────────────────────────

    abstract static class BoothBlock extends HorizontalDirectionalBlock implements EntityBlock {
        static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
        private static final VoxelShape FLOOR = box(0, 0, 0, 16, 1, 16), ROOF = box(0, 14.5, 0, 16, 16, 16);
        private static final VoxelShape SIDES_X = Shapes.or(box(0, 0, 1, 2, 16, 15), box(14, 0, 1, 16, 16, 15));
        private static final VoxelShape SIDES_Z = Shapes.or(box(1, 0, 0, 15, 16, 2), box(1, 0, 14, 15, 16, 16));

        BoothBlock(Properties properties) {
            super(properties);
        }

        static BlockPos foot(BlockState state, BlockPos pos) {
            return state.getValue(HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, HALF);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            BlockPos above = context.getClickedPos().above();
            if (above.getY() >= context.getLevel().getMaxBuildHeight() || !context.getLevel().getBlockState(above).canBeReplaced(context)) return null;
            return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            level.setBlock(pos.above(), state.setValue(HALF, DoubleBlockHalf.UPPER), 3);
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction way, BlockState other, LevelAccessor level, BlockPos pos, BlockPos at) {
            boolean lower = state.getValue(HALF) == DoubleBlockHalf.LOWER;
            if (way != (lower ? Direction.UP : Direction.DOWN)) return state;
            return other.is(this) && other.getValue(HALF) != state.getValue(HALF) ? state : Blocks.AIR.defaultBlockState();
        }

        /** The lower half has the drop; in creative, or by hand, breaking the upper one must not give it. */
        @Override
        public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
            BlockPos foot = foot(state, pos);
            if (!level.isClientSide() && !foot.equals(pos) && level.getBlockState(foot).is(this)) {
                if (player.isCreative() || !player.hasCorrectToolForDrops(state, level, pos))
                    level.setBlock(foot, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
            }
            return super.playerWillDestroy(level, pos, state, player);
        }

        @Override
        protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
            return state.getValue(HALF) == DoubleBlockHalf.LOWER ? super.getDrops(state, params) : List.of();
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return Shapes.or(state.getValue(FACING).getAxis() == Direction.Axis.Z ? SIDES_X : SIDES_Z,
                    state.getValue(HALF) == DoubleBlockHalf.LOWER ? FLOOR : ROOF);
        }

        @Override
        protected boolean isPathfindable(BlockState state, net.minecraft.world.level.pathfinder.PathComputationType type) {
            return false;
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return state.getValue(HALF) == DoubleBlockHalf.UPPER ? null : (l, pos, s, be) -> {
                if (be instanceof Booth booth) booth.tick();
            };
        }
    }

    abstract static class Booth extends BlockEntity implements Metered {
        Booth(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        abstract void tick();

        /** The lower half, which does the work for both; null if it is gone. */
        Booth foot() {
            if (getBlockState().getValue(BoothBlock.HALF) == DoubleBlockHalf.LOWER) return this;
            return level != null && level.getBlockEntity(worldPosition.below()) instanceof Booth booth ? booth : null;
        }

        /** Who stands in it. */
        ServerPlayer inside() {
            AABB room = new AABB(worldPosition).expandTowards(0, 1, 0).deflate(0.12, 0, 0.12);
            for (Player player : level.players())
                if (player instanceof ServerPlayer p && p.isAlive() && !p.isSpectator() && room.contains(p.getX(), p.getY() + 0.1, p.getZ())) return p;
            return null;
        }

        void set(BlockState now) {
            if (now == getBlockState()) return;
            level.setBlock(worldPosition, now, 3);
        }

        @Override
        public Component meteredName() {
            return getBlockState().getBlock().getName();
        }

        @Override
        public java.util.Collection<BlockPos> signalPoints() {
            BlockPos foot = BoothBlock.foot(getBlockState(), worldPosition);
            return List.of(foot, foot.above());
        }
    }

    // ── The monitor ───────────────────────────────────────────────────────────

    enum Verdict implements StringRepresentable {
        IDLE, COUNTING, CLEAN, DIRTY;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static class MonitorBlock extends BoothBlock {
        public static final MapCodec<MonitorBlock> CODEC = simpleCodec(MonitorBlock::new);
        static final EnumProperty<Verdict> VERDICT = EnumProperty.create("verdict", Verdict.class);
        /** With a dirty verdict, which part beside this half it found: head and body above, legs and boots below. */
        static final BooleanProperty HIGH = BooleanProperty.create("high"), LOW = BooleanProperty.create("low");

        public MonitorBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER)
                    .setValue(VERDICT, Verdict.IDLE).setValue(HIGH, false).setValue(LOW, false));
        }

        @Override
        protected MapCodec<MonitorBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(VERDICT, HIGH, LOW);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new MonitorBlockEntity(pos, state);
        }

        /** A signal while someone clean stands in it, to open the way out. */
        @Override
        protected boolean isSignalSource(BlockState state) {
            return true;
        }

        @Override
        protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction way) {
            return state.getValue(VERDICT) == Verdict.CLEAN ? 15 : 0;
        }

        /** To a comparator, a signal while someone contaminated does. */
        @Override
        protected boolean hasAnalogOutputSignal(BlockState state) {
            return true;
        }

        @Override
        protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
            return state.getValue(VERDICT) == Verdict.DIRTY ? 15 : 0;
        }
    }

    static class MonitorBlockEntity extends Booth {
        /** Ticks one has to stand still, and ticks the verdict stays after they leave. */
        static final int COUNT = 100, STAYS = 60;
        /** A part with more dust than this is contaminated, in mSv/h. */
        static final float LIMIT = 0.5f;
        private static final String[] PARTS = {"head", "body", "legs", "boots"};

        private int counted, left;
        private java.util.UUID who;
        private Vec3 stood = Vec3.ZERO;
        /** What it last found: the dirtiest part in mSv/h, and what was inside the body in mSv. */
        private float highest, internal;

        MonitorBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.CONTAMINATION_MONITOR_BE.get(), pos, state);
        }

        private Verdict verdict() {
            return getBlockState().getValue(MonitorBlock.VERDICT);
        }

        @Override
        void tick() {
            if (level.isClientSide()) return;
            ServerPlayer player = inside();
            if (player == null) {
                counted = 0;
                who = null;
                if (verdict() == Verdict.COUNTING || verdict() != Verdict.IDLE && --left <= 0) show(Verdict.IDLE, null);
                return;
            }
            if (!player.getUUID().equals(who)) {
                who = player.getUUID();
                counted = 0;
                stood = player.position();
                show(Verdict.COUNTING, null);
            }
            if (counted >= COUNT) {
                left = STAYS;
                return;
            }
            // Turning round is fine, stepping about is not
            if (player.position().distanceToSqr(stood) > 0.0025) {
                if (counted > 20) player.displayClientMessage(Component.translatable("criticality.contamination_monitor.moved").withStyle(ChatFormatting.GOLD), true);
                stood = player.position();
                counted = 0;
                return;
            }
            if (counted % 20 == 0) {
                player.displayClientMessage(Component.translatable("criticality.contamination_monitor.counting", (COUNT - counted) / 20).withStyle(ChatFormatting.YELLOW), true);
                sound(Criticality.LOCATOR_BEEP_SOUND.get(), 0.3f, 1f);
            }
            if (++counted < COUNT) return;
            left = STAYS;
            judge(player);
        }

        private void judge(ServerPlayer player) {
            float[] parts = new float[BodyDust.PARTS];
            MutableComponent places = Component.empty();
            highest = 0f;
            for (int i = 0; i < parts.length; i++) {
                parts[i] = BodyDust.all(player, i);
                highest = Math.max(highest, parts[i]);
                if (parts[i] <= LIMIT) continue;
                if (!places.getSiblings().isEmpty()) places.append(", ");
                places.append(Component.translatable("criticality.contamination_monitor." + PARTS[i], RadiationDose.formatRate(parts[i])));
            }
            InternalDose inside = player.getData(Criticality.INTERNAL_DOSE);
            internal = inside.total();
            boolean carries = RadiationDose.carries(player), dirty = highest > LIMIT;
            show(dirty || carries ? Verdict.DIRTY : Verdict.CLEAN, parts);
            MutableComponent text = (dirty ? Component.translatable("criticality.contamination_monitor.dirty", places)
                    : carries ? Component.translatable("criticality.contamination_monitor.carries")
                    : Component.translatable("criticality.contamination_monitor.clean")).withStyle(dirty || carries ? ChatFormatting.RED : ChatFormatting.GREEN);
            player.displayClientMessage(text, true);
            // Nothing outside washes this off, so it is told but holds nobody back
            if (internal >= 1f) player.sendSystemMessage(Component.translatable("criticality.contamination_monitor.inside", RadiationDose.formatDose(inside.iodine()),
                    RadiationDose.formatDose(inside.caesium()), RadiationDose.formatDose(inside.dust())).withStyle(ChatFormatting.GOLD));
            if (dirty || carries) LogRecorder.alarm(level, List.of(worldPosition), player, dirty ? Component.translatable("criticality.log.dirty", RadiationDose.formatRate(highest)) : Component.translatable("criticality.log.carries"));
            if (dirty || carries) sound(ReactorAlarm.Tone.BUZZER.event(), 0.25f, 1.2f);
            else Milestones.reached(player, "clean");
            if (!dirty && !carries) sound(Criticality.ANNUNCIATOR_SOUNDS.get(7).get(), 0.3f, 1f);
            setChanged();
        }

        private void sound(net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
            level.playSound(null, worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, sound, SoundSource.BLOCKS, volume, pitch);
        }

        private void show(Verdict verdict, float[] parts) {
            boolean dirty = verdict == Verdict.DIRTY && parts != null;
            if (verdict == Verdict.IDLE) highest = internal = 0f;
            BlockPos above = worldPosition.above();
            BlockState upper = level.getBlockState(above);
            if (upper.getBlock() instanceof MonitorBlock)
                level.setBlock(above, upper.setValue(MonitorBlock.VERDICT, verdict).setValue(MonitorBlock.HIGH, dirty && parts[BodyDust.HEAD] > LIMIT)
                        .setValue(MonitorBlock.LOW, dirty && parts[BodyDust.BODY] > LIMIT), 3);
            set(getBlockState().setValue(MonitorBlock.VERDICT, verdict).setValue(MonitorBlock.HIGH, dirty && parts[BodyDust.LEGS] > LIMIT)
                    .setValue(MonitorBlock.LOW, dirty && parts[BodyDust.FEET] > LIMIT));
        }

        @Override
        public boolean running() {
            return verdict() != Verdict.IDLE;
        }

        /** Always in mSv/h and mSv, so that a window can compare them with a number. */
        @Override
        public List<Meter> meters() {
            MonitorBlockEntity at = foot() instanceof MonitorBlockEntity foot ? foot : this;
            return List.of(new Meter("contamination", "mSv/h", String.format(Locale.ROOT, "%.1f mSv/h", at.highest), Mth.clamp(at.highest / 60f, 0f, 1f), Scale.BUILDUP),
                    new Meter("contamination_inside", "mSv", String.format(Locale.ROOT, "%.0f mSv", at.internal), Mth.clamp(at.internal / 1000f, 0f, 1f), Scale.BUILDUP));
        }
    }

    // ── The shower ────────────────────────────────────────────────────────────

    public static class ShowerBlock extends BoothBlock {
        public static final MapCodec<ShowerBlock> CODEC = simpleCodec(ShowerBlock::new);
        static final BooleanProperty RUNNING = BooleanProperty.create("running");

        public ShowerBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER).setValue(RUNNING, false));
        }

        @Override
        protected MapCodec<ShowerBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(RUNNING);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new ShowerBlockEntity(pos, state);
        }
    }

    static class ShowerBlockEntity extends Booth implements IHaveGoggleInformation {
        static final int CAPACITY = 4000;
        /** Water used, in mB per tick. */
        static final int FLOW = 10;
        /** Share of the dust that comes off each second. */
        static final float WASHED = 0.2f;

        final FluidTank water = new FluidTank(CAPACITY, stack -> stack.getFluid() == Fluids.WATER);
        final FluidTank used = new FluidTank(CAPACITY, stack -> stack.getFluid() == Criticality.LIGHT_WATER_STILL.get());
        private int sentWater, sentUsed;

        ShowerBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.DECONTAMINATION_SHOWER_BE.get(), pos, state);
        }

        private ShowerBlockEntity main() {
            return foot() instanceof ShowerBlockEntity foot ? foot : this;
        }

        @Override
        void tick() {
            if (level.isClientSide()) {
                if (getBlockState().getValue(ShowerBlock.RUNNING)) spray();
                return;
            }
            ServerPlayer player = inside();
            boolean runs = player != null && water.getFluidAmount() >= FLOW && used.getSpace() >= FLOW;
            if (runs) {
                water.drain(FLOW, IFluidHandler.FluidAction.EXECUTE);
                used.fill(new FluidStack(Criticality.LIGHT_WATER_STILL.get(), FLOW), IFluidHandler.FluidAction.EXECUTE);
                setChanged();
                player.clearFire();
                if (level.getGameTime() % 20 == 0) {
                    float off = 0f, left = 0f;
                    for (int part = 0; part < BodyDust.PARTS; part++) {
                        off += BodyDust.wash(player, part, WASHED);
                        left += BodyDust.all(player, part);
                    }
                    if (off > 0f && left <= 0f) Milestones.reached(player, "washed");
                }
                if (level.getGameTime() % 8 == 0)
                    level.playSound(null, worldPosition.above(), SoundEvents.WEATHER_RAIN, SoundSource.BLOCKS, 0.35f, 1.3f);
            } else if (player != null && level.getGameTime() % 20 == 0) {
                player.displayClientMessage(Component.translatable("criticality.decontamination_shower." + (used.getSpace() < FLOW ? "full" : "dry")).withStyle(ChatFormatting.RED), true);
            }
            set(getBlockState().setValue(ShowerBlock.RUNNING, runs));
            if (level.getGameTime() % 10 == 0 && (sentWater != water.getFluidAmount() || sentUsed != used.getFluidAmount())) {
                sentWater = water.getFluidAmount();
                sentUsed = used.getFluidAmount();
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        private void spray() {
            for (int i = 0; i < 5; i++)
                level.addParticle(ParticleTypes.FALLING_WATER, worldPosition.getX() + 0.2 + level.random.nextFloat() * 0.6, worldPosition.getY() + 1.8,
                        worldPosition.getZ() + 0.2 + level.random.nextFloat() * 0.6, 0, 0, 0);
            if (level.random.nextInt(3) == 0)
                level.addParticle(ParticleTypes.SPLASH, worldPosition.getX() + 0.2 + level.random.nextFloat() * 0.6, worldPosition.getY() + 0.1,
                        worldPosition.getZ() + 0.2 + level.random.nextFloat() * 0.6, 0, 0, 0);
        }

        /** Clean water in at either half, used water out. */
        IFluidHandler handler() {
            return main().pipes;
        }

        private final IFluidHandler pipes = new IFluidHandler() {
            @Override public int getTanks() { return 2; }
            @Override public FluidStack getFluidInTank(int tank) { return (tank == 0 ? water : used).getFluid(); }
            @Override public int getTankCapacity(int tank) { return CAPACITY; }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return tank == 0 && water.isFluidValid(stack); }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                int filled = water.fill(resource, action);
                if (filled > 0 && action.execute()) setChanged();
                return filled;
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                return done(used.drain(resource, action), action);
            }

            @Override
            public FluidStack drain(int most, FluidAction action) {
                return done(used.drain(most, action), action);
            }

            private FluidStack done(FluidStack out, FluidAction action) {
                if (!out.isEmpty() && action.execute()) setChanged();
                return out;
            }
        };

        @Override
        public boolean running() {
            return main().getBlockState().getValue(ShowerBlock.RUNNING);
        }

        @Override
        public List<Meter> meters() {
            return List.of(Metered.tank("shower_water", "WATER", main().pipes, 0, Scale.SUPPLY), Metered.tank("shower_used", "USED", main().pipes, 1, Scale.BUILDUP));
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
            ShowerBlockEntity at = main();
            tooltip.add(Component.literal("    ").append(meteredName()));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.decontamination_shower.tanks",
                    at.water.getFluidAmount(), at.used.getFluidAmount(), CAPACITY).withStyle(ChatFormatting.GRAY)));
            if (at.used.getSpace() < FLOW)
                tooltip.add(Component.literal("    ").append(Component.translatable("criticality.decontamination_shower.full").withStyle(ChatFormatting.RED)));
            else if (at.water.getFluidAmount() < FLOW)
                tooltip.add(Component.literal("    ").append(Component.translatable("criticality.decontamination_shower.dry").withStyle(ChatFormatting.RED)));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putInt("Water", water.getFluidAmount());
            tag.putInt("Used", used.getFluidAmount());
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            water.setFluid(new FluidStack(Fluids.WATER, tag.getInt("Water")));
            used.setFluid(new FluidStack(Criticality.LIGHT_WATER_STILL.get(), tag.getInt("Used")));
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return saveCustomOnly(registries);
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
