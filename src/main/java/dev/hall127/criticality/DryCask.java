package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.List;

/**
 * Dry cask storage: once fuel has cooled in the pool it can leave the water. A steel canister
 * inside a thick concrete and lead overpack holds Cooled Spent Fuel sealed and shielded, cooled by
 * plain air through vents at its foot and head. Broken, it keeps what is inside, so a full cask
 * can be carried away to a storage yard; it is very heavy to carry.
 */
public final class DryCask {

    private DryCask() {}

    /** Slots, each up to PER_SLOT Cooled Spent Fuel: 64 assemblies in all. */
    static final int SLOTS = 4, PER_SLOT = 16;
    /** Of the radiation of what is inside, the part that gets out through the overpack. */
    static final float LEAK = 0.002f;

    static boolean accepts(ItemStack stack) {
        return stack.is(Criticality.COOLED_SPENT_FUEL.get()) || stack.is(Criticality.VITRIFIED_WASTE.get());
    }

    static int count(ItemContainerContents contents) {
        int n = 0;
        for (ItemStack stack : contents.nonEmptyItems()) n += stack.getCount();
        return n;
    }

    // ── Block ────────────────────────────────────────────────────────────────

    public static class CaskBlock extends Block implements IBE<CaskBlockEntity> {
        private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 16, 15);

        public CaskBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }

        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                  Player player, InteractionHand hand, BlockHitResult hit) {
            if (!accepts(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            CaskBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return ItemInteractionResult.FAIL;
            ItemStack left = stack.copy();
            for (int i = 0; i < SLOTS && !left.isEmpty(); i++) left = be.inventory.insertItem(i, left, false);
            if (left.getCount() == stack.getCount()) return ItemInteractionResult.FAIL;
            if (!player.isCreative()) stack.setCount(left.getCount());
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 0.6f);
            return ItemInteractionResult.SUCCESS;
        }

        /** An empty hand opens the lid and takes a stack out. */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            CaskBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return InteractionResult.PASS;
            for (int i = SLOTS - 1; i >= 0; i--) {
                ItemStack out = be.inventory.extractItem(i, 64, false);
                if (out.isEmpty()) continue;
                if (!player.addItem(out)) Block.popResource(level, pos.above(), out);
                level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.7f, 0.6f);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        @Override
        public Class<CaskBlockEntity> getBlockEntityClass() {
            return CaskBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends CaskBlockEntity> getBlockEntityType() {
            return Criticality.DRY_CASK_BE.get();
        }
    }

    // ── Item: keeps the fuel, and weighs on whoever carries it ──────────────

    public static class CaskItem extends BlockItem {
        public CaskItem(Block block, Properties properties) {
            super(block, properties);
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            if (level.isClientSide() || level.getGameTime() % 20 != 0 || !(entity instanceof LivingEntity living)) return;
            ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
            if (contents == null || count(contents) == 0) return;
            living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 2, false, false, true));
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
            int n = contents == null ? 0 : count(contents);
            if (n > 0)
                tooltip.add(Component.translatable("criticality.dry_cask.item_loaded", n).withStyle(ChatFormatting.GOLD));
            super.appendHoverText(stack, context, tooltip, flag);
        }

        @Override
        public boolean canFitInsideContainerItems() {
            return false;
        }
    }

    // ── Block entity ─────────────────────────────────────────────────────────

    public static class CaskBlockEntity extends BlockEntity implements IHaveGoggleInformation, RadiationSources.Shielded {
        final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return accepts(stack);
            }

            @Override
            public int getSlotLimit(int slot) {
                return PER_SLOT;
            }

            @Override
            protected void onContentsChanged(int slot) {
                if (level != null && !getStackInSlot(slot).isEmpty()) Milestones.near(level, worldPosition, "dry_cask");
                setChanged();
                if (level != null && !level.isClientSide())
                    level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        };

        public CaskBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        IItemHandler automation() {
            return inventory;
        }

        int count() {
            int n = 0;
            for (int i = 0; i < SLOTS; i++) n += inventory.getStackInSlot(i).getCount();
            return n;
        }

        @Override
        public void emit(RadiationSources.Sink sink) {
            sink.leak(Vec3.atCenterOf(worldPosition), RadiationSources.rate(inventory) * LEAK);
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.dry_cask")));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.dry_cask.contents",
                    count(), SLOTS * PER_SLOT).withStyle(ChatFormatting.GRAY)));
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.dry_cask.sealed")
                    .withStyle(ChatFormatting.AQUA)));
            return GoggleText.wrap(tooltip);
        }

        // The contents travel with the block as a container component, like a shulker box's
        @Override
        protected void applyImplicitComponents(DataComponentInput input) {
            super.applyImplicitComponents(input);
            ItemContainerContents contents = input.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
            NonNullList<ItemStack> list = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
            contents.copyInto(list);
            for (int i = 0; i < SLOTS; i++) inventory.setStackInSlot(i, list.get(i));
        }

        @Override
        protected void collectImplicitComponents(DataComponentMap.Builder components) {
            super.collectImplicitComponents(components);
            NonNullList<ItemStack> list = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
            for (int i = 0; i < SLOTS; i++) list.set(i, inventory.getStackInSlot(i).copy());
            components.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(list));
        }

        @Override
        public void removeComponentsFromTag(CompoundTag tag) {
            tag.remove("Inventory");
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("Inventory", inventory.serializeNBT(registries));
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.contains("Inventory")) inventory.deserializeNBT(registries, tag.getCompound("Inventory"));
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
