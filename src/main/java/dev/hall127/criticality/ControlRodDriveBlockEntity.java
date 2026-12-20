package dev.hall127.criticality;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.contraptions.pulley.PulleyContraption;
import com.simibubi.create.content.contraptions.pulley.PulleyBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Moves control rods up or down on command from its two link frequencies, at the speed of its
 * shaft. To hold them it needs redstone power or its hold frequency: lose both and they
 * fall (SCRAM).
 */
public class ControlRodDriveBlockEntity extends PulleyBlockEntity implements MotorSupply.Wired {

    private static final float DROP_SPEED = 256f;
    private static final int RETRY_TICKS = 5;
    private static final int SCRAM_LATCH_TICKS = 600;

    /** Its terminals, with Create: Power Grid installed; null without. */
    final MotorSupply supply = MotorSupply.of(4f, 64f);

    final RodLinks links = new RodLinks(this, null, null, null);

    // Links need a moment to find each other after loading, longer when what sends the hold sits in
    // chunks still loading: the rods stay as they were saved until the hold comes in, for at most this
    // long. A computer's SCRAM and open Trip Breakers still drop them meanwhile.
    private static final int LOADING_TICKS = 600;
    private int loading = LOADING_TICKS;

    private boolean powered;
    /** Why the electromagnet let go, for the goggles (synced): latch, unset, not_received. */
    private String released = "not_received";
    private int command; // -1 raise, 0 stop, 1 lower
    // Set each tick by a reactor computer that has taken this drive over; it lapses on its own
    private int autoCommand;
    private long autoUntil;
    // Set each tick by a reactor computer that has tripped a SCRAM: the rods let go as if Hold were cut
    private long scramUntil;
    /** Until when a reactor's Trip Breakers have the say over the electromagnet, and what they say. */
    private long breakerUntil;
    private boolean breakerHold;
    /**
     * The reactor whose Trip Breakers last fed this drive. While it stands paused (some chunk round
     * it not running, the player gone), it cannot keep saying so: the drive keeps their last word
     * rather than taking the silence for the breakers gone.
     */
    private BlockPos breakerFrom;
    // A SCRAM is not taken back halfway: once one starts, the rods fall until they land, even if the
    // computer stops asking (it loses the reactor, say), for at most SCRAM_LATCH_TICKS
    private long scramLatchUntil;
    private long pendingLatch;
    private float drive, lastDrive;
    private boolean driving;
    private int lastExtension = -1;
    // When the rods last moved, for the Rod Gauge's movement lamp
    private long lastMoved = -1000;
    private float lastOffset;
    private int orphaned;
    // Whether the drive is moving rods, rather than only its gripper on an empty line
    private boolean carrying;
    // A pick-up that was set straight back down: not tried again that way for a while (see disassemble)
    private long pickedUpAt;
    private float pickedUpOffset;
    private long retryAfter;
    private float retryDirection;

    public ControlRodDriveBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Moves the rods as a reactor computer asks, for the next few ticks. */
    void autoCommand(int command, long until) {
        autoCommand = command;
        autoUntil = until;
    }

    /**
     * The reactor's Trip Breakers feed this electromagnet directly, whatever hold signal it also
     * gets: held only while every one of them is closed.
     */
    void breaker(boolean hold, long until, BlockPos reactor) {
        breakerHold = hold;
        breakerUntil = until;
        breakerFrom = reactor.immutable();
    }

    /** Whether the reactor that fed the breakers is only paused, not gone or unwired. */
    private boolean breakerReactorPaused() {
        if (breakerFrom == null) return false;
        if (!level.isLoaded(breakerFrom) || !level.shouldTickBlocksAt(breakerFrom)) return true;
        return level.getBlockEntity(breakerFrom) instanceof ReactorControllerBlockEntity r && r.formed() && !r.ready();
    }

    /** Whether the rods it was carrying have yet to load: it is not known then how far in they are. */
    boolean awaitingRods() {
        return running && carrying && movedContraption == null;
    }

    /** Lets the rods fall, as a reactor computer's SCRAM asks, for the next few ticks. */
    void computerScram(long until) {
        scramUntil = until;
        if (level != null) scramLatchUntil = level.getGameTime() + SCRAM_LATCH_TICKS;
    }

