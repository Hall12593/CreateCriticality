package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A cooling tower, built as columns. Each Sprayer at the top rains the warm water piped into it
 * down through the Fill below it, where it spreads out; then it falls through open air, where the
 * draught cools it; and a Basin on the floor catches it, cold, for the condensers again. A little
 * of it evaporates on the way and leaves as vapour, so the loop needs topping up now and then.
 */
public final class CoolingTower {

    /** Open air needed between the fill and the basin, for the air to come in. */
    static final int MIN_GAP = 3;
    /** Sprayer to basin, at the least. */
    static final int MIN_HEIGHT = 8;
    /** How far down a sprayer looks for its basin. */
    private static final int MAX_SCAN = 48;
    /** Warm water a sprayer cools per tick with three layers of fill, 10 blocks tall. */
    static final int BASE_RATE = 200;
    /** A taller tower draws more air, up to this many times the base. */
    private static final float MAX_HEIGHT_FACTOR = 2f;
    /** Share of the water lost to evaporation. */
    static final float EVAPORATION = 0.02f;
    private static final float[] FILL_FACTOR = {0f, 0.6f, 0.85f, 1f};
    private static final int CHECK_TICKS = 40, REPORT_TICKS = 20;
    /** Chance a working sprayer adds a puff to the plume each tick. */
    private static final float PLUME_CHANCE = 0.08f;

    private CoolingTower() {}

    /** Spreads the falling water out; three layers stacked work best. */
    public static class Fill extends Block {
        public Fill(Properties properties) {
            super(properties);
        }
    }

    // ── Sprayer ──────────────────────────────────────────────────────────────

    public static class SprayerBlock extends Block implements EntityBlock {
        public SprayerBlock(Properties properties) {
            super(properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new SprayerBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return (l, p, s, be) -> {
                if (be instanceof SprayerBlockEntity sprayer) {
                    if (l.isClientSide()) sprayer.clientTick();
                    else sprayer.tick();
                }
            };
        }
    }

    /**
     * Marks a tower block to be saved. Its water changes every tick, and setChanged would have every
     * block round it look for a comparator each time, which none of these feed.
     */
    private static void touched(BlockEntity be) {
        if (be.getLevel() != null) be.getLevel().blockEntityChanged(be.getBlockPos());
    }

    /** What a sprayer found below it. */
    record Column(String problem, int fills, int gap, int height, BlockPos basin) {
        int rate() {
            if (!problem.isEmpty()) return 0;
            float heightFactor = Math.min(MAX_HEIGHT_FACTOR, height / 10f);
            return Math.round(BASE_RATE * FILL_FACTOR[Math.min(3, fills)] * heightFactor);
        }
    }

    static Column scan(Level level, BlockPos sprayer) {
        BlockPos.MutableBlockPos at = sprayer.mutable().move(0, -1, 0);
        int fills = 0, gap = 0;
        while (level.getBlockState(at).getBlock() instanceof Fill && fills < MAX_SCAN) {
            fills++;
            at.move(0, -1, 0);
        }
        if (fills == 0) return new Column("no_fill", 0, 0, 0, null);
        while (level.getBlockState(at).isAir() && sprayer.getY() - at.getY() < MAX_SCAN) {
            gap++;
            at.move(0, -1, 0);
        }
        int height = sprayer.getY() - at.getY();
        if (gap < MIN_GAP) return new Column("gap", fills, gap, height, null);
        if (!(level.getBlockState(at).getBlock() instanceof BasinBlock)) return new Column("no_basin", fills, gap, height, null);
        if (height < MIN_HEIGHT) return new Column("short", fills, gap, height, at.immutable());
        return new Column("", fills, gap, height, at.immutable());
    }

    // ── The tower as one machine ─────────────────────────────────────────────

    /** Ticks before a tower is looked over again, if any tower has changed since. */
    private static final int LOOK_AGAIN = 100;
    /** Goes up when a sprayer or basin comes or goes, or a sprayer finds another basin. */
    private static volatile int changes;
    /** Sprayers and basins one tower may have. */
    private static final int MOST_BLOCKS = 4096;

