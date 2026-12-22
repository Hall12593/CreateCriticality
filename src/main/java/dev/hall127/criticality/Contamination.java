package dev.hall127.criticality;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.stream.LongStream;

/**
 * Radioactive dust lying on the ground, kept by each chunk: how much each dirty block gives off, in
 * mSv/h. It fades with the half-life in the config, and rain and wind take a little more of it each
 * day, so faint traces are gone in about one. Plants on badly contaminated ground die slowly.
 */
final class Contamination {
    /** The most a block can carry. */
    static final float MAX = 500f;
    /** Weathering, in mSv/h per Minecraft day, on top of the decay. */
    private static final float WEATHERING = 0.5f;
    /** Plants die on ground that gives off more than this. */
    static final float DEADLY_TO_PLANTS = 20f;
    /** Ticks a plant lasts at that rate, on average; the more there is, the sooner. */
    private static final float WILTING = 48000f, WILTING_FASTEST = 4000f;
    private static final int REACH = 4;
    private static final int DAY = 24000;
    /** Tree height searched for leaves over dirty ground. */
    private static final int CANOPY = 24;

    static final Codec<Contamination> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG_STREAM.fieldOf("blocks").forGetter(c -> LongStream.of(c.amounts.keySet().toLongArray())),
            Codec.FLOAT.listOf().fieldOf("amounts").forGetter(c -> {
                java.util.ArrayList<Float> list = new java.util.ArrayList<>();
                for (long key : c.amounts.keySet().toLongArray()) list.add(c.amounts.get(key));
                return list;
            }),
            Codec.LONG.fieldOf("faded").forGetter(c -> c.faded),
            Codec.LONG.fieldOf("wilted").forGetter(c -> c.wilted)
    ).apply(i, Contamination::new));

    private final Long2FloatOpenHashMap amounts = new Long2FloatOpenHashMap();
    /** Game times up to which the dust has faded, and plants have been let die. */
    private long faded, wilted;

    Contamination() {
        faded = wilted = -1;
    }

    private Contamination(LongStream blocks, List<Float> amounts, long faded, long wilted) {
        long[] at = blocks.toArray();
        for (int i = 0; i < at.length && i < amounts.size(); i++) this.amounts.put(at[i], (float) amounts.get(i));
        this.faded = faded;
        this.wilted = wilted;
    }

    static boolean enabled() {
        return Config.CONTAMINATION_HALF_LIFE.get() > 0;
    }

    /** The chunk's dust as of now, or null if it is clean or not loaded. */
    private static Contamination of(ServerLevel level, int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null || !chunk.hasData(Criticality.CONTAMINATION)) return null;
        Contamination dust = chunk.getData(Criticality.CONTAMINATION);
        if (dust.fade(level.getGameTime())) chunk.setUnsaved(true);
        if (!dust.amounts.isEmpty()) return dust;
        chunk.removeData(Criticality.CONTAMINATION);
        return null;
    }

    private boolean fade(long now) {
        long ticks = now - faded;
        if (ticks < 200 && ticks >= 0) return false;
        faded = now;
        if (ticks <= 0) return true;
        for (ObjectIterator<Long2FloatMap.Entry> it = amounts.long2FloatEntrySet().iterator(); it.hasNext(); ) {
            Long2FloatMap.Entry e = it.next();
            float left = faded(e.getFloatValue(), ticks);
            if (left <= 0.01f) it.remove();
            else e.setValue(left);
        }
        return true;
    }

    /** What is left of an amount after some ticks. */
    static float faded(float amount, long ticks) {
        double halfLife = Config.CONTAMINATION_HALF_LIFE.get();
        if (halfLife <= 0) return 0f;
        double days = ticks / (double) DAY, rate = Math.log(2) / halfLife, steady = WEATHERING / rate;
        return (float) Math.max(0, (amount + steady) * Math.exp(-rate * days) - steady);
    }

    /** Lets dust settle on a block, up to a limit: a weak source never makes the ground worse than itself. */
    static void add(ServerLevel level, BlockPos pos, float amount, float limit) {
        if (!enabled() || amount <= 0f) return;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return;
        Contamination dust = of(level, pos.getX() >> 4, pos.getZ() >> 4);
        if (dust == null) {
            dust = chunk.getData(Criticality.CONTAMINATION);
            dust.faded = dust.wilted = level.getGameTime();
        }
        float held = dust.amounts.get(pos.asLong()), most = Math.min(MAX, limit);
        if (held >= most) return;
        dust.amounts.put(pos.asLong(), Math.min(most, held + amount));
        chunk.setUnsaved(true);
    }

    static float at(ServerLevel level, BlockPos pos) {
        Contamination dust = of(level, pos.getX() >> 4, pos.getZ() >> 4);
        return dust == null ? 0f : dust.amounts.get(pos.asLong());
    }

    /** Takes dust off a block; returns how much came off. */
    static float remove(ServerLevel level, BlockPos pos, float most) {
        Contamination dust = of(level, pos.getX() >> 4, pos.getZ() >> 4);
        if (dust == null) return 0f;
        float held = dust.amounts.get(pos.asLong()), taken = Math.min(held, most);
        if (taken <= 0f) return 0f;
        if (held - taken <= 0.01f) dust.amounts.remove(pos.asLong());
        else dust.amounts.put(pos.asLong(), held - taken);
        level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4).setUnsaved(true);
        return taken;
    }

    /** Lets dust settle on the ground at a random spot near a source. */
    static void settleNear(ServerLevel level, BlockPos source, int radius, float amount, float limit) {
        RandomSource random = level.random;
        BlockPos.MutableBlockPos pos = source.offset(random.nextInt(radius * 2 + 1) - radius, 1, random.nextInt(radius * 2 + 1) - radius).mutable();
        for (int i = 0; i < 6; i++, pos.move(Direction.DOWN)) {
            if (!level.isLoaded(pos)) return;
            if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) continue;
            if (!(level.getBlockState(pos).getBlock() instanceof UraniumFuelRod)) add(level, pos.immutable(), amount, limit);
            return;
        }
    }

    /** Beta and gamma from the ground around a player, in mSv/h, and what lies right under them. */
    static float[] measure(ServerPlayer player, Vec3 body) {
        ServerLevel level = player.serverLevel();
        BlockPos feet = player.blockPosition();
        float beta = 0, gamma = 0, under = 0;
        for (int cx = feet.getX() - REACH >> 4; cx <= feet.getX() + REACH >> 4; cx++)
            for (int cz = feet.getZ() - REACH >> 4; cz <= feet.getZ() + REACH >> 4; cz++) {
                Contamination dust = of(level, cx, cz);
                if (dust == null) continue;
                BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
                for (int x = Math.max(cx << 4, feet.getX() - REACH); x <= Math.min((cx << 4) + 15, feet.getX() + REACH); x++)
                    for (int z = Math.max(cz << 4, feet.getZ() - REACH); z <= Math.min((cz << 4) + 15, feet.getZ() + REACH); z++)
                        for (int y = feet.getY() - REACH; y <= feet.getY() + 2; y++) {
                            pos.set(x, y, z);
                            float amount = dust.amounts.get(pos.asLong());
                            if (amount <= 0f) continue;
                            if (level.getBlockState(pos).isAir()) {
                                // Dug up or blown away since
                                dust.amounts.remove(pos.asLong());
                                continue;
                            }
                            Vec3 top = new Vec3(x + 0.5, y + 1.05, z + 0.5);
                            RadiationDose.Through through = RadiationDose.shielding(level, top, body);
                            // Under something built on top of it, that shields as well
                            boolean buried = level.getBlockState(pos.above()).isCollisionShapeFullBlock(level, pos.above());
                            double near = amount / SPREAD / Math.max(1.0, top.distanceToSqr(body));
                            if (!buried) beta += (float) (near * RadiationDose.BETA_SHARE * through.beta());
                            gamma += (float) (near * (1f - RadiationDose.BETA_SHARE) * through.gamma() * (buried ? 0.5 : 1));
                            if (!buried && x == feet.getX() && z == feet.getZ() && y >= feet.getY() - 1) under = Math.max(under, amount);
                        }
            }
        return new float[]{beta, gamma, under};
    }

    /** A block is one patch of many around: evenly dirty ground gives a body about twice a block's figure. */
    private static final float SPREAD = 4f;

    /** Every other tick, one chunk near each player: what has died there since it was last looked at. */
    static void tick(ServerLevel level) {
        if (level.getGameTime() % 2 != 0 || !enabled() || !Config.CONTAMINATION_KILLS_PLANTS.get()) return;
        for (ServerPlayer player : level.players()) {
            int x = (player.getBlockX() >> 4) + level.random.nextInt(17) - 8, z = (player.getBlockZ() >> 4) + level.random.nextInt(17) - 8;
            Contamination dust = of(level, x, z);
            if (dust != null) dust.wilt(level, level.getGameTime());
        }
    }

    void wilt(ServerLevel level, long now) {
        long ticks = now - wilted;
        wilted = now;
        if (ticks <= 0) return;
        for (long key : amounts.keySet().toLongArray()) {
            float amount = amounts.get(key);
            if (amount < DEADLY_TO_PLANTS) continue;
            float lasts = Math.max(WILTING_FASTEST, WILTING * DEADLY_TO_PLANTS / amount);
            wiltColumn(level, BlockPos.of(key), 1f - (float) Math.exp(-ticks / lasts));
        }
    }

    /** Each plant on this ground, and each leaf over it, dies with the given chance. */
    static void wiltColumn(ServerLevel level, BlockPos ground, float chance) {
        BlockPos.MutableBlockPos pos = ground.mutable();
        for (int i = 0; i <= CANOPY; i++, pos.move(Direction.UP)) {
            if (level.random.nextFloat() >= chance || !level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos), dead = dead(level, pos, state);
            if (dead == null) continue;
            if (state.getBlock() instanceof DoublePlantBlock) {
                // Only the foot turns; the top goes with it
                BlockPos foot = state.getValue(DoublePlantBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER ? pos.below() : pos.immutable();
                level.setBlock(foot.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                level.setBlock(foot, Blocks.DEAD_BUSH.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            } else {
                level.setBlock(pos, dead, Block.UPDATE_CLIENTS | (dead.isAir() ? Block.UPDATE_NEIGHBORS : Block.UPDATE_KNOWN_SHAPE));
            }
        }
    }

    /** What a plant turns into when it dies, or null if it is none, or dead already. */
    private static BlockState dead(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.is(Criticality.DEAD_LEAVES) || state.is(Blocks.DEAD_BUSH)) return null;
        if (state.is(BlockTags.LEAVES)) return Criticality.DEAD_LEAVES.get().defaultBlockState();
        if (state.is(Blocks.GRASS_BLOCK)) return Blocks.PODZOL.defaultBlockState();
        if (state.is(Blocks.MOSS_BLOCK)) return Blocks.COARSE_DIRT.defaultBlockState();
        if (state.getBlock() instanceof CropBlock || state.getBlock() instanceof VineBlock || state.is(Blocks.MOSS_CARPET)) return Blocks.AIR.defaultBlockState();
        // Mushrooms and nether plants are no worse for it; lilies and sea plants stand in water
        if (state.is(Blocks.RED_MUSHROOM) || state.is(Blocks.BROWN_MUSHROOM) || !state.getFluidState().isEmpty()) return null;
        if (!(state.getBlock() instanceof BushBlock)) return null;
        BlockState bush = Blocks.DEAD_BUSH.defaultBlockState();
        return bush.canSurvive(level, pos) ? bush : null;
    }
}
