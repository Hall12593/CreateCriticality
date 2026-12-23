package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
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
 *
 * <p>It is saved with the world (Saved), so closing the game halfway, or a crash, only pauses it:
 * it goes on from where it was once a player is back.
 */
@EventBusSubscriber(modid = Criticality.MODID)
public final class ReactorExplosion {

    /** Cells of the crater's bounding cube looked at per tick. */
    private static final int CELLS_PER_TICK = 8000;
    /** Ticks of glare and trembling before the vessel goes, for a meltdown and a rupture. */
    private static final int WARN_MELTDOWN = 60, WARN_RUPTURE = 24;
    /**
     * Ticks between the steam burst and the main blast: in a meltdown two explosions, the steam
     * bursting the vessel and, after a moment of near silence, the core itself, as at Chernobyl.
     * The steam burst's sound is exactly this long: its rising end is cut off by the blast.
     */
    private static final int BLAST_DELAY_MELTDOWN = 28, BLAST_DELAY_RUPTURE = 8;
    private final int blastDelay;
    /** Ticks the wreck keeps burning and smoking after the blast. */
    private static final int BURN_TICKS = 12000;
    /** Ticks over which the fire catches all round the wreck, outward from the core, after the blast. */
    private static final int CATCH_TICKS = 60;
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
    /** The crater's cells, packed, nearest the core first, so it grows outward like the blast; and how far through them it is. */
    private int[] order;
    /** The same being worked out on another thread while the vessel strains: a million cells hold up a tick. */
    private java.util.concurrent.CompletableFuture<int[]> ordering;
    /** The most time one tick spends breaking blocks, in ns; machines full of parts take far longer than stone. */
    private static final long TICK_BUDGET = 20_000_000L;
    private int next;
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
    /** Chunks round it already dusted with fallout. */
    private int dusted;
    /** Those chunks, from the wreck outwards: the ones nearest are dusted while the blast still holds them. */
    private List<ChunkPos> dust;
    /** Keeps the crater's chunks loaded until the blast is done with them; runs out by itself. */
    private static final TicketType<ChunkPos> TICKET = TicketType.create(Criticality.MODID + "_explosion",
            java.util.Comparator.comparingLong(ChunkPos::toLong), 100);
    /** Ticks a blast waits for those chunks at most, and after a player is back before it goes on. */
    private static final int LOAD_TIMEOUT = 600, RESUME_DELAY = 60;
    private int waited, ticket;
    /** Read back from a save: how long until it goes on, 0 when it is running. */
    private int resuming;
    private boolean resumed, warned = true;

    private ReactorExplosion(ServerLevel level, BlockPos min, BlockPos max, List<BlockPos> fuel, float radius,
                             float strength, boolean meltdown, long seed) {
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
        this.seed = seed;
        this.reach = Mth.ceil(radius * 1.2f);
        this.debrisCap = Config.MELTDOWN_FLING_BLOCKS.get() ? Math.min(80, 12 + (int) (radius * 2)) : 0;
        int halfWidth = Math.max(max.getX() - min.getX(), max.getZ() - min.getZ()) / 2 + 2;
        this.chimneyRadius = Math.max(halfWidth, Mth.ceil(radius * 0.6f));
        this.chimneyHeight = Math.min(level.getMaxBuildHeight() - 1 - lidMax.getY(), Mth.ceil(radius * (meltdown ? 3f : 1.5f)));
        this.ux = this.uz = -chimneyRadius;
        this.uy = 0;
        this.waveReach = Math.min(128f, radius * (meltdown ? 5f : 3f));
        this.age = -(meltdown ? WARN_MELTDOWN : WARN_RUPTURE);
        this.blastDelay = meltdown ? BLAST_DELAY_MELTDOWN : BLAST_DELAY_RUPTURE;
    }

