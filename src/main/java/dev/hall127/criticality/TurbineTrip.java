package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What can go wrong with a big turbine, and what stops it. A trip shuts its steam inlets until
 * somebody resets it. A turbine on Signal Cable with a Reactor Computer trips by itself; one
 * without has nothing to tell it to.
 *
 * <p>Lose most of the load at once and the rotor runs away past its speed. Overstress it at speed
 * and Create's network stops dead with the rotor still turning. Either can break its blades, or
 * throw it apart. Starting up against too much load is harmless: the rotor creeps until the steam
 * can carry it.
 */
final class TurbineTrip {

    /** What a turbine may suffer. */
    enum Damage { FULL, TRIPS, OFF }

    enum Cause {
        NONE, HAND, LOAD, OVERSTRESS, EXHAUST, SCRAM, BROKEN;

        /** Whether the shaft lets go at once. Otherwise it drives on while the rotor runs down. */
        boolean hard() {
            return this == LOAD || this == OVERSTRESS || this == BROKEN;
        }

        String key() {
            return "criticality.turbine.trip." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Speeds a runaway rotor is tripped at, and comes apart at. */
    static final float TRIP_RPM = 282f, BREAK_RPM = 340f;
    /** How fast it runs away, in RPM a tick, with all of its lost load to spare. */
    private static final float RUNAWAY = 0.45f;
    /** From this speed on an overstress is a jolt. */
    private static final float JOLT_RPM = 128f;
    /** Overstress up to this share over only trips it; from {@link #WRECK} on, at nearly full speed, it is thrown apart. */
    static final float MARGIN = 0.25f, WRECK = 1f;
    /** Steam power to spare over the load before a creeping rotor runs up. */
    private static final float TO_SPARE = 1.1f;
    /** How long ago the load is compared with, in ticks. */
    private static final int BACK = 40;
    private static final int SETTLED = 100;

    private final TurbineBearingBlockEntity be;
    Cause cause = Cause.NONE;
    /** Creeping at 1 RPM: the load is more than the steam can carry yet. */
    boolean held;
    /** Synced: whether it really waits for steam, rather than having only just started. */
    boolean waiting;
    /** Running away: its load is gone. */
    boolean runaway;
    /** The exhaust has been full for a while. */
    boolean exhaustHigh;
    /** Ticks it still burns for, only to look at. */
    int burning;
    /** Where it lost blades. Until each gap is filled it cannot be reset. */
    private long[] gaps = {};
    /** Its size when it broke: taken apart, it no longer has one. */
    private int wide, along;
    private final List<FallingBlockEntity> flying = new ArrayList<>();
    private int heldFor, settled, overFor, lostFor, exhaustFor, sinceLoad;
    /** What hung on the whole shaft before it was lost, and what this turbine gave then, for each RPM. */
    private float lost, gave;
    /** Steam used per tick, over about a second. */
    private float steamNow;
    private boolean scrammed, guarded;
    private long guardedAt = -20;
    // Over the last ticks, per RPM: this turbine's share of the load, the whole load, and what others give
    private final float[] own = new float[BACK], whole = new float[BACK], others = new float[BACK];
    private int seen;

    TurbineTrip(TurbineBearingBlockEntity be) {
        this.be = be;
    }

    static Damage damage() {
        return Realism.turbineDamage();
    }

    boolean tripped() {
        return cause != Cause.NONE;
    }

    /** Whether the shaft outside is let go of. */
    boolean loose() {
        return cause.hard();
    }

    /** Whether it has been at speed long enough for a jolt or a lost load to matter. */
    private boolean running() {
        return settled >= SETTLED;
    }

    /** The reactors with a computer that the turbine's cables reach. */
    private List<ReactorControllerBlockEntity> computers() {
        List<ReactorControllerBlockEntity> all;
        if (SignalNetwork.required()) all = SignalNetwork.reactors(be.getLevel(), List.of(be.getBlockPos()));
        else {
            ReactorControllerBlockEntity near = ReactorControllerBlockEntity.nearest(be.getLevel(), be.getBlockPos(), 128);
            all = near == null ? List.of() : List.of(near);
        }
        return all.stream().filter(r -> r.computers > 0).toList();
    }

    /** Whether a Reactor Computer watches it. */
    boolean guarded() {
        long now = be.getLevel().getGameTime();
        if (now - guardedAt >= 20 || now < guardedAt) {
            guardedAt = now;
            guarded = !computers().isEmpty();
        }
        return guarded;
    }

    /** Whether a Steam Dump Valve is on its cables. */
    private boolean dumped() {
        if (!SignalNetwork.required()) return false;
        for (BlockPos p : SignalNetwork.network((ServerLevel) be.getLevel(), be.getBlockPos()))
            if (be.getLevel().isLoaded(p) && be.getLevel().getBlockEntity(p) instanceof SteamDump.DumpBlockEntity) return true;
        return false;
    }

    void trip(Cause why) {
        if (tripped()) return;
        cause = why;
        held = waiting = runaway = false;
        settled = seen = 0;
        be.getLevel().playSound(null, be.getBlockPos(), SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1.5f, 0.6f);
        if (why == Cause.LOAD || why == Cause.OVERSTRESS)
            be.getLevel().playSound(null, be.getBlockPos(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 2f, 0.5f);
        // By hand, whoever did it is on the paper already
        if (why != Cause.HAND) report(why);
        Milestones.near(be.getLevel(), be.getBlockPos(), "trip");
        be.tripChanged();
    }

    private void report(Cause why) {
        LogRecorder.event(be.getLevel(), be.getBlockPos(), LogRecorder.named(be.getLevel(), be.getBlockPos()), net.minecraft.network.chat.Component.translatable("criticality.log.trip",
                net.minecraft.network.chat.Component.translatable("criticality.turbine.trip." + why.name().toLowerCase(java.util.Locale.ROOT))));
    }

    /** Whether it is whole again: a turbine, with none of the blades it lost still missing. Built smaller since, only what is left of it counts. */
    boolean mended() {
        if (!be.formed()) return false;
        if (cause != Cause.BROKEN || gaps.length == 0) return true;
        AABB now = around(be.length(), be.width());
        for (long gap : gaps) {
            BlockPos p = BlockPos.of(gap);
            if (now.contains(p.getCenter()) && !(be.getLevel().getBlockState(p).getBlock() instanceof TurbinePartBlock)) return false;
        }
        return true;
    }

    /** Opens the inlets again. False if there is a turbine to mend first. */
    boolean reset() {
        if (!mended()) return false;
        if (!tripped()) return true;
        cause = Cause.NONE;
        gaps = new long[0];
        be.getLevel().playSound(null, be.getBlockPos(), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.2f, 0.7f);
        be.tripChanged();
        return true;
    }

    /**
     * Server, each tick, once the steam is used and before the rotor turns.
     *
     * @param used     steam taken this tick
     * @param stress   what the network asks for, and {@code capacity} what it is given, at its speed now
     * @param driven   the speed of the network, whoever drives it
     */
    void tick(int used, float stress, float capacity, boolean overstressed, float driven) {
        steamNow += (used - steamNow) / 20f;
        if (sinceLoad < 100) sinceLoad++;
        if (burning > 0) burn();
        if (damage() == Damage.OFF) {
            held = waiting = runaway = false;
            return;
        }
        watchPlant();
        if (tripped()) return;

        boolean turning = be.shaftSpeed() != 0;
        if (be.rpm >= 64 && !held && be.rpm >= be.target() - 8) settled = Math.min(SETTLED, settled + 1);
        else if (be.rpm < 64) settled = 0;

        if (held) {
            creep(stress, capacity, overstressed, driven);
            return;
        }
        if (!turning) {
            overFor = 0;
            return;
        }
        // Just loaded, a network may still be putting itself together
        if (overstressed && sinceLoad >= 100) {
            if (++overFor >= 3) overstressed(stress, capacity, driven);
            return;
        }
        overFor = 0;
        if (overstressed || driven < 1f) return;
        remember(stress, capacity, driven);
        if (!runaway) loseLoad();
        if (runaway) runAway();
    }

    /** A start: from rest the rotor first creeps, to feel what hangs on it. */
    void start() {
        if (damage() == Damage.OFF || held) return;
        held = true;
        heldFor = 0;
    }

    private void creep(float stress, float capacity, boolean overstressed, float driven) {
        if (be.shaftSpeed() == 0) return;
        boolean carried = !overstressed && (capacity >= stress * TO_SPARE || driven > 1.5f);
        if (++heldFor >= 10 && carried) {
            held = waiting = false;
            seen = 0;
            be.sendData();
        } else if (waiting != (heldFor >= 20 && !carried)) {
            waiting = !waiting;
            be.sendData();
        }
    }

    private void remember(float stress, float capacity, float driven) {
        int i = seen++ % BACK;
        float mine = be.capacityGiven() * Math.abs(be.shaftSpeed());
        own[i] = capacity <= 0 ? 0 : stress / driven * mine / capacity;
        whole[i] = stress / driven;
        others[i] = Math.max(0, capacity - mine) / driven;
    }

    /** The oldest of what is remembered, up to two seconds ago. */
    private float before(float[] of) {
        return seen == 0 ? 0 : of[seen > BACK ? seen % BACK : 0];
    }

    private float now(float[] of) {
        return of[(seen - 1) % BACK];
    }

    private void overstressed(float stress, float capacity, float driven) {
        float over = capacity <= 0 ? 10f : stress / capacity - 1f;
        float load = driven <= 0 ? 0 : stress / driven, rest = driven <= 0 ? 0 : (capacity - be.capacityGiven() * Math.abs(be.shaftSpeed())) / driven;
        // With the steam fading the rotor winds down gently, whatever hangs on it
        boolean sudden = seen > 0 && (load > before(whole) * 1.01f || rest < before(others) * 0.75f);
        if (!running() || be.rpm < JOLT_RPM || !sudden) {
            held = true;
            heldFor = settled = seen = 0;
            be.sendData();
            return;
        }
        boolean thrown = over > WRECK && be.rpm > 200f;
        trip(Cause.OVERSTRESS);
        if (over > MARGIN && damage() == Damage.FULL) wreck(thrown);
    }

    private void loseLoad() {
        float then = before(own), now = now(own);
        // Another turbine taking some of it over is no loss: the load on the shaft has to be gone as well
        boolean gone = now < then * 0.5f && now(whole) < before(whole) * 0.5f;
        lostFor = running() && then >= 0.4f * be.capacityGiven() && gone ? lostFor + 1 : 0;
        if (lostFor < 5) return;
        runaway = true;
        lost = before(whole);
        gave = be.capacityGiven();
        lostFor = 0;
        be.sendData();
    }

    private void runAway() {
        float back = now(whole) / Math.max(1e-3f, lost);
        // With most of the load back it holds the rotor again, whoever shares it
        float spare = back >= 0.5f ? -1f : Mth.clamp(steamNow * be.perSteam() / Math.max(1e-3f, gave) - back, -1f, 1f);
        if (spare > 0.1f) be.rpm += RUNAWAY * spare;
        else {
            be.rpm -= RUNAWAY;
            if (be.rpm <= TurbineBearingBlockEntity.TOP_SPEED) {
                be.rpm = TurbineBearingBlockEntity.TOP_SPEED;
                runaway = false;
                seen = 0;
                be.sendData();
                return;
            }
        }
        if (be.getLevel().getGameTime() % 5 == 0) be.sendData();
        if (be.rpm >= TRIP_RPM && (guarded() || damage() == Damage.TRIPS)) trip(Cause.LOAD);
        else if (be.rpm >= BREAK_RPM) {
            trip(Cause.LOAD);
            Milestones.near(be.getLevel(), be.getBlockPos(), "overspeed");
            wreck(spare >= 0.75f);
        }
    }

    /** What the computer trips it for: a SCRAM, and an exhaust that no longer empties. */
    private void watchPlant() {
        int room = be.exhaustTank.getCapacity() - be.exhaustTank.getFluidAmount();
        boolean full = be.formed() && room < Math.max(1, be.throughput / 2);
        exhaustFor = full ? Math.min(400, exhaustFor + 1) : Math.max(0, exhaustFor - 4);
        boolean high = exhaustFor >= 100;
        if (high != exhaustHigh) {
            exhaustHigh = high;
            be.sendData();
        }
        // Full, steam waiting, and less than half of it getting through: the condensers have given up
        if (exhaustFor >= 200 && !tripped() && be.rpm >= 1f && steamNow < be.throughput * 0.5f
                && be.steamTank.getFluidAmount() > be.steamTank.getCapacity() * 0.9f && guarded()) trip(Cause.EXHAUST);
        if (be.getLevel().getGameTime() % 10 != 0) return;
        // The core goes on making steam after a SCRAM: with no other way out for it, the turbine is left to take it
        List<ReactorControllerBlockEntity> down = Config.TURBINE_SCRAM_TRIP.get() ? computers().stream().filter(r -> !r.scram.isEmpty()).toList() : List.of();
        // Once for each SCRAM: reset while it stands, the turbine may use the steam left, however often the vent opens
        boolean now = !down.isEmpty() && (scrammed || dumped() || down.stream().anyMatch(r -> r.reliefOpen));
        if (now && !scrammed && !tripped() && be.rpm >= 1f && sinceLoad >= 100) trip(Cause.SCRAM);
        scrammed = now;
    }

    // ── Coming apart ─────────────────────────────────────────────────────────

    /** The turbine's box, corner to corner, bearing's wall included. */
    private AABB box() {
        return burning > 0 ? around(along, wide) : around(be.length(), be.width());
    }

    private AABB around(int length, int width) {
        Direction in = be.getBlockState().getValue(BlockStateProperties.FACING).getOpposite();
        BlockPos far = be.getBlockPos().relative(in, Math.max(0, length - 1));
        double r = (width - 1) / 2.0;
        return AABB.encapsulatingFullBlocks(be.getBlockPos(), far).inflate(in.getAxis() == Direction.Axis.X ? 0 : r,
                in.getAxis() == Direction.Axis.Y ? 0 : r, in.getAxis() == Direction.Axis.Z ? 0 : r);
    }

    /**
     * Breaks blades and sets it burning, or throws it apart: pieces of its casing and blades fly off
     * and land around as blocks. Nothing but the turbine itself is broken.
     */
    void wreck(boolean thrown) {
        if (!(be.getLevel() instanceof ServerLevel level) || !be.formed()) return;
        burning = 0;
        wide = be.width();
        along = be.length();
        AABB box = box();
        Vec3 centre = box.getCenter();
        RandomSource random = level.random;
        be.showBlades();
        List<BlockPos> blades = new ArrayList<>(), casing = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
                Mth.ceil(box.maxX) - 1, Mth.ceil(box.maxY) - 1, Mth.ceil(box.maxZ) - 1)) {
            BlockState state = level.getBlockState(p);
            if (state.getBlock() instanceof TurbinePartBlock part && part.rotor) blades.add(p.immutable());
            else if ((state.is(Criticality.TURBINE_CASING.get()) || state.is(Criticality.REACTOR_GLASS.get())) && p.getY() + 0.5 >= centre.y - 0.6)
                casing.add(p.immutable());
        }
        shuffle(blades, random);
        shuffle(casing, random);
        int gone = Math.max(Math.min(2, blades.size()), blades.size() / 4);
        List<BlockPos> lostBlades = new ArrayList<>(blades.subList(0, gone));
        for (BlockPos p : blades.subList(0, gone)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        if (thrown) {
            List<BlockPos> pieces = new ArrayList<>(casing.subList(0, Math.min(60, casing.size() * 55 / 100)));
            pieces.addAll(blades.subList(gone, Math.min(blades.size(), gone + Math.min(40, blades.size() / 2))));
            // From the top down, so that nothing falls into the gap under it before it is thrown
            pieces.sort((a, b) -> b.getY() - a.getY());
            pieces.stream().filter(blades::contains).forEach(lostBlades::add);
            for (BlockPos p : pieces) fling(level, p, centre, random);
            blast(level, centre, box);
        }
        level.playSound(null, BlockPos.containing(centre), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, thrown ? 6f : 3f, thrown ? 0.6f : 1.1f);
        level.playSound(null, BlockPos.containing(centre), SoundEvents.ANVIL_DESTROY, SoundSource.BLOCKS, thrown ? 5f : 3f, 0.5f);
        level.sendParticles(ParticleTypes.EXPLOSION, centre.x, centre.y, centre.z, thrown ? 20 : 6, box.getXsize() / 3, box.getYsize() / 3, box.getZsize() / 3, 0);
        level.sendParticles(ParticleTypes.CLOUD, centre.x, centre.y, centre.z, thrown ? 200 : 60, box.getXsize() / 3, box.getYsize() / 3, box.getZsize() / 3, thrown ? 0.35 : 0.1);
        cause = Cause.BROKEN;
        gaps = lostBlades.stream().mapToLong(BlockPos::asLong).toArray();
        report(cause);
        burning = thrown ? 600 : 400;
        be.rpm = thrown ? 0f : Math.min(be.rpm, 60f);
        be.flow = 0f;
        be.check();
        be.tripChanged();
    }

    private static void shuffle(List<BlockPos> list, RandomSource random) {
        Collections.shuffle(list, new java.util.Random(random.nextLong()));
    }

    private void fling(ServerLevel level, BlockPos pos, Vec3 centre, RandomSource random) {
        Vec3 out = pos.getCenter().subtract(centre).multiply(1, 0, 1);
        out = out.lengthSqr() < 0.01 ? new Vec3(random.nextDouble() - 0.5, 0, random.nextDouble() - 0.5) : out.normalize();
        double push = 0.1 + 0.3 * random.nextDouble();
        FallingBlockEntity block = FallingBlockEntity.fall(level, pos, level.getBlockState(pos));
        block.setDeltaMovement(out.x * push + (random.nextDouble() - 0.5) * 0.15, 0.55 + 0.75 * random.nextDouble(), out.z * push + (random.nextDouble() - 0.5) * 0.15);
        block.setHurtsEntities(1.5f, 20);
        flying.add(block);
    }

    private static void blast(ServerLevel level, Vec3 centre, AABB box) {
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, centre.x, centre.y, centre.z, 3, box.getXsize() / 4, box.getYsize() / 4, box.getZsize() / 4, 0);
        level.sendParticles(ParticleTypes.FLAME, centre.x, centre.y, centre.z, 150, box.getXsize() / 3, box.getYsize() / 3, box.getZsize() / 3, 0.25);
        level.sendParticles(ParticleTypes.LAVA, centre.x, centre.y, centre.z, 40, box.getXsize() / 3, box.getYsize() / 3, box.getZsize() / 3, 0);
        double reach = 8;
        for (Entity entity : level.getEntities((Entity) null, box.inflate(reach))) {
            if (entity instanceof FallingBlockEntity) continue;
            Vec3 at = entity.getBoundingBox().getCenter();
            double distance = Math.sqrt(box.distanceToSqr(at));
            if (distance > reach) continue;
            float f = 1f - (float) (distance / reach);
            if (entity instanceof LivingEntity living) living.hurt(level.damageSources().explosion(null, null), 2f + 22f * f * f);
            Vec3 push = at.subtract(centre).normalize();
            entity.push(push.x * f * 1.2, f * 0.5, push.z * f * 1.2);
            entity.hurtMarked = true;
        }
    }

