package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * The Fuel Transfer Tube: a sealed steel tube, straight, with a Transfer Port at each end. Rods
 * put into one port ride a carriage down the tube to the other, one at a time, and wait in its
 * output. Belts and chutes are open and let the rods' radiation out; the tube lets out a twentieth
 * and the ports a tenth. Break the tube with rods inside and they fall out where they were.
 */
public final class FuelTransfer {

    private FuelTransfer() {}

    static final int SEND = 4, RECEIVED = 8;
    /** Longest tube between two ports. */
    static final int MAX_LENGTH = 64;
    /** Blocks a carriage covers each tick. */
    static final float SPEED = 0.25f;
    /** Carriages in a tube at once, and blocks between them. */
    static final int MAX_CARRIAGES = 4;
    static final float SPACING = 1.5f;

    /** Anything radioactive may go through: rods, cooled fuel, corium, ore. */
    static boolean accepts(ItemStack stack) {
        return RadiationDose.uraniumRate(stack) > 0f;
    }

    // ── Tube ─────────────────────────────────────────────────────────────────

    public static class TubeBlock extends RotatedPillarBlock {
        public TubeBlock(Properties properties) {
            super(properties);
        }

        /** Broken with carriages inside: they spill. */
        @Override
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            super.onRemove(state, level, pos, newState, moving);
            if (level.isClientSide() || state.is(newState.getBlock())) return;
            Direction.Axis axis = state.getValue(AXIS);
            for (Direction dir : new Direction[]{Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE),
                    Direction.fromAxisAndDirection(axis, Direction.AxisDirection.NEGATIVE)}) {
                BlockPos at = pos;
                for (int i = 0; i <= MAX_LENGTH; i++) {
                    at = at.relative(dir);
                    BlockState here = level.getBlockState(at);
                    if (here.getBlock() instanceof PortBlock && here.getValue(PortBlock.FACING) == dir.getOpposite()
                            && level.getBlockEntity(at) instanceof PortBlockEntity port) {
                        port.spill();
                        break;
                    }
                    if (!(here.getBlock() instanceof TubeBlock) || here.getValue(AXIS) != axis) break;
                }
            }
        }
    }

    // ── Port ─────────────────────────────────────────────────────────────────

    public static class PortBlock extends DirectionalBlock implements IBE<PortBlockEntity>,
            com.simibubi.create.content.equipment.wrench.IWrenchable {
        public static final com.mojang.serialization.MapCodec<PortBlock> CODEC = simpleCodec(PortBlock::new);

        public PortBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
        }

        @Override
        protected com.mojang.serialization.MapCodec<? extends DirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        /** Faces the tube: placed against a tube, toward it; otherwise away from the player. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            for (Direction dir : Direction.values()) {
                BlockState next = context.getLevel().getBlockState(context.getClickedPos().relative(dir));
                if (next.getBlock() instanceof TubeBlock && next.getValue(TubeBlock.AXIS) == dir.getAxis())
                    return defaultBlockState().setValue(FACING, dir);
            }
            return defaultBlockState().setValue(FACING, context.getNearestLookingDirection());
        }

        /** Not facing a tube yet: turns to one laid beside it. */
        @Override
        protected BlockState updateShape(BlockState state, Direction dir, BlockState neighbour,
                                         net.minecraft.world.level.LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
            if (neighbour.getBlock() instanceof TubeBlock && neighbour.getValue(TubeBlock.AXIS) == dir.getAxis()
                    && !faces(level, pos, state.getValue(FACING)))
                return state.setValue(FACING, dir);
            return state;
        }

        private static boolean faces(net.minecraft.world.level.LevelAccessor level, BlockPos pos, Direction facing) {
            BlockState next = level.getBlockState(pos.relative(facing));
            return next.getBlock() instanceof TubeBlock && next.getValue(TubeBlock.AXIS) == facing.getAxis();
        }

        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                  Player player, InteractionHand hand, BlockHitResult hit) {
            if (!accepts(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            PortBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return ItemInteractionResult.FAIL;
            ItemStack left = be.automation.insertItem(0, stack.copy(), false);
            if (left.getCount() == stack.getCount()) return ItemInteractionResult.FAIL;
            if (!player.isCreative()) stack.setCount(left.getCount());
            return ItemInteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            PortBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return InteractionResult.PASS;
            for (int i = SEND + RECEIVED - 1; i >= 0; i--) {
                ItemStack out = be.inventory.extractItem(i, 64, false);
                if (out.isEmpty()) continue;
                if (!player.addItem(out)) Block.popResource(level, pos.relative(state.getValue(FACING).getOpposite()), out);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        @Override
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof PortBlockEntity be) {
                be.spill();
                for (int i = 0; i < SEND + RECEIVED; i++) Block.popResource(level, pos, be.inventory.getStackInSlot(i));
            }
            super.onRemove(state, level, pos, newState, moving);
        }

        @Override
        public Class<PortBlockEntity> getBlockEntityClass() {
            return PortBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends PortBlockEntity> getBlockEntityType() {
            return Criticality.TRANSFER_PORT_BE.get();
        }

        @Override
        public <S extends BlockEntity> BlockEntityTicker<S> getTicker(Level level, BlockState state, BlockEntityType<S> type) {
            return level.isClientSide() ? null : (l, p, s, be) -> {
                if (be instanceof PortBlockEntity port) port.serverTick();
            };
        }
    }

    /** One rod on its way, so far along the tube from the port that sent it. */
    static final class Carriage {
        ItemStack stack;
        float progress;

        Carriage(ItemStack stack, float progress) {
            this.stack = stack;
            this.progress = progress;
        }
    }

    public static class PortBlockEntity extends BlockEntity implements IHaveGoggleInformation, RadiationSources.Shielded {
        /** Slots 0..3 waiting to be sent, 4..11 arrived from the other end. */
        final ItemStackHandler inventory = new ItemStackHandler(SEND + RECEIVED) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return accepts(stack);
            }

            @Override
            protected void onContentsChanged(int slot) {
                setChanged();
            }
        };

        /** Funnels, chutes and arms: in to be sent, out from what arrived. */
        final IItemHandler automation = new IItemHandler() {
            @Override public int getSlots() { return SEND + RECEIVED; }
            @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot); }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return slot < SEND && accepts(stack); }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (!accepts(stack)) return stack;
                ItemStack left = stack;
                for (int i = 0; i < SEND && !left.isEmpty(); i++) left = inventory.insertItem(i, left, simulate);
                return left;
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return slot < SEND ? ItemStack.EMPTY : inventory.extractItem(slot, amount, simulate);
            }
        };

        /** Carriages this port has sent, still in the tube. */
        final List<Carriage> carriages = new ArrayList<>();
        /** Blocks to the other port, or 0 with no tube and port at the other end. */
        int length;
        /** The tube runs on into a chunk that is not loaded, so what is at its end is not known. */
        private boolean away;

        public PortBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        IItemHandler automation() {
            return automation;
        }

        Direction facing() {
            return getBlockState().getValue(PortBlock.FACING);
        }

        /** The port at the far end of a straight tube, and how far it is; null when there is none. */
        PortBlockEntity partner() {
            away = false;
            if (level == null) return null;
            Direction dir = facing();
            BlockPos at = worldPosition;
            for (int i = 1; i <= MAX_LENGTH + 1; i++) {
                at = at.relative(dir);
                if (!level.isLoaded(at)) {
                    away = true;
                    return null;
                }
                BlockState state = level.getBlockState(at);
                if (state.getBlock() instanceof PortBlock) {
                    length = i;
                    return i > 1 && state.getValue(PortBlock.FACING) == dir.getOpposite()
                            && level.getBlockEntity(at) instanceof PortBlockEntity port ? port : null;
                }
                if (!(state.getBlock() instanceof TubeBlock) || state.getValue(TubeBlock.AXIS) != dir.getAxis()) break;
            }
            length = 0;
            return null;
        }

        void serverTick() {
            PortBlockEntity other = partner();
            if (other == null) {
                // Only a tube seen to be broken spills. One that runs on out of the loaded chunks waits
                if (!away && !carriages.isEmpty()) spill();
                return;
            }
            // Move each carriage on, never into the one ahead; the first one in waits at the far
            // end until there is room in the other port
            float limit = length;
            boolean moved = false;
            for (int i = 0; i < carriages.size(); i++) {
                Carriage c = carriages.get(i);
                float next = Math.min(limit, c.progress + SPEED);
                if (next != c.progress) {
                    c.progress = next;
                    moved = true;
                }
                limit = c.progress - SPACING;
            }
            if (!carriages.isEmpty() && carriages.get(0).progress >= length) {
                Carriage first = carriages.get(0);
                ItemStack left = first.stack;
                for (int i = SEND; i < SEND + RECEIVED && !left.isEmpty(); i++) left = other.inventory.insertItem(i, left, false);
                if (left.isEmpty()) carriages.remove(0);
                else first.stack = left;
                moved = true;
            }
            // Send the next rod once the last carriage has moved off
            if (carriages.size() < MAX_CARRIAGES && (carriages.isEmpty() || carriages.get(carriages.size() - 1).progress >= SPACING)) {
                for (int i = 0; i < SEND; i++) {
                    ItemStack one = inventory.extractItem(i, 1, false);
                    if (one.isEmpty()) continue;
                    carriages.add(new Carriage(one, 0f));
                    moved = true;
                    break;
                }
            }
            if (moved) setChanged();
        }

        /** The tube is broken: what is in it falls out where it was. */
        void spill() {
            if (level == null || level.isClientSide() || carriages.isEmpty()) return;
            for (Carriage c : carriages) {
                Vec3 at = carriageAt(c);
                ItemEntity item = new ItemEntity(level, at.x, at.y, at.z, c.stack);
                level.addFreshEntity(item);
            }
            carriages.clear();
            setChanged();
        }

        Vec3 carriageAt(Carriage c) {
            Direction dir = facing();
            return Vec3.atCenterOf(worldPosition).add(Vec3.atLowerCornerOf(dir.getNormal()).scale(c.progress));
        }

        @Override
        public void emit(RadiationSources.Sink sink) {
            // The port is a cask: a tenth gets out. The tube walls let out a twentieth
            sink.leak(Vec3.atCenterOf(worldPosition), RadiationSources.rate(inventory) * 0.1f);
            for (Carriage c : carriages) sink.leak(carriageAt(c), RadiationSources.rate(c.stack) * 0.05f);
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            String p = "criticality.transfer_port.";
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.fuel_transfer_port")));
            PortBlockEntity other = partner();
            tooltip.add(Component.literal("    ").append(other == null
                    ? Component.translatable(p + (away ? "away" : "unconnected")).withStyle(ChatFormatting.GOLD)
                    : Component.translatable(p + "connected", length).withStyle(ChatFormatting.GREEN)));
            int send = 0, received = 0;
            for (int i = 0; i < SEND; i++) send += inventory.getStackInSlot(i).getCount();
            for (int i = SEND; i < SEND + RECEIVED; i++) received += inventory.getStackInSlot(i).getCount();
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "contents", send, carriages.size(), received)
                    .withStyle(ChatFormatting.GRAY)));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("Inventory", inventory.serializeNBT(registries));
            ListTag list = new ListTag();
            for (Carriage c : carriages) {
                CompoundTag one = new CompoundTag();
                one.put("Item", c.stack.save(registries));
                one.putFloat("Progress", c.progress);
                list.add(one);
            }
            tag.put("Carriages", list);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            inventory.deserializeNBT(registries, tag.getCompound("Inventory"));
            carriages.clear();
            for (Tag t : tag.getList("Carriages", Tag.TAG_COMPOUND)) {
                CompoundTag one = (CompoundTag) t;
                ItemStack stack = ItemStack.parseOptional(registries, one.getCompound("Item"));
                if (!stack.isEmpty()) carriages.add(new Carriage(stack, one.getFloat("Progress")));
            }
        }

        /** The goggles read on the client: send what they show. */
        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            saveAdditional(tag, registries);
            return tag;
        }

        @Override
        public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            if (level != null && !level.isClientSide() && level.getGameTime() % 10 == 0)
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }
}
