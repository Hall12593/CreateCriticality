package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.List;

/**
 * A Spent Fuel Rack: a steel frame of nine tubes standing on the floor of a pool. Spent fuel goes
 * here to lose its decay heat. Under deep water the rods are shielded and cooled, and once one is
 * cool enough the rack hands it out as Cooled Spent Fuel. Let the pool drain and the rack heats
 * up, gives off radiation and, packed with fresh spent fuel, melts down into corium.
 */
public final class SpentFuelRack {

    static final int SLOTS = 9;
    /** Blocks of water needed over the rack to cool and shield it, the rack's own included. */
    static final int DEPTH = 3;
    private static final float MELT = 1000f, AMBIENT = 20f;
    /** °C per tick a rod at full decay heat adds to a dry rack, and the share of the difference to the air it loses. */
    private static final float HEATING = 0.8f, AIR_LOSS = 0.001f;

    private SpentFuelRack() {}

    static boolean accepts(ItemStack stack) {
        return stack.getItem() instanceof FuelRodItem || stack.is(Criticality.COOLED_SPENT_FUEL.get());
    }

    // ── Block ────────────────────────────────────────────────────────────────

    public static class RackBlock extends Block implements SimpleWaterloggedBlock, IBE<RackBlockEntity> {
        public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
        private static final VoxelShape SHAPE = Shapes.or(Block.box(0, 0, 0, 16, 2, 16), Block.box(0, 2, 0, 16, 14, 16));

        public RackBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(WATERLOGGED, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(WATERLOGGED);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(WATERLOGGED,
                    context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER);
        }

        @Override
        protected FluidState getFluidState(BlockState state) {
            return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                         LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
            if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
            return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }

        /** A rod in hand goes into the first free tube. */
        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                  Player player, InteractionHand hand, BlockHitResult hit) {
            if (!accepts(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            RackBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return ItemInteractionResult.FAIL;
            ItemStack left = be.inventory.insertItem(be.firstFree(), stack.copyWithCount(1), false);
            if (!left.isEmpty()) return ItemInteractionResult.FAIL;
            if (!player.isCreative()) stack.shrink(1);
            level.playSound(null, pos, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 0.8f, 0.8f);
            return ItemInteractionResult.SUCCESS;
        }

        /** An empty hand lifts the last rod out: careful, if it is still hot. */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            RackBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return InteractionResult.PASS;
            for (int i = SLOTS - 1; i >= 0; i--) {
                ItemStack out = be.inventory.extractItem(i, 1, false);
                if (out.isEmpty()) continue;
                if (!player.addItem(out)) Block.popResource(level, pos.above(), out);
                level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 0.8f, 0.9f);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
            if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof RackBlockEntity be)
                for (int i = 0; i < SLOTS; i++) Block.popResource(level, pos, be.inventory.getStackInSlot(i));
            IBE.onRemove(state, level, pos, newState);
        }

        @Override
        public Class<RackBlockEntity> getBlockEntityClass() {
            return RackBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends RackBlockEntity> getBlockEntityType() {
            return Criticality.SPENT_FUEL_RACK_BE.get();
        }

        @Override
        public <S extends BlockEntity> BlockEntityTicker<S> getTicker(Level level, BlockState state, BlockEntityType<S> type) {
            return level.isClientSide() ? null : (l, p, s, be) -> ((RackBlockEntity) be).serverTick();
        }
    }

    // ── Block entity ─────────────────────────────────────────────────────────

    public static class RackBlockEntity extends BlockEntity implements IHaveGoggleInformation, RadiationSources.Shielded {
        /** Under water the pool shields it; run dry, its rods radiate as reactor rods do, by particles. */
        @Override
        public void emit(RadiationSources.Sink sink) {}

