package com.createnuclearindustrys;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** Worn outside the suit: totals the dose around its carrier. Right-click reads it, sneak + right-click resets it. */
public class DosimeterItem extends Item {

    public DosimeterItem(Properties properties) {
        super(properties);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!(entity instanceof ServerPlayer player) || level.getGameTime() % 20 != 0) return;
        float gained = RadiationDose.doseOver(RadiationDose.fieldRate(player), 1f);
        if (gained > 0f)
            stack.set(CreateNuclearIndustrys.DOSE, stack.getOrDefault(CreateNuclearIndustrys.DOSE, 0f) + gained);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide()) {
            if (player.isShiftKeyDown()) stack.set(CreateNuclearIndustrys.DOSE, 0f);
            player.displayClientMessage(reading(stack), true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(reading(stack).copy().withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("item.createnuclearindustrys.dosimeter.hint").withStyle(ChatFormatting.GRAY));
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged;
    }

    private static Component reading(ItemStack stack) {
        return Component.translatable("item.createnuclearindustrys.dosimeter.reading",
                RadiationDose.formatDose(stack.getOrDefault(CreateNuclearIndustrys.DOSE, 0f)));
    }
}