    /** Tells everyone who will see or hear it about one step of the explosion. */
    private void tell(byte stage) {
        new BlastPacket(centre.x, centre.y, centre.z, lidMax.getY() + 1, radius, BlastPacket.hearing(radius, meltdown), stage,
                (short) Math.max(0, -age), meltdown).send(level);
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
        start(new ReactorExplosion(level, min, max, fuel, radius, 60f, true, level.random.nextLong()));
    }

    /** Steam with nowhere to go bursts the vessel: a smaller blast, and the fuel stays where it was. */
    static void rupture(ServerLevel level, BlockPos min, BlockPos max, int fuelCount, float pressure) {
        float volume = (max.getX() - min.getX() + 3) * (max.getY() - min.getY() + 3) * (max.getZ() - min.getZ() + 3);
        float radius = 3f + 0.45f * (float) Math.cbrt(volume) * Math.min(2f, pressure) + 0.15f * Mth.sqrt(fuelCount);
        radius = Mth.clamp(radius * strength(), 4f * Math.min(1f, strength()), Math.min(14f * Math.max(1f, strength()), Config.MELTDOWN_MAX_RADIUS.get()));
        start(new ReactorExplosion(level, min, max, List.of(), radius, 30f, false, level.random.nextLong()));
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
        Saved saved = Saved.of(explosion.level);
        saved.running.add(explosion);
        saved.setDirty();
    }

