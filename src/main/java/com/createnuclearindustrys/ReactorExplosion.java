package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A reactor blowing apart, played out over a few seconds instead of in one tick.
 *
 * <p>First the steam: the vessel's lid is thrown up and a cloud bursts out. A moment later the
 * main blast hurts and throws everything near it and starts carving the crater, a few thousand
 * blocks a tick so the server never stalls on it. The crater is a rough bowl, wider above than
 * below; how much it breaks falls off toward its edge, and only blocks weaker than the blast is
 * there go. Then the blast goes up through whatever is over the vessel, tearing a hole in the
 * hall's roof and throwing it up. Last the pressure wave: shut in a building, the blast has to go
 * somewhere, so it blows out the weakest parts of whatever surrounds it (roof panels, glass, thin
 * walls) much further away than the crater reaches. A meltdown's fuel pools as corium at the bottom, and the wreck
 * keeps catching fire for a few minutes while smoke pours out through the hole.
 *
 * <p>Its size comes from the reactor: more fuel and a bigger, more pressurised vessel give a
 * bigger crater, up to the configured radius.
 */
@EventBusSubscriber(modid = CreateNuclearIndustrys.MODID)
public final class ReactorExplosion {

    private static final List<ReactorExplosion> ACTIVE = new ArrayList<>();
    /** Cells of the crater's bounding cube looked at per tick. */
    private static final int CELLS_PER_TICK = 8000;
    /** Ticks of glare and trembling before the vessel goes, for a meltdown and a rupture. */
    private static final int WARN_MELTDOWN = 60, WARN_RUPTURE = 24;
    /** Ticks between the steam burst and the main blast. */
    private static final int BLAST_DELAY = 8;
    /** Ticks the wreck keeps burning and smoking after the blast. */
    private static final int BURN_TICKS = 6000;
    /** Below the centre the crater reaches this much of its radius: the ground pushes the blast up. */
    private static final float DOWNWARD = 0.6f;

    private final ServerLevel level;
    private final BlockPos min, max;
    private final Vec3 centre;
    private final BlockPos origin;
    private final float radius, strength;
    private final boolean meltdown;
    private final BlockPos lidMin, lidMax;
    private final List<BlockPos> fuel;
    private final RandomSource random;
    private final long seed;
    private final int reach;
    private final int debrisCap;
    private int debris;
    private int age;
    private int dx, dy, dz;
    private boolean carved;
    /** The column up through the roof: its radius and height, and where carving it has got to. */
    private final int chimneyRadius, chimneyHeight;
    private int ux, uy, uz;
    private boolean opened;
    private final List<BlockPos> fires = new ArrayList<>();
    /** The pressure wave: rays sent out from the core, and how many have gone so far. */
    private static final int WAVE_RAYS = 800, RAYS_PER_TICK = 100, WAVE_HITS = 2;
    private final float waveReach;
    private int rays;
    private boolean waved;

    private ReactorExplosion(ServerLevel level, BlockPos min, BlockPos max, List<BlockPos> fuel, float radius,
                             float strength, boolean meltdown) {
        this.level = level;
        this.min = min;
        this.max = max;
        this.centre = Vec3.atLowerCornerOf(min).add(Vec3.atLowerCornerOf(max)).add(1, 1, 1).scale(0.5);
        this.origin = BlockPos.containing(centre);
        this.radius = radius;
        this.strength = strength;
        this.meltdown = meltdown;
        this.lidMin = new BlockPos(min.getX() - 1, max.getY() + 1, min.getZ() - 1);
        this.lidMax = new BlockPos(max.getX() + 1, max.getY() + 1, max.getZ() + 1);
        this.fuel = new ArrayList<>(fuel);
        this.random = level.random.fork();
        this.seed = random.nextLong();
        this.reach = Mth.ceil(radius * 1.2f);
        this.debrisCap = Config.MELTDOWN_FLING_BLOCKS.get() ? Math.min(80, 12 + (int) (radius * 2)) : 0;
        this.dx = this.dy = this.dz = -reach;
        int halfWidth = Math.max(max.getX() - min.getX(), max.getZ() - min.getZ()) / 2 + 2;
        this.chimneyRadius = Math.max(halfWidth, Mth.ceil(radius * 0.6f));
        this.chimneyHeight = Math.min(level.getMaxBuildHeight() - 1 - lidMax.getY(), Mth.ceil(radius * (meltdown ? 3f : 1.5f)));
        this.ux = this.uz = -chimneyRadius;
        this.waveReach = Math.min(128f, radius * (meltdown ? 5f : 3f));
        this.age = -(meltdown ? WARN_MELTDOWN : WARN_RUPTURE);
    }