    @Override
    public MotorSupply supply() {
        return supply;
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
        if (supply != null && level.isClientSide()) supply.spin();
        if (!level.isClientSide()) {
            if (pendingLatch > 0) {
                scramLatchUntil = level.getGameTime() + pendingLatch;
                pendingLatch = 0;
            }
            if (level.getGameTime() % 10 == 0) links.poll();
            boolean hold = level.hasNeighborSignal(worldPosition) || links.received(RodLinks.HOLD);
            // The hold's sender has only gone out of loaded chunks (the player walked away from the
            // control room): it hasn't let go, so neither do the rods
            if (!hold && powered && links.senderAway(RodLinks.HOLD)) hold = true;
            if (loading > 0) {
                // The hold has come in: from now on losing it drops the rods at once
                if (hold) loading = 0;
                else {
                    loading--;
                    hold = powered;
                }
            }
            boolean breakerFed = level.getGameTime() < breakerUntil;
            if (!breakerFed && breakerFrom != null) {
                if (breakerReactorPaused()) breakerFed = true;
                else breakerFrom = null;
            }
            boolean nowPowered = breakerFed ? breakerHold : hold;
            long now = level.getGameTime();
            // The latch lets go once the rods are down: still, and with nowhere further to fall
            if (now >= scramUntil && now < scramLatchUntil && !running && now % RETRY_TICKS == 0 && !canMove(true))
                scramLatchUntil = 0;
            if (now < scramUntil || now < scramLatchUntil) nowPowered = false;
            boolean up = links.received(RodLinks.UP), down = links.received(RodLinks.DOWN);
            // A computer that has taken the drive over replaces the raise and lower frequencies,
            // but the rods still need their hold signal: cutting it scrams them like the rest
            int nowCommand = level.getGameTime() < autoUntil ? autoCommand : up == down ? 0 : up ? -1 : 1;
            if (nowPowered != powered || nowCommand != command) {
                if (powered && !nowPowered)
                    level.playSound(null, worldPosition, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1f, 0.6f);
                // Losing the hold must always drop the rods
                if (nowPowered != powered) retryAfter = 0;
                powered = nowPowered;
                command = nowCommand;
                released = releaseReason();
                waitingForSpeedChange = false;
                sendData();
            } else if (!powered && now % 20 == 0 && !releaseReason().equals(released)) {
                // The reason can change while the rods stay released, such as a latch running out
                released = releaseReason();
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
            // Running with no rods attached. After loading, the rods come back as an entity some ticks
            // after the drive, and Create would go on moving the drive meanwhile with nothing to
            // collide with: a SCRAM then sent them into the floor when they turned up. So the drive
            // waits for them while they may still come back. Lost for good (gone while unloaded,
            // say), it gives up on them so it can pick up rods again.
            if (awaitingRods()) {
                needsContraption = true;
                orphaned = rodsMayComeBack() ? 0 : orphaned + 1;
            } else orphaned = 0;
            // Lines left from before the drive had its own (Create rope and magnet)
            if (!running && level.getGameTime() % 20 == 0) swapLine(false);
            if (orphaned > 200) {
                running = false;
                carrying = false;
                needsContraption = false;
                orphaned = 0;
                sendData();
            }
        }

        // The pulley moves at a speed of our choosing (see getSpeed), not the shaft's
        drive = powered ? command * motorRpm() : DROP_SPEED;

        // Start moving. Told to stop, the rods stay where they are, between blocks if need be;
        // they only become blocks again at the end of their travel. A load that cannot move is
        // left alone, or it would be picked up and set down again for ever. Tried at once when a
        // move is asked for: a computer's nudge can be over before the next retry, and rods that
        // had landed would never be picked up again.
        boolean asked = drive != lastDrive;
        lastDrive = drive;
        if (!level.isClientSide() && !running && drive != 0f
                && (asked || level.getGameTime() % RETRY_TICKS == 0)
                && !(level.getGameTime() < retryAfter && Math.signum(drive) == retryDirection) && canMove(drive > 0f))
            assembleNextTick = true;

        driving = true;
        sequencedOffsetLimit = -1;
        super.tick();
        driving = false;

        if (!level.isClientSide() && running && offset != lastOffset) {
            lastMoved = level.getGameTime();
            // Create's pulleys never mark their chunk as changed as they move, so a save could keep
            // the depth from when the rods were picked up while the rods themselves are saved where
            // they hang
            level.blockEntityChanged(worldPosition);
        }
        lastOffset = offset;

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
            lastException = new AssemblyException(Component.translatable("criticality.drive.not_rod"));
            return;
        }
        lastException = null;

        float shaft = speed;
        speed = drive;
        swapLine(true);
        try {
            super.assemble();
            pickedUpAt = level.getGameTime();
            pickedUpOffset = offset;
        } finally {
            speed = shaft;
            if (movedContraption == null) swapLine(false);
            carrying = movedContraption != null;
        }
        // Super glue or sticky blocks could still drag other things along: put them straight back
        if (movedContraption != null && movedContraption.getContraption().getBlocks().values().stream()
                .anyMatch(info -> !(info.state().getBlock() instanceof BoronControlRod))) {
            disassemble();
            lastException = new AssemblyException(Component.translatable("criticality.drive.glued"));
        }
    }

