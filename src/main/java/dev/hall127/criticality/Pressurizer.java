package dev.hall127.criticality;

import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * What makes a boiling water reactor a pressurised one: a tall tank half full of water with steam
 * over it, joined to the reactor by a pipe at its bottom. The steam is the only gas in the whole
 * reactor, so its pressure is the pressure everywhere. Heaters boil a little of the water to raise
 * it; cold water sprayed in at the top condenses some of the steam and lowers it.
 *
 * <p>The sums are the reactor's to do ({@link PrimaryLoop}), since both share one pressure.
 */
final class Pressurizer {

    private Pressurizer() {}

    /** Shares of the pressure a vessel is built for: where the heaters hold it, where the spray starts, and where it is fully open. */
    static final float HOLD = 0.90f, SPRAY_FROM = 0.92f, SPRAY_FULL = 0.95f;
    /** Where a Relief Valve on it opens, and shuts again. */
    static final float RELIEF = 1.05f, RESEAT = 0.98f;
    /** Spray at most, in mB per tick for each block of the vessel's base. */
    private static final int SPRAY = 40;
    /** Below this level the heaters stand dry and switch off; above this one the spray stays shut. */
    static final float HEATERS_DRY = 0.1f, SPRAY_STOP = 0.85f;
    static final int ROOM = 1000;

    public static class PressurizerBlock extends BoxVessel.VesselBlock<PressurizerBlockEntity> {
        public PressurizerBlock(Properties properties) {
            super(properties);
        }

        @Override
        public Class<PressurizerBlockEntity> getBlockEntityClass() {
            return PressurizerBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends PressurizerBlockEntity> getBlockEntityType() {
            return Criticality.PRESSURIZER_BE.get();
        }
    }

    public static class PressurizerBlockEntity extends BoxVessel.VesselBlockEntity {
        /** In mB, and in degrees; the steam in the same measure as the reactor's. */
        float water, steam, temp = 20f;
        /** As the reactor last worked it out. */
        float pressure;
        /** Heat its heaters gave this tick, in HU, and how many there are. */
        float heating;
        int heaters;
        /** Whether a reactor has it on its ports; counts down so that it is noticed when that ends. */
        private int joined;
        private long tick = Long.MIN_VALUE;
        private int sprayed;
        /** Water sprayed in that has yet to meet the steam. */
        float spray;
        private float sprayRate, ventRate, shownVent, shownSpray;

        public PressurizerBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.PRESSURIZER_BE.get(), pos, state);
        }

        PressurizerBlockEntity core() {
            return (PressurizerBlockEntity) main();
        }

        float room() {
            return volume() * (float) ROOM;
        }

        float level() {
            return room() <= 0 ? 0f : Mth.clamp(water * PrimaryLoop.swell(temp) / room(), 0f, 1f);
        }

        void joined(float pressure) {
            this.pressure = pressure;
            joined = 20;
        }

