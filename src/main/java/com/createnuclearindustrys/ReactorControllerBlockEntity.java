package com.createnuclearindustrys;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Checks the reactor around it every couple of seconds and reports the result. */
public class ReactorControllerBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation {

    private String problem = "unchecked";
    private BlockPos where = BlockPos.ZERO;
    private int width, height, depth, fuel, boron, drives;

    public ReactorControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        setLazyTickRate(40);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

    @Override
    public void lazyTick() {
        if (level != null && !level.isClientSide()) check();
    }

    boolean formed() {
        return problem.isEmpty();
    }

    void check() {
        ReactorStructure.Result result = ReactorStructure.check(level, worldPosition,
                getBlockState().getValue(ReactorControllerBlock.FACING).getOpposite());
        problem = result.problem();
        where = result.where();
        width = result.width();
        height = result.height();
        depth = result.depth();
        fuel = result.fuel();
        boron = result.boron();
        drives = result.drives();
        sendData();
    }

    Component status() {
        if (formed())
            return Component.translatable("createnuclearindustrys.reactor.formed", width, height, depth, fuel, boron, drives)
                    .withStyle(ChatFormatting.GREEN);
        return Component.translatable("createnuclearindustrys.reactor." + problem,
                where.getX(), where.getY(), where.getZ()).withStyle(ChatFormatting.RED);
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        tooltip.add(Component.literal("    ").append(status()));
        return true;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putString("Problem", problem);
        tag.putLong("Where", where.asLong());
        tag.putIntArray("Counts", new int[]{width, height, depth, fuel, boron, drives});
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        problem = tag.getString("Problem");
        where = BlockPos.of(tag.getLong("Where"));
        int[] n = tag.getIntArray("Counts");
        if (n.length == 6) {
            width = n[0]; height = n[1]; depth = n[2]; fuel = n[3]; boron = n[4]; drives = n[5];
        }
    }
}