        final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return accepts(stack);
            }

            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }

            @Override
            protected void onContentsChanged(int slot) {
                if (level != null && getStackInSlot(slot).is(Criticality.SPENT_FUEL_ROD.get())) Milestones.near(level, worldPosition, "fuel_pool");
                changed();
            }
        };

        /**
         * What funnels and chutes see: anything a rack takes goes in; only Cooled Spent Fuel comes
         * out, so a funnel on the rack passes on the finished rods and leaves the rest to cool.
         */
        private final IItemHandler automation = new IItemHandler() {
            @Override public int getSlots() { return SLOTS; }
            @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot); }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return inventory.insertItem(slot, stack, simulate); }
            @Override public int getSlotLimit(int slot) { return 1; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return accepts(stack); }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                if (!inventory.getStackInSlot(slot).is(Criticality.COOLED_SPENT_FUEL.get())) return ItemStack.EMPTY;
                return inventory.extractItem(slot, amount, simulate);
            }
        };

        float temperature = AMBIENT;
        boolean covered;

        public RackBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        IItemHandler automation() {
            return automation;
        }

        int firstFree() {
            for (int i = 0; i < SLOTS; i++) if (inventory.getStackInSlot(i).isEmpty()) return i;
            return 0;
        }

        private void changed() {
            setChanged();
            if (level != null && !level.isClientSide())
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        /** Whether DEPTH blocks of water stand over the rack, counting its own. */
        boolean underWater() {
            if (level == null || !getBlockState().getValue(RackBlock.WATERLOGGED)) return false;
            for (int i = 1; i < DEPTH; i++)
                if (!level.getFluidState(worldPosition.above(i)).is(FluidTags.WATER)) return false;
            return true;
        }

        /** Decay heat of everything in the rack together, in rods at full decay heat. */
        float decayHeat() {
            if (level == null) return 0f;
            float sum = 0f;
            for (int i = 0; i < SLOTS; i++) {
                FuelRodBlockEntity.Fuel fuel = inventory.getStackInSlot(i).get(Criticality.FUEL.get());
                if (fuel != null) sum += fuel.decayAt(level.getGameTime());
            }
            return sum;
        }

        void serverTick() {
            if (!(level instanceof ServerLevel server) || level.getGameTime() % 20 != Math.floorMod(worldPosition.hashCode(), 20)) return;
            boolean wasCovered = covered;
            int wasHeat = Math.round(temperature / 10f);
            covered = underWater();
            float heat = decayHeat();
            if (covered) {
                // The pool carries the heat away; it is far bigger than the rods
                temperature += (AMBIENT - temperature) * 0.3f;
                for (int i = 0; i < SLOTS; i++) {
                    ItemStack stack = inventory.getStackInSlot(i);
                    FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
                    if (fuel == null || fuel.burnup() < 1f || fuel.decayAt(level.getGameTime()) >= FuelRodBlockEntity.COOLED) continue;
                    inventory.setStackInSlot(i, new ItemStack(Criticality.COOLED_SPENT_FUEL.get()));
                }
            } else {
                // In air the rods heat the rack until it loses as much as they make
                for (int t = 0; t < 20; t++) temperature += HEATING * heat - AIR_LOSS * (temperature - AMBIENT);
                RadiationManager radiation = RadiationManager.get(server);
                int rods = SLOTS - countEmpty();
                for (int i = 0; i < rods; i++)
                    if (level.random.nextFloat() < 0.4f + 0.6f * Math.min(1f, heat)) radiation.emitFromRod(worldPosition);
                if (temperature > 300f) server.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE,
                        worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, 2, 0.3, 0.1, 0.3, 0.01);
                if (temperature >= MELT) {
                    meltDown(server);
                    return;
                }
            }
            if (wasCovered != covered || wasHeat != Math.round(temperature / 10f)) changed();
        }

        private int countEmpty() {
            int n = 0;
            for (int i = 0; i < SLOTS; i++) if (inventory.getStackInSlot(i).isEmpty()) n++;
            return n;
        }

        /** The cladding fails and the fuel slumps through the rack: corium where it stood. */
        private void meltDown(ServerLevel server) {
            for (int i = 0; i < SLOTS; i++) inventory.setStackInSlot(i, ItemStack.EMPTY);
            server.playSound(null, worldPosition, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 2f, 0.6f);
            server.setBlock(worldPosition, Criticality.CORIUM_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("Inventory", inventory.serializeNBT(registries));
            tag.putFloat("Temperature", temperature);
            tag.putBoolean("Covered", covered);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            inventory.deserializeNBT(registries, tag.getCompound("Inventory"));
            temperature = tag.contains("Temperature") ? tag.getFloat("Temperature") : AMBIENT;
            covered = tag.getBoolean("Covered");
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            saveAdditional(tag, registries);
            return tag;
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            String p = "criticality.spent_fuel_rack.goggles.";
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "title")));
            int rods = 0, cooled = 0;
            float hottest = 0f;
            long now = level == null ? 0L : level.getGameTime();
            for (int i = 0; i < SLOTS; i++) {
                ItemStack stack = inventory.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                if (stack.is(Criticality.COOLED_SPENT_FUEL.get())) cooled++;
                else rods++;
                FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
                if (fuel != null) hottest = Math.max(hottest, fuel.decayAt(now));
            }
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "contents", rods, cooled, SLOTS).withStyle(ChatFormatting.GRAY)));
            if (hottest >= 0.01f)
                tooltip.add(Component.literal("    ").append(Component.translatable(p + "hottest", Math.round(hottest * 100f))
                        .withStyle(hottest >= FuelRodBlockEntity.COOLED ? ChatFormatting.GOLD : ChatFormatting.GRAY)));
            if (covered) {
                tooltip.add(Component.literal("    ").append(Component.translatable(p + "covered").withStyle(ChatFormatting.AQUA)));
            } else {
                // Only decay heat warms a rack: cold fuel (or none) is only unshielded
                boolean heating = hottest >= 0.01f || temperature > AMBIENT + 5f;
                tooltip.add(Component.literal("    ").append(Component.translatable(p + (heating ? "dry" : "dry_cold"), DEPTH)
                        .withStyle(heating ? ChatFormatting.RED : ChatFormatting.GOLD)));
                if (heating)
                    tooltip.add(Component.literal("    ").append(Component.translatable(p + "temperature", Math.round(temperature))
                            .withStyle(temperature > 300f ? ChatFormatting.RED : ChatFormatting.GOLD)));
            }
            return GoggleText.wrap(tooltip);
        }
    }
}