        @Override
        void open() {
            if (steam > 50f && level != null) {
                level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 2f, 0.5f);
                if (level instanceof net.minecraft.server.level.ServerLevel server) {
                    server.sendParticles(Criticality.STEAM_JET_PARTICLE.get(), worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, 40, 0.8, 1, 0.8, 0.3);
                    Contamination.settleNear(server, worldPosition, 3, 0.5f, 80f);
                }
            }
            water = steam = pressure = spray = 0f;
            temp = 20f;
            setChanged();
        }

        /** What the heaters give this tick: only while the pressure is low, and none once they stand dry. */
        float heat() {
            float wanted = level() <= HEATERS_DRY ? 0f : Mth.clamp((HOLD + 0.005f - pressure) / 0.01f, 0f, 1f);
            float sum = 0f;
            int count = 0;
            for (BlockPos p : BlockPos.betweenClosed(lo.getX() - 1, lo.getY(), lo.getZ() - 1, hi.getX() + 1, lo.getY(), hi.getZ() + 1)) {
                if (within(p) || !level.isLoaded(p) || !(level.getBlockEntity(p) instanceof HeaterBlockEntity heater) || heater.on() != this) continue;
                count++;
                sum += heater.heat(wanted);
            }
            heaters = count;
            return heating = sum;
        }

        @Override
        void work() {
            if (joined > 0) joined--;
            else if (pressure > 0f || steam > 0f) {
                // On nothing, it only cools down
                steam = Math.max(0f, steam * 0.99f - 1f);
                pressure = steam <= 0f ? 0f : pressure * 0.99f;
                temp += (20f - temp) * 0.002f;
            }
            if (pressure > 0f) {
                float most = Pressure.FULL_FLOW * Mth.sqrt(Math.min(1f, pressure));
                for (List<IndustrialPipes.Outlet> outlets : networks(BoxVessel.Part.TOP)) {
                    int out = (int) Math.min(most, steam);
                    if (out <= 0) break;
                    ventRate += Pressure.byVessel(pressure, 1f / Math.max(1f, room() * PrimaryLoop.STEAM_ROOM), () ->
                            IndustrialPipes.push(level, outlets, new SteamOut(), out));
                }
            }
            long time = level.getGameTime();
            if (time % 20 == 0) {
                shownVent = ventRate / 20f;
                shownSpray = sprayRate / 20f;
                ventRate = sprayRate = 0f;
                level.blockEntityChanged(worldPosition);
                sendData();
            }
        }

        /** Lets steam go, for a pipe on top or a Relief Valve; filled right up it spits water with it. */
        int release(int most) {
            int out = (int) Math.min(most, steam);
            steam -= out;
            if (level() > 0.97f) water = Math.max(0f, water - out / 2f);
            return out;
        }

        /** Its steam, as the pipes on its top see it. */
        private final class SteamOut implements IFluidHandler {
            @Override public int getTanks() { return 1; }
            @Override public FluidStack getFluidInTank(int tank) { return (int) steam <= 0 ? FluidStack.EMPTY : new FluidStack(Criticality.STEAM_STILL.get(), (int) steam); }
            @Override public int getTankCapacity(int tank) { return Integer.MAX_VALUE; }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return false; }
            @Override public int fill(FluidStack resource, FluidAction action) { return 0; }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                return resource.getFluid() == Criticality.STEAM_STILL.get() ? drain(resource.getAmount(), action) : FluidStack.EMPTY;
            }

            @Override
            public FluidStack drain(int most, FluidAction action) {
                int out = action.execute() ? release(most) : (int) Math.min(most, steam);
                return out <= 0 ? FluidStack.EMPTY : new FluidStack(Criticality.STEAM_STILL.get(), out);
            }
        }

        private final Pressure.Gate gate = new Pressure.Gate();

        /** Water in at the top: the spray, which opens by itself while the pressure is high. */
        private final IFluidHandler nozzle = new IFluidHandler() {
            @Override public int getTanks() { return 1; }
            @Override public FluidStack getFluidInTank(int tank) { return FluidStack.EMPTY; }
            @Override public int getTankCapacity(int tank) { return ROOM; }
            @Override public boolean isFluidValid(int tank, FluidStack stack) { return ReactorPortBlockEntity.isFeedWater(stack); }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                PressurizerBlockEntity be = core();
                if (be == null || level.isClientSide() || !isFluidValid(0, resource) || be.joined == 0
                        || be.pressure < SPRAY_FROM || be.level() > SPRAY_STOP) return 0;
                long now = level.getGameTime();
                int most = Math.round(SPRAY * be.base() * Mth.clamp((be.pressure - SPRAY_FROM) / (SPRAY_FULL - SPRAY_FROM), 0.1f, 1f)) - (be.tick == now ? be.sprayed : 0);
                int in = Pressure.against(be.pressure, 0f, be.gate, now, Math.min(most, resource.getAmount()));
                if (in <= 0) return 0;
                if (action.execute()) {
                    be.sprayed = (be.tick == now ? be.sprayed : 0) + in;
                    be.tick = now;
                    be.spray += in;
                    be.sprayRate += in;
                    be.gate.pass(now, in);
                }
                return in;
            }

            @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
            @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
        };

        @Override
        IFluidHandler handler() {
            return part() == BoxVessel.Part.TOP ? nozzle : IndustrialPipes.NOTHING;
        }

        @Override
        public boolean running() {
            PressurizerBlockEntity be = core();
            return be != null && be.pressure > 0.02f;
        }

        @Override
        public List<Meter> meters() {
            PressurizerBlockEntity be = core();
            float p = be == null ? 0f : be.pressure, l = be == null ? 0f : be.level(), h = be == null ? 0f : be.heating;
            return List.of(Metered.percent("pressurizer_pressure", "PRESS", p * 100f, Scale.BUILDUP),
                    Metered.percent("pressurizer_level", "LEVEL", l * 100f, Scale.PLAIN),
                    Metered.percent("pressurizer_heat", "HEAT", be == null || be.heaters == 0 ? 0f : h / (be.heaters * HeaterBlockEntity.HEAT) * 100f, Scale.LOAD));
        }

        @Override
        void goggles(List<Component> tooltip) {
            if (joined == 0) {
                tooltip.add(line("pressurizer.alone", ChatFormatting.GOLD));
                return;
            }
            tooltip.add(line("pressurizer.pressure", pressure > 1.05f || pressure < 0.7f ? ChatFormatting.RED : pressure > 0.95f || pressure < 0.85f ? ChatFormatting.GOLD : ChatFormatting.GREEN,
                    Math.round(pressure * 100f), Math.round(PrimaryLoop.boilingPoint(pressure))));
            tooltip.add(line("pressurizer.level", level() < HEATERS_DRY || level() > 0.9f ? ChatFormatting.RED : ChatFormatting.AQUA, Math.round(level() * 100f)));
            tooltip.add(heaters == 0 ? line("pressurizer.no_heaters", ChatFormatting.GOLD)
                    : level() <= HEATERS_DRY ? line("pressurizer.heaters_dry", ChatFormatting.RED)
                    : line("pressurizer.heaters", ChatFormatting.GRAY, heaters, Math.round(heating)));
            if (shownSpray >= 0.5f) tooltip.add(line("pressurizer.spray", ChatFormatting.AQUA, Math.round(shownSpray)));
            if (shownVent >= 0.5f) tooltip.add(line("pressurizer.venting", ChatFormatting.RED, Math.round(shownVent)));
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (!isMain()) return;
            tag.putFloat("Water", water);
            tag.putFloat("Steam", steam);
            tag.putFloat("Temp", temp);
            tag.putFloat("Pressure", pressure);
            tag.putFloat("Spray", spray);
            tag.putInt("Joined", joined);
            if (!clientPacket) return;
            tag.putFloat("Heating", heating);
            tag.putInt("Heaters", heaters);
            tag.putFloat("SprayRate", shownSpray);
            tag.putFloat("VentRate", shownVent);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            water = tag.getFloat("Water");
            steam = tag.getFloat("Steam");
            temp = tag.contains("Temp") ? tag.getFloat("Temp") : 20f;
            pressure = tag.getFloat("Pressure");
            spray = tag.getFloat("Spray");
            joined = tag.getInt("Joined");
            if (!clientPacket) return;
            heating = tag.getFloat("Heating");
            heaters = tag.getInt("Heaters");
            shownSpray = tag.getFloat("SprayRate");
            shownVent = tag.getFloat("VentRate");
        }
    }

    // ── Heaters ──────────────────────────────────────────────────────────────

    public static class HeaterBlock extends HorizontalKineticBlock implements IBE<HeaterBlockEntity> {
        private static final VoxelShape SHAPE = Shapes.or(box(0, 0, 0, 16, 3, 16), box(2, 3, 0, 14, 14, 2),
                box(2, 3, 2, 14, 12, 13), box(3, 11, 3, 13, 15, 11), box(3, 3, 13, 13, 11, 15), box(0, 3, 3, 2, 13, 13), box(14, 3, 3, 16, 13, 13));
        private static final java.util.Map<Direction, VoxelShape> SHAPES = net.minecraft.Util.make(new java.util.EnumMap<>(Direction.class), all -> {
            for (Direction d : Direction.Plane.HORIZONTAL) all.put(d, turned(d));
        });

        /** SHAPE, drawn facing north, turned to face another way. */
        private static VoxelShape turned(Direction way) {
            VoxelShape[] out = {Shapes.empty()};
            SHAPE.forAllBoxes((x0, y0, z0, x1, y1, z1) -> out[0] = Shapes.or(out[0], switch (way) {
                case SOUTH -> Shapes.box(1 - x1, y0, 1 - z1, 1 - x0, y1, 1 - z0);
                case EAST -> Shapes.box(1 - z1, y0, x0, 1 - z0, y1, x1);
                case WEST -> Shapes.box(z0, y0, 1 - x1, z1, y1, 1 - x0);
                default -> Shapes.box(x0, y0, z0, x1, y1, z1);
            }));
            return out[0];
        }

        public HeaterBlock(Properties properties) {
            super(properties);
        }

        /** Its rods away from the player, into the vessel clicked, or towards them when sneaking. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            for (Direction d : Direction.Plane.HORIZONTAL)
                if (context.getLevel().getBlockState(context.getClickedPos().relative(d)).getBlock() instanceof PressurizerBlock)
                    return defaultBlockState().setValue(HORIZONTAL_FACING, d);
            Direction way = context.getHorizontalDirection();
            boolean back = context.getPlayer() != null && context.getPlayer().isShiftKeyDown();
            return defaultBlockState().setValue(HORIZONTAL_FACING, back ? way.getOpposite() : way);
        }

        @Override
        public Direction.Axis getRotationAxis(BlockState state) {
            return state.getValue(HORIZONTAL_FACING).getClockWise().getAxis();
        }

        @Override
        public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
            return face.getAxis() == getRotationAxis(state);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPES.get(state.getValue(HORIZONTAL_FACING));
        }

        @Override
        public Class<HeaterBlockEntity> getBlockEntityClass() {
            return HeaterBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends HeaterBlockEntity> getBlockEntityType() {
            return Criticality.PRESSURIZER_HEATER_BE.get();
        }
    }

    public static class HeaterBlockEntity extends KineticBlockEntity implements Metered, MotorSupply.Wired {
        /** Heat at full speed, in HU per tick, and what that costs in SU per RPM. */
        static final float HEAT = 40f, STRESS = 8f, FULL_SPEED = 256f;
        final MotorSupply supply = MotorSupply.of(STRESS);
        private float share, shown;

        public HeaterBlockEntity(BlockPos pos, BlockState state) {
            super(Criticality.PRESSURIZER_HEATER_BE.get(), pos, state);
        }

        @Override
        public MotorSupply supply() {
            return supply;
        }

        /** The vessel its rods stand in, or null; only the bottom layer has room for them. */
        PressurizerBlockEntity on() {
            BlockPos at = worldPosition.relative(getBlockState().getValue(HorizontalKineticBlock.HORIZONTAL_FACING));
            return level != null && level.isLoaded(at) && level.getBlockEntity(at) instanceof PressurizerBlockEntity be && be.part() == BoxVessel.Part.BOTTOM ? be.core() : null;
        }

        float power() {
            return HEAT * Math.min(1f, motorRpm() / FULL_SPEED);
        }

        private float heat(float wanted) {
            share = wanted;
            return power() * wanted;
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null) return;
            if (supply != null && level.isClientSide()) supply.spin();
            if (level.isClientSide() || level.getGameTime() % 20 != 0) return;
            PressurizerBlockEntity vessel = on();
            float now = vessel == null ? -1f : Math.round(power() * share);
            if (now == shown) return;
            shown = now;
            sendData();
        }

        @Override
        public boolean running() {
            return shown > 0f;
        }

        @Override
        public List<Meter> meters() {
            List<Meter> all = new java.util.ArrayList<>(List.of(
                    Metered.percent("heater_load", "HEAT", Math.max(0f, shown) / HEAT * 100f, Scale.LOAD), Metered.rpm(motorRpm(), FULL_SPEED)));
            if (supply != null) all.addAll(supply.meters());
            return all;
        }

        @Override
        public Component meteredName() {
            return getBlockState().getBlock().getName();
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
            tooltip.add(Component.literal("    ").append(shown < 0f
                    ? Component.translatable("criticality.pressurizer_heater.nowhere").withStyle(ChatFormatting.RED)
                    : Component.translatable("criticality.pressurizer_heater.heat", Math.round(shown), Math.round(power())).withStyle(ChatFormatting.GRAY)));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (supply != null) supply.write(tag, clientPacket);
            if (clientPacket) tag.putFloat("Shown", shown);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            if (supply != null) supply.read(tag, clientPacket);
            if (clientPacket) shown = tag.getFloat("Shown");
        }
    }
}
