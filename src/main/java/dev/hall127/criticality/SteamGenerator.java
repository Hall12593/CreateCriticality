package dev.hall127.criticality;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * Where the water of a pressurised reactor gives its heat to water that never touches the fuel. The
 * reactor's water runs through thousands of thin tubes at the bottom and up through the middle; the
 * feed water round them boils, and its steam leaves at the top, clean.
 *
 * <p>Run dry while hot, the tubes crack. Then the reactor's water, at more than twice the pressure,
 * gets into the clean side, and the turbines are as contaminated as those of a boiling water reactor.
 */
final class SteamGenerator {

    private SteamGenerator() {}

    /** Heat that passes through the tubes in one block, in HU per tick per degree. */
    private static final float TUBES = 2f;
    /** Water in one block round the tubes, and steam in any block at full pressure, both in mB. */
    static final int WATER = 1000, STEAM = 100;
    /** Pressure at which its safety valves lift, and shut. */
    private static final float LIFT = 1.1f, SHUT = 1.0f;
    /** Level below which hot tubes suffer, the reactor water's temperature that hurts them, and ticks until they are all cracked. */
    private static final float DRY = 0.12f, HOT = 200f;
    private static final int CRACK_TICKS = 2400;
    /** Damage before the first tube lets water through, and what passes with every tube cracked, in mB per tick. */
    private static final float TIGHT = 0.15f, LEAK = 120f;
    /** Damage one copper sheet mends: a tube is not repaired but plugged. */
    private static final float PLUG = 0.1f;
    /** Reactor water in the feed water, as a share, from which the steam counts as contaminated. */
    private static final float DIRTY = 0.01f;