    // ── Running ───────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        Saved saved = Saved.of(level);
        if (saved.running.isEmpty()) return;
        for (ReactorExplosion explosion : List.copyOf(saved.running))
            if (!explosion.tick()) saved.running.remove(explosion);
        saved.setDirty();
    }

    /** Whether the blast of the reactor between min and max has yet to open the roof. */
    static boolean pending(ServerLevel level, BlockPos min, BlockPos max) {
        for (ReactorExplosion e : Saved.of(level).running)
            if (!e.waved && e.min.equals(min) && e.max.equals(max)) return true;
        return false;
    }

    // ── Saving ────────────────────────────────────────────────────────────────

    /** The explosions under way in a level, kept with the world. */
    private static final class Saved extends SavedData {
        private final List<ReactorExplosion> running = new ArrayList<>();

        static Saved of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Saved::new,
                    (tag, registries) -> load(level, tag), null), Criticality.MODID + "_explosions");
        }

        private static Saved load(ServerLevel level, CompoundTag tag) {
            Saved saved = new Saved();
            for (Tag t : tag.getList("Running", Tag.TAG_COMPOUND)) saved.running.add(read(level, (CompoundTag) t));
            return saved;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (ReactorExplosion explosion : running) list.add(explosion.write());
            tag.put("Running", list);
            return tag;
        }
    }

    private CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Min", min.asLong());
        tag.putLong("Max", max.asLong());
        tag.putFloat("Radius", radius);
        tag.putFloat("Strength", strength);
        tag.putBoolean("Meltdown", meltdown);
        tag.putLong("Seed", seed);
        tag.putLongArray("Fuel", fuel.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putInt("Age", age);
        tag.putInt("Debris", debris);
        tag.putInt("Next", next);
        tag.putBoolean("Carved", carved);
        tag.putIntArray("Roof", new int[]{ux, uy, uz});
        tag.putBoolean("Opened", opened);
        tag.putInt("Rays", rays);
        tag.putBoolean("Waved", waved);
        tag.putInt("Dusted", dusted);
        tag.putLongArray("Fires", fires.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }

    private static ReactorExplosion read(ServerLevel level, CompoundTag tag) {
        List<BlockPos> fuel = new ArrayList<>();
        for (long pos : tag.getLongArray("Fuel")) fuel.add(BlockPos.of(pos));
        ReactorExplosion e = new ReactorExplosion(level, BlockPos.of(tag.getLong("Min")), BlockPos.of(tag.getLong("Max")),
                fuel, tag.getFloat("Radius"), tag.getFloat("Strength"), tag.getBoolean("Meltdown"), tag.getLong("Seed"));
        e.age = tag.getInt("Age");
        e.debris = tag.getInt("Debris");
        e.next = tag.getInt("Next");
        e.carved = tag.getBoolean("Carved");
        int[] roof = tag.getIntArray("Roof");
        if (roof.length == 3) {
            e.ux = roof[0];
            e.uy = roof[1];
            e.uz = roof[2];
        }
        e.opened = tag.getBoolean("Opened");
        e.rays = tag.getInt("Rays");
        e.waved = tag.getBoolean("Waved");
        e.dusted = tag.getInt("Dusted");
        for (long pos : tag.getLongArray("Fires")) e.fires.add(BlockPos.of(pos));
        e.resuming = RESUME_DELAY;
        e.resumed = true;
        e.warned = false;
        return e;
    }

    /**
     * Whether it can go on this tick. One read back from a save waits for a player to be there to
     * see it, and any waits for the chunks it is about to break, which it keeps loaded: a chunk
     * missed would be left standing in the middle of the crater.
     */
    private boolean ready() {
        if (resuming > 0) {
            if (level.players().isEmpty()) return false;
            resuming--;
        }
        if (!waved) {
            int chunks = (Mth.ceil(resumed ? Math.max(reach, waveReach) : reach) >> 4) + 1;
            ChunkPos at = new ChunkPos(origin);
            if (ticket-- <= 0) {
                ticket = 20;
                level.getChunkSource().addRegionTicket(TICKET, at, chunks, at);
            }
            boolean missing = false;
            for (int x = -chunks; x <= chunks && !missing; x++)
                for (int z = -chunks; z <= chunks && !missing; z++)
                    missing = level.getChunkSource().getChunkNow(at.x + x, at.z + z) == null;
            if (missing && waited++ < LOAD_TIMEOUT) return false;
        }
        return resuming == 0;
    }

    /** One tick of it; false once it is over. */
    private boolean tick() {
        if (!ready()) return true;
        // Back in the middle of the warning: the players here now have not been told of it
        if (!warned && age < 0) tell(BlastPacket.WARN);
        warned = true;
        if (!carved && order == null && ordering == null)
            ordering = java.util.concurrent.CompletableFuture.supplyAsync(() -> craterOrder(reach));
        age++;
        if (age < 0) {
            // The vessel straining: steam forced out all round the lid, harder every moment
            int warn = meltdown ? WARN_MELTDOWN : WARN_RUPTURE;
            jets(1f + 1.5f * (warn + age) / (float) warn);
            return true;
        }
        if (age == 0) steamBurst();
        if (age == blastDelay) blast();
        if (age >= blastDelay && !carved) {
            carve();
            if (carved && meltdown) poolCorium();
        } else if (carved && !opened) {
            openRoof();
        } else if (opened && !waved) {
            pressureWave();
            if (waved) BlackBox.launch(level, min, max);
        } else if (waved) {
            fallout();
        }
        int burning = age - blastDelay;
        if (burning >= 0 && burning < BURN_TICKS) {
            float left = 1f - burning / (float) BURN_TICKS;
            // The fire catches fast, spreading out with the blast, then is kept going for ten minutes
            if (meltdown && burning >= 2 && burning < CATCH_TICKS && age % 2 == 0) spreadFire(left, burning / (float) CATCH_TICKS, true);
            else if (meltdown && burning >= CATCH_TICKS && age % 3 == 0) spreadFire(left, 1f, false);
            if (age % 4 == 0) smoke(1f - burning / (float) BURN_TICKS);
        }
        if (!waved || burning < BURN_TICKS) return true;
        // Over: what still burns goes out by itself from here on, once its chunk is loaded to be told
        fires.removeIf(pos -> {
            if (!loaded(pos)) return false;
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof BaseFireBlock) level.scheduleTick(pos, state.getBlock(), 20 + random.nextInt(600));
            return true;
        });
        return !fires.isEmpty();
    }

    /** Steam spurting from round the lid, more and faster with strength (1 or more). */
    private void jets(float strength) {
        double x0 = lidMin.getX(), x1 = lidMax.getX() + 1, z0 = lidMin.getZ(), z1 = lidMax.getZ() + 1, y = lidMax.getY() + 1.05;
        double w = x1 - x0, d = z1 - z0;
        int count = (int) (strength * (3 + (w + d) / 3));
        for (int i = 0; i < count; i++) {
            double along = random.nextDouble() * 2 * (w + d), x, z, ox = 0, oz = 0;
            if (along < w) { x = x0 + along; z = z0; oz = -1; }
            else if (along < w + d) { x = x1; z = z0 + along - w; ox = 1; }
            else if (along < 2 * w + d) { x = x1 - (along - w - d); z = z1; oz = 1; }
            else { x = x0; z = z1 - (along - 2 * w - d); ox = -1; }
            double up = 0.5 + random.nextDouble() * 0.6 * strength, out = 0.05 + random.nextDouble() * 0.2 * strength;
            particles(Criticality.STEAM_JET_PARTICLE.get(), x, y, z, 0, (float) (ox * out), (float) up, (float) (oz * out), 1f);
        }
    }

    /**
     * The steam goes first, bursting the vessel: its lid is thrown straight up in one piece, with
     * everything standing on it, and a cloud of steam bursts out under it (ClientBlast). In a
     * meltdown the lid is still in the air when the core goes.
     */
    private void steamBurst() {
        tell(BlastPacket.STEAM);
        if (debrisCap == 0) return;
        // The lid and what stands on it, column by column up to the first gap
        List<BlockPos> lifted = new ArrayList<>();
        int layers = 6, cap = Math.min(400, 120 + (int) (radius * 8));
        for (int x = lidMin.getX(); x <= lidMax.getX(); x++)
            for (int z = lidMin.getZ(); z <= lidMax.getZ(); z++)
                for (int y = lidMin.getY(); y < lidMin.getY() + layers; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!loaded(pos)) break;
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) break;
                    if (canFling(pos, state)) lifted.add(pos);
                }
        if (lifted.size() > cap) {
            Collections.shuffle(lifted, new java.util.Random(seed));
            lifted = new ArrayList<>(lifted.subList(0, cap));
        }
        // The lid punches up through whatever weak roof is over it: that goes up ahead of it, or to pieces
        int lidTop = lidMin.getY() + layers, roofTop = Math.min(level.getMaxBuildHeight() - 1, lidTop + (meltdown ? 40 : 20));
        int roofCap = 300;
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int x = lidMin.getX(); x <= lidMax.getX(); x++)
            for (int z = lidMin.getZ(); z <= lidMax.getZ(); z++)
                for (int y = lidTop; y <= roofTop; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!loaded(pos)) break;
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || !state.getFluidState().isEmpty()) continue;
                    if (state.getDestroySpeed(level, pos) < 0 || state.getBlock().getExplosionResistance() > strength * 0.5f) break;
                    if (roofCap-- > 0 && canFling(pos, state)) lifted.add(pos);
                    else level.setBlock(pos, air, Block.UPDATE_ALL);
                }
        // One speed for the whole lid, so it goes up as a slab, high and fast enough to be seen clear
        // of the steam; a little more under one side tips it over
        double rise = (meltdown ? 1.6 : 0.9) + radius / 45f;
        double angle = random.nextDouble() * Math.PI * 2, half = Math.max(1, (lidMax.getX() - lidMin.getX()) / 2.0);
        double driftX = (random.nextDouble() - 0.5) * 0.08, driftZ = (random.nextDouble() - 0.5) * 0.08;
        lifted.sort((a, b) -> b.getY() - a.getY());
        for (BlockPos pos : lifted) {
            double across = ((pos.getX() + 0.5 - centre.x) * Math.cos(angle) + (pos.getZ() + 0.5 - centre.z) * Math.sin(angle)) / half;
            fling(pos, level.getBlockState(pos), new Vec3(driftX, rise * (1 + 0.12 * across), driftZ));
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
            // The lid already in the air flies on as it was going
            if (entity instanceof FallingBlockEntity) continue;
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
            BlockState corium = Criticality.SOLID_CORIUM.get().defaultBlockState();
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

    /**
     * Every cell of the crater's reach, packed, in order of distance from the core (squeezed below
     * it, where the ground pushes the blast up): carved in this order, the crater grows out from
     * the core like the blast, instead of sweeping through it.
     */
    private static int[] craterOrder(int reach) {
        int buckets = reach * 2 + 2;
        int[] start = new int[buckets + 1];
        for (int pass = 0; pass < 2; pass++) {
            int[] out = pass == 1 ? new int[start[buckets]] : null;
            int[] at = pass == 1 ? start.clone() : null;
            for (int x = -reach; x <= reach; x++)
                for (int y = -reach; y <= reach; y++)
                    for (int z = -reach; z <= reach; z++) {
                        float down = y < 0 ? y / DOWNWARD : y;
                        float distance = Mth.sqrt(x * x + down * down + z * z);
                        if (distance > reach) continue;
                        int bucket = (int) (distance * 2);
                        if (pass == 0) start[bucket + 1]++;
                        else out[at[bucket]++] = (x + 512) << 20 | (y + 512) << 10 | (z + 512);
                    }
            if (pass == 0) for (int i = 0; i < buckets; i++) start[i + 1] += start[i];
            else return out;
        }
        throw new IllegalStateException();
    }

    /** Carves the next few thousand cells of the crater, outward from the core. */
    private void carve() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        if (order == null) {
            order = ordering == null ? craterOrder(reach) : ordering.join();
            ordering = null;
        }
        long started = System.nanoTime();
        int end = Math.min(order.length, next + CELLS_PER_TICK);
        while (next < end && (next % 16 != 0 || System.nanoTime() - started < TICK_BUDGET)) {
            // Counted before it is broken: should a block crash the game, it is not tried again on every load
            int cell = order[next++];
            int dx = (cell >> 20) - 512, dy = (cell >> 10 & 1023) - 512, dz = (cell & 1023) - 512;
            float down = dy < 0 ? dy / DOWNWARD : dy;
            float distance = Mth.sqrt(dx * dx + down * down + dz * dz);
            pos.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
            float edge = radius * (0.8f + 0.4f * noise(pos.getX() * 0.22f, pos.getY() * 0.22f, pos.getZ() * 0.22f));
            float s = 1f - distance / edge;
            if (s > 0f && loaded(pos)) carveOne(pos, s, air, dx, dy, dz);
        }
        if (next >= order.length) {
            carved = true;
            order = null;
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
        long started = System.nanoTime();
        while (budget-- > 0 && (budget % 16 != 0 || System.nanoTime() - started < TICK_BUDGET)) {
            // Layer by layer from the lid up, so the hole is torn upward. Moved on before breaking, as in carve
            int ux = this.ux, uy = this.uy, uz = this.uz;
            if (++this.uz > chimneyRadius) {
                this.uz = -chimneyRadius;
                if (++this.ux > chimneyRadius) {
                    this.ux = -chimneyRadius;
                    if (++this.uy > chimneyHeight) opened = true;
                }
            }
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
            if (opened) return;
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
        for (int n = 0; n < RAYS_PER_TICK && this.rays < WAVE_RAYS; n++) {
            int rays = this.rays++;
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
        BlockState corium = Criticality.CORIUM_BLOCK.get().defaultBlockState();
        int floor = Math.max(level.getMinBuildHeight(), origin.getY() - Mth.ceil(radius * DOWNWARD * 1.3f) - 2);
        for (BlockPos start : spots.subList(0, Math.min(48, spots.size()))) {
            BlockPos.MutableBlockPos pos = start.mutable();
            if (!loaded(pos)) continue;
            while (pos.getY() > floor && level.getBlockState(pos.below()).canBeReplaced()
                    && !(level.getBlockState(pos.below()).getBlock() instanceof CoriumBlock)) pos.move(Direction.DOWN);
            if (level.getBlockState(pos).canBeReplaced()) level.setBlock(pos, corium, Block.UPDATE_ALL);
        }
    }

    private static final int FALLOUT_CHUNKS_PER_TICK = 8;
    private static final float FALLOUT_MELTDOWN = 400f, FALLOUT_RUPTURE = 15f;

    /**
     * What went up comes down: thickest at the crater, and drawn out in a plume the way the wind
     * blew. Laid once the ground has its final shape, a few chunks a tick, on whatever faces the sky.
     */
    private void fallout() {
        float range = Math.min(128f, radius * 4f);
        // As far as the plume reaches before it is too thin to count: downwind that is well past the range
        int across = Mth.ceil(range * 2.7f / 16f) * 2 + 1;
        double wind = (seed & 0xFFFF) / 65536.0 * Math.PI * 2, wx = Math.cos(wind), wz = Math.sin(wind);
        if (dust == null) {
            ChunkPos at = new ChunkPos(origin);
            dust = ChunkPos.rangeClosed(at, across / 2).sorted(java.util.Comparator.comparingInt((ChunkPos c) -> (c.x - at.x) * (c.x - at.x) + (c.z - at.z) * (c.z - at.z))
                    .thenComparingLong(ChunkPos::toLong)).toList();
        }
        for (int n = 0; n < FALLOUT_CHUNKS_PER_TICK && dusted < dust.size(); n++, dusted++) {
            int cx = dust.get(dusted).x, cz = dust.get(dusted).z;
            if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
            for (int x = cx << 4; x < (cx << 4) + 16; x++)
                for (int z = cz << 4; z < (cz << 4) + 16; z++) {
                    double dx = x + 0.5 - centre.x, dz = z + 0.5 - centre.z;
                    double along = dx * wx + dz * wz, aside = dx * wz - dz * wx;
                    double far = Math.hypot(along > 0 ? along * 0.5 : along * 1.5, aside);
                    float amount = (float) ((meltdown ? FALLOUT_MELTDOWN : FALLOUT_RUPTURE) * Math.exp(-5 * far / range))
                            * (0.4f + 1.2f * noise(x * 0.15f, 0f, z * 0.15f));
                    if (amount < 0.5f) continue;
                    BlockPos top = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z)).below();
                    if (top.getY() >= level.getMinBuildHeight()) Contamination.add(level, top, amount, Contamination.MAX);
                }
        }
    }

    /**
     * The wreck burns: now and then a fire catches on a floor somewhere round it, inside the hall
     * as well as out. Found by looking down from above the blast, not from the sky, so a roof
     * doesn't keep it all on top.
     */
    private void spreadFire(float left, float reach, boolean catching) {
        fires.removeIf(pos -> loaded(pos) && !(level.getBlockState(pos).getBlock() instanceof BaseFireBlock));
        // Catching: a ring of new fires moving out; after: the wreck keeps burning, fewer as the time runs
        // out. They are put out a few together every five seconds, not one by one all the time: each is a
        // change of light, and mods that draw the far terrain rebuild it after every one
        int target = (int) ((40 + radius * 6f) * Mth.sqrt(left));
        if (!catching && age % 100 < 3 && fires.size() > target) {
            Collections.shuffle(fires, new java.util.Random(random.nextLong()));
            for (int n = Math.max(fires.size() - target, 0) / 4 + 1; n > 0 && !fires.isEmpty(); n--) {
                BlockPos out = fires.removeLast();
                if (loaded(out)) level.removeBlock(out, false);
                else fires.addFirst(out);
            }
        }
        int tries = catching ? (int) (15 + radius * 1.5f) : age % 100 < 3 ? Mth.clamp(target - fires.size(), 0, 40) : 0;
        for (int i = 0; i < tries; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            // Spread over the wreck and the roofs round the hole, thickest near the core
            double far = 0.15 + 1.85 * random.nextDouble() * random.nextDouble();
            double distance = radius * (catching ? 0.1 + reach * far : far);
            int x = Mth.floor(centre.x + Math.cos(angle) * distance), z = Mth.floor(centre.z + Math.sin(angle) * distance);
            // Looking down from a random height: from high up it lands on a roof, from lower on a floor inside
            int from = origin.getY() + Mth.ceil(radius * (0.4f + 1.6f * random.nextFloat()));
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, from, z);
            if (!loaded(pos)) continue;
            int bottom = origin.getY() - Mth.ceil(radius);
            // Down through the air to the first floor
            while (pos.getY() > bottom && !level.getBlockState(pos).isAir()) pos.move(Direction.DOWN);
            while (pos.getY() > bottom && level.getBlockState(pos.below()).isAir()) pos.move(Direction.DOWN);
            if (pos.getY() <= bottom || !level.getBlockState(pos).isAir()) continue;
            if (!BaseFireBlock.canBePlacedAt(level, pos, Direction.UP)) continue;
            level.setBlock(pos, BaseFireBlock.getState(level, pos), Block.UPDATE_ALL);
            // On wood it burns and spreads as any fire. On concrete it would go out in seconds and be lit
            // again all the time; there it has its tick taken away, and burns until it is put out above
            if (!feeds(pos)) level.getBlockTicks().clearArea(new BoundingBox(pos));
            fires.add(pos.immutable());
        }
        // The fires send up flames, and the ones under open sky a column of dark smoke
        float flames = Math.min(0.33f, 60f / Math.max(1, fires.size()));
        for (BlockPos fire : fires) {
            if (random.nextFloat() < flames)
                particles(ParticleTypes.FLAME, fire.getX() + 0.5, fire.getY() + 0.4, fire.getZ() + 0.5, 1, 0.3f, 0.3f, 0.3f, 0.02f);
            int roll = random.nextInt(24);
            if (roll == 0 && loaded(fire) && level.getHeight(Heightmap.Types.MOTION_BLOCKING, fire.getX(), fire.getZ()) <= fire.getY() + 1)
                smokeAt(fire.getX() + random.nextDouble(), fire.getY() + 0.8, fire.getZ() + random.nextDouble(), 1f);
            else if (roll == 1)
                particles(ParticleTypes.LAVA, fire.getX() + 0.5, fire.getY() + 0.3, fire.getZ() + 0.5, 1, 0.2f, 0.1f, 0.2f, 0f);
        }
    }

    /** Whether a fire here has something to burn. */
    private boolean feeds(BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos side = pos.relative(d);
            if (loaded(side) && level.getBlockState(side).isFlammable(level, side, d.getOpposite())) return true;
        }
        return false;
    }

    /** The column of smoke over the wreck, thinning out as it goes. */
    private void smoke(float left) {
        // Thick at first, then a steady plume that thins out
        // The fire's smoke going straight up into the sky: thick for the first minutes, then thinning
        int count = age < blastDelay + 2400 ? (int) (6 + radius / 2) : Math.max(2, (int) (left * (4 + radius / 4)));
        for (int i = 0; i < Math.max(1, count / 5); i++)
            smokeAt(centre.x + random.nextGaussian() * chimneyRadius / 3, centre.y + 1 + random.nextDouble(),
                    centre.z + random.nextGaussian() * chimneyRadius / 3, 1.5f + radius / 40f);
        // Steam boiling off the wreck, white over the dark smoke, for the first half minute
        if (age < blastDelay + 600)
            particles(ParticleTypes.CLOUD, centre.x, lidMax.getY() + 1, centre.z, (int) ((2 + radius / 4) * (1 - (age - blastDelay) / 700f)),
                    chimneyRadius / 3f, 1f, chimneyRadius / 3f, 0.12f);
        if (age < blastDelay + 60)
            particles(ParticleTypes.LARGE_SMOKE, centre.x, centre.y + radius / 2f, centre.z, count * 3, radius / 2f, radius / 3f, radius / 2f, 0.05f);
    }

    private void smokeAt(double x, double y, double z, float size) {
        particles(Criticality.WRECK_SMOKE_PARTICLE.get(), x, y, z, 0, size, 0, 0, 1f);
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