    /** Every sprayer and basin of one tower: those that touch, corners too, and each sprayer with the basin below it. */
    private record Whole(List<SprayerBlockEntity> sprayers, List<BasinBlockEntity> basins, List<BlockPos> blocks, long at, int change) {}

    /** The sprayer whose column ends at a basin, or null. */
    private static BlockPos sprayerOver(Level level, BlockPos basin) {
        BlockPos.MutableBlockPos at = basin.mutable().move(0, 1, 0);
        while (level.getBlockState(at).isAir() && at.getY() - basin.getY() < MAX_SCAN) at.move(0, 1, 0);
        while (level.getBlockState(at).getBlock() instanceof Fill && at.getY() - basin.getY() < MAX_SCAN) at.move(0, 1, 0);
        return level.getBlockState(at).getBlock() instanceof SprayerBlock ? at.immutable() : null;
    }

    private static Whole look(Level level, BlockPos first) {
        Whole whole = new Whole(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), level.getGameTime(), changes);
        Set<BlockPos> seen = new LinkedHashSet<>(Set.of(first));
        Deque<BlockPos> open = new ArrayDeque<>(seen);
        while (!open.isEmpty()) {
            BlockPos pos = open.poll();
            BlockEntity be = level.getBlockEntity(pos);
            if (!(be instanceof Part part)) continue;
            part.whole = whole;
            whole.blocks.add(pos);
            if (be instanceof BasinBlockEntity basin) {
                whole.basins.add(basin);
                BlockPos above = sprayerOver(level, pos);
                if (above != null && seen.size() < MOST_BLOCKS && seen.add(above)) open.add(above);
            }
            if (be instanceof SprayerBlockEntity sprayer) {
                whole.sprayers.add(sprayer);
                BlockPos below = (sprayer.column == null ? scan(level, pos) : sprayer.column).basin();
                if (below != null && level.isLoaded(below) && seen.size() < MOST_BLOCKS && seen.add(below)) open.add(below);
            }
            Block kind = be.getBlockState().getBlock();
            for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
                if (seen.size() >= MOST_BLOCKS || seen.contains(near) || !level.isLoaded(near) || level.getBlockState(near).getBlock() != kind) continue;
                BlockPos at = near.immutable();
                seen.add(at);
                open.add(at);
            }
        }
        return whole;
    }

    /** A sprayer or basin: cabled, linked or read, it stands for its whole tower. */
    abstract static class Part extends BlockEntity implements Metered {
        private Whole whole;

        Part(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        private Whole whole() {
            if (level == null) return new Whole(List.of(), List.of(), List.of(worldPosition), 0, 0);
            if (whole == null) return look(level, worldPosition);
            long age = level.getGameTime() - whole.at;
            return whole.change != changes && (age < 0 || age >= LOOK_AGAIN) ? look(level, worldPosition) : whole;
        }

        @Override
        public void setRemoved() {
            super.setRemoved();
            changes++;
        }

        @Override
        public void clearRemoved() {
            super.clearRemoved();
            changes++;
        }

        private List<SprayerBlockEntity> sprayers() {
            return whole().sprayers.stream().filter(be -> !be.isRemoved()).toList();
        }

        /** It cools water; one of basins only holds some. */
        @Override
        public boolean running() {
            List<SprayerBlockEntity> sprayers = sprayers();
            return sprayers.isEmpty() ? whole().basins.stream().anyMatch(be -> !be.isEmpty()) : sprayers.stream().anyMatch(be -> be.flow > 0);
        }

        /** For a Machine Gauge: water cooled, warm water waiting, the basins' level, what spills over, and columns with nothing wrong. */
        @Override
        public List<Meter> meters() {
            List<Meter> list = new ArrayList<>();
            long held = 0, holds = 0;
            for (BasinBlockEntity basin : whole().basins) if (!basin.isRemoved()) {
                held += basin.tank.getFluidAmount();
                holds += BasinBlockEntity.CAPACITY;
            }
            Meter level = Metered.percent("tower_basin", "BASIN", holds == 0 ? 0 : 100f * held / holds, Metered.Scale.SUPPLY);
            List<SprayerBlockEntity> sprayers = sprayers();
            if (sprayers.isEmpty()) return List.of(level);
            int flow = 0, rate = 0, spilt = 0, ready = 0;
            long waiting = 0;
            for (SprayerBlockEntity be : sprayers) {
                flow += be.flow;
                rate += be.rate;
                spilt += be.overflow;
                waiting += be.tank.getFluidAmount();
                if (be.problem.isEmpty()) ready++;
            }
            list.add(Metered.rate("tower_cooled", "COOL", flow, Math.max(1, rate), Metered.Scale.LOAD));
            list.add(Metered.percent("tower_waiting", "WARM", 100f * waiting / ((long) sprayers.size() * SprayerBlockEntity.CAPACITY), Metered.Scale.BUILDUP));
            if (holds > 0) list.add(level);
            list.add(Metered.rate("tower_overflow", "SPILL", spilt, Math.max(1, rate), Metered.Scale.BUILDUP));
            list.add(new Meter("tower_columns", "COLS", ready + " of " + sprayers.size(), ready / (float) sprayers.size(), Metered.Scale.SUPPLY));
            return list;
        }

        @Override
        public Collection<BlockPos> signalPoints() {
            return whole().blocks;
        }

        @Override
        public Object kind() {
            return CoolingTower.class;
        }

        @Override
        public double weight() {
            return Math.max(1, whole().blocks.size());
        }

        @Override
        public Component meteredName() {
            return Component.translatable("criticality.mimic.cooling_tower");
        }
    }

    public static class SprayerBlockEntity extends Part implements IHaveGoggleInformation {
        private static final int CAPACITY = 4000;

        private final FluidTank tank = new FluidTank(CAPACITY,
                stack -> stack.getFluid() == Criticality.WARM_WATER_STILL.get());
        private final IFluidHandler handler = new IFluidHandler() {
            @Override public int getTanks() { return 1; }
            @Override public FluidStack getFluidInTank(int t) { return tank.getFluid(); }
            @Override public int getTankCapacity(int t) { return CAPACITY; }
            @Override public boolean isFluidValid(int t, FluidStack stack) { return tank.isFluidValid(stack); }
            @Override public int fill(FluidStack resource, FluidAction action) {
                int filled = tank.fill(resource, action);
                if (filled > 0 && action.execute()) touched(SprayerBlockEntity.this);
                return filled;
            }
            // Sprayed water only falls; nothing is drawn back out of the top
            @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
            @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
        };

        private Column column;
        private float lost;
        private int cooledThisSecond, spilledThisSecond;
        /** Cold water per tick going over the basin's overflow, last second. */
        private int overflow;
        // Shown on the goggles and used for the spray on the client
        private int flow, rate, fills, gap, height;
        private String problem = "unchecked";
        /** Client side: how much the air lets the plume show, from plumeAir(). */
        private float plumeAir;

        public SprayerBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.COOLING_TOWER_SPRAYER_BE.get(), pos, state);
        }

        IFluidHandler getFluidHandler() {
            return handler;
        }

        void tick() {
            // Each at its own moment, or every sprayer of a tower looks down its column in the same tick
            long now = level.getGameTime() + Math.floorMod(worldPosition.hashCode(), CHECK_TICKS * REPORT_TICKS);
            if (column == null || now % CHECK_TICKS == 0) {
                BlockPos was = column == null ? null : column.basin();
                column = scan(level, worldPosition);
                if (!java.util.Objects.equals(was, column.basin())) changes++;
            }
            int cooled = 0;
            if (column.problem().isEmpty() && level.getBlockEntity(column.basin()) instanceof BasinBlockEntity basin) {
                cooled = Math.min(column.rate(), tank.getFluidAmount());
                // What reaches the basin; what doesn't is carried off as vapour
                float arriving = cooled * (1f - EVAPORATION) + lost;
                lost = arriving - (int) arriving;
                // A full basin spills over its overflow and the tower keeps going, so a top-up
                // source can never back the warm water up into the condensers
                spilledThisSecond += (int) arriving - basin.accept((int) arriving);
                if (cooled > 0) {
                    tank.drain(cooled, IFluidHandler.FluidAction.EXECUTE);
                    touched(this);
                }
            }
            cooledThisSecond += cooled;
            if (now % REPORT_TICKS == 0) {
                int nowFlow = Math.round(cooledThisSecond / (float) REPORT_TICKS);
                int nowOverflow = Math.round(spilledThisSecond / (float) REPORT_TICKS);
                cooledThisSecond = 0;
                spilledThisSecond = 0;
                if (nowFlow != flow || nowOverflow != overflow || column.rate() != rate || !column.problem().equals(problem)
                        || column.fills() != fills || column.gap() != gap || column.height() != height) {
                    flow = nowFlow;
                    overflow = nowOverflow;
                    rate = column.rate();
                    problem = column.problem();
                    fills = column.fills();
                    gap = column.gap();
                    height = column.height();
                    level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }

        /**
         * Rain falling out of the fill through the air gap while it works, and the plume of the water
         * that evaporates, rising out of the tower and high into the sky.
         */
        void clientTick() {
            if (flow <= 0) return;
            RandomSource random = level.getRandom();
            double x = worldPosition.getX(), y = worldPosition.getY(), z = worldPosition.getZ();
            float busy = Math.min(1f, flow / (float) BASE_RATE);
            double fillBottom = y - fills;
            for (int i = 0; i < 3; i++) {
                if (random.nextFloat() >= busy) continue;
                // Anywhere down the gap, so the whole drop shows rain at once
                double fy = fillBottom - random.nextDouble() * Math.max(1, gap - 1);
                level.addParticle(ParticleTypes.FALLING_WATER, x + 0.1 + random.nextDouble() * 0.8, fy,
                        z + 0.1 + random.nextDouble() * 0.8, 0, 0, 0);
            }
            if (random.nextFloat() < 0.6f * busy)
                level.addParticle(ParticleTypes.DRIPPING_WATER, x + 0.1 + random.nextDouble() * 0.8, fillBottom - 0.05,
                        z + 0.1 + random.nextDouble() * 0.8, 0, 0, 0);
            // The plume: vapour pouring up out of the tower and on into the sky. Forced, so it is
            // still there from far off, where the tower is a landmark
            // How much of the vapour stays visible depends on the air it meets: cold, wet air keeps
            // a long, thick plume; hot, dry air takes it up within a few blocks
            if (level.getGameTime() % 100 == 0 || plumeAir == 0f) plumeAir = plumeAir();
            if (random.nextFloat() < PLUME_CHANCE * busy * Math.min(1.5f, plumeAir)
                    && BlastSteamParticle.plumesShown())
                level.addParticle(Criticality.TOWER_PLUME_PARTICLE.get(), true, x + random.nextDouble(),
                        y + 1.2, z + random.nextDouble(), plumeAir, 0, 0);
            // The sound of rain inside the tower, where it is loudest: the water splashing into the
            // basin. Only one column in four plays it, so a big tower sounds like a downpour rather
            // than a wall of noise
            if ((worldPosition.getX() & 1) == 0 && (worldPosition.getZ() & 1) == 0 && random.nextFloat() < 0.04f * busy)
                level.playLocalSound(x + 0.5, y - height + 1, z + 0.5, net.minecraft.sounds.SoundEvents.WEATHER_RAIN,
                        net.minecraft.sounds.SoundSource.BLOCKS, 0.25f + 0.15f * busy, 0.9f + random.nextFloat() * 0.2f, false);
        }

        /**
         * How long and thick the plume shows, 1 for ordinary air: more in rain, cold, wet climates
         * and at night, less in hot, dry ones like a desert.
         */
        private float plumeAir() {
            BlockPos top = worldPosition.above();
            var biome = level.getBiome(top).value();
            float temperature = biome.getBaseTemperature();
            float downfall = biome.getModifiedClimateSettings().downfall();
            float air = 1f;
            if (temperature < 0.3f) air += 0.5f;
            else if (temperature > 1.0f) air -= 0.45f;
            air += (downfall - 0.4f) * 0.5f;
            if (level.isRaining()) air += level.isThundering() ? 0.8f : 0.6f;
            long time = level.getDayTime() % 24000;
            if (time > 13000 && time < 23000) air += 0.2f;
            return Mth.clamp(air, 0.3f, 2f);
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.cooling_tower.title")));
            if (!problem.isEmpty()) {
                tooltip.add(line("problem." + problem, ChatFormatting.RED, MIN_GAP, gap, MIN_HEIGHT, height));
                return GoggleText.wrap(tooltip);
            }
            tooltip.add(line("flow", ChatFormatting.GRAY, flow, rate));
            tooltip.add(line("column", ChatFormatting.DARK_GRAY, fills, gap, height));
            tooltip.add(line("evaporation", ChatFormatting.DARK_GRAY, Math.round(EVAPORATION * 100)));
            if (overflow > 0) tooltip.add(line("overflow", ChatFormatting.GOLD, overflow));
            return GoggleText.wrap(tooltip);
        }

        private static Component line(String key, ChatFormatting color, Object... args) {
            return Component.literal("    ").append(Component.translatable("criticality.cooling_tower." + key, args)
                    .withStyle(color));
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("Tank", tank.writeToNBT(registries, new CompoundTag()));
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.contains("Tank")) tank.readFromNBT(registries, tag.getCompound("Tank"));
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            tag.putInt("Flow", flow);
            tag.putInt("Overflow", overflow);
            tag.putInt("Rate", rate);
            tag.putString("Problem", problem);
            tag.putIntArray("Column", new int[]{fills, gap, height});
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            flow = tag.getInt("Flow");
            overflow = tag.getInt("Overflow");
            rate = tag.getInt("Rate");
            problem = tag.getString("Problem");
            int[] c = tag.getIntArray("Column");
            if (c.length == 3) {
                fills = c[0];
                gap = c[1];
                height = c[2];
            }
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
            handleUpdateTag(packet.getTag(), registries);
        }
    }

    // ── Basin ────────────────────────────────────────────────────────────────

    public static class BasinBlock extends Block implements EntityBlock {
        public BasinBlock(Properties properties) {
            super(properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new BasinBlockEntity(pos, state);
        }
    }

    /** Catches the cooled water; pipes take it from here, and only from here. */
    public static class BasinBlockEntity extends Part implements IHaveGoggleInformation {
        private static final int CAPACITY = 8000;

        private final FluidTank tank = new FluidTank(CAPACITY, stack -> stack.getFluid() == Fluids.WATER);
        private final IFluidHandler handler = new IFluidHandler() {
            @Override public int getTanks() { return 1; }
            @Override public FluidStack getFluidInTank(int t) { return tank.getFluid(); }
            @Override public int getTankCapacity(int t) { return CAPACITY; }
            @Override public boolean isFluidValid(int t, FluidStack stack) { return false; }
            @Override public int fill(FluidStack resource, FluidAction action) { return 0; }
            @Override public FluidStack drain(FluidStack resource, FluidAction action) {
                FluidStack drained = tank.drain(resource, action);
                if (!drained.isEmpty() && action.execute()) touched(BasinBlockEntity.this);
                return drained;
            }
            @Override public FluidStack drain(int maxDrain, FluidAction action) {
                FluidStack drained = tank.drain(maxDrain, action);
                if (!drained.isEmpty() && action.execute()) touched(BasinBlockEntity.this);
                return drained;
            }
        };

        public BasinBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.COOLING_TOWER_BASIN_BE.get(), pos, state);
        }

        IFluidHandler getFluidHandler() {
            return handler;
        }

        boolean isEmpty() {
            return tank.isEmpty();
        }

        /** A gauge linked to a basin shows the basins' level first. */
        @Override
        public List<Meter> meters() {
            List<Meter> list = new ArrayList<>(super.meters());
            list.stream().filter(m -> m.id().equals("tower_basin")).findFirst().ifPresent(m -> {
                list.remove(m);
                list.addFirst(m);
            });
            return list;
        }

        /** Takes what fits of {@code amount} cold water, and says how much. */
        int accept(int amount) {
            int filled = tank.fill(new FluidStack(Fluids.WATER, amount), IFluidHandler.FluidAction.EXECUTE);
            if (filled > 0) touched(this);
            return filled;
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            return containedFluidTooltip(tooltip, isPlayerSneaking, handler);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("Tank", tank.writeToNBT(registries, new CompoundTag()));
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.contains("Tank")) tank.readFromNBT(registries, tag.getCompound("Tank"));
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