    public static class GeneratorBlock extends BoxVessel.VesselBlock<GeneratorBlockEntity> {
        public GeneratorBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            if (!com.simibubi.create.AllItems.COPPER_SHEET.isIn(stack) || !(level.getBlockEntity(pos) instanceof GeneratorBlockEntity at)
                    || !(at.main() instanceof GeneratorBlockEntity be) || be.wear <= 0f) return super.useItemOn(stack, state, level, pos, player, hand, hit);
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            be.wear = Math.max(0f, be.wear - PLUG);
            if (!player.hasInfiniteMaterials()) stack.shrink(1);
            level.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.5f, 1.4f);
            player.displayClientMessage(be.wear > 0f ? Component.translatable("criticality.steam_generator.plugged", Math.round(be.wear * 100f))
                    : Component.translatable("criticality.steam_generator.mended"), true);
            be.setChanged();
            be.sendData();
            return ItemInteractionResult.SUCCESS;
        }

        @Override
        public Class<GeneratorBlockEntity> getBlockEntityClass() {
            return GeneratorBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends GeneratorBlockEntity> getBlockEntityType() {
            return Criticality.STEAM_GENERATOR_BE.get();
        }
    }

    public static class GeneratorBlockEntity extends BoxVessel.VesselBlockEntity {
        float water, steam, temp = 20f;
        /** Reactor water that has got into it, in mB, counted in {@link #water}. */
        float dirt;
        /** How much of its tubes has cracked, 0 to 1. */
        float wear;
        /** Coolant through its tubes, in mB per tick, and how warm; set by the reactor. */
        float coolant, coolantTemp = 20f;
        /** Steam made per tick, smoothed. */
        float made;
        private boolean lifted;
        private int joined;
        private float outThisSecond, inThisSecond, shownOut, shownIn;
        private final Pressure.Gate gate = new Pressure.Gate();

        public GeneratorBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.STEAM_GENERATOR_BE.get(), pos, state);
        }

        private GeneratorBlockEntity core() {
            return (GeneratorBlockEntity) main();
        }

        private int tubes() {
            return base() * (tall() - 2);
        }

        float room() {
            return Math.max(1, tubes()) * (float) WATER;
        }

        float level() {
            return formed() ? water / room() : 0f;
        }

        float pressure() {
            return formed() ? steam / (volume() * STEAM) : 0f;
        }

        boolean leaking() {
            return wear > TIGHT;
        }

        private boolean contaminated() {
            return dirt > water * DIRTY && dirt > 1f;
        }

        @Override
        void open() {
            if (steam > 50f && level instanceof ServerLevel server) {
                level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 2f, 0.5f);
                server.sendParticles(Criticality.STEAM_JET_PARTICLE.get(), worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, 40, 0.8, 1, 0.8, 0.3);
                if (contaminated()) Contamination.settleNear(server, worldPosition, 3, 0.3f, 80f);
            }
            water = steam = dirt = wear = made = coolant = 0f;
            temp = 20f;
            lifted = false;
            setChanged();
        }

        /** Heat the reactor's water gives it this tick, for a flow of coolant that carries so many HU per degree. */
        float take(float hot, float flow, float carries) {
            joined = 40;
            coolant = flow;
            coolantTemp = hot;
            float covered = Mth.clamp(level() * 1.5f, 0f, 1f);
            // Steam alone round the tubes cools them hardly at all; what the coolant cannot bring, they cannot pass on
            float through = TUBES * tubes() * Math.max(0.002f, covered) * (1f - 0.5f * wear);
            float heat = (hot - temp) / (1f / Math.max(0.001f, through) + 1f / Math.max(0.001f, carries));
            float holds = Math.max(5f, water * ReactorControllerBlockEntity.WATER_HEAT_CAPACITY);
            heat = Mth.clamp(heat, -0.2f * Math.abs(hot - temp) * holds, 0.5f * Math.abs(hot - temp) * holds);
            warm(heat);
            if (level() < DRY && hot > HOT) {
                boolean tight = !leaking();
                wear = Math.min(1f, wear + 1f / CRACK_TICKS);
                if (tight && leaking()) {
                    level.playSound(null, worldPosition, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 1.5f, 0.5f);
                    LogRecorder.event(level, worldPosition, LogRecorder.named(level, worldPosition), Component.translatable("criticality.log.tubes"));
                }
            }
            return heat;
        }

        /** Water the cracked tubes let through from the reactor, in mB this tick. */
        float seep(float reactorPressure) {
            // The reactor's 100 percent is more than twice this vessel's
            float more = reactorPressure * PrimaryLoop.TO_STEAM_SIDE - pressure();
            if (!leaking() || more <= 0f) return 0f;
            float in = Math.min(LEAK * wear * Mth.sqrt(Math.min(1f, more)), room() * 1.2f - water);
            if (in <= 0f) return 0f;
            water += in;
            dirt += in;
            return in;
        }

        /** Water and steam settle together, as in a reactor: boiling cools the water and raises the boiling point. */
        private void warm(float heat) {
            if (water <= 1f) {
                made *= 0.9f;
                return;
            }
            float holds = Math.max(5f, water * ReactorControllerBlockEntity.WATER_HEAT_CAPACITY), full = volume() * STEAM;
            temp += heat / holds;
            float boils = ReactorControllerBlockEntity.boilingPoint(steam / full);
            float slope = steam < full ? (ReactorControllerBlockEntity.boilingPoint(1f) - ReactorControllerBlockEntity.boilingPoint(0f)) / full : 0f;
            float change = (temp - boils) / (1f / holds + slope);
            change = change > 0f ? Math.min(change, water * SteamFluid.STEAM_PER_WATER) : Math.max(change, -steam);
            temp -= change / holds;
            water = Math.max(0f, water - change / SteamFluid.STEAM_PER_WATER);
            steam += change;
            made += (Math.max(0f, change) - made) * 0.1f;
        }

        @Override
        void work() {
            if (joined > 0) joined--;
            else {
                coolant = 0f;
                warm(-0.0005f * volume() * (temp - 20f));
            }
            float now = pressure();
            if (now > 0f && steam >= 1f) {
                // A pipe on top takes as much as one on a reactor's port
                int most = Math.round(ReactorPortBlockEntity.HIGH_FLOW * Mth.sqrt(Math.min(1f, now)));
                for (List<IndustrialPipes.Outlet> outlets : networks(BoxVessel.Part.TOP))
                    Pressure.byVessel(pressure(), 1f / (volume() * STEAM), () -> IndustrialPipes.push(level, outlets, steamOut, most));
            }
            lifted = lifted ? pressure() > SHUT : pressure() >= LIFT;
            if (lifted) safety();
            if (dirt > water) dirt = water;
            if (level.getGameTime() % 20 != 0) return;
            shownOut = outThisSecond / 20f;
            shownIn = inThisSecond / 20f;
            outThisSecond = inThisSecond = 0f;
            level.blockEntityChanged(worldPosition);
            sendData();
        }

        /** Its own safety valves on the roof: they never let it burst, but every bit of steam is water it no longer has. */
        private void safety() {
            float out = Math.min(steam, Math.max(50f, volume() * 40f));
            boolean dirty = contaminated();
            steam -= out;
            carryOff(out);
            if (!(level instanceof ServerLevel server) || level.getGameTime() % 4 != 0) return;
            double x = (lo.getX() + hi.getX() + 1) / 2.0, y = hi.getY() + 1.1, z = (lo.getZ() + hi.getZ() + 1) / 2.0;
            for (int i = 0; i < 3; i++) server.sendParticles(Criticality.STEAM_JET_PARTICLE.get(), x, y, z, 0, (level.random.nextFloat() - 0.5) * 0.2, 1, (level.random.nextFloat() - 0.5) * 0.2, 0.9);
            if (level.getGameTime() % 8 == 0) level.playSound(null, BlockPos.containing(x, y, z), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.5f, 0.6f);
            if (dirty && level.getGameTime() % 40 == 0) Contamination.settleNear(server, BlockPos.containing(x, y, z), 6, 0.3f, 80f);
        }

        /** Steam that leaves takes its share of the reactor water with it. */
        private void carryOff(float steamOut) {
            if (dirt > 0f) dirt = Math.max(0f, dirt - dirt / Math.max(1f, water + steam / SteamFluid.STEAM_PER_WATER) * steamOut / SteamFluid.STEAM_PER_WATER);
        }

        private final IFluidHandler steamOut = new IFluidHandler() {
            private Fluid kind(GeneratorBlockEntity be) {
                return be.contaminated() ? Criticality.STEAM_STILL.get() : Criticality.CLEAN_STEAM_STILL.get();
            }

            @Override public int getTanks() { return 1; }
            @Override public int getTankCapacity(int tank) { return Integer.MAX_VALUE; }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return false; }
            @Override public int fill(FluidStack resource, FluidAction action) { return 0; }

            @Override
            public FluidStack getFluidInTank(int tank) {
                GeneratorBlockEntity be = core();
                return be == null || be.steam < 1f ? FluidStack.EMPTY : new FluidStack(kind(be), (int) be.steam);
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                GeneratorBlockEntity be = core();
                return be != null && resource.getFluid() == kind(be) ? drain(resource.getAmount(), action) : FluidStack.EMPTY;
            }

            @Override
            public FluidStack drain(int most, FluidAction action) {
                GeneratorBlockEntity be = core();
                int out = be == null || level.isClientSide() ? 0 : (int) Math.min(most, be.steam);
                if (out <= 0) return FluidStack.EMPTY;
                FluidStack got = new FluidStack(kind(be), out);
                if (action.execute()) {
                    be.steam -= out;
                    be.carryOff(out);
                    be.outThisSecond += out;
                }
                return got;
            }
        };

        /** Feed water, into the middle: it stops by itself at the full mark. */
        private final IFluidHandler feed = new IFluidHandler() {
            @Override public int getTanks() { return 1; }
            @Override public int getTankCapacity(int tank) { return core() == null ? 0 : (int) core().room(); }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return ReactorPortBlockEntity.isFeedWater(stack); }

            @Override
            public FluidStack getFluidInTank(int tank) {
                GeneratorBlockEntity be = core();
                return be == null || be.water < 1f ? FluidStack.EMPTY
                        : new FluidStack(be.contaminated() ? Criticality.CONTAMINATED_WATER_STILL.get() : Fluids.WATER, (int) be.water);
            }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                GeneratorBlockEntity be = core();
                if (be == null || level.isClientSide() || !isFluidValid(0, resource)) return 0;
                long now = level.getGameTime();
                int in = Math.min(Pressure.against(be.pressure(), 0f, be.gate, now, resource.getAmount()), (int) Math.floor(be.room() - be.water));
                if (in <= 0) return 0;
                if (action.execute()) {
                    be.temp = (be.temp * be.water + 20f * in) / (be.water + in);
                    be.water += in;
                    if (resource.getFluid() == Criticality.CONTAMINATED_WATER_STILL.get()) be.dirt += in;
                    else if (resource.getFluid() == Criticality.LIGHT_WATER_STILL.get()) be.dirt += in * 0.1f;
                    be.inThisSecond += in;
                    be.gate.pass(now, in);
                }
                return in;
            }

            @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
            @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
        };

        @Override
        IFluidHandler handler() {
            return switch (part()) {
                case TOP -> steamOut;
                case MIDDLE -> feed;
                default -> IndustrialPipes.NOTHING;
            };
        }

        @Override
        public boolean running() {
            GeneratorBlockEntity be = core();
            return be != null && be.made >= 1f;
        }

        @Override
        public List<Meter> meters() {
            GeneratorBlockEntity be = core();
            if (be == null) be = this;
            float most = Math.max(1f, be.formed() ? be.tubes() * TUBES * 40f : 1f);
            return List.of(Metered.percent("generator_level", "LEVEL", be.level() * 100f, Scale.SUPPLY),
                    Metered.rate("generator_steam", "STEAM", be.made, most, Scale.LOAD),
                    Metered.percent("generator_pressure", "PRESS", be.pressure() * 100f, Scale.BUILDUP),
                    Metered.rate("generator_coolant", "COOL", be.coolant, IndustrialPumpBlockEntity.FULL_FLOW, Scale.PLAIN),
                    Metered.percent("generator_tubes", "LEAKS", be.wear * 100f, Scale.BUILDUP));
        }

        @Override
        void goggles(List<Component> tooltip) {
            tooltip.add(joined == 0 ? line("steam_generator.no_loop", ChatFormatting.GOLD)
                    : coolant <= PrimaryLoop.NATURAL + 1f ? line("steam_generator.natural", ChatFormatting.GOLD, Math.round(coolant), Math.round(coolantTemp))
                    : line("steam_generator.coolant", ChatFormatting.GRAY, Math.round(coolant), Math.round(coolantTemp)));
            tooltip.add(line("steam_generator.water", level() < DRY ? ChatFormatting.RED : level() < 0.4f ? ChatFormatting.GOLD : ChatFormatting.AQUA,
                    Math.round(level() * 100f), Math.round(temp), Math.round(shownIn)));
            tooltip.add(line("steam_generator.steam", pressure() > 1f ? ChatFormatting.RED : ChatFormatting.GRAY,
                    Math.round(made), Math.round(shownOut), Math.round(pressure() * 100f)));
            if (lifted) tooltip.add(line("steam_generator.lifted", ChatFormatting.RED));
            if (level() < DRY && joined > 0 && coolantTemp > HOT) tooltip.add(line("steam_generator.dry", ChatFormatting.RED));
            if (wear > 0f) {
                tooltip.add(line(leaking() ? "steam_generator.leaking" : "steam_generator.worn", leaking() ? ChatFormatting.RED : ChatFormatting.GOLD, Math.round(wear * 100f)));
                tooltip.add(line("steam_generator.plug", ChatFormatting.DARK_GRAY));
            }
            if (contaminated()) tooltip.add(line("steam_generator.contaminated", ChatFormatting.RED));
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (!isMain()) return;
            tag.putFloat("Water", water);
            tag.putFloat("Steam", steam);
            tag.putFloat("Temp", temp);
            tag.putFloat("Dirt", dirt);
            tag.putFloat("Wear", wear);
            tag.putFloat("Made", made);
            tag.putFloat("Coolant", coolant);
            tag.putFloat("CoolantTemp", coolantTemp);
            tag.putBoolean("Lifted", lifted);
            tag.putInt("Joined", joined);
            if (!clientPacket) return;
            tag.putFloat("Out", shownOut);
            tag.putFloat("In", shownIn);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            water = tag.getFloat("Water");
            steam = tag.getFloat("Steam");
            temp = tag.contains("Temp") ? tag.getFloat("Temp") : 20f;
            dirt = tag.getFloat("Dirt");
            wear = tag.getFloat("Wear");
            made = tag.getFloat("Made");
            coolant = tag.getFloat("Coolant");
            coolantTemp = tag.getFloat("CoolantTemp");
            lifted = tag.getBoolean("Lifted");
            joined = tag.getInt("Joined");
            if (!clientPacket) return;
            shownOut = tag.getFloat("Out");
            shownIn = tag.getFloat("In");
        }
    }
}
