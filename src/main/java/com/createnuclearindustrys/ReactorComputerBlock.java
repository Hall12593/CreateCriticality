package com.createnuclearindustrys;

import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Part of a reactor wall. With one in place the controller can take over a few control rods,
 * chosen on its panel, and run them in the mode set there. Right-click it for its settings:
 * automatic rod control and the automatic SCRAM with what trips it.
 */
public class ReactorComputerBlock extends Block implements IBE<ReactorComputerBlockEntity> {

    public ReactorComputerBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        BlockPos controller = level.getBlockEntity(pos) instanceof ReactorComputerBlockEntity be ? be.controller : null;
        if (controller != null && level.getBlockEntity(controller) instanceof ReactorControllerBlockEntity reactor) {
            reactor.check();
            if (reactor.hasComputer(pos)) {
                ReactorMenu.openComputer(player, controller);
                return InteractionResult.SUCCESS;
            }
        }
        player.displayClientMessage(Component.translatable("createnuclearindustrys.computer.no_reactor")
                .withStyle(ChatFormatting.RED), true);
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<ReactorComputerBlockEntity> getBlockEntityClass() {
        return ReactorComputerBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends ReactorComputerBlockEntity> getBlockEntityType() {
        return CreateNuclearIndustrys.REACTOR_COMPUTER_BE.get();
    }
}
