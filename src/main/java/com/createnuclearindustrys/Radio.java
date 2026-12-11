package com.createnuclearindustrys;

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

    /** What the network needs to know of one mast. */
    record Station(int range, int channel) {}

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
                player.displayClientMessage(Component.translatable("createnuclearindustrys.radio.channel",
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
            return CreateNuclearIndustrys.RADIO_BASE_BE.get();
        }
    }

    public static class BaseBlockEntity extends KineticBlockEntity implements IHaveGoggleInformation {
        int channel = DyeColor.WHITE.getId();
        private int range, sections, drives = -1;
        private boolean antenna, storm, powered;
        private int links;

        public BaseBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void tick() {
            super.tick();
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
            int nowDrives = driven(getSpeed(), n);
            boolean nowPowered = nowDrives >= 0 && !isOverStressed();
            boolean nowStorm = level.isThundering() && level.canSeeSky(at.above());
            int nowRange = head && nowPowered ? Config.RADIO_BASE_RANGE.get() + nowDrives * Config.RADIO_RANGE_PER_SECTION.get() : 0;
            if (nowStorm) nowRange /= 2;
            SignalNetwork net = SignalNetwork.of(server);
            net.station(worldPosition, nowPowered && nowRange > 0 ? new Station(nowRange, channel) : null);
            int nowLinks = net.radioLinks(worldPosition);
            if (n != sections || head != antenna || nowPowered != powered || nowStorm != storm || nowRange != range || nowLinks != links
                    || nowDrives != drives) {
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

        @Override
        public float calculateStressApplied() {
            float impact = impact(sections);
            lastStressApplied = impact;
            return impact;
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.createnuclearindustrys.radio_base")));
            Component status;
            if (!antenna) status = Component.translatable("createnuclearindustrys.radio.no_antenna").withStyle(ChatFormatting.RED);
            else if (!powered) status = Component.translatable("createnuclearindustrys.radio.no_power", speedFor(0)).withStyle(ChatFormatting.GOLD);
            else status = Component.translatable("createnuclearindustrys.radio.range", range, drives, sections).withStyle(ChatFormatting.GREEN);
            tooltip.add(Component.literal("    ").append(status));
            if (antenna && drives < sections)
                tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.radio.full_speed",
                        speedFor(sections)).withStyle(ChatFormatting.GOLD)));
            tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.radio.channel",
                    Component.translatable("color.minecraft." + DyeColor.byId(channel).getName())).withStyle(ChatFormatting.GRAY)));
            if (powered && antenna)
                tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.radio.links", links)
                        .withStyle(links > 0 ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY)));
            if (storm) tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.radio.storm")
                    .withStyle(ChatFormatting.YELLOW)));
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            return true;
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            tag.putInt("Channel", channel);
            if (clientPacket) {
                tag.putInt("Range", range);
                tag.putInt("Sections", sections);
                tag.putInt("Drives", drives);
                tag.putBoolean("Antenna", antenna);
                tag.putBoolean("Storm", storm);
                tag.putBoolean("Powered", powered);
                tag.putInt("Links", links);
            }
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            channel = tag.contains("Channel") ? tag.getInt("Channel") : DyeColor.WHITE.getId();
            if (clientPacket) {
                range = tag.getInt("Range");
                sections = tag.getInt("Sections");
                drives = tag.getInt("Drives");
                antenna = tag.getBoolean("Antenna");
                storm = tag.getBoolean("Storm");
                powered = tag.getBoolean("Powered");
                links = tag.getInt("Links");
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
}
