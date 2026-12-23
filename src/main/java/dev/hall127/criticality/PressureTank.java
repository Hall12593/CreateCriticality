package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A tank that holds its fluid under pressure, as the accumulators of a real plant's emergency core
 * cooling do, and so pushes it out by itself, with no pump and no power.
 *
 * <p>On its own it is only a tank: water fills it to the top and stands there without pressure.
 * Nitrogen pumped in over the water makes the pressure: so much gas in the room the water leaves it,
 * after Boyle. Pumping in water squeezes it into less room; where hardly any is left, what keeps
 * it from going up for ever is that water under pressure takes nitrogen in ({@link #SOAKS}). Steam
 * presses as nitrogen does. What flows between the tank and a reactor, or another tank, goes by the
 * difference in pressure, either way, down to nothing when they are equal. The water lies at the
 * pipes, so nitrogen only leaves by them once the water is gone.
 *
 * <p>Tanks touching each other are one, like Condensers, and the fluid is shared out evenly over
 * their blocks: a block broken takes its share with it.
 */
final class PressureTank {

    private PressureTank() {}

    /** Room for liquid in one block, in mB; and the gas it holds at a full reactor's pressure. */
    static final int ROOM = 8000;
    /** Nitrogen that water takes in, in volumes of the gas as it is, for one of water: about what it is for cold water. */
    static final float SOAKS = 0.016f;
    /** Pressure at which it bursts, at which it starts to hiss, and at which Relief Valves open and shut. */
    static final float BURST = 2f, WARN = 1.8f, RELIEF = 1.7f, RESEAT = 1.6f;
    private static final int MOST_BLOCKS = 216;
    /** Valves in a row that pressure is followed back through. */
    private static final int MOST_VALVES = 4;

    private static volatile int version;
    /** Some tank was searched only up to an unloaded chunk: searched again when chunks load. */
    private static volatile boolean cutShort;

    static void chunkLoaded() {
        if (!cutShort) return;
        cutShort = false;
        version++;
    }

    private static boolean gasIn(FluidStack stack) {
        return gas(stack.getFluid());
    }

    static boolean gas(Fluid fluid) {
        return fluid.getFluidType().isLighterThanAir();
    }

    private static final net.minecraft.tags.TagKey<Fluid> NITROGEN =
            net.minecraft.tags.FluidTags.create(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("c", "nitrogen"));

    /** Ours, or another mod's. */
    static boolean nitrogen(Fluid fluid) {
        return fluid == Criticality.NITROGEN_STILL.get() || fluid.is(NITROGEN);
    }

    private static FluidStack nitrogen(long amount) {
        return amount <= 0 ? FluidStack.EMPTY : new FluidStack(Criticality.NITROGEN_STILL.get(), (int) Math.min(Integer.MAX_VALUE, amount));
    }

    private static boolean water(Fluid fluid) {
        return fluid == Fluids.WATER || fluid == Criticality.CONTAMINATED_WATER_STILL.get() || fluid == Criticality.LIGHT_WATER_STILL.get();
    }

    /** What two fluids make together, or empty if they do not mix: clean water takes on what contaminated water carries. */
    private static FluidStack mixed(FluidStack a, FluidStack b) {
        if (a.isEmpty() || FluidStack.isSameFluidSameComponents(a, b)) return b;
        if (b.isEmpty()) return a;
        if (!water(a.getFluid()) || !water(b.getFluid())) return FluidStack.EMPTY;
        // Used shower water and clean water make used shower water; anything with reactor water in it is that
        boolean strong = a.getFluid() == Criticality.CONTAMINATED_WATER_STILL.get() || b.getFluid() == Criticality.CONTAMINATED_WATER_STILL.get();
        return new FluidStack(strong ? Criticality.CONTAMINATED_WATER_STILL.get() : Criticality.LIGHT_WATER_STILL.get(), 1);
    }

    static class TankBlock extends Block implements EntityBlock {

        TankBlock(Properties properties) {
            super(properties);
        }

        /** Not between two tanks whose fluids do not mix. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            FluidStack all = FluidStack.EMPTY;
            for (Direction d : Direction.values()) {
                if (!(context.getLevel().getBlockEntity(context.getClickedPos().relative(d)) instanceof TankBlockEntity tank)) continue;
                FluidStack in = tank.fluid;
                if (in.isEmpty()) continue;
                FluidStack both = mixed(all, in);
                if (both.isEmpty()) {
                    if (context.getPlayer() != null && !context.getLevel().isClientSide())
                        context.getPlayer().displayClientMessage(Component.translatable("criticality.pressure_tank.two_fluids").withStyle(ChatFormatting.RED), true);
                    return null;
                }
                all = both;
            }
            return defaultBlockState();
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (!old.is(this)) version++;
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (!newState.is(this)) {
                if (!level.isClientSide() && level.getBlockEntity(pos) instanceof TankBlockEntity tank && tank.pressure() > 0.1f)
                    level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1f, 0.6f);
                version++;
            }
            super.onRemove(state, level, pos, newState, moving);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new TankBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return level.isClientSide() ? null : (l, p, s, be) -> {
                if (be instanceof TankBlockEntity tank) tank.tick();
            };
        }
    }

    /** The blocks of one tank, as far as they are loaded. */
    private static final class Group {
        final int version;
        final List<BlockPos> at;
        List<TankBlockEntity> blocks = List.of();
        long tick = Long.MIN_VALUE;
        /** What it holds over all its blocks, and the nitrogen with it: in mB at a full reactor's pressure. */
        long total, nitrogen;
        // Where its pipes lead, as of this version of the pipes
        int pipes = -1, joints;
        List<IndustrialPipes.Outlet> outlets = List.of();

        Group(int version, List<BlockPos> at) {
            this.version = version;
            this.at = at;
        }

        FluidStack fluid() {
            return blocks.getFirst().fluid;
        }

        float room() {
            return blocks.size() * (float) ROOM;
        }

        private boolean gas() {
            return !fluid().isEmpty() && gasIn(fluid());
        }

        /** The room nitrogen has: what the water leaves, and the little that the water takes in. */
        private double left() {
            return Math.max(1.0, gas() ? room() : room() - total * (1.0 - SOAKS));
        }

        float pressure() {
            return (float) (((gas() ? total : 0) + nitrogen) / left());
        }

        /** How much one mB more changes the pressure: of nitrogen, or of what else it holds. */
        float stiff(boolean ofNitrogen) {
            double left = left();
            return (float) (ofNitrogen || gas() ? 1.0 / left : nitrogen * (1.0 - SOAKS) / (left * left));
        }

        /** How much more of a fluid brings it up to a pressure; of a liquid never more than there is room for. */
        int upTo(float pressure, FluidStack fluid) {
            double most;
            if (nitrogen(fluid.getFluid())) most = pressure * left() - (gas() ? total : 0) - nitrogen;
            else if (gasIn(fluid)) most = pressure * room() - total - nitrogen;
            else most = Math.min(room(), nitrogen == 0 ? room() : (room() - nitrogen / pressure) / (1.0 - SOAKS)) - total;
            return (int) Math.max(0, Math.min(Integer.MAX_VALUE, most));
        }

        /** How much gas has to leave to bring it down to a pressure. */
        long downTo(float pressure) {
            return Math.max(0, (long) Math.ceil(nitrogen + (gas() ? total : 0) - pressure * left()));
        }

        /** Shares the nitrogen out evenly over its blocks. */
        void charge(long amount) {
            nitrogen = amount;
            int n = blocks.size();
            for (int i = 0; i < n; i++) blocks.get(i).keepNitrogen((int) (amount / n + (i < amount % n ? 1 : 0)));
        }

        /** Shares an amount of a fluid out evenly over its blocks. */
        void hold(FluidStack fluid, long amount) {
            total = amount;
            int n = blocks.size();
            for (int i = 0; i < n; i++) {
                int share = (int) (amount / n + (i < amount % n ? 1 : 0));
                blocks.get(i).keep(share == 0 ? FluidStack.EMPTY : fluid.copyWithAmount(share));
            }
        }
    }

    static class TankBlockEntity extends BlockEntity implements Metered, IHaveGoggleInformation {
        /** This block's share. */
        FluidStack fluid = FluidStack.EMPTY;
        int nitrogen;
        private Group group;
        private long savedAt = Long.MIN_VALUE;
        private final Pressure.Gate gate = new Pressure.Gate();
        private int givenThisSecond, takenThisSecond;
        /** The leader's: given and taken per tick over the last second; and on the client what it shows of the whole. */
        private int given, taken, shownSize = 1;
        private long shownTotal, shownNitrogen;
        private float shownPressure;

        TankBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.PRESSURE_TANK_BE.get(), pos, state);
        }

        private void keep(FluidStack share) {
            fluid = share;
            changed();
        }

        private void keepNitrogen(int share) {
            nitrogen = share;
            changed();
        }

        private void changed() {
            if (level == null || savedAt == level.getGameTime()) return;
            savedAt = level.getGameTime();
            level.blockEntityChanged(worldPosition);
        }

        // ── The tank it is part of ───────────────────────────────────────────

        private Group group() {
            int wanted = version;
            if (group == null || group.version != wanted) group = search(wanted);
            Group g = group;
            long now = level.getGameTime();
            if (g.tick == now && !g.blocks.isEmpty()) return g;
            g.tick = now;
            List<TankBlockEntity> found = new ArrayList<>(g.at.size());
            for (BlockPos p : g.at)
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof TankBlockEntity tank) {
                    found.add(tank);
                    tank.group = g;
                }
            if (found.isEmpty()) found = List.of(this);
            if (found.equals(g.blocks)) return g;
            g.blocks = found;
            if (!level.isClientSide()) gather(g);
            return g;
        }

        /** Adds up the shares of blocks newly joined: the fluid there is most of, with what mixes with it. */
        private static void gather(Group g) {
            FluidStack most = FluidStack.EMPTY;
            for (TankBlockEntity tank : g.blocks) if (tank.fluid.getAmount() > most.getAmount()) most = tank.fluid;
            FluidStack all = most;
            long total = 0, nitrogen = 0;
            for (TankBlockEntity tank : g.blocks) {
                nitrogen += tank.nitrogen;
                FluidStack both = tank.fluid.isEmpty() ? FluidStack.EMPTY : mixed(all, tank.fluid);
                if (both.isEmpty()) continue;
                all = both;
                total += tank.fluid.getAmount();
            }
            g.hold(all, total);
            g.charge(nitrogen);
        }

        /**
         * The tank this block is part of. Touching blocks that others have taken into a tank already, of
         * as many as one can have, are left to it; one that this block was in, before it was loaded again, takes it back.
         */
        private Group search(int wanted) {
            Set<BlockPos> seen = new HashSet<>(Set.of(worldPosition));
            ArrayDeque<BlockPos> queue = new ArrayDeque<>(seen);
            while (!queue.isEmpty() && seen.size() < MOST_BLOCKS) {
                BlockPos at = queue.poll();
                for (Direction d : Direction.values()) {
                    BlockPos next = at.relative(d);
                    if (!level.isLoaded(next)) {
                        cutShort = true;
                        continue;
                    }
                    if (seen.contains(next) || !(level.getBlockState(next).getBlock() instanceof TankBlock)) continue;
                    if (level.getBlockEntity(next) instanceof TankBlockEntity tank && tank.group != null && tank.group.version == wanted) {
                        if (tank.group.at.contains(worldPosition)) return tank.group;
                        continue;
                    }
                    if (seen.size() < MOST_BLOCKS) {
                        seen.add(next);
                        queue.add(next);
                    }
                }
            }
            return new Group(wanted, seen.stream().sorted(BlockPos::compareTo).toList());
        }

        float pressure() {
            return level == null ? 0f : level.isClientSide() ? leader().shownPressure : group().pressure();
        }

        private TankBlockEntity leader() {
            return group().blocks.getFirst();
        }

        // ── Flow ─────────────────────────────────────────────────────────────

        private void tick() {
            Group g = group();
            if (g.blocks.getFirst() != this) return;
            if (g.pressure() >= BURST) {
                burst(g);
                return;
            }
            if (g.pipes != IndustrialPipes.version()) findPipes(g);
            if (!g.outlets.isEmpty()) {
                if (g.total + g.nitrogen > 0) {
                    float now = g.pressure();
                    int most = Math.round(Pressure.flow(now) * g.joints);
                    givenThisSecond += Pressure.byVessel(now, g.stiff(g.total == 0), () -> IndustrialPipes.push(level, g.outlets, handler, most));
                }
                takeBack(g, g.outlets, 1f, List.of(), 0);
            }
            long time = level.getGameTime();
            if (g.pressure() >= WARN && time % 8 == 0) hiss(g);
            if (time % 20 == 0) report(g);
        }

        /** The pipes on any of its blocks, and what they reach that is not the tank itself. */
        private void findPipes(Group g) {
            g.pipes = IndustrialPipes.version();
            g.joints = 0;
            Set<IndustrialPipes.Outlet> all = new LinkedHashSet<>();
            Set<BlockPos> own = new HashSet<>(g.at);
            for (TankBlockEntity tank : g.blocks)
                for (Direction d : Direction.values()) {
                    BlockPos next = tank.worldPosition.relative(d);
                    if (!level.isLoaded(next) || !(level.getBlockState(next).getBlock() instanceof IndustrialPipeBlock)) continue;
                    g.joints++;
                    for (IndustrialPipes.Outlet o : IndustrialPipes.outlets(level, tank.worldPosition, d)) if (!own.contains(o.pos())) all.add(o);
                }
            g.outlets = List.copyOf(all);
        }

        /** A reactor with more pressure than the tank pushes back into it, through any open valves between. */
        private void takeBack(Group g, List<IndustrialPipes.Outlet> outlets, float open, List<IndustrialValve.ValveBlockEntity> valves, int depth) {
            for (IndustrialPipes.Outlet o : outlets) {
                if (!level.isLoaded(o.pos())) continue;
                BlockEntity be = level.getBlockEntity(o.pos());
                if (be instanceof ReactorPortBlockEntity port) {
                    float more = port.pressure() - g.pressure();
                    if (more <= 0f) continue;
                    // Steam that comes in over nitrogen condenses in the cold tank
                    boolean gas = g.total > 0 ? g.gas() : g.nitrogen == 0 && !port.underWater();
                    FluidStack comes = new FluidStack(gas ? Criticality.STEAM_STILL.get() : Criticality.CONTAMINATED_WATER_STILL.get(), 1);
                    FluidStack both = mixed(g.total > 0 ? g.fluid() : FluidStack.EMPTY, comes);
                    int most = (int) Math.min(Pressure.flow(more) * open, Pressure.settle(more, g.stiff(false)));
                    if (!gas) most = (int) Math.min(most, (long) g.room() - g.total);
                    if (both.isEmpty() || most <= 0) continue;
                    for (IndustrialValve.ValveBlockEntity valve : valves) most = Math.min(most, valve.back(most));
                    int came = port.giveBack(most, gas);
                    if (came <= 0) continue;
                    g.hold(both, g.total + came);
                    takenThisSecond += came;
                } else if (be instanceof IndustrialValve.ValveBlockEntity valve && valve.opening > 0 && depth < MOST_VALVES && !valves.contains(valve)
                        && o.side().getAxis() == valve.getBlockState().getValue(IndustrialValve.AXIS)) {
                    List<IndustrialValve.ValveBlockEntity> next = new ArrayList<>(valves);
                    next.add(valve);
                    takeBack(g, IndustrialPipes.outlets(level, o.pos(), o.side().getOpposite()), Math.min(open, valve.opening / 100f), next, depth + 1);
                } else if (be instanceof CheckValve.CheckBlockEntity check && depth < MOST_VALVES && check.takes(o.side().getOpposite())) {
                    takeBack(g, IndustrialPipes.outlets(level, o.pos(), o.side().getOpposite()), open, valves, depth + 1);
                }
            }
        }

        /** Lets gas out into the open until the pressure is down, as a Relief Valve does, the steam first; returns how much this tick. */
        int release(int most, float down) {
            Group g = group();
            long out = Math.min(most, g.downTo(down)), steam = g.gas() ? Math.min(out, g.total) : 0, rest = Math.min(out - steam, g.nitrogen);
            if (steam > 0) g.hold(g.fluid(), g.total - steam);
            if (rest > 0) g.charge(g.nitrogen - rest);
            return (int) (steam + rest);
        }

        boolean steams() {
            return group().gas();
        }

        private void hiss(Group g) {
            if (!(level instanceof ServerLevel server)) return;
            TankBlockEntity at = g.blocks.get(level.random.nextInt(g.blocks.size()));
            Vec3 c = Vec3.atCenterOf(at.worldPosition);
            float strength = Mth.clamp((g.pressure() - WARN) / (BURST - WARN), 0f, 1f);
            server.sendParticles(g.gas() ? Criticality.STEAM_JET_PARTICLE.get() : net.minecraft.core.particles.ParticleTypes.CLOUD, c.x, c.y + 0.5, c.z, 4, 0.4, 0.1, 0.4, 0.05);
            level.playSound(null, at.worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8f + strength, 0.6f + 0.3f * strength);
        }

        /** Its wall gives way: the tank is gone, and what stands near it feels it. */
        private void burst(Group g) {
            Vec3 middle = Vec3.ZERO;
            for (BlockPos p : g.at) middle = middle.add(Vec3.atCenterOf(p));
            middle = middle.scale(1.0 / g.at.size());
            boolean hot = g.fluid().getFluid() == Criticality.CONTAMINATED_WATER_STILL.get() || CondenserBlockEntity.isSteam(g.fluid().getFluid());
            float force = Mth.clamp(2f + 1.2f * (float) Math.cbrt(g.at.size()), 3f, 9f);
            g.hold(FluidStack.EMPTY, 0);
            g.charge(0);
            for (BlockPos p : List.copyOf(g.at)) if (level.isLoaded(p)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.explode(null, middle.x, middle.y, middle.z, force, Config.MELTDOWN_EXPLOSIONS.get() ? Level.ExplosionInteraction.BLOCK : Level.ExplosionInteraction.NONE);
            if (level instanceof ServerLevel server) {
                server.sendParticles(Criticality.STEAM_JET_PARTICLE.get(), middle.x, middle.y, middle.z, 60, 1.5, 1.0, 1.5, 0.4);
                if (hot) RadiationManager.get(server).burst(BlockPos.containing(middle), 4);
            }
        }

        private void report(Group g) {
            int out = Math.round(givenThisSecond / 20f), in = Math.round(takenThisSecond / 20f);
            givenThisSecond = takenThisSecond = 0;
            float pressure = Math.round(g.pressure() * 100) / 100f;
            if (out == given && in == taken && g.blocks.size() == shownSize && g.total == shownTotal && g.nitrogen == shownNitrogen && pressure == shownPressure) return;
            given = out;
            taken = in;
            shownSize = g.blocks.size();
            shownTotal = g.total;
            shownNitrogen = g.nitrogen;
            shownPressure = pressure;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        private final IFluidHandler handler = new IFluidHandler() {
            /** The second is its nitrogen. */
            @Override public int getTanks() { return 2; }

            @Override
            public FluidStack getFluidInTank(int tank) {
                Group g = group();
                boolean client = level.isClientSide();
                if (tank == 1) return nitrogen(client ? leader().shownNitrogen : g.nitrogen);
                long held = client ? leader().shownTotal : g.total;
                return held == 0 || g.fluid().isEmpty() ? FluidStack.EMPTY : g.fluid().copyWithAmount((int) Math.min(Integer.MAX_VALUE, held));
            }

            @Override
            public int getTankCapacity(int tank) {
                Group g = group();
                return Math.round(g.room() * (tank == 1 || g.gas() ? BURST : 1f));
            }

            @Override
            public boolean isFluidValid(int tank, FluidStack stack) {
                return nitrogen(stack.getFluid()) ? tank == 1 : tank == 0 && !mixed(group().fluid(), stack).isEmpty();
            }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                if (level == null || level.isClientSide() || resource.isEmpty()) return 0;
                Group g = group();
                boolean nitrogen = nitrogen(resource.getFluid());
                FluidStack both = nitrogen ? FluidStack.EMPTY : mixed(g.total > 0 ? g.fluid() : FluidStack.EMPTY, resource);
                if (both.isEmpty() && !nitrogen) return 0;
                long now = level.getGameTime();
                float stiff = g.stiff(nitrogen || gasIn(resource));
                int in = Math.min(Pressure.against(g.pressure(), stiff, gate, now, resource.getAmount()), g.upTo(Pressure.head(), resource));
                if (in > 0 && action.execute()) {
                    if (nitrogen) g.charge(g.nitrogen + in);
                    else g.hold(both, g.total + in);
                    g.blocks.getFirst().takenThisSecond += in;
                    gate.pass(now, in);
                }
                return in;
            }

            /** Nitrogen only when nothing else is left: the pipes are under the water. */
            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                if (level == null || level.isClientSide() || resource.isEmpty()) return FluidStack.EMPTY;
                Group g = group();
                boolean ours = g.total > 0 ? FluidStack.isSameFluidSameComponents(resource, g.fluid()) : resource.getFluid() == Criticality.NITROGEN_STILL.get();
                return ours ? drain(resource.getAmount(), action) : FluidStack.EMPTY;
            }

            @Override
            public FluidStack drain(int maxDrain, FluidAction action) {
                if (level == null || level.isClientSide() || maxDrain <= 0) return FluidStack.EMPTY;
                Group g = group();
                if (g.total == 0) {
                    int out = (int) Math.min(maxDrain, g.nitrogen);
                    if (out > 0 && action.execute()) g.charge(g.nitrogen - out);
                    return nitrogen(out);
                }
                int out = (int) Math.min(maxDrain, g.total);
                FluidStack given = g.fluid().copyWithAmount(out);
                if (action.execute()) g.hold(g.fluid(), g.total - out);
                return given;
            }
        };

        IFluidHandler getFluidHandler() {
            return handler;
        }

        // ── What the control room and the goggles see ────────────────────────

        @Override
        public boolean running() {
            return group().total + group().nitrogen > 0;
        }

        @Override
        public List<Meter> meters() {
            Group g = group();
            TankBlockEntity first = g.blocks.getFirst();
            FluidStack in = g.fluid();
            float full = g.gas() ? g.pressure() / BURST : g.total / g.room();
            return List.of(Metered.percent("tank_level", "LEVEL", full * 100f, Scale.SUPPLY),
                    new Meter("tank_pressure", "PRESS", Math.round(g.pressure() * 100) + "%", Mth.clamp(g.pressure() / BURST, 0f, 1f), Scale.BUILDUP),
                    new Meter("tank_amount", "HOLDS", g.total + " mB", Mth.clamp(full, 0f, 1f), Scale.SUPPLY),
                    new Meter("tank_nitrogen", "N2", g.nitrogen + " mB", Mth.clamp(g.nitrogen / g.room(), 0f, 1f), Scale.SUPPLY),
                    Metered.rate("tank_out", "OUT", first.given, Pressure.FULL_FLOW, Scale.LOAD),
                    Metered.rate("tank_in", "IN", first.taken, Pressure.FULL_FLOW, Scale.LOAD),
                    new Meter("tank_fluid", "FLUID", in.isEmpty() ? "EMPTY" : in.getHoverName().getString(), -1f, Scale.PLAIN));
        }

        @Override
        public Component meteredName() {
            return getBlockState().getBlock().getName();
        }

        @Override
        public Collection<BlockPos> signalPoints() {
            return group().at;
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            TankBlockEntity first = leader();
            FluidStack in = first.fluid;
            boolean gas = !in.isEmpty() && gas(in.getFluid());
            tooltip.add(Component.literal("    ").append(Component.translatable("criticality.pressure_tank.title", first.shownSize)));
            ChatFormatting colour = first.shownPressure >= WARN ? ChatFormatting.RED : first.shownPressure >= 1.5f ? ChatFormatting.GOLD : ChatFormatting.AQUA;
            tooltip.add(line("pressure", colour, Math.round(first.shownPressure * 100), Math.round(BURST * 100)));
            if (first.shownTotal > 0) tooltip.add(line("holds", ChatFormatting.GRAY, in.getHoverName(), first.shownTotal, Math.round(first.shownSize * ROOM * (gas ? BURST : 1f))));
            if (first.shownNitrogen > 0) {
                tooltip.add(line("nitrogen", ChatFormatting.GRAY, first.shownNitrogen));
                double soaked = gas ? 0 : first.shownTotal * (double) SOAKS * first.shownPressure / first.shownNitrogen;
                if (soaked >= 0.2) tooltip.add(line("soaked", ChatFormatting.GOLD, (int) Math.min(100, Math.round(soaked * 100))));
            } else if (!gas) tooltip.add(line("no_nitrogen", ChatFormatting.GOLD));
            if (first.given > 0) tooltip.add(line("out", ChatFormatting.GREEN, first.given));
            if (first.taken > 0) tooltip.add(line("in", ChatFormatting.YELLOW, first.taken));
            if (first.shownPressure >= WARN) tooltip.add(line("warn", ChatFormatting.RED));
            return GoggleText.wrap(tooltip);
        }

        private static Component line(String key, ChatFormatting colour, Object... args) {
            return Component.literal("    ").append(Component.translatable("criticality.pressure_tank." + key, args).withStyle(colour));
        }

        // ── Saving ───────────────────────────────────────────────────────────

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!fluid.isEmpty()) tag.put("Fluid", fluid.save(registries));
            if (nitrogen > 0) tag.putInt("Nitrogen", nitrogen);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            fluid = FluidStack.parseOptional(registries, tag.getCompound("Fluid"));
            nitrogen = tag.getInt("Nitrogen");
            if (!tag.contains("Pressure")) return;
            shownNitrogen = tag.getLong("AllNitrogen");
            shownPressure = tag.getFloat("Pressure");
            shownTotal = tag.getLong("Total");
            shownSize = tag.getInt("Size");
            given = tag.getInt("Out");
            taken = tag.getInt("In");
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            if (!fluid.isEmpty()) tag.put("Fluid", fluid.save(registries));
            if (nitrogen > 0) tag.putInt("Nitrogen", nitrogen);
            tag.putFloat("Pressure", shownPressure);
            tag.putLong("Total", shownTotal);
            tag.putLong("AllNitrogen", shownNitrogen);
            tag.putInt("Size", shownSize);
            tag.putInt("Out", given);
            tag.putInt("In", taken);
            return tag;
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
            loadAdditional(packet.getTag(), registries);
        }
    }

    // ── Relief Valve ─────────────────────────────────────────────────────────

    /** Bolted to a tank, held shut by a spring: opens by itself before the tank would burst. */
    static class ReliefBlock extends DirectionalBlock implements EntityBlock {
        static final MapCodec<ReliefBlock> CODEC = simpleCodec(ReliefBlock::new);

        ReliefBlock(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP));
        }

        @Override
        protected MapCodec<? extends DirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getClickedFace());
        }

        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return !level.getBlockState(pos.relative(state.getValue(FACING).getOpposite())).canBeReplaced();
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos from) {
            return side == state.getValue(FACING).getOpposite() && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
        }

        @Override
        protected BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }

        @Override
        protected BlockState mirror(BlockState state, Mirror mirror) {
            return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return switch (state.getValue(FACING)) {
                case NORTH -> box(4, 4, 3, 12, 12, 16);
                case SOUTH -> box(4, 4, 0, 12, 12, 13);
                case WEST -> box(3, 4, 4, 16, 12, 12);
                case EAST -> box(0, 4, 4, 13, 12, 12);
                case UP -> box(4, 0, 4, 12, 13, 12);
                case DOWN -> box(4, 3, 4, 12, 16, 12);
            };
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new ReliefBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return level.isClientSide() ? null : (l, p, s, be) -> {
                if (be instanceof ReliefBlockEntity relief) relief.tick();
            };
        }
    }

    static class ReliefBlockEntity extends BlockEntity {
        boolean open;

        ReliefBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.RELIEF_VALVE_BE.get(), pos, state);
        }

        private void tick() {
            Direction way = getBlockState().getValue(DirectionalBlock.FACING);
            BlockPos on = worldPosition.relative(way.getOpposite());
            if (level.isLoaded(on) && level.getBlockEntity(on) instanceof Pressurizer.PressurizerBlockEntity be && be.core() != null && be.part() == BoxVessel.Part.TOP) {
                Pressurizer.PressurizerBlockEntity vessel = be.core();
                open = open ? vessel.pressure > Pressurizer.RESEAT : vessel.pressure >= Pressurizer.RELIEF;
                if (open && vessel.release(Math.max(40, vessel.volume() * 10)) > 0) blow(way, true);
                return;
            }
            if (!level.isLoaded(on) || !(level.getBlockEntity(on) instanceof TankBlockEntity tank)) {
                open = false;
                return;
            }
            float pressure = tank.pressure();
            open = open ? pressure > RESEAT : pressure >= RELIEF;
            if (!open) return;
            int out = tank.release((int) Pressure.FULL_FLOW, RESEAT);
            if (out > 0) blow(way, tank.steams());
        }

        private void blow(Direction way, boolean steam) {
            if (!(level instanceof ServerLevel server)) return;
            Vec3 mouth = Vec3.atCenterOf(worldPosition).add(Vec3.atLowerCornerOf(way.getNormal()).scale(0.35));
            for (int i = 0; i < 2; i++)
                server.sendParticles(steam ? Criticality.STEAM_JET_PARTICLE.get() : net.minecraft.core.particles.ParticleTypes.CLOUD, mouth.x, mouth.y, mouth.z, 0,
                        way.getStepX() + (level.random.nextFloat() - 0.5) * 0.2, way.getStepY() + (level.random.nextFloat() - 0.5) * 0.2, way.getStepZ() + (level.random.nextFloat() - 0.5) * 0.2, 0.7);
            if (level.getGameTime() % 8 == 0) level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.2f, 0.8f);
        }
    }
}