    @Override
    public void startMirroringOther(BlockPos parent) {
        // Never follow another drive
    }

    /**
     * Whether this drive's rods are out there as a moving contraption: in its column already
     * (then it takes them back), or maybe, if that chunk's entities are not loaded yet.
     */
    private boolean rodsMayComeBack() {
        if (level instanceof ServerLevel server && !server.areEntitiesLoaded(ChunkPos.asLong(worldPosition))) return true;
        AABB column = new AABB(worldPosition.getX(), level.getMinBuildHeight(), worldPosition.getZ(),
                worldPosition.getX() + 1, worldPosition.getY(), worldPosition.getZ() + 1);
        for (ControlledContraptionEntity rods : level.getEntitiesOfClass(ControlledContraptionEntity.class, column,
                e -> e.isAlive() && e.getContraption() instanceof PulleyContraption)) {
            attach(rods);
            return true;
        }
        return false;
    }

    /**
     * Rods coming back that the drive is not waiting for (it gave up on them, or has others) would
     * be hung at wherever the drive is now, in the floor if it lowered its gripper meanwhile: they
     * are set down where they hang instead.
     */
    @Override
    public void attach(ControlledContraptionEntity rods) {
        if (level != null && !level.isClientSide() && movedContraption != rods
                && (!running || !carrying || movedContraption != null)) {
            rods.disassemble();
            return;
        }
        super.attach(rods);
        // Taking its rods back, the drive goes by where they really hang, not by its own saved depth:
        // a save can hold an older depth for the drive than for its rods (see tick), and the rods
        // would then be set down by the wrong depth, in the floor, when they next hit something
        if (level != null && !level.isClientSide() && rods.getContraption() instanceof PulleyContraption pulley) {
            initialOffset = pulley.getInitialOffset();
            offset = Mth.clamp(pulley.getInitialOffset() + pulley.anchor.getY() - (float) rods.getY(), 0f, getExtensionRange());
            sendData();
        }
    }

    /** Lowering needs room under the rods; raising needs rope to wind in. */
    /** At rest with its rods as low as they go: on the vessel floor, or on something under them. */
    boolean fullyIn() {
        if (level == null || running) return false;
        BlockPos below = worldPosition.below(ropeLength() + 1);
        while (level.getBlockState(below).getBlock() instanceof BoronControlRod) below = below.below();
        BlockState state = level.getBlockState(below);
        return level.isOutsideBuildHeight(below) || !(state.isAir() || state.canBeReplaced());
    }

    private boolean canMove(boolean down) {
        // Rods glued to something else would be picked up and set straight back down: say so instead
        BlockPos glued = gluedTo();
        AssemblyException problem = glued == null ? null : new AssemblyException(Component.translatable(
                "criticality.drive.glued_to", level.getBlockState(glued).getBlock().getName(),
                glued.getX(), glued.getY(), glued.getZ()));
        if (problem != null || lastException != null && glued == null && isGlueProblem(lastException)) {
            if (problem == null ? lastException != null : lastException == null || !problem.component.equals(lastException.component)) {
                lastException = problem;
                sendData();
            }
            if (problem != null) return false;
        }
        int rope = ropeLength();
        if (!down) return rope > 0;
        BlockPos below = worldPosition.below(rope + 1);
        while (level.getBlockState(below).getBlock() instanceof BoronControlRod) below = below.below();
        BlockState state = level.getBlockState(below);
        return !level.isOutsideBuildHeight(below) && (state.isAir() || state.canBeReplaced());
    }

    private static boolean isGlueProblem(AssemblyException e) {
        return e.component.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && t.getKey().equals("criticality.drive.glued_to");
    }

