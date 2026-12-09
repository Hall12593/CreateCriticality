package com.createnuclearindustrys;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.pulley.PulleyBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Moves control rods up or down on command from its two link frequencies, at the speed of its
 * shaft. To hold them it needs redstone power or its hold frequency: lose both and they
 * fall (SCRAM).
 */
public class ControlRodDriveBlockEntity extends PulleyBlockEntity {

    private static final float DROP_SPEED = 256f;
    private static final int RETRY_TICKS = 5;

    final RodLinks links = new RodLinks(this, null, null, null);

    // Links need a moment to find each other after loading; rods must not drop meanwhile
    private int loading = 40;

    private boolean powered;
    private int command; // -1 raise, 0 stop, 1 lower
    private float drive;
    private boolean driving;
    private int lastExtension = -1;

    public ControlRodDriveBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void initialize() {
        super.initialize();
        links.join();
    }

    @Override
    public void invalidate() {
        links.leave();
        super.invalidate();
    }

    @Override
    public void tick() {
        if (level == null) return;
        if (!level.isClientSide()) {
            boolean nowPowered = level.hasNeighborSignal(worldPosition) || links.received(RodLinks.HOLD);
            if (loading > 0) {
                loading--;
                nowPowered |= powered;
            }
            boolean up = links.received(RodLinks.UP), down = links.received(RodLinks.DOWN);
            int nowCommand = up == down ? 0 : up ? -1 : 1;
            if (nowPowered != powered || nowCommand != command) {
                if (powered && !nowPowered)
                    level.playSound(null, worldPosition, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1f, 0.6f);
                powered = nowPowered;
                command = nowCommand;
                waitingForSpeedChange = false;
                sendData();
            }
        }

        // The pulley moves at a speed of our choosing (see getSpeed), not the shaft's
        drive = powered ? command * Math.abs(super.getSpeed()) : DROP_SPEED;

        // Start moving, or put the rods back down as blocks once told to stop
        if (!level.isClientSide() && (running ? drive == 0f : drive != 0f && level.getGameTime() % RETRY_TICKS == 0))
            assembleNextTick = true;

        driving = true;
        sequencedOffsetLimit = -1;
        super.tick();
        driving = false;

        if (!level.isClientSide() && extension() != lastExtension) {
            lastExtension = extension();
            level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
        }
    }

    // assemble() reads the speed field itself. It is only swapped for this call: a different
    // speed during the kinetic tick makes Create break the block as a conflicting source.
    @Override
    protected void assemble() throws AssemblyException {
        // A rope pulley picks up whatever is under its rope; this one only ever takes rods
        BlockPos under = worldPosition.below(ropeLength() + 1);
        BlockState load = level.getBlockState(under);
        if (!(load.getBlock() instanceof BoronControlRod) && !load.canBeReplaced()) return;

        float shaft = speed;
        speed = drive;
        try {
            super.assemble();
        } finally {
            speed = shaft;
        }
        // Super glue or sticky blocks could still drag other things along: put them straight back
        if (movedContraption != null && movedContraption.getContraption().getBlocks().values().stream()
                .anyMatch(info -> !(info.state().getBlock() instanceof BoronControlRod))) {
            disassemble();
        }
    }

    private int ropeLength() {
        int length = 0;
        BlockState below = level.getBlockState(worldPosition.below(1));
        while (AllBlocks.ROPE.has(below) || AllBlocks.PULLEY_MAGNET.has(below))
            below = level.getBlockState(worldPosition.below(++length + 1));
        return length;
    }

    @Override
    public float getSpeed() {
        return driving ? drive : super.getSpeed();
    }

    int extension() {
        return Math.min(15, Math.max(0, Math.round(offset)));
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        tooltip.add(Component.literal("    ").append(Component.translatable(
                        powered ? "createnuclearindustrys.drive.holding" : "createnuclearindustrys.drive.released")
                .withStyle(powered ? ChatFormatting.GREEN : ChatFormatting.RED)));
        tooltip.add(Component.literal("    ").append(Component.translatable(
                "createnuclearindustrys.drive.depth", Math.round(offset)).withStyle(ChatFormatting.GRAY)));
        return true;
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        tag.putBoolean("Powered", powered);
        tag.putInt("Command", command);
        links.save(tag, registries);
        super.write(tag, registries, clientPacket);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        powered = tag.getBoolean("Powered");
        command = tag.getInt("Command");
        links.load(tag, registries);
        super.read(tag, registries, clientPacket);
    }
}
