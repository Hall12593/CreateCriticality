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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * Radio for the signal network: a Radio Base, a lattice mast of Radio Mast sections on top of it
 * and a Radio Antenna at the very top. While the base turns fast enough, its network reaches every
 * other working mast on the same channel (set with a dye) when each is within the other's range,
 * and it broadcasts to alarms on its channel within range. A taller mast reaches further but
 * needs more speed and stress to drive; a thunderstorm halves the range.
 */
public final class Radio {

    private Radio() {}

    /** The most sections a mast counts. */
    static final int MAX_SECTIONS = 40;

    /** Stress impact, per RPM, of a base: a little for itself, more for each section it drives. */
    static float impact(int sections) {
        return 2f + 0.5f * sections;
    }

    /** RPM a base needs to drive this many sections (zero for the antenna alone). */
    static int speedFor(int sections) {
        return Config.RADIO_MIN_SPEED.get() + sections * Config.RADIO_SPEED_PER_SECTION.get();
    }

    /** How many of its sections a base turning at this speed drives, or -1 below the minimum. */
    static int driven(float speed, int sections) {
        float rpm = Math.abs(speed);
        if (rpm < Config.RADIO_MIN_SPEED.get()) return -1;
        int per = Config.RADIO_SPEED_PER_SECTION.get();
        return per <= 0 ? sections : Math.min(sections, (int) ((rpm - Config.RADIO_MIN_SPEED.get()) / per));
    }

    /** What the network needs to know of one mast: its range, channel and where its antenna sits. */
    record Station(int range, int channel, BlockPos antenna) {}

    /** Share of its range an antenna keeps with no open sky above it. */
    static final float ROOFED = 0.25f;

    /** How far from a receiver walls are looked for, toward the mast, in blocks. */
    static final int WALL_SEARCH = 32;

    /** Share of the range lost through one block: little through glass and leaves, more the tougher it is. */
    static float loss(BlockState state, BlockGetter level, BlockPos pos) {
        if (state.getCollisionShape(level, pos).isEmpty()) return 0f;
        if (!state.canOcclude()) return 0.05f;
        return Math.min(0.5f, 0.15f + state.getBlock().getExplosionResistance() / 100f);
    }

    /** What a receiver at one spot picks up from one mast. */
    record Signal(BlockPos base, double distance, float strength, int walls) {}

    /**
     * The signal of a mast at a receiver: 1 at the mast, falling to 0 at the edge of its range,
     * the range cut by each wall within WALL_SEARCH blocks of the receiver on the line to the
     * antenna. Null out of range.
     */
    static Signal signal(Level level, BlockPos at, BlockPos base, Station station) {
        net.minecraft.world.phys.Vec3 from = net.minecraft.world.phys.Vec3.atCenterOf(at), to = net.minecraft.world.phys.Vec3.atCenterOf(station.antenna());
        double distance = from.distanceTo(to);
        if (distance > station.range()) return null;
        net.minecraft.world.phys.Vec3 step = to.subtract(from).normalize().scale(0.5);
        double search = Math.min(distance - 1, WALL_SEARCH);
        float keep = 1f;
        int walls = 0;
        BlockPos last = at;
        net.minecraft.world.phys.Vec3 p = from;
        for (double d = 0; d < search; d += 0.5, p = p.add(step)) {
            BlockPos b = BlockPos.containing(p);
            if (b.equals(last) || b.equals(at)) continue;
            last = b;
            if (!level.isLoaded(b)) break;
            float l = loss(level.getBlockState(b), level, b);
            if (l > 0f) {
                keep *= 1f - l;
                walls++;
            }
        }
        double range = station.range() * keep;
        if (distance > range) return null;
        return new Signal(base, distance, (float) (1 - distance / range), walls);
    }

    /** The base: a shaft goes in on the face it was placed against, the mast stands on top. */
    public static class BaseBlock extends DirectionalKineticBlock implements IBE<BaseBlockEntity> {
        public BaseBlock(Properties properties) {
            super(properties);
        }

        @Override
        public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
            // The shaft can go in at any side but the top, where the mast stands
            Direction face = context.getClickedFace().getOpposite();
            if (face == Direction.UP) face = Direction.DOWN;
            return defaultBlockState().setValue(FACING, face);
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
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                  InteractionHand hand, BlockHitResult hit) {
            if (!(stack.getItem() instanceof DyeItem dye)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (!level.isClientSide() && level.getBlockEntity(pos) instanceof BaseBlockEntity be) {
                be.channel = dye.getDyeColor().getId();
                be.notifyUpdate();
                be.update();
                level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1f, 1f);
                player.displayClientMessage(Component.translatable("criticality.radio.channel",
                        Component.translatable("color.minecraft." + dye.getDyeColor().getName())), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide());
        }

        @Override
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (level instanceof ServerLevel server && !state.is(newState.getBlock())) SignalNetwork.of(server).station(pos, null);
            IBE.onRemove(state, level, pos, newState);
        }

