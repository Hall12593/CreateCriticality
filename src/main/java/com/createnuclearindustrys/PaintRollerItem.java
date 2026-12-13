package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * Paints a whole line of Industrial Pipes at once: the dye in the other hand, one dye a pipe, up
 * to 128 pipes along the line from the one clicked. A water bottle in the other hand washes the
 * line bare instead, the bottle for the lot.
 */
public class PaintRollerItem extends Item {

    public PaintRollerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        BlockState state = level.getBlockState(pos);
        if (player == null || !(state.getBlock() instanceof IndustrialPipeBlock) || state.getBlock() instanceof PipeJoinerBlock)
            return InteractionResult.PASS;
        InteractionHand other = context.getHand() == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack supply = player.getItemInHand(other);
        IndustrialPipeBlock.Paint paint;
        if (supply.getItem() instanceof DyeItem dye) paint = IndustrialPipeBlock.Paint.of(dye.getDyeColor());
        else if (IndustrialPipeBlock.isWaterBottle(supply)) paint = IndustrialPipeBlock.Paint.NONE;
        else {
            if (!level.isClientSide())
                player.displayClientMessage(Component.translatable("createnuclearindustrys.paint_roller.no_paint"), true);
            return InteractionResult.FAIL;
        }
        if (level.isClientSide()) return InteractionResult.SUCCESS;

        boolean creative = player.getAbilities().instabuild;
        List<BlockPos> line = IndustrialPipeBlock.line(level, pos, IndustrialPipeBlock.ROLLER_REACH);
        List<BlockPos> todo = new ArrayList<>();
        for (BlockPos p : line) {
            if (level.getBlockState(p).getValue(IndustrialPipeBlock.PAINT) == paint) continue;
            // One dye a pipe, as far as the dye goes
            if (paint != IndustrialPipeBlock.Paint.NONE && !creative && todo.size() >= supply.getCount()) break;
            todo.add(p);
        }
        if (todo.isEmpty()) return InteractionResult.PASS;
        IndustrialPipeBlock.paint(level, todo, paint);
        if (!creative) {
            if (paint == IndustrialPipeBlock.Paint.NONE)
                player.setItemInHand(other, ItemUtils.createFilledResult(supply, player, new ItemStack(Items.GLASS_BOTTLE)));
            else supply.shrink(todo.size());
        }
        level.playSound(null, pos, paint == IndustrialPipeBlock.Paint.NONE ? SoundEvents.BOTTLE_EMPTY : SoundEvents.DYE_USE,
                SoundSource.PLAYERS, 1f, 0.9f);
        player.displayClientMessage(Component.translatable(paint == IndustrialPipeBlock.Paint.NONE
                ? "createnuclearindustrys.paint_roller.washed" : "createnuclearindustrys.paint_roller.painted", todo.size()), true);
        return InteractionResult.CONSUME;
    }
}