    /** A block other than a rod that a Super Glue over the rods also holds, or null. */
    private BlockPos gluedTo() {
        BlockPos top = worldPosition.below(ropeLength() + 1);
        if (!(level.getBlockState(top).getBlock() instanceof BoronControlRod)) return null;
        BlockPos bottom = top;
        while (level.getBlockState(bottom.below()).getBlock() instanceof BoronControlRod) bottom = bottom.below();
        AABB rods = new AABB(bottom.getX(), bottom.getY(), bottom.getZ(), top.getX() + 1, top.getY() + 1, top.getZ() + 1);
        for (SuperGlueEntity glue : level.getEntitiesOfClass(SuperGlueEntity.class, rods.inflate(0.5))) {
            AABB box = glue.getBoundingBox();
            if (!box.intersects(rods.deflate(0.01))) continue;
            for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(box.minX + 0.01), Mth.floor(box.minY + 0.01), Mth.floor(box.minZ + 0.01),
                    Mth.floor(box.maxX - 0.01), Mth.floor(box.maxY - 0.01), Mth.floor(box.maxZ - 0.01))) {
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() && !(state.getBlock() instanceof BoronControlRod)) return pos.immutable();
            }
        }
        return null;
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
        // Rods set down again almost as soon as they were picked up, having hardly moved: something
        // stops them that canMove does not see. Retrying every few ticks would pick them up and set
        // them down for ever, clattering, so that way is left alone for a while
        if (level != null && !level.isClientSide() && running && level.getGameTime() - pickedUpAt < 10
                && Math.abs(offset - pickedUpOffset) < 0.5f) {
            retryAfter = level.getGameTime() + 100;
            retryDirection = Math.signum(drive);
        }
        super.disassemble();
        carrying = false;
        if (level != null && !level.isClientSide()) swapLine(false);
    }

    /** Whether the rods moved in the last second. */
    /** Why the rods are not held, worked out on the server. */
    private String releaseReason() {
        long now = level.getGameTime();
        if (now < scramUntil || now < scramLatchUntil) return "latch";
        if (now < breakerUntil || breakerFrom != null) return "breaker";
        if (!links.configured(RodLinks.HOLD) && !level.hasNeighborSignal(worldPosition)) return "unset";
        return "not_received";
    }

    /** Whether the electromagnet holds the rods. */
    boolean holding() {
        return powered;
    }

    boolean moving() {
        return level != null && level.getGameTime() - lastMoved < 20;
    }

    /** Whether its motor turns, by shaft or by wire: without it the rods can be held and dropped, but not driven. */
    boolean shaftTurning() {
        return motorRpm() > 0f;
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
                        powered ? "criticality.drive.holding" : "criticality.drive.released")
                .withStyle(powered ? ChatFormatting.GREEN : ChatFormatting.RED)));
        if (!powered)
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.drive.why." + released)
                    .withStyle(ChatFormatting.GOLD)));
        if (!shaftTurning())
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.drive.no_rotation")
                    .withStyle(ChatFormatting.GOLD)));
        tooltip.add(Component.literal("    ").append(Component.translatable(
                "criticality.drive.depth", String.format("%.2f", offset)).withStyle(ChatFormatting.GRAY)));
        if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
        return GoggleText.wrap(tooltip);
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        tag.putBoolean("Powered", powered);
        tag.putString("Released", released);
        tag.putInt("Command", command);
        tag.putBoolean("Carrying", carrying);
        if (!clientPacket && level != null && scramLatchUntil > level.getGameTime())
            tag.putLong("ScramLatch", scramLatchUntil - level.getGameTime());
        if (!clientPacket && breakerFrom != null) {
            tag.putLong("BreakerFrom", breakerFrom.asLong());
            tag.putBoolean("BreakerHold", breakerHold);
        }
        links.save(tag, registries);
        if (supply != null) supply.write(tag, clientPacket);
        super.write(tag, registries, clientPacket);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        powered = tag.getBoolean("Powered");
        if (tag.contains("Released")) released = tag.getString("Released");
        command = tag.getInt("Command");
        // Saved before the flag existed: running rods were carried unless the drive was only lowering its gripper
        carrying = tag.contains("Carrying") ? tag.getBoolean("Carrying") : tag.getBoolean("Running");
        // Saved as ticks left, the game time being unknown while loading
        if (!clientPacket) {
            pendingLatch = tag.getLong("ScramLatch");
            breakerFrom = tag.contains("BreakerFrom") ? BlockPos.of(tag.getLong("BreakerFrom")) : null;
            breakerHold = tag.getBoolean("BreakerHold");
        }
        links.load(tag, registries);
        if (supply != null) supply.read(tag, clientPacket);
        super.read(tag, registries, clientPacket);
    }
}