        @Override
        public Class<BaseBlockEntity> getBlockEntityClass() {
            return BaseBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends BaseBlockEntity> getBlockEntityType() {
            return Criticality.RADIO_BASE_BE.get();
        }
    }

    public static class BaseBlockEntity extends KineticBlockEntity implements IHaveGoggleInformation, MotorSupply.Wired {
        int channel = DyeColor.WHITE.getId();
        private int range, sections, drives = -1;
        private boolean antenna, storm, powered, roofed;
        private int links;

        final MotorSupply supply = MotorSupply.of(impact(0), 32f);

        @Override
        public MotorSupply supply() {
            return supply;
        }

        public BaseBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void tick() {
            super.tick();
            if (supply != null && level != null && level.isClientSide()) supply.spin();
            if (level instanceof ServerLevel && level.getGameTime() % 20 == Math.floorMod(worldPosition.hashCode(), 20)) update();
        }

        /** Measures the mast, and tells the network what this station reaches. */
        void update() {
            if (!(level instanceof ServerLevel server)) return;
            int n = 0;
            BlockPos at = worldPosition.above();
            while (n < MAX_SECTIONS && level.getBlockState(at).getBlock() instanceof MastBlock) {
                n++;
                at = at.above();
            }
            boolean head = level.getBlockState(at).getBlock() instanceof AntennaBlock;
            // Wired, its motor is geared for the mast it stands under
            if (supply != null) supply.load(impact(n), speedFor(n));
            int nowDrives = driven(motorRpm(), n);
            boolean nowPowered = nowDrives >= 0;
            boolean sky = openSky(level, at);
            boolean nowStorm = level.isThundering() && sky;
            int nowRange = head && nowPowered ? Config.RADIO_BASE_RANGE.get() + nowDrives * Config.RADIO_RANGE_PER_SECTION.get() : 0;
            if (nowStorm) nowRange /= 2;
            boolean nowRoofed = head && !sky;
            if (nowRoofed) nowRange = (int) (nowRange * ROOFED);
            SignalNetwork net = SignalNetwork.of(server);
            net.station(worldPosition, nowPowered && nowRange > 0 ? new Station(nowRange, channel, at.immutable()) : null);
            int nowLinks = net.radioLinks(worldPosition);
            if (n != sections || head != antenna || nowPowered != powered || nowStorm != storm || nowRange != range || nowLinks != links
                    || nowDrives != drives || nowRoofed != roofed) {
                roofed = nowRoofed;
                boolean taller = n != sections;
                sections = n;
                drives = nowDrives;
                // A taller mast is heavier to drive
                if (taller && hasNetwork()) getOrCreateNetwork().updateStressFor(this, calculateStressApplied());
                antenna = head;
                powered = nowPowered;
                storm = nowStorm;
                range = nowRange;
                links = nowLinks;
                notifyUpdate();
            }
        }

        /** Whether nothing solid stands over the antenna (barriers aside), up to the highest block there. */
        static boolean openSky(Level level, BlockPos antenna) {
            int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, antenna.getX(), antenna.getZ());
            BlockPos.MutableBlockPos p = antenna.mutable();
            for (int y = antenna.getY() + 1; y < top; y++) {
                BlockState state = level.getBlockState(p.setY(y));
                if (state.canOcclude() && !state.is(net.minecraft.world.level.block.Blocks.BARRIER)) return false;
            }
            return true;
        }