    /** Tells everyone who will see or hear it about one step of the explosion. */
    private void tell(byte stage) {
        new BlastPacket(centre.x, centre.y, centre.z, lidMax.getY() + 1, radius, BlastPacket.hearing(radius, meltdown), stage,
                (short) (meltdown ? WARN_MELTDOWN : WARN_RUPTURE), meltdown).send(level);
    }

    // ── Starting one ──────────────────────────────────────────────────────────

    /**
     * The core melts: the fuel is gone into the blast, and comes back as corium in the crater.
     * Bigger with more fuel, a bigger vessel and more steam in it.
     */
    static void meltdown(ServerLevel level, BlockPos min, BlockPos max, List<BlockPos> fuel, float pressure) {
        float volume = (max.getX() - min.getX() + 3) * (max.getY() - min.getY() + 3) * (max.getZ() - min.getZ() + 3);
        float radius = 3f + Mth.sqrt(fuel.size()) + 0.3f * (float) Math.cbrt(volume) * (1f + 0.5f * Math.min(1.5f, pressure));
        radius = Mth.clamp(radius * strength(), 6f * Math.min(1f, strength()), Config.MELTDOWN_MAX_RADIUS.get());
        for (BlockPos pos : fuel)
            if (loaded(level, pos)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        start(new ReactorExplosion(level, min, max, fuel, radius, 60f, true));
    }

    /** Steam with nowhere to go bursts the vessel: a smaller blast, and the fuel stays where it was. */
    static void rupture(ServerLevel level, BlockPos min, BlockPos max, int fuelCount, float pressure) {
        float volume = (max.getX() - min.getX() + 3) * (max.getY() - min.getY() + 3) * (max.getZ() - min.getZ() + 3);
        float radius = 3f + 0.45f * (float) Math.cbrt(volume) * Math.min(2f, pressure) + 0.15f * Mth.sqrt(fuelCount);
        radius = Mth.clamp(radius * strength(), 4f * Math.min(1f, strength()), Math.min(14f * Math.max(1f, strength()), Config.MELTDOWN_MAX_RADIUS.get()));
        start(new ReactorExplosion(level, min, max, List.of(), radius, 30f, false));
    }

    /** The configured strength, 1 for normal. */
    private static float strength() {
        return Config.MELTDOWN_STRENGTH.get() / 100f;
    }

    private static void start(ReactorExplosion explosion) {
        ReactorAlarm.reactorDestroyed(explosion.level, explosion.min, explosion.max);
        if (!Config.MELTDOWN_EXPLOSIONS.get()) {
            // No damage wanted: the corium is still made, just where the fuel was
            explosion.carved = true;
            explosion.poolCorium();
            return;
        }
        // A few seconds of warning first: the glare over the vessel and the ground trembling
        explosion.tell(BlastPacket.WARN);
        ACTIVE.add(explosion);
    }

    // ── Running ───────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || ACTIVE.isEmpty()) return;
        ACTIVE.removeIf(explosion -> explosion.level == level && !explosion.tick());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ACTIVE.clear();
    }

    /** One tick of it; false once it is over. */
    private boolean tick() {
        age++;
        if (age < 0) return true;
        if (age == 0) steamBurst();
        if (age == BLAST_DELAY) blast();
        if (age >= BLAST_DELAY && !carved) {
            carve();
            if (carved && meltdown) poolCorium();
        } else if (carved && !opened) {
            openRoof();
        } else if (opened && !waved) {
            pressureWave();
            if (waved) BlackBox.launch(level, min, max);
        }
        int burning = age - BLAST_DELAY;
        if (burning >= 0 && burning < BURN_TICKS) {
            if (meltdown && waved && age % 10 == 0) spreadFire(1f - burning / (float) BURN_TICKS);
            if (age % 4 == 0) smoke(1f - burning / (float) BURN_TICKS);
        }
        return !waved || burning < BURN_TICKS;
    }

