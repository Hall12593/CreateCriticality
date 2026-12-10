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
import net.minecraft.world.level.block.Block;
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
    // Set each tick by a reactor computer that has taken this drive over; it lapses on its own
    private int autoCommand;
    private long autoUntil;
    // Set each tick by a reactor computer that has tripped a SCRAM: the rods let go as if Hold were cut
    private long scramUntil;
    private float drive;
    private boolean driving;
    private int lastExtension = -1;
    private int orphaned;

    public ControlRodDriveBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Moves the rods as a reactor computer asks, for the next few ticks. */
    void autoCommand(int command, long until) {
        autoCommand = command;
        autoUntil = until;
    }

    /** Lets the rods fall, as a reactor computer's SCRAM asks, for the next few ticks. */
    void computerScram(long until) {
        scramUntil = until;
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
            if (level.getGameTime() < scramUntil) nowPowered = false;
            boolean up = links.received(RodLinks.UP), down = links.received(RodLinks.DOWN);
            // A computer that has taken the drive over replaces the raise and lower frequencies,
            // but the rods still need their hold signal: cutting it scrams them like the rest
            int nowCommand = level.getGameTime() < autoUntil ? autoCommand : up == down ? 0 : up ? -1 : 1;
            if (nowPowered != powered || nowCommand != command) {
                if (powered && !nowPowered)
                    level.playSound(null, worldPosition, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1f, 0.6f);
                powered = nowPowered;
                command = nowCommand;
                waitingForSpeedChange = false;
                sendData();
            }
        }

        if (!level.isClientSide()) {
            // Create links rope pulleys sharing one load so the first drives the rest; each drive
            // must answer to its own commands
            if (mirrorParent != null || mirrorChildren != null) {
                mirrorParent = null;
                mirrorChildren = null;
                sendData();
            }
            // Running with no rods attached (they were lost, say, while unloaded) would leave the
            // drive waiting for ever: give up on them so it can pick up rods again
            orphaned = running && movedContraption == null ? orphaned + 1 : 0;
            // Lines left from before the drive had its own (Create rope and magnet)
            if (!running && level.getGameTime() % 20 == 0) swapLine(false);
            if (orphaned > 100) {
                running = false;
                needsContraption = false;
                orphaned = 0;
                sendData();
            }
        }

        // The pulley moves at a speed of our choosing (see getSpeed), not the shaft's
        drive = powered ? command * Math.abs(super.getSpeed()) : DROP_SPEED;

        // Start moving. Told to stop, the rods stay where they are, between blocks if need be;
        // they only become blocks again at the end of their travel. A load that cannot move is
        // left alone, or it would be picked up and set down again for ever.
        if (!level.isClientSide() && !running && drive != 0f
                && level.getGameTime() % RETRY_TICKS == 0 && canMove(drive > 0f))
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
        if (!(load.getBlock() instanceof BoronControlRod) && !load.canBeReplaced()) {
            lastException = new AssemblyException(Component.translatable("createnuclearindustrys.drive.not_rod"));
            return;
        }
        lastException = null;

        float shaft = speed;
        speed = drive;
        swapLine(true);
        try {
            super.assemble();
        } finally {
            speed = shaft;
            if (movedContraption == null) swapLine(false);
        }
        // Super glue or sticky blocks could still drag other things along: put them straight back
        if (movedContraption != null && movedContraption.getContraption().getBlocks().values().stream()
                .anyMatch(info -> !(info.state().getBlock() instanceof BoronControlRod))) {
            disassemble();
            lastException = new AssemblyException(Component.translatable("createnuclearindustrys.drive.glued"));
        }
    }

    @Override
    public void startMirroringOther(BlockPos parent) {
        // Never follow another drive
    }

    /** Lowering needs room under the rods; raising needs rope to wind in. */
    private boolean canMove(boolean down) {
        int rope = ropeLength();
        if (!down) return rope > 0;
        BlockPos below = worldPosition.below(rope + 1);
        while (level.getBlockState(below).getBlock() instanceof BoronControlRod) below = below.below();
        BlockState state = level.getBlockState(below);
        return !level.isOutsideBuildHeight(below) && (state.isAir() || state.canBeReplaced());
    }

    private int ropeLength() {
        int length = 0;
        while (RodDriveLine.isAny(level.getBlockState(worldPosition.below(length + 1)))) length++;
        return length;
    }

    /**
     * Swaps the line under the drive between our blocks and Create's rope and magnet: Create's
     * pulley code only knows its own, so they stand in while it measures and picks up the rods.
     * Flag 64 (moving) keeps the line from counting as cut.
     */
    private void swapLine(boolean toCreate) {
        for (int i = 1; ; i++) {
            BlockPos pos = worldPosition.below(i);
            BlockState state = level.getBlockState(pos);
            if (!RodDriveLine.isAny(state)) return;
            if (RodDriveLine.isLine(state) == toCreate)
                level.setBlock(pos, RodDriveLine.swap(state, toCreate), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | 64);
        }
    }

    /** The line was cut: drop what hangs on it. */
    void lineBroken() {
        initialOffset = 0;
        onLengthBroken();
    }

    @Override
    public void disassemble() {
        super.disassemble();
        if (level != null && !level.isClientSide()) swapLine(false);
    }

    /** Whether the shaft turns: without it the rods can be held and dropped, but not driven. */
    boolean shaftTurning() {
        return super.getSpeed() != 0f;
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
        if (!shaftTurning())
            tooltip.add(Component.literal("    ").append(Component.translatable("createnuclearindustrys.drive.no_rotation")
                    .withStyle(ChatFormatting.GOLD)));
        tooltip.add(Component.literal("    ").append(Component.translatable(
                "createnuclearindustrys.drive.depth", String.format("%.2f", offset)).withStyle(ChatFormatting.GRAY)));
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