        @Override
        public float calculateStressApplied() {
            float impact = impact(sections);
            lastStressApplied = impact;
            return impact;
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.radio_base")));
            Component status;
            if (!antenna) status = Component.translatable("criticality.radio.no_antenna").withStyle(ChatFormatting.RED);
            else if (!powered) status = Component.translatable("criticality.radio.no_power", speedFor(0)).withStyle(ChatFormatting.GOLD);
            else status = Component.translatable("criticality.radio.range", range, drives, sections).withStyle(ChatFormatting.GREEN);
            tooltip.add(Component.literal("    ").append(status));
            if (antenna && drives < sections)
                tooltip.add(Component.literal("    ").append(Component.translatable("criticality.radio.full_speed",
                        speedFor(sections)).withStyle(ChatFormatting.GOLD)));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.radio.channel",
                    Component.translatable("color.minecraft." + DyeColor.byId(channel).getName())).withStyle(ChatFormatting.GRAY)));
            if (powered && antenna)
                tooltip.add(Component.literal("    ").append(Component.translatable("criticality.radio.links", links)
                        .withStyle(links > 0 ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY)));
            if (roofed) tooltip.add(Component.literal("    ").append(Component.translatable("criticality.radio.roofed")
                    .withStyle(ChatFormatting.YELLOW)));
            if (storm) tooltip.add(Component.literal("    ").append(Component.translatable("criticality.radio.storm")
                    .withStyle(ChatFormatting.YELLOW)));
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (supply != null) supply.write(tag, clientPacket);
            tag.putInt("Channel", channel);
            if (clientPacket) {
                tag.putInt("Range", range);
                tag.putInt("Sections", sections);
                tag.putInt("Drives", drives);
                tag.putBoolean("Roofed", roofed);
                tag.putBoolean("Antenna", antenna);
                tag.putBoolean("Storm", storm);
                tag.putBoolean("Powered", powered);
                tag.putInt("Links", links);
            }
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            if (supply != null) supply.read(tag, clientPacket);
            channel = tag.contains("Channel") ? tag.getInt("Channel") : DyeColor.WHITE.getId();
            if (clientPacket) {
                range = tag.getInt("Range");
                sections = tag.getInt("Sections");
                drives = tag.getInt("Drives");
                roofed = tag.getBoolean("Roofed");
                antenna = tag.getBoolean("Antenna");
                storm = tag.getBoolean("Storm");
                powered = tag.getBoolean("Powered");
                links = tag.getInt("Links");
                if (supply != null) supply.load(impact(sections), speedFor(sections));
            }
        }
    }

    /** One section of lattice mast. */
    public static class MastBlock extends Block {
        private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 16, 13);

        public MastBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }
    }

    /** The aerial on top of the mast, with its warning lamp. */
    public static class AntennaBlock extends Block {
        private static final VoxelShape SHAPE = Block.box(4, 0, 4, 12, 16, 12);

        public AntennaBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }
    }

    /**
     * A handheld field-strength meter. Held, it shows the strongest signal on its channel at the
     * holder's spot, walls counted, and clicks faster the stronger it is. Right-click lists the
     * masts heard; sneak-right-click changes channel.
     */
    public static class DetectorItem extends net.minecraft.world.item.Item {
        public DetectorItem(Properties properties) {
            super(properties.stacksTo(1));
        }

        static int channel(ItemStack stack) {
            CompoundTag tag = stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                    net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
            return tag.contains("Channel") ? tag.getInt("Channel") : DyeColor.WHITE.getId();
        }

        static Component channelName(int channel) {
            return Component.translatable("color.minecraft." + DyeColor.byId(channel).getName());
        }

        @Override
        public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level.isClientSide()) return net.minecraft.world.InteractionResultHolder.success(stack);
            int channel = channel(stack);
            if (player.isShiftKeyDown()) {
                int next = (channel + 1) % 16;
                net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, stack,
                        tag -> tag.putInt("Channel", next));
                player.displayClientMessage(Component.translatable("criticality.radio.channel", channelName(next)), true);
                level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4f, 1.4f);
                return net.minecraft.world.InteractionResultHolder.success(stack);
            }
            List<Signal> heard = SignalNetwork.signals(level, player.blockPosition(), channel);
            player.sendSystemMessage(Component.translatable("criticality.radio.detector.heard", heard.size(), channelName(channel))
                    .withStyle(ChatFormatting.GOLD));
            for (Signal s : heard.subList(0, Math.min(8, heard.size())))
                player.sendSystemMessage(Component.translatable("criticality.radio.detector.mast",
                        s.base().getX(), s.base().getY(), s.base().getZ(), (int) s.distance(), Math.round(s.strength() * 100), s.walls())
                        .withStyle(ChatFormatting.GRAY));
            return net.minecraft.world.InteractionResultHolder.success(stack);
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity entity, int slot, boolean selected) {
            if (!(entity instanceof net.minecraft.server.level.ServerPlayer player) || level.getGameTime() % 5 != 0) return;
            if (!selected && player.getOffhandItem() != stack) return;
            int channel = channel(stack);
            List<Signal> heard = SignalNetwork.signals(level, player.blockPosition(), channel);
            float strength = heard.isEmpty() ? 0f : heard.get(0).strength();
            int bars = heard.isEmpty() ? 0 : 1 + Math.min(9, (int) (strength * 10));
            String meter = "|".repeat(bars) + "·".repeat(10 - bars);
            ChatFormatting colour = bars == 0 ? ChatFormatting.DARK_GRAY : bars < 4 ? ChatFormatting.RED : bars < 7 ? ChatFormatting.YELLOW : ChatFormatting.GREEN;
            player.displayClientMessage(Component.translatable("criticality.radio.detector.meter", channelName(channel),
                    Component.literal(meter).withStyle(colour), heard.isEmpty() ? Component.translatable("criticality.radio.detector.none")
                            : Component.literal(Math.round(strength * 100) + "%")), true);
            // Static clicks, faster the stronger the signal
            if (bars > 0 && level.getGameTime() % Math.max(5, 40 - bars * 4) < 5)
                player.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.35f, 0.8f + strength);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
            tooltip.add(Component.translatable("criticality.radio.channel", channelName(channel(stack))).withStyle(ChatFormatting.GRAY));
        }
    }
}