    /** The lid goes up on the steam, and a cloud bursts out of the vessel. */
    private void steamBurst() {
        // The steam goes first: the vessel bursting (a rupture is all this)
        tell(BlastPacket.STEAM);
        particles(ParticleTypes.CLOUD, centre.x, lidMax.getY() + 0.5, centre.z, 150, radius / 3f, 1.5f, radius / 3f, 0.25f);
        if (debrisCap == 0) return;
        List<BlockPos> lid = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(lidMin, lidMax)) lid.add(pos.immutable());
        Collections.shuffle(lid, new java.util.Random(seed));
        int thrown = 0;
        for (BlockPos pos : lid) {
            if (thrown >= Math.min(30, debrisCap / 2)) break;
            BlockState state = level.getBlockState(pos);
            if (!canFling(pos, state)) continue;
            double out = 0.15 + random.nextDouble() * 0.25;
            Vec3 side = new Vec3(pos.getX() + 0.5 - centre.x, 0, pos.getZ() + 0.5 - centre.z);
            side = side.lengthSqr() < 0.01 ? Vec3.ZERO : side.normalize().scale(out);
            fling(pos, state, new Vec3(side.x, 0.9 + random.nextDouble() * 0.8 + radius / 40f, side.z));
            thrown++;
        }
    }

    /** The main blast: everything near is hurt and thrown, and the crater starts. */
    private void blast() {
        if (meltdown) tell(BlastPacket.BLAST);
        for (int i = 0; i < 4 + radius / 4; i++)
            particles(ParticleTypes.EXPLOSION_EMITTER, centre.x + (random.nextDouble() - 0.5) * radius,
                    centre.y + random.nextDouble() * radius * 0.5, centre.z + (random.nextDouble() - 0.5) * radius,
                    1, 0, 0, 0, 0);
        particles(ParticleTypes.FLAME, centre.x, centre.y, centre.z, 200, radius / 2f, radius / 3f, radius / 2f, 0.4f);

        float hurtReach = radius * 2f;
        for (Entity entity : level.getEntities((Entity) null, new AABB(centre, centre).inflate(hurtReach))) {
            Vec3 away = entity.position().add(0, entity.getBbHeight() / 2, 0).subtract(centre);
            double distance = away.length();
            if (distance > hurtReach) continue;
            float f = 1f - (float) (distance / hurtReach);
            if (entity instanceof LivingEntity living)
                living.hurt(level.damageSources().explosion(null, null), f * f * radius * 3f + f * 4f);
            Vec3 push = distance < 0.1 ? new Vec3(0, 1, 0) : away.normalize();
            entity.push(push.x * f * 2.5, push.y * f * 2.5 + f * 0.6, push.z * f * 2.5);
            entity.hurtMarked = true;
        }

        RadiationManager.get(level).burst(origin, Math.min(600, (int) (60 + radius * 12 + fuel.size() * 2)));

        // Pieces of the melted core, thrown out to land as solid corium
        if (meltdown && debrisCap > 0) {
            int pieces = Math.min(24, fuel.size() / 3);
            BlockState corium = CreateNuclearIndustrys.SOLID_CORIUM.get().defaultBlockState();
            for (int i = 0; i < pieces; i++) {
                double angle = random.nextDouble() * Math.PI * 2, speed = 0.4 + random.nextDouble() * radius / 18f;
                Vec3 velocity = new Vec3(Math.cos(angle) * speed, 0.6 + random.nextDouble() * 0.9, Math.sin(angle) * speed);
                FallingBlockEntity piece = FallingBlockEntity.fall(level, origin.above(), corium);
                piece.setPos(centre.x, centre.y + 1, centre.z);
                piece.setDeltaMovement(velocity);
                piece.dropItem = false;
                piece.setHurtsEntities(3f, 40);
            }
            level.setBlock(origin.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** Works through the crater's bounding cube a slice at a time. */
    private void carve() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        int budget = CELLS_PER_TICK;
        while (budget-- > 0) {
            float down = dy < 0 ? dy / DOWNWARD : dy;
            float distance = Mth.sqrt(dx * dx + down * down + dz * dz);
            if (distance <= reach) {
                pos.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                float edge = radius * (0.8f + 0.4f * noise(pos.getX() * 0.22f, pos.getY() * 0.22f, pos.getZ() * 0.22f));
                float s = 1f - distance / edge;
                if (s > 0f && loaded(pos)) carveOne(pos, s, air, dx, dy, dz);
            }
            if (++dz > reach) {
                dz = -reach;
                if (++dy > reach) {
                    dy = -reach;
                    if (++dx > reach) {
                        carved = true;
                        return;
                    }
                }
            }
        }
    }

    private void carveOne(BlockPos.MutableBlockPos pos, float s, BlockState air, int dx, int dy, int dz) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) return;
        if (state.getBlock() instanceof CoriumBlock || state.getBlock() instanceof SolidCoriumBlock) return;
        // Deep inside, the neighbours are going too: skip their shape updates. Near the edge they
        // still happen, so water flows in and torches drop.
        int flags = s > 0.3f ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_CLIENTS;
        if (state.getBlock() instanceof LiquidBlock) {
            if (s > 0.15f) level.setBlock(pos, air, flags);
            return;
        }
        // A ragged edge, and only what is weaker than the blast is there
        if (s < 0.12f && random.nextFloat() > s / 0.12f) return;
        if (state.getBlock().getExplosionResistance() > strength * s + 1f) return;
        if (debris < debrisCap && s < 0.55f && random.nextFloat() < 0.02f && canFling(pos, state)) {
            float length = Mth.sqrt(dx * dx + dy * dy + dz * dz) + 0.01f;
            double speed = 0.5 + random.nextDouble() * (0.5 + radius / 20f);
            fling(pos.immutable(), state, new Vec3(dx / length * speed, Math.max(0.3, dy / length + 0.6) * speed, dz / length * speed));
            return;
        }
        level.setBlock(pos, air, flags);
    }

    /**
     * The blast goes up the easy way: a rough column from the vessel's lid up through the hall,
     * weakening with height, and part of the roof is thrown up out of it.
     */
    private void openRoof() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        int budget = CELLS_PER_TICK;
        while (budget-- > 0) {
            float across = Mth.sqrt(ux * ux + uz * uz);
            if (across <= chimneyRadius * 1.25f && chimneyHeight > 0) {
                pos.set(origin.getX() + ux, lidMax.getY() + uy, origin.getZ() + uz);
                float up = uy / (float) chimneyHeight;
                float edge = chimneyRadius * (0.75f + 0.5f * noise(pos.getX() * 0.3f, pos.getY() * 0.12f, pos.getZ() * 0.3f))
                        * (1f - 0.15f * up);
                float s = (1f - across / edge) * (1f - 0.4f * up);
                if (s > 0f && loaded(pos)) {
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir() && state.getDestroySpeed(level, pos) >= 0 && !(state.getBlock() instanceof CoriumBlock)
                            && (s >= 0.1f || random.nextFloat() < s / 0.1f)
                            && state.getBlock().getExplosionResistance() <= strength * s + 1f) {
                        if (debris < debrisCap + 20 && random.nextFloat() < 0.05f && canFling(pos, state)) {
                            Vec3 out = new Vec3(ux, 0, uz).normalize().scale(0.1 + random.nextDouble() * 0.3);
                            fling(pos.immutable(), state, new Vec3(out.x, 0.8 + random.nextDouble() * 0.9, out.z));
                        } else {
                            level.setBlock(pos, air, s > 0.3f ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
            if (++uy > chimneyHeight) {
                uy = 0;
                if (++uz > chimneyRadius) {
                    uz = -chimneyRadius;
                    if (++ux > chimneyRadius) {
                        opened = true;
                        return;
                    }
                }
            }
        }
    }

    /**
     * Sends a batch of rays out from the core through the air. Where one meets something, the
     * pressure there (falling with distance, stronger going up, where the blast is funnelled)
     * blows out a patch of whatever is weaker than it, and the ray carries on, weaker, to the
     * next wall. Something it can't break stops it.
     */
    private void pressureWave() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < RAYS_PER_TICK && rays < WAVE_RAYS; n++, rays++) {
            // Evenly spread over the sphere (golden spiral), squeezed upward
            float t = (rays + 0.5f) / WAVE_RAYS;
            float y = 1f - 1.6f * t;
            if (y < -0.6f) y = -0.6f + (y + 0.6f) * 0.25f;
            float across = Mth.sqrt(Math.max(0f, 1f - y * y));
            double turn = rays * 2.39996323;
            Vec3 dir = new Vec3(Math.cos(turn) * across, y, Math.sin(turn) * across).normalize();
            float boost = 1f + 0.6f * (float) Math.max(0, dir.y);
            int hits = 0;
            for (float d = 1f; d < waveReach && hits < WAVE_HITS; d += 0.5f) {
                pos.set(centre.x + dir.x * d, centre.y + dir.y * d, centre.z + dir.z * d);
                if (!loaded(pos)) break;
                BlockState state = level.getBlockState(pos);
                if (state.isAir() || !state.getFluidState().isEmpty() || state.getBlock() instanceof BaseFireBlock) continue;
                float pressure = 14f * Math.min(1f, radius / Math.max(d, 1f)) * boost * (hits == 0 ? 1f : 0.5f);
                if (state.getDestroySpeed(level, pos) < 0 || state.getBlock().getExplosionResistance() > pressure) break;
                blowOut(pos.immutable(), pressure, dir);
                hits++;
                d += 1.5f;
            }
        }
        if (rays >= WAVE_RAYS) waved = true;
    }

    /** A rough patch of a wall or roof blown out, its pieces thrown on along the wave. */
    private void blowOut(BlockPos hit, float pressure, Vec3 dir) {
        int r = Mth.clamp((int) (pressure / 5f), 1, 3);
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(hit.offset(-r, -r, -r), hit.offset(r, r, r))) {
            float distance = Mth.sqrt((float) pos.distSqr(hit));
            if (distance > r + 0.5f || !loaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.getDestroySpeed(level, pos) < 0 || !state.getFluidState().isEmpty()
                    || state.getBlock() instanceof CoriumBlock || state.getBlock() instanceof SolidCoriumBlock) continue;
            float here = pressure * (1f - distance / (r + 1f));
            if (state.getBlock().getExplosionResistance() > here || (distance > 1f && random.nextFloat() < 0.3f)) continue;
            if (debris < debrisCap + 40 && random.nextFloat() < 0.04f && canFling(pos, state)) {
                double speed = 0.4 + random.nextDouble() * 0.8;
                fling(pos.immutable(), state, new Vec3(dir.x * speed, dir.y * speed + 0.3, dir.z * speed));
            } else {
                level.setBlock(pos, air, Block.UPDATE_CLIENTS);
            }
        }
    }

    private boolean canFling(BlockPos pos, BlockState state) {
        return !state.isAir() && !state.hasBlockEntity() && state.getFluidState().isEmpty()
                && state.getDestroySpeed(level, pos) >= 0 && state.isCollisionShapeFullBlock(level, pos);
    }

    private void fling(BlockPos pos, BlockState state, Vec3 velocity) {
        FallingBlockEntity block = FallingBlockEntity.fall(level, pos, state);
        block.setDeltaMovement(velocity);
        block.dropItem = false;
        block.setHurtsEntities(2f, 40);
        debris++;
    }

    /** The fuel runs down to the bottom of the crater as corium. */
    private void poolCorium() {
        if (fuel.isEmpty()) return;
        List<BlockPos> spots = new ArrayList<>(fuel);
        Collections.shuffle(spots, new java.util.Random(seed));
        BlockState corium = CreateNuclearIndustrys.CORIUM_BLOCK.get().defaultBlockState();
        int floor = Math.max(level.getMinBuildHeight(), origin.getY() - Mth.ceil(radius * DOWNWARD * 1.3f) - 2);
        for (BlockPos start : spots.subList(0, Math.min(48, spots.size()))) {
            BlockPos.MutableBlockPos pos = start.mutable();
            if (!loaded(pos)) continue;
            while (pos.getY() > floor && level.getBlockState(pos.below()).canBeReplaced()
                    && !(level.getBlockState(pos.below()).getBlock() instanceof CoriumBlock)) pos.move(Direction.DOWN);
            if (level.getBlockState(pos).canBeReplaced()) level.setBlock(pos, corium, Block.UPDATE_ALL);
        }
    }

    /**
     * The wreck burns: now and then a fire catches on a floor somewhere round it, inside the hall
     * as well as out. Found by looking down from above the blast, not from the sky, so a roof
     * doesn't keep it all on top.
     */
    private void spreadFire(float left) {
        fires.removeIf(pos -> !(level.getBlockState(pos).getBlock() instanceof BaseFireBlock));
        int tries = Math.max(1, (int) ((2 + radius / 5) * (0.3f + left)));
        for (int i = 0; i < tries; i++) {
            double angle = random.nextDouble() * Math.PI * 2, distance = radius * (0.3 + random.nextDouble() * 1.2);
            int x = Mth.floor(centre.x + Math.cos(angle) * distance), z = Mth.floor(centre.z + Math.sin(angle) * distance);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, origin.getY() + Mth.ceil(radius * 0.6f), z);
            if (!loaded(pos)) continue;
            int bottom = origin.getY() - Mth.ceil(radius);
            // Down through the air to the first floor
            while (pos.getY() > bottom && !level.getBlockState(pos).isAir()) pos.move(Direction.DOWN);
            while (pos.getY() > bottom && level.getBlockState(pos.below()).isAir()) pos.move(Direction.DOWN);
            if (pos.getY() <= bottom || !level.getBlockState(pos).isAir()) continue;
            if (!BaseFireBlock.canBePlacedAt(level, pos, Direction.UP)) continue;
            level.setBlock(pos, BaseFireBlock.getState(level, pos), Block.UPDATE_ALL);
            fires.add(pos.immutable());
        }
        // Each fire sends up its own smoke
        for (BlockPos fire : fires)
            if (random.nextInt(3) == 0)
                particles(ParticleTypes.CAMPFIRE_COSY_SMOKE, fire.getX() + 0.5, fire.getY() + 0.6, fire.getZ() + 0.5, 1, 0.2f, 0.1f, 0.2f, 0.01f);
    }

    /** The column of smoke over the wreck, thinning out as it goes. */
    private void smoke(float left) {
        // Thick at first, then a steady plume that thins out
        int count = age < BLAST_DELAY + 300 ? (int) (4 + radius / 3) : Math.max(1, (int) (left * (2 + radius / 6)));
        particles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, centre.x, centre.y + 1, centre.z, count, chimneyRadius / 3f, 0.5f, chimneyRadius / 3f, 0.02f);
        if (age < BLAST_DELAY + 60)
            particles(ParticleTypes.LARGE_SMOKE, centre.x, centre.y + radius / 2f, centre.z, count * 3, radius / 2f, radius / 3f, radius / 2f, 0.05f);
    }

    /** Sent to everyone near enough to see it, past the usual particle range. */
    private void particles(ParticleOptions type, double x, double y, double z, int count, float spreadX, float spreadY,
                           float spreadZ, float speed) {
        double range = Math.max(128, radius * 12);
        for (ServerPlayer player : level.players())
            if (player.distanceToSqr(x, y, z) < range * range)
                level.sendParticles(player, type, true, x, y, z, count, spreadX, spreadY, spreadZ, speed);
    }

    /**
     * Whether the chunk is loaded all the way. The level's own check also says yes for a chunk
     * still being generated, and reading a block there would stall the server until it is done.
     */
    private boolean loaded(BlockPos pos) {
        return loaded(level, pos);
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    // ── Noise for the crater's rough edge ─────────────────────────────────────

    /** Smooth value noise, 0 to 1. */
    private float noise(float x, float y, float z) {
        int x0 = Mth.floor(x), y0 = Mth.floor(y), z0 = Mth.floor(z);
        float fx = smooth(x - x0), fy = smooth(y - y0), fz = smooth(z - z0);
        float a = Mth.lerp(fx, hash(x0, y0, z0), hash(x0 + 1, y0, z0));
        float b = Mth.lerp(fx, hash(x0, y0 + 1, z0), hash(x0 + 1, y0 + 1, z0));
        float c = Mth.lerp(fx, hash(x0, y0, z0 + 1), hash(x0 + 1, y0, z0 + 1));
        float d = Mth.lerp(fx, hash(x0, y0 + 1, z0 + 1), hash(x0 + 1, y0 + 1, z0 + 1));
        return Mth.lerp(fz, Mth.lerp(fy, a, b), Mth.lerp(fy, c, d));
    }

    private static float smooth(float t) {
        return t * t * (3f - 2f * t);
    }

    private float hash(int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }
}
