package dev.hall127.criticality;

import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.util.ArrayList;
import java.util.List;

/**
 * Heart of a big turbine. It checks the structure, takes steam from the inlets, hands it spent
 * to the exhausts and turns the rotor. The rotor is heavy: it takes most of a minute to come up
 * to full speed and half a minute to run down once the steam stops.
 */
public class TurbineBearingBlockEntity extends GeneratingKineticBlockEntity implements Metered, PanelControls.Target {

    static final float TOP_SPEED = 256f;
    /** Stress units each mB of steam per tick gives at full speed through a perfect turbine. */
    static final float ENERGY_PER_STEAM = 250f;
    private static final float SPIN_UP_TICKS = 900f, SPIN_DOWN_TICKS = 600f;
    /** Below this share of its steam the rotor does not come up to full speed. */
    private static final float FULL_SPEED_LOAD = 0.25f;
    private static final float MIN_FLOW = 0.5f;
    /** Ticks without any steam before it counts as coasting: pipes may bring it in gulps. */
    private static final int DRY_TICKS = 40;
    /** Ticks since steam last came in, up to {@link #DRY_TICKS}. */
    int dry;
    /** Ticks the averaged steam takes to follow a change: slower going down, as the heavy rotor keeps turning. */
    private static final float FLOW_RISE = 100f, FLOW_FALL = 300f;
    private static final int SPEED_STEP = 8;
    private static final float CAPACITY_EPSILON = 0.1f;

    private String problem = "unchecked";
    private BlockPos where = BlockPos.ZERO;
    private int width, length;
    private List<TurbineStructure.Stage> stages = List.of();
    private List<BlockPos> ports = List.of();
    /** The rings as drawn (synced). */
    List<TurbineStructure.Ring> rings = List.of();
    /** Whether the casing has glass to see them through (synced). */
    boolean windows = true;
    /** Client: their shapes worked out for drawing, as TurbineRenderer keeps them. */
    Object drawing;
    /** The inside of the turbine whose blade blocks are hidden, corner to corner, or null. */
    private BlockPos hiddenFrom, hiddenTo;
    /** Client: the rotor's turn in degrees, and the speed it is drawn at, easing after the synced rpm. */
    float angle, lastAngle, drawnRpm;
    float efficiency;
    /** The efficiency weighed by the blades' tiers: SU per mB/t is ENERGY_PER_STEAM times this. */
    float power;
    int throughput;

    final FluidTank steamTank = new SteamFluid.MixTank(4000, stack -> SteamFluid.live(stack.getFluid())) {
        @Override
        protected void onContentsChanged() {
            setChanged();
        }
    };
    final FluidTank exhaustTank = new SteamFluid.MixTank(4000, stack -> true) {
        @Override
        protected void onContentsChanged() {
            setChanged();
        }
    };

    /** Steam through the blades, averaged over a few seconds, in mB per tick. */
    float flow;
    /** How fast the rotor really turns; the shaft outside follows it in steps. */
    float rpm;
    private int speed;
    /** What protects it and what breaks it. */
    final TurbineTrip trip = new TurbineTrip(this);

