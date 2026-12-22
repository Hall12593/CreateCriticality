package dev.hall127.criticality;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.*;

public class RadiationManager extends SavedData {
    private static final String DATA_ID = Criticality.MODID + "_radiation";
    private static final int EMIT_INTERVAL = 10;
    /** How much of what a core at full power gives off is neutrons. */
    private static final float NEUTRON_SHARE = 0.6f;
    private static final float MELTDOWN_TEMP = 1000f;
    // Water cools: a submerged rod sheds heat about 3x faster than one in air.
    private static final float COOLING_IN_AIR = 0.999f;
    private static final float COOLING_IN_WATER = 0.997f;
    /**
     * °C a tick that decay heat adds to a loose rod at full decay heat. In air it settles past
     * melting (about 1600°C), in water near 550°C: fresh spent fuel belongs in a Spent Fuel Rack.
     */
    private static final float DECAY_HEATING = 1.6f;
    private final List<BlockPos> melted = new ArrayList<>();

    private final Map<UUID, RadiationParticle> particles = new LinkedHashMap<>();
    private final Set<BlockPos> rods = new HashSet<>();
    private final Map<BlockPos, Float> rodHeat = new HashMap<>();
    // Biome ambient temperature per node; not saved, recomputed on demand
    private final Map<BlockPos, Float> ambientHeat = new HashMap<>();
    /** Where corium lies, so its radiation can be found without scanning the world, and since when each piece has its age. */
    private final Map<BlockPos, Long> corium = new HashMap<>();
    /** For corium saved before ages were kept: it counts from when it is first seen again. */
    private static final long UNKNOWN = Long.MIN_VALUE;
    /** Where control rods are while a contraption carries them, refreshed each tick. */
    private final Set<BlockPos> movingBoron = new HashSet<>();
    /** Rods whose heat a reactor controller works out, until the given game time. */
    private record Claim(long until, BlockPos controller) {}
    private final Map<BlockPos, Claim> managed = new HashMap<>();
    /** Share of full power each managed rod's core is making. Not saved: its reactor sends it again. */
    private final Map<BlockPos, Float> fission = new HashMap<>();
    private long now;
    private final RandomSource rng = RandomSource.create();
    private final List<RadiationParticle> pendingBroadcast = new ArrayList<>();