    private void burn() {
        burning--;
        flying.removeIf(Entity::isRemoved);
        // Only looks: they burn in the air and land as the blocks they were
        for (FallingBlockEntity piece : flying) {
            ServerLevel level = (ServerLevel) be.getLevel();
            level.sendParticles(ParticleTypes.FLAME, piece.getX(), piece.getY() + 0.5, piece.getZ(), 3, 0.3, 0.3, 0.3, 0.02);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, piece.getX(), piece.getY() + 0.5, piece.getZ(), 1, 0.2, 0.2, 0.2, 0.01);
        }
        if (burning % 20 == 0) {
            for (LivingEntity near : be.getLevel().getEntitiesOfClass(LivingEntity.class, box().inflate(0.3))) near.igniteForSeconds(3);
            if (burning % 60 == 0) be.getLevel().playSound(null, BlockPos.containing(box().getCenter()), SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 2f, 0.8f);
        }
        if (burning == 0) be.sendData();
    }

    /** Client: flames and smoke while it burns, sparks off a rotor that runs away. */
    void show() {
        if (burning > 0) burning--;
        boolean sparks = be.drawnRpm > TurbineBearingBlockEntity.TOP_SPEED + 8;
        if (burning <= 0 && (!sparks || be.width() <= 0)) return;
        AABB box = box();
        RandomSource random = be.getLevel().random;
        int count = burning > 0 ? Math.max(3, (int) (box.getXsize() * box.getZsize() / 10)) : 2;
        for (int i = 0; i < count; i++) {
            double x = Mth.lerp(random.nextDouble(), box.minX, box.maxX), z = Mth.lerp(random.nextDouble(), box.minZ, box.maxZ);
            if (burning > 0) {
                double y = Mth.lerp(random.nextDouble() * random.nextDouble(), box.maxY + 0.05, box.minY);
                be.getLevel().addParticle(ParticleTypes.FLAME, x, y, z, 0, 0.03 + 0.04 * random.nextDouble(), 0);
                if (i % 2 == 0) be.getLevel().addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, box.maxY + 0.2, z, 0, 0.06, 0);
            } else be.getLevel().addParticle(ParticleTypes.ELECTRIC_SPARK, x, box.maxY + 0.1, z, (random.nextDouble() - 0.5) * 0.4, 0.2, (random.nextDouble() - 0.5) * 0.4);
        }
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Cause", cause.name());
        tag.putBoolean("Held", held);
        tag.putBoolean("Waiting", waiting);
        tag.putBoolean("Runaway", runaway);
        tag.putFloat("Lost", lost);
        tag.putFloat("Gave", gave);
        tag.putBoolean("Exhaust", exhaustHigh);
        tag.putInt("Burning", burning);
        tag.putLongArray("Gaps", gaps);
        tag.putInt("Wide", wide);
        tag.putInt("Along", along);
        tag.putInt("Settled", settled);
        tag.putBoolean("Scrammed", scrammed);
        return tag;
    }

    void read(CompoundTag tag) {
        cause = Cause.NONE;
        for (Cause c : Cause.values()) if (c.name().equals(tag.getString("Cause"))) cause = c;
        held = tag.getBoolean("Held");
        waiting = tag.getBoolean("Waiting");
        runaway = tag.getBoolean("Runaway");
        lost = tag.getFloat("Lost");
        gave = tag.getFloat("Gave");
        exhaustHigh = tag.getBoolean("Exhaust");
        burning = tag.getInt("Burning");
        gaps = tag.getLongArray("Gaps");
        wide = tag.getInt("Wide");
        along = tag.getInt("Along");
        settled = tag.getInt("Settled");
        scrammed = tag.getBoolean("Scrammed");
    }
}