    public TurbineBearingBlockEntity(BlockPos pos, BlockState state) {
        super(Criticality.TURBINE_BEARING_BE.get(), pos, state);
        setLazyTickRate(40);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

    /** Blocks of shaft inside the casing, so far as the rings are drawn. */
    int interiorLength() {
        return Math.max(0, length - 2);
    }

    boolean formed() {
        return problem.isEmpty();
    }

    boolean hasPort(BlockPos pos) {
        return formed() && ports.contains(pos);
    }

    List<BlockPos> portPositions() {
        return ports;
    }

    /** Adds the chunks the turbine stands in. */
    void addChunks(java.util.Set<Long> chunks) {
        BlockPos far = worldPosition.relative(getBlockState().getValue(BlockStateProperties.FACING).getOpposite(), length);
        int across = (width + 1) / 2;
        for (int cx = (Math.min(worldPosition.getX(), far.getX()) - across) >> 4; cx <= (Math.max(worldPosition.getX(), far.getX()) + across) >> 4; cx++)
            for (int cz = (Math.min(worldPosition.getZ(), far.getZ()) - across) >> 4; cz <= (Math.max(worldPosition.getZ(), far.getZ()) + across) >> 4; cz++)
                chunks.add(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
    }

    @Override
    public void lazyTick() {
        super.lazyTick();
        if (level != null && !level.isClientSide() && chunksLoaded()) check();
    }

    /** Whether the whole turbine is in loaded chunks. Half of one would read as broken, and stop it. */
    private boolean chunksLoaded() {
        Direction in = getBlockState().getValue(BlockStateProperties.FACING).getOpposite();
        int along = formed() ? length : TurbineStructure.MAX_LENGTH + 2;
        int across = formed() ? (width + 1) / 2 : TurbineStructure.MAX_RADIUS + 2;
        BlockPos far = worldPosition.relative(in, along);
        return level.hasChunksAt(Math.min(worldPosition.getX(), far.getX()) - across, Math.min(worldPosition.getZ(), far.getZ()) - across,
                Math.max(worldPosition.getX(), far.getX()) + across, Math.max(worldPosition.getZ(), far.getZ()) + across);
    }

    /** Whether it has looked at its build since it was loaded. */
    private boolean checked;

    void check() {
        checked = true;
        Direction facing = getBlockState().getValue(BlockStateProperties.FACING);
        TurbineStructure.Result result = TurbineStructure.check(level, worldPosition, facing);
        problem = result.problem();
        where = result.where();
        width = result.width();
        length = result.length();
        stages = result.stages();
        rings = result.rings();
        windows = result.windows();
        efficiency = result.efficiency();
        power = result.power();
        throughput = result.throughput();
        List<BlockPos> all = new ArrayList<>(result.inlets());
        all.addAll(result.exhausts());
        ports = all;
        for (BlockPos port : ports)
            if (level.getBlockEntity(port) instanceof TurbinePortBlockEntity be) be.bearing = worldPosition;
        int capacity = Math.max(4000, throughput * 20);
        steamTank.setCapacity(capacity);
        exhaustTank.setCapacity(capacity);
        if (formed()) {
            int r = (width - 3) / 2;
            Direction in = facing.getOpposite();
            BlockPos a = worldPosition.relative(in), b = worldPosition.relative(in, length - 2);
            BlockPos from = new BlockPos(Math.min(a.getX(), b.getX()) - (in.getAxis() == Direction.Axis.X ? 0 : r),
                    Math.min(a.getY(), b.getY()) - (in.getAxis() == Direction.Axis.Y ? 0 : r),
                    Math.min(a.getZ(), b.getZ()) - (in.getAxis() == Direction.Axis.Z ? 0 : r));
            BlockPos to = new BlockPos(Math.max(a.getX(), b.getX()) + (in.getAxis() == Direction.Axis.X ? 0 : r),
                    Math.max(a.getY(), b.getY()) + (in.getAxis() == Direction.Axis.Y ? 0 : r),
                    Math.max(a.getZ(), b.getZ()) + (in.getAxis() == Direction.Axis.Z ? 0 : r));
            if (hiddenFrom != null && (!hiddenFrom.equals(from) || !hiddenTo.equals(to))) showBlades();
            hiddenFrom = from;
            hiddenTo = to;
            setHidden(from, to, true);
        } else {
            showBlades();
        }
        sendData();
    }

    /** Shows the blade blocks again: the turbine came apart, or its bearing was broken. */
    void showBlades() {
        if (hiddenFrom == null || level == null) return;
        setHidden(hiddenFrom, hiddenTo, false);
        hiddenFrom = hiddenTo = null;
        setChanged();
    }

    private void setHidden(BlockPos from, BlockPos to, boolean hidden) {
        for (BlockPos p : BlockPos.betweenClosed(from, to)) {
            if (!level.isLoaded(p)) continue;
            BlockState state = level.getBlockState(p);
            if (TurbinePartBlock.hideable(state) && state.getValue(TurbinePartBlock.HIDDEN) != hidden)
                // Drawn again or not: no neighbour needs to hear of it
                level.setBlock(p, state.setValue(TurbinePartBlock.HIDDEN, hidden), 2 | 16);
        }
    }

    // ── Rotor ────────────────────────────────────────────────────────────────

    @Override
    public void tick() {
        super.tick();
        if (level == null) return;
        if (level.isClientSide()) {
            // A heavy rotor: what is drawn eases after the speed the server sends now and then
            drawnRpm += (rpm - drawnRpm) * 0.05f;
            lastAngle = angle;
            angle += drawnRpm * 0.3f;
            if (angle >= 360f) {
                angle -= 360f;
                lastAngle -= 360f;
            }
            TurbineSounds.update(this);
            trip.show();
            return;
        }

        // At once after loading: until it has looked, its ports do not know it and take no steam
        if (!checked && chunksLoaded()) check();

        int used = 0;
        if (formed() && !trip.tripped()) {
            int room = exhaustTank.getCapacity() - exhaustTank.getFluidAmount();
            used = Math.min(Math.min(throughput, room), steamTank.getFluidAmount());
            if (used > 0) {
                FluidStack steam = steamTank.drain(used, IFluidHandler.FluidAction.EXECUTE);
                exhaustTank.fill(new FluidStack(SteamFluid.exhaustOf(steam.getFluid()), used),
                        IFluidHandler.FluidAction.EXECUTE);
            }
        }
        dry = used > 0 ? 0 : Math.min(DRY_TICKS, dry + 1);
        flow += (used - flow) / (used > flow ? FLOW_RISE : FLOW_FALL);
        // Let go of its load, the steam left in the blades is of no use to anyone
        if (trip.loose()) flow *= 0.95f;
        if (flow < 0.01f) flow = 0f;

        trip.tick(used, stress, capacity, isOverStressed(), Math.abs(getTheoreticalSpeed()));
        float target = target();
        if (speed == 0 && target > 0 && !trip.tripped()) trip.start();
        if (trip.held) target = Math.min(1f, target);
        // Held by its load it comes down fast; running away, only the steam says how fast it turns
        if (!trip.runaway) rpm = rpm < target ? Math.min(target, rpm + TOP_SPEED / SPIN_UP_TICKS)
                : Math.max(target, rpm - TOP_SPEED / SPIN_DOWN_TICKS * (trip.held ? 5 : 1));

        float outside = Math.min(TOP_SPEED, rpm);
        int stepped = trip.loose() ? 0 : trip.held ? target > 0 ? 1 : 0
                : outside < SPEED_STEP / 2f ? speed == 1 && target > 0 ? 1 : 0 : Math.max(SPEED_STEP, Math.round(outside / SPEED_STEP) * SPEED_STEP);
        if (stepped != speed) {
            speed = stepped;
            lastCapacityProvided = capacityNow();
            // A change of speed rebuilds the network, which takes the capacity along with it
            updateGeneratedRotation();
        } else if (speed != 0 && hasNetwork()) {
            float capacity = capacityNow();
            if (Math.abs(capacity - lastCapacityProvided) >= CAPACITY_EPSILON) {
                lastCapacityProvided = capacity;
                notifyStressCapacityChange(capacity);
            }
        }
        if (level.getGameTime() % 20 == 0) sendData();
        if (level.getGameTime() % 20 == 7 && formed()) Milestones.look(this);
    }

    /**
     * The speed the steam would hold the rotor at: full speed from a quarter of its steam on, slower
     * below that. Anything it drives slows down with it, pumps included: that is the player's to plan.
     */
    float target() {
        return !formed() || trip.tripped() || flow < MIN_FLOW || throughput == 0 ? 0f
                : TOP_SPEED * Math.min(1f, flow / (FULL_SPEED_LOAD * throughput));
    }

    /** The speed the shaft outside is driven at. */
    int shaftSpeed() {
        return speed;
    }

    /** What it gives the network, for each RPM. */
    float capacityGiven() {
        return lastCapacityProvided;
    }

    /** What each mB of steam a tick gives, for each RPM. */
    float perSteam() {
        return ENERGY_PER_STEAM * power / TOP_SPEED;
    }

    int width() {
        return width;
    }

    int length() {
        return length;
    }

    void tripChanged() {
        setChanged();
        sendData();
    }

    // ── A target for panel controls ──────────────────────────────────────────

    /** Down to nothing trips it, anything above resets it. */
    @Override
    public void set(int percent) {
        if (percent > 0) trip.reset();
        else trip.trip(TurbineTrip.Cause.HAND);
    }

    @Override
    public void step(int direction) {
        set(direction > 0 ? 100 : 0);
    }

    @Override
    public void press() {
        set(on() ? 0 : 100);
    }

    @Override
    public boolean on() {
        return !trip.tripped();
    }

    /** A tripped turbine stays tripped until somebody resets it. */
    @Override
    public boolean follows() {
        return false;
    }

    @Override
    public Component targetName() {
        return meteredName();
    }

    @Override
    public float getGeneratedSpeed() {
        return speed;
    }

    @Override
    public float calculateAddedStressCapacity() {
        // Exactly what the network was last given, kept in lastCapacityProvided as Create's own is:
        // Create saves it, and on reload takes it off what the network remembered for its unloaded
        // parts before counting the turbine live. Any other figure there, and it counts twice
        return lastCapacityProvided;
    }

    /** What the steam gives now. Create multiplies it by the speed: full power only at top speed. */
    private float capacityNow() {
        return speed == 0 ? 0f : flow * ENERGY_PER_STEAM * power / TOP_SPEED;
    }

    // ── Readings ─────────────────────────────────────────────────────────────

    /** For a Machine Gauge: steam through it, rotor speed, power out, efficiency and the exhaust backing up. */
    @Override
    public boolean running() {
        return rpm >= 1f;
    }

    /** With no steam coming in the rotor only coasts. The flow is no measure of that: it fades for minutes, as the rotor does. */
    @Override
    public boolean moving() {
        return dry < DRY_TICKS;
    }

    @Override
    public List<Meter> meters() {
        int most = Math.max(1, throughput);
        float su = calculateAddedStressCapacity() * Math.abs(speed);
        float exhaust = exhaustTank.getCapacity() <= 0 ? 0f : exhaustTank.getFluidAmount() / (float) exhaustTank.getCapacity();
        return List.of(Metered.rate("turbine_steam", "STEAM", flow, most, Metered.Scale.LOAD),
                Metered.rpm(rpm, TOP_SPEED),
                new Meter("turbine_power", "POWER", Math.round(su) + " su",
                        Math.min(1f, su / Math.max(1f, most * ENERGY_PER_STEAM * Math.max(0.01f, power))), Metered.Scale.LOAD),
                Metered.percent("turbine_efficiency", "EFF", efficiency * 100, Metered.Scale.PLAIN),
                new Meter("turbine_exhaust", "EXHST", Math.round(exhaust * 100) + "%", exhaust, Metered.Scale.BUILDUP));
    }

    @Override
    public Component meteredName() {
        return Component.translatable("block.criticality.turbine_bearing");
    }

    Component status() {
        if (formed())
            return Component.translatable("criticality.turbine.formed", width, width, length, stages.size())
                    .withStyle(ChatFormatting.GREEN);
        return Component.translatable("criticality.turbine." + problem, where.getX(), where.getY(), where.getZ())
                .withStyle(ChatFormatting.RED);
    }

    private static String grade(float efficiency) {
        return efficiency >= 0.85f ? "expert" : efficiency >= 0.5f ? "advanced" : "basic";
    }

    /** What a stage short of full expansion should change, from the blades of the stage before it. */
    private static Component expansionHint(int previous, int blades) {
        int min = (int) Math.ceil(previous * TurbineStructure.MIN_GROWTH - 1e-4);
        int max = (int) Math.floor(previous * TurbineStructure.MAX_GROWTH + 1e-4);
        String key = blades < min ? "stage_hint_more" : "stage_hint_fewer";
        return Component.literal("      ").append(Component.translatable("criticality.turbine." + key,
                min, max, blades, previous).withStyle(ChatFormatting.GRAY));
    }

    private static Component line(String key, ChatFormatting color, Object... args) {
        return Component.literal("    ").append(Component.translatable("criticality.turbine." + key, args)
                .withStyle(color));
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        tooltip.add(Component.literal("    ").append(status()));
        if (trip.tripped()) {
            tooltip.add(line("tripped", ChatFormatting.RED, Component.translatable(trip.cause.key())));
            tooltip.add(line(trip.mended() ? "trip_reset" : "trip_repair", ChatFormatting.GOLD));
        } else if (trip.runaway) tooltip.add(line("runaway", ChatFormatting.RED));
        else if (trip.waiting) tooltip.add(line("too_heavy", ChatFormatting.GOLD));
        if (!formed()) return GoggleText.wrap(tooltip);
        tooltip.add(line("efficiency", efficiency >= 0.85f ? ChatFormatting.GOLD : ChatFormatting.AQUA,
                Math.round(efficiency * 100), Component.translatable("criticality.turbine.grade." + grade(efficiency)),
                Math.round(ENERGY_PER_STEAM * power)));
        tooltip.add(line("steam", ChatFormatting.GRAY, Math.round(flow), throughput));
        float target = target();
        String state = rpm < 0.5f && target == 0 ? "stopped" : rpm < target - 1 ? "spinning_up"
                : rpm > target + 1 ? "running_down" : "steady";
        tooltip.add(line("rotor", ChatFormatting.GRAY, Math.round(rpm),
                Component.translatable("criticality.turbine.rotor." + state)));
        if (exhaustTank.getFluidAmount() >= exhaustTank.getCapacity() - throughput)
            tooltip.add(line("exhaust_full", ChatFormatting.RED));
        if (isPlayerSneaking) {
            for (int i = 0; i < stages.size(); i++) {
                TurbineStructure.Stage stage = stages.get(i);
                tooltip.add(line("stage", stage.work() >= 0.99f ? ChatFormatting.GREEN : stage.work() >= 0.6f
                                ? ChatFormatting.YELLOW : ChatFormatting.RED, i + 1, stage.blades(),
                        Component.translatable("criticality.turbine.tier." + TurbinePartBlock.TIER_NAMES[stage.tier()]),
                        Math.round(stage.stator() * 100), Math.round(stage.expansion() * 100)));
                if (stage.expansion() < 0.99f && i > 0) tooltip.add(expansionHint(stages.get(i - 1).blades(), stage.blades()));
            }
        } else {
            tooltip.add(line("sneak", ChatFormatting.DARK_GRAY));
        }
        return GoggleText.wrap(tooltip);
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putString("Problem", problem);
        tag.putLong("Where", where.asLong());
        tag.putInt("Width", width);
        tag.putInt("Length", length);
        tag.putFloat("Efficiency", efficiency);
        tag.putFloat("Power", power);
        tag.putInt("Throughput", throughput);
        int[] blades = new int[stages.size()], stator = new int[stages.size()], expansion = new int[stages.size()],
                tier = new int[stages.size()];
        for (int i = 0; i < stages.size(); i++) {
            blades[i] = stages.get(i).blades();
            tier[i] = stages.get(i).tier();
            stator[i] = Math.round(stages.get(i).stator() * 1000);
            expansion[i] = Math.round(stages.get(i).expansion() * 1000);
        }
        tag.putIntArray("StageBlades", blades);
        tag.putIntArray("StageStator", stator);
        tag.putIntArray("StageExpansion", expansion);
        tag.putIntArray("StageTier", tier);
        int[] ringAt = new int[rings.size()], ringBlocks = new int[rings.size()], ringIn = new int[rings.size()],
                ringOut = new int[rings.size()], ringTier = new int[rings.size()];
        for (int i = 0; i < rings.size(); i++) {
            TurbineStructure.Ring ring = rings.get(i);
            ringAt[i] = ring.rotor() ? ring.at() : -ring.at();
            ringBlocks[i] = ring.blocks();
            ringIn[i] = Math.round(ring.inner() * 1000);
            ringOut[i] = Math.round(ring.outer() * 1000);
            ringTier[i] = ring.tier();
        }
        tag.putBoolean("Windows", windows);
        tag.putIntArray("RingTier", ringTier);
        tag.putIntArray("RingAt", ringAt);
        tag.putIntArray("RingBlocks", ringBlocks);
        tag.putIntArray("RingIn", ringIn);
        tag.putIntArray("RingOut", ringOut);
        if (!clientPacket && hiddenFrom != null) {
            tag.putLong("HiddenFrom", hiddenFrom.asLong());
            tag.putLong("HiddenTo", hiddenTo.asLong());
        }
        tag.putFloat("Flow", flow);
        tag.putFloat("Rpm", rpm);
        tag.put("Trip", trip.write());
        // Saved so a reloaded turbine keeps turning at the speed its network was saved with
        tag.putInt("Speed", speed);
        tag.put("Steam", steamTank.writeToNBT(registries, new CompoundTag()));
        tag.put("Exhaust", exhaustTank.writeToNBT(registries, new CompoundTag()));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        problem = tag.contains("Problem") ? tag.getString("Problem") : "unchecked";
        where = BlockPos.of(tag.getLong("Where"));
        width = tag.getInt("Width");
        length = tag.getInt("Length");
        efficiency = tag.getFloat("Efficiency");
        // Saved before blade tiers: all steel
        power = tag.contains("Power") ? tag.getFloat("Power") : efficiency;
        throughput = tag.getInt("Throughput");
        int[] blades = tag.getIntArray("StageBlades"), stator = tag.getIntArray("StageStator"),
                expansion = tag.getIntArray("StageExpansion"), tier = tag.getIntArray("StageTier");
        List<TurbineStructure.Stage> loaded = new ArrayList<>();
        for (int i = 0; i < blades.length && i < stator.length && i < expansion.length; i++)
            loaded.add(new TurbineStructure.Stage(blades[i], stator[i] / 1000f, expansion[i] / 1000f,
                    i < tier.length ? Math.max(0, Math.min(2, tier[i])) : 0));
        stages = loaded;
        int[] ringAt = tag.getIntArray("RingAt"), ringBlocks = tag.getIntArray("RingBlocks"),
                ringIn = tag.getIntArray("RingIn"), ringOut = tag.getIntArray("RingOut"), ringTier = tag.getIntArray("RingTier");
        List<TurbineStructure.Ring> drawn = new ArrayList<>();
        for (int i = 0; i < ringAt.length && i < ringBlocks.length && i < ringIn.length && i < ringOut.length; i++)
            drawn.add(new TurbineStructure.Ring(Math.abs(ringAt[i]), ringAt[i] > 0, ringBlocks[i], ringIn[i] / 1000f,
                    ringOut[i] / 1000f, i < ringTier.length ? Math.max(0, Math.min(2, ringTier[i])) : 0));
        // The same list kept while nothing changed, so the shapes drawn from it are too
        if (!drawn.equals(rings)) rings = drawn;
        windows = !tag.contains("Windows") || tag.getBoolean("Windows");
        if (!clientPacket) {
            hiddenFrom = tag.contains("HiddenFrom") ? BlockPos.of(tag.getLong("HiddenFrom")) : null;
            hiddenTo = tag.contains("HiddenTo") ? BlockPos.of(tag.getLong("HiddenTo")) : null;
            if (hiddenTo == null) hiddenFrom = null;
        }
        flow = tag.getFloat("Flow");
        rpm = tag.getFloat("Rpm");
        trip.read(tag.getCompound("Trip"));
        if (clientPacket && drawnRpm == 0 && angle == 0) drawnRpm = rpm;
        speed = tag.getInt("Speed");
        int capacity = Math.max(4000, throughput * 20);
        steamTank.setCapacity(capacity);
        exhaustTank.setCapacity(capacity);
        steamTank.readFromNBT(registries, tag.getCompound("Steam"));
        exhaustTank.readFromNBT(registries, tag.getCompound("Exhaust"));
        // Saved before it was kept: the network remembered the turbine at what it gave then
        if (!clientPacket && !tag.getCompound("Network").contains("AddedCapacity")) lastCapacityProvided = capacityNow();
    }
}