    public static RadiationManager get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(RadiationManager::new, RadiationManager::load),
            DATA_ID
        );
    }

    public void registerRod(BlockPos pos, ServerLevel level) {
        registerRod(pos, getAmbientHeat(level, pos));
    }

    private void registerRod(BlockPos pos, float startHeat) {
        rods.add(pos.immutable());
        rodHeat.put(pos.immutable(), startHeat);
        setDirty();
    }

    /**
     * Registers a rod that arrived here by being moved.
     * Its heat is carried over approximately from the heat_level block state.
     */
    public void registerMovedRod(ServerLevel level, BlockPos pos, int heatLevel) {
        if (rods.contains(pos)) return;
        float ambient = getAmbientHeat(level, pos);
        // heat_level 0 covers everything below ~67°C, so ambient is the best estimate there.
        // Capped below meltdown: a rod must never arrive somewhere already melting, or a rod
        // thrown clear by one meltdown lands and detonates again, forever.
        float carried = heatLevel == 0 ? ambient
                : Math.min(MELTDOWN_TEMP * 0.9f, Math.max(ambient, heatLevel / 15f * MELTDOWN_TEMP));
        registerRod(pos, carried);
    }

    public void removeRod(BlockPos pos, ServerLevel level) {
        rods.remove(pos);
        rodHeat.remove(pos);
        ambientHeat.remove(pos);
        setDirty();
    }

    /**
     * Ambient temperature in °C from the biome. Vanilla freezes water below a biome temperature
     * of 0.15, so that maps to 0°C; plains (0.8) maps to 20°C and deserts (2.0) to ~57°C.
     */
    private float getAmbientHeat(ServerLevel level, BlockPos pos) {
        return ambientHeat.computeIfAbsent(pos.immutable(),
                p -> (level.getBiome(p).value().getBaseTemperature() - 0.15f) * (20f / 0.65f));
    }

    /**
     * A reactor sets this rod's temperature; the free-standing rules leave it alone meanwhile.
     * The claim lasts while the controller keeps renewing it, and for as long as the controller
     * is unloaded: a vessel across two chunks must not have its fuel fall back to the
     * free-standing rules because only the controller's chunk was unloaded.
     */
    public void manage(BlockPos pos, float heat, float power, long until, BlockPos controller) {
        BlockPos key = pos.immutable();
        if (power > 0.001f) fission.put(key, power);
        else fission.remove(key);
        managed.put(key, new Claim(until, controller.immutable()));
        setDirty();
        if (!rods.contains(key)) registerRod(key, heat);
        rodHeat.put(key, heat);
    }

    private boolean isManaged(BlockPos pos) {
        return managed.containsKey(pos);
    }

    public List<RadiationParticle> drainPendingBroadcast() {
        if (pendingBroadcast.isEmpty()) return List.of();
        List<RadiationParticle> out = new ArrayList<>(pendingBroadcast);
        pendingBroadcast.clear();
        return out;
    }

    public void addCorium(BlockPos pos) {
        // Anew when corium lands where some lay before: the old entry may not have been dropped yet
        corium.put(pos.immutable(), UNKNOWN);
        setDirty();
    }

    /** Weakens solid corium by the half-lives gone by; returns its state now. */
    BlockState ageCorium(ServerLevel level, BlockPos pos, BlockState state) {
        long time = level.getGameTime(), halfLife = SolidCoriumBlock.halfLife();
        long since = corium.getOrDefault(pos, UNKNOWN);
        if (since == UNKNOWN || since > time) {
            corium.put(pos.immutable(), time);
            setDirty();
            return state;
        }
        int age = state.getValue(SolidCoriumBlock.AGE);
        long halvings = (time - since) / halfLife;
        if (halvings <= 0 || age >= SolidCoriumBlock.OLDEST) return state;
        corium.put(pos.immutable(), since + halvings * halfLife);
        setDirty();
        BlockState older = state.setValue(SolidCoriumBlock.AGE, (int) Math.min(SolidCoriumBlock.OLDEST, age + halvings));
        level.setBlock(pos, older, Block.UPDATE_CLIENTS);
        return older;
    }

    /** Corium within range of a point; entries that are gone are dropped on the way. */
    public List<BlockPos> coriumNear(ServerLevel level, Vec3 point, double range) {
        List<BlockPos> near = new ArrayList<>();
        List<BlockPos> solid = new ArrayList<>();
        for (Iterator<BlockPos> it = corium.keySet().iterator(); it.hasNext(); ) {
            BlockPos pos = it.next();
            if (pos.distToCenterSqr(point) > range * range || !level.isLoaded(pos)) continue;
            Block block = level.getBlockState(pos).getBlock();
            if (block instanceof SolidCoriumBlock) solid.add(pos);
            if (block instanceof CoriumBlock || block instanceof SolidCoriumBlock) near.add(pos);
            else { it.remove(); setDirty(); }
        }
        for (BlockPos pos : solid) ageCorium(level, pos, level.getBlockState(pos));
        return near;
    }

    /** A sudden release of radiation. */
    public void burst(BlockPos pos, int count) {
        for (int i = 0; i < count; i++) emitFromRod(pos);
    }

    public Collection<RadiationParticle> getParticles() {
        return Collections.unmodifiableCollection(particles.values());
    }

    public void tick(ServerLevel level) {
        now = level.getGameTime();
        // A claim ends only once its controller is running yet no longer renewing it (vessel
        // breached, controller gone); the grace covers the first updates after loading
        if (managed.values().removeIf(claim -> claim.until() + 100 < now
                && level.isLoaded(claim.controller()) && level.shouldTickBlocksAt(claim.controller())))
            setDirty();
        fission.keySet().retainAll(managed.keySet());
        // Validate registered nodes still exist (handles pistons, explosions, /fill, etc.)
        List<BlockPos> gone = new ArrayList<>();
        for (BlockPos pos : rods) {
            if (level.isLoaded(pos) && !isHeatNode(level.getBlockState(pos).getBlock()))
                gone.add(pos);
        }
        for (BlockPos pos : gone) removeRod(pos, level);

        // Auto-discover heat nodes adjacent to the known network that weren't registered
        // (catches blocks placed by /fill, commands, pistons, or FallingBlockEntity landing)
        List<BlockPos> toRegister = new ArrayList<>();
        // Twice a second, and not in the tick the reactors work out their cores
        if (now % 10 == 5) for (BlockPos pos : rods) {
            for (Direction dir : Direction.values()) {
                BlockPos neighbor = pos.relative(dir);
                if (rods.contains(neighbor)) continue;
                if (!level.isLoaded(neighbor)) continue;
                if (isHeatNode(level.getBlockState(neighbor).getBlock()))
                    toRegister.add(neighbor.immutable());
            }
        }
        for (BlockPos pos : toRegister) registerRod(pos, level);

        // Heat outside a reactor only fades toward ambient. Loose uranium is radioactive but
        // cannot sustain a chain reaction: only a reactor (water beside the fuel, rods, the right
        // layout) heats fuel, and only a reactor melts it down.
        for (Map.Entry<BlockPos, Float> entry : rodHeat.entrySet()) {
            // Reading a block in an unloaded chunk would load it; those nodes stay frozen
            if (!level.isLoaded(entry.getKey())) continue;
            if (isManaged(entry.getKey())) continue;
            float heat = entry.getValue();
            float ambient = getAmbientHeat(level, entry.getKey());
            float cooling = isWaterlogged(level.getBlockState(entry.getKey()))
                    ? COOLING_IN_WATER : COOLING_IN_AIR;
            // Spent fuel keeps heating itself with the decay of what fission left in it
            float decay = level.getBlockEntity(entry.getKey()) instanceof FuelRodBlockEntity fuel ? fuel.decayNow() : 0f;
            entry.setValue(ambient + (heat - ambient) * cooling + DECAY_HEATING * decay);
            if (entry.getValue() >= MELTDOWN_TEMP) melted.add(entry.getKey());
        }
        // Spent fuel left in the open, too hot to hold together: it slumps into corium where it
        // stands. Fresh fuel never gets here; only fission or decay heat does this.
        for (BlockPos pos : melted) {
            removeRod(pos, level);
            level.setBlock(pos, Criticality.CORIUM_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH, net.minecraft.sounds.SoundSource.BLOCKS, 2f, 0.6f);
        }
        melted.clear();

        // Vertical conduction between stacked uranium rods
        for (BlockPos pos : new ArrayList<>(rods)) {
            BlockPos above = pos.above();
            if (!rods.contains(above) || !level.isLoaded(pos) || isManaged(pos) || isManaged(above)) continue;
            float heatHere  = rodHeat.getOrDefault(pos, 0f);
            float heatAbove = rodHeat.getOrDefault(above, 0f);
            float transfer  = (heatHere - heatAbove) * 0.20f;
            if (Math.abs(transfer) < 0.01f) continue;
            rodHeat.put(pos, heatHere - transfer);
            rodHeat.put(above.immutable(), heatAbove + transfer);
        }

        // Sync heat_level block state to clients (drives light + tint)
        for (Map.Entry<BlockPos, Float> entry : rodHeat.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!level.isLoaded(pos)) continue;
            float heat = entry.getValue();
            BlockState current = level.getBlockState(pos);
            if (current.getBlock() instanceof UraniumFuelRod) {
                int newLevel = Math.max(0, Math.min(15, (int)(heat / MELTDOWN_TEMP * 15)));
                if (current.getValue(UraniumFuelRod.HEAT_LEVEL) != newLevel)
                    level.setBlock(pos, current.setValue(UraniumFuelRod.HEAT_LEVEL, newLevel), 2);
            }
        }

        // Emit particles — rate scales with heat to simulate criticality
        for (BlockPos rod : new ArrayList<>(rods)) {
            if (!level.isLoaded(rod)) continue;
            if (!(level.getBlockState(rod).getBlock() instanceof UraniumFuelRod)) continue;
            float heatFrac = Math.max(0f, Math.min(1f, rodHeat.getOrDefault(rod, 0f) / MELTDOWN_TEMP));
            // Fission products: burnt fuel is far more radioactive than fresh, even cold
            if (level.getBlockEntity(rod) instanceof FuelRodBlockEntity fuel)
                heatFrac = Math.max(heatFrac, Math.min(0.9f, 0.3f * Math.min(1f, fuel.burnup) + 0.6f * fuel.decayNow()));
            // interval shrinks from 10 (cold) down to 1 (at meltdown temp) — 10× more particles
            int interval = Math.max(1, (int)(EMIT_INTERVAL * (1f - heatFrac * 0.9f)));
            if (rng.nextInt(interval) != 0 || !anyoneNear(level, rod)) continue;
            emitFromRod(rod);
            // Near criticality: burst a second particle
            if (heatFrac > 0.8f && rng.nextFloat() < (heatFrac - 0.8f) * 5f)
                emitFromRod(rod);

        }

        // Fuel lying about sheds a little of itself on the ground round it, burnt fuel far more. Water keeps it in
        if (now % 100 == 0) for (BlockPos rod : rods) {
            if (isManaged(rod) || !level.isLoaded(rod) || isWaterlogged(level.getBlockState(rod))) continue;
            boolean burnt = level.getBlockEntity(rod) instanceof FuelRodBlockEntity fuel && fuel.burnup > 0.05f;
            Contamination.settleNear(level, rod, 2, burnt ? 0.5f : 0.1f, burnt ? 120f : 25f);
        }

        // Looked up once per tick rather than once per particle.
        // Creative and spectator players are immune; particles pass straight through them.
        List<ServerPlayer> targets = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isCreative() && !player.isSpectator()) targets.add(player);
        }
        findMovingBoron(level);
        particles.values().removeIf(p -> {
            if (--p.ticksLeft <= 0) return true;
            step(p, level, targets);
            return false;
        });

        // Heat changes every tick; without this it would not be written on the next save
        if (!rods.isEmpty()) setDirty();
    }

    /** How far a particle can get from its rod in its whole life, at most. */
    private static final double TRAVEL = 80;

    /**
     * Whether a particle from here could matter to anybody: be seen, or reach them. A plant kept running
     * with no one at it need not work any out.
     */
    private static boolean anyoneNear(ServerLevel level, BlockPos rod) {
        double reach = Math.max(Config.PARTICLE_SYNC_RADIUS.get(), RadiationDose.RANGE + TRAVEL);
        for (ServerPlayer player : level.players()) if (rod.distToCenterSqr(player.position()) < reach * reach) return true;
        return false;
    }

    private void findMovingBoron(ServerLevel level) {
        movingBoron.clear();
        if (particles.isEmpty()) return;
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof AbstractContraptionEntity moving) || moving.getContraption() == null) continue;
            moving.getContraption().getBlocks().forEach((local, info) -> {
                if (info.state().getBlock() instanceof BoronControlRod)
                    movingBoron.add(BlockPos.containing(moving.toGlobalVector(Vec3.atCenterOf(local), 1f)));
            });
        }
    }

    static boolean isWaterlogged(BlockState state) {
        return state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED);
    }

    private static boolean isHeatNode(Block b) {
        return b instanceof UraniumFuelRod;
    }

    public void emitFromOre(BlockPos pos) {
        if (particles.size() >= Config.MAX_PARTICLES.get()) return;
        double theta = rng.nextDouble() * Math.PI * 2;
        double phi   = Math.acos(2.0 * rng.nextDouble() - 1.0);
        double speed = 0.05 + rng.nextDouble() * 0.12;
        double vx    = speed * Math.sin(phi) * Math.cos(theta);
        double vy    = speed * Math.cos(phi);
        double vz    = speed * Math.sin(phi) * Math.sin(theta);

        RadiationType type = rng.nextFloat() < RadiationDose.BETA_SHARE ? RadiationType.BETA : RadiationType.GAMMA;
        float shade = 0.6f + rng.nextFloat() * 0.25f;

        RadiationParticle p = new RadiationParticle(
            type, UUID.randomUUID(), Vec3.atCenterOf(pos),
            new Vec3(vx, vy, vz),
            type.r * shade, type.g * shade, type.b * shade,
            0.15f + rng.nextFloat() * 0.1f, 30 + rng.nextInt(40), pos
        );
        particles.put(p.id, p);
        pendingBroadcast.add(p);
    }

    void emitFromRod(BlockPos pos) {
        if (particles.size() >= Config.MAX_PARTICLES.get()) return;
        double theta = rng.nextDouble() * Math.PI * 2;
        double phi   = Math.acos(2.0 * rng.nextDouble() - 1.0);
        double speed = 0.1 + rng.nextDouble() * 0.3;
        double vx    = speed * Math.sin(phi) * Math.cos(theta);
        double vy    = speed * Math.cos(phi);
        double vz    = speed * Math.sin(phi) * Math.sin(theta);

        // A core making power throws out neutrons, the more the harder it runs
        RadiationType type = rng.nextFloat() < NEUTRON_SHARE * Math.sqrt(Math.min(1f, fission.getOrDefault(pos, 0f))) ? RadiationType.NEUTRON
                : rng.nextFloat() < RadiationDose.BETA_SHARE ? RadiationType.BETA : RadiationType.GAMMA;
        float shade = 0.75f + rng.nextFloat() * 0.25f;
        float energy = 1.0f;
        int lifetime = type.lifetime(rng);

        RadiationParticle p = new RadiationParticle(
            type, UUID.randomUUID(), Vec3.atCenterOf(pos),
            new Vec3(vx, vy, vz), type.r * shade, type.g * shade, type.b * shade, energy, lifetime, pos
        );
        particles.put(p.id, p);
        pendingBroadcast.add(p);
    }

    private void step(RadiationParticle p, ServerLevel level, List<ServerPlayer> targets) {
        Vec3 next = p.pos.add(p.vel);
        BlockPos at = BlockPos.containing(next);
        if (!level.isLoaded(at)) return;

        if (BlockPos.containing(p.pos).equals(p.source)) { p.pos = next; return; }

        // A player's body stops the particle; the dose itself is measured in RadiationDose
        if (!targets.isEmpty()) {
            AABB particleHitbox = new AABB(next.x - 0.4, next.y - 0.4, next.z - 0.4,
                                           next.x + 0.4, next.y + 0.4, next.z + 0.4);
            for (ServerPlayer player : targets) {
                if (!player.getBoundingBox().intersects(particleHitbox)) continue;
                p.ticksLeft = 0; // absorbed by the player's body
                return;
            }
        }

        BlockState state = level.getBlockState(at);
        if (state.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && rng.nextFloat() < p.type.inWater()) {
            p.ticksLeft = 0;
            return;
        }

        if (!isPointInSolid(level, at, state, next)) { p.pos = next; return; }

        BlockState hitState = movingBoron.contains(at) ? Criticality.BORON_CONTROL_ROD.get().defaultBlockState() : state;
        if (rng.nextFloat() < p.type.absorption(hitState)) {
            p.ticksLeft = 0;
            return;
        }

        double vx = p.vel.x, vy = p.vel.y, vz = p.vel.z;
        if (isPointInSolid(level, new Vec3(p.pos.x + p.vel.x, p.pos.y,            p.pos.z           ))) vx = -vx;
        if (isPointInSolid(level, new Vec3(p.pos.x,            p.pos.y + p.vel.y, p.pos.z           ))) vy = -vy;
        if (isPointInSolid(level, new Vec3(p.pos.x,            p.pos.y,            p.pos.z + p.vel.z))) vz = -vz;
        if (vx == p.vel.x && vy == p.vel.y && vz == p.vel.z) { vx = -vx; vy = -vy; vz = -vz; }
        p.vel = new Vec3(vx, vy, vz);
    }

    private static boolean isPointInSolid(ServerLevel level, Vec3 point) {
        BlockPos pos = BlockPos.containing(point);
        return !level.isLoaded(pos) || isPointInSolid(level, pos, level.getBlockState(pos), point);
    }

    private static boolean isPointInSolid(ServerLevel level, BlockPos pos, BlockState state, Vec3 point) {
        if (state.isAir()) return false;
        // Most of what a particle meets fills its whole block
        if (state.isCollisionShapeFullBlock(level, pos)) return true;
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) return false;
        double lx = point.x - pos.getX();
        double ly = point.y - pos.getY();
        double lz = point.z - pos.getZ();
        for (AABB aabb : shape.toAabbs()) {
            if (lx >= aabb.minX && lx <= aabb.maxX &&
                ly >= aabb.minY && ly <= aabb.maxY &&
                lz >= aabb.minZ && lz <= aabb.maxZ) return true;
        }
        return false;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLongArray("corium", corium.keySet().stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray("coriumSince", corium.values().stream().mapToLong(Long::longValue).toArray());
        long[] claims = new long[managed.size() * 3];
        int c = 0;
        for (Map.Entry<BlockPos, Claim> e : managed.entrySet()) {
            claims[c++] = e.getKey().asLong();
            claims[c++] = e.getValue().controller().asLong();
            claims[c++] = e.getValue().until();
        }
        tag.putLongArray("managed", claims);
        tag.putLongArray("rods", rods.stream().mapToLong(BlockPos::asLong).toArray());
        CompoundTag heatTag = new CompoundTag();
        rodHeat.forEach((pos, heat) -> heatTag.putFloat(String.valueOf(pos.asLong()), heat));
        tag.put("rodHeat", heatTag);
        return tag;
    }

    public static RadiationManager load(CompoundTag tag, HolderLookup.Provider registries) {
        // Particles live a few seconds, so they are deliberately not saved
        RadiationManager m = new RadiationManager();
        long[] lies = tag.getLongArray("corium"), since = tag.getLongArray("coriumSince");
        for (int c = 0; c < lies.length; c++) m.corium.put(BlockPos.of(lies[c]), c < since.length ? since[c] : UNKNOWN);
        long[] claims = tag.getLongArray("managed");
        for (int c = 0; c + 2 < claims.length; c += 3)
            m.managed.put(BlockPos.of(claims[c]), new Claim(claims[c + 2], BlockPos.of(claims[c + 1])));
        for (long l : tag.getLongArray("rods")) m.rods.add(BlockPos.of(l));
        CompoundTag heatTag = tag.getCompound("rodHeat");
        for (String key : heatTag.getAllKeys()) {
            m.rodHeat.put(BlockPos.of(Long.parseLong(key)), heatTag.getFloat(key));
        }
        return m;
    }
}
