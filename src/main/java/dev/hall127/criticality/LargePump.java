package dev.hall127.criticality;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The big pumps of a plant, built rather than crafted whole, as in a real plant: a heavy electric
 * motor, 3x3 and two deep, of Pump Motor Casing with the Pump Motor Drive in the middle of its far
 * layer taking the shaft, bolted onto what it drives.
 *
 * <ul>
 * <li>A <b>Circulating Water Pump</b>: the motor stands on a 3x3x3 Pump Casing with nozzles on its
 * faces. It moves the condenser's cooling water, 24,000 mB a tick at 256 RPM, six Industrial
 * Pumps' worth for the stress of four and a half: a big pump does more for its power.</li>
 * <li>A <b>Reactor Internal Pump</b>: the motor sits against a Reactor Internal Pump in the
 * vessel wall, the impeller inside the vessel and the motor outside, as on a modern boiling water
 * reactor. It drives water through 512 blocks of fuel at 256 RPM.</li>
 * </ul>
 *
 * The drive is a panel target: a lever sets its throttle, a knob steps it, a button stops it,
 * which is how a boiling water reactor's power is trimmed with recirculation flow.
 */
public final class LargePump {

    private LargePump() {}

    /** A Circulating Water Pump's flow at full speed, and the speed. */
    static final int WATER_FLOW = 24_000;
    static final float FULL_SPEED = 256f;
    /** Stress units per RPM a motor puts on its shaft. */
    static final float STRESS = 36f;
    /** What one Reactor Internal Pump drives at full speed, in units of 256 fuel blocks served. */
    static final float INTERNAL_PUMP_SHARE = 2f;
    private static final int CHECK_TICKS = 40, REPORT_TICKS = 20;
    /** How far from its drive a motor and what it drives can reach. */
    static final int REACH = 6;

    // ── Plain parts ───────────────────────────────────────────────────────────

    /** The motor's frame: cooling fins along its axis, which is set as it is placed, like a log. */
    public static class MotorCasingBlock extends RotatedPillarBlock {
        public MotorCasingBlock(Properties properties) {
            super(properties);
        }
    }

    // ── Nozzle ────────────────────────────────────────────────────────────────

    /** Where pipes meet a pump casing: suction draws in, discharge pushes out. A wrench flips it. */
    public static class NozzleBlock extends DirectionalBlock implements IWrenchable {
        public enum Mode implements StringRepresentable {
            SUCTION, DISCHARGE;

            @Override
            public String getSerializedName() {
                return name().toLowerCase(java.util.Locale.ROOT);
            }
        }

        public static final EnumProperty<Mode> MODE = EnumProperty.create("mode", Mode.class);
        public static final com.mojang.serialization.MapCodec<NozzleBlock> CODEC = simpleCodec(NozzleBlock::new);

        public NozzleBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(MODE, Mode.SUCTION));
        }

        @Override
        protected com.mojang.serialization.MapCodec<? extends DirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, MODE);
        }

        /** It faces out of the face it was placed against: placed on a casing, it looks away from it. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getClickedFace());
        }

        @Override
        public InteractionResult onWrenched(BlockState state, UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            Mode next = state.getValue(MODE) == Mode.SUCTION ? Mode.DISCHARGE : Mode.SUCTION;
            if (!level.isClientSide()) {
                level.setBlockAndUpdate(pos, state.setValue(MODE, next));
                IndustrialPipes.changed();
                if (context.getPlayer() != null)
                    context.getPlayer().displayClientMessage(Component.translatable(
                            "criticality.pump_nozzle.mode." + next.getSerializedName()), true);
            }
            IWrenchable.playRotateSound(level, pos);
            return InteractionResult.SUCCESS;
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (!old.is(this)) IndustrialPipes.changed();
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            super.onRemove(state, level, pos, newState, moving);
            if (!newState.is(this)) IndustrialPipes.changed();
        }
    }

    // ── Reactor Internal Pump ─────────────────────────────────────────────────

    /** Part of a reactor wall: the impeller housing of an internal pump, driven by a motor outside it. */
    public static class HousingBlock extends Block implements EntityBlock {
        public HousingBlock(Properties properties) {
            super(properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new HousingBlockEntity(Criticality.REACTOR_INTERNAL_PUMP_BE.get(), pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return null;
        }
    }

    public static class HousingBlockEntity extends BlockEntity {
        public HousingBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        /** The motor driving it: a drive two blocks out on any side, facing away, built round it. */
        DriveBlockEntity drive() {
            if (level == null) return null;
            for (Direction d : Direction.values()) {
                BlockPos at = worldPosition.relative(d, 2);
                if (!level.isLoaded(at)) continue;
                if (level.getBlockEntity(at) instanceof DriveBlockEntity drive && drive.getBlockState().getValue(DriveBlock.FACING) == d
                        && drive.kind == Kind.REACTOR) return drive;
            }
            return null;
        }

        /** What it drives through the core now, in units of 256 fuel blocks served. */
        float circulation() {
            DriveBlockEntity drive = drive();
            return drive == null ? 0f : drive.circulation();
        }
    }

    // ── The motor's drive ─────────────────────────────────────────────────────

    enum Kind {NONE, WATER, REACTOR}

    /** Takes the shaft on its outer face; the motor and what it drives lie behind it. */
    public static class DriveBlock extends DirectionalKineticBlock implements IBE<DriveBlockEntity> {
        public DriveBlock(Properties properties) {
            super(properties);
        }

        /** Its shaft faces out of the face it was placed against. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getClickedFace());
        }

        @Override
        public Direction.Axis getRotationAxis(BlockState state) {
            return state.getValue(FACING).getAxis();
        }

        @Override
        public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
            return face == state.getValue(FACING);
        }

        @Override
        public Class<DriveBlockEntity> getBlockEntityClass() {
            return DriveBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends DriveBlockEntity> getBlockEntityType() {
            return Criticality.PUMP_MOTOR_DRIVE_BE.get();
        }
    }

    public static class DriveBlockEntity extends KineticBlockEntity implements PanelControls.Target, Metered, MotorSupply.Wired {
        Kind kind = Kind.NONE;
        /** What is wrong with the build, as a lang key and its arguments; empty when it works. */
        String problem = "criticality.large_pump.problem.unchecked";
        Object[] problemArgs = new Object[0];
        /** The panel throttle, in percent. */
        int throttle = 100;
        private final List<BlockPos> suction = new ArrayList<>(), discharge = new ArrayList<>();
        private int movedThisSecond;
        int flow;
        private long checkedAt = -CHECK_TICKS;
        /** Its terminals, with Create: Power Grid installed; null without. */
        final MotorSupply supply = MotorSupply.of(STRESS);

        @Override
        public MotorSupply supply() {
            return supply;
        }

        public DriveBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        /** What the shaft gives, as a share of full speed. */
        float shaftShare() {
            return isOverStressed() || supply != null && !supply.shaftAllowed ? 0f : Math.min(1f, Math.abs(getSpeed()) / FULL_SPEED);
        }

        /** How fast it turns, by shaft or by wire, as a share of full speed. */
        float speedShare() {
            float shaft = shaftShare();
            return supply == null ? shaft : Math.max(shaft, supply.share);
        }

        /** A Circulating Water Pump's flow this tick, in mB. */
        int capacity() {
            return kind != Kind.WATER ? 0 : Math.round(WATER_FLOW * speedShare() * throttle / 100f);
        }

        /** A Reactor Internal Pump's flow through the core, in units of 256 fuel blocks served. */
        float circulation() {
            return kind != Kind.REACTOR ? 0f : INTERNAL_PUMP_SHARE * speedShare() * throttle / 100f;
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null) return;
            if (level.isClientSide()) {
                if (supply != null) supply.spin();
                if (kind != Kind.NONE && speedShare() > 0f) PumpMotorSounds.update(this);
                return;
            }
            long now = level.getGameTime();
            // Not while the chunks around it are still loading: half a pump would read as broken
            if (now - checkedAt >= CHECK_TICKS && ready()) {
                checkedAt = now;
                check();
            }
            if (kind == Kind.WATER) movedThisSecond += pump(capacity());
            if (now % REPORT_TICKS == 0) {
                int f = Math.round(movedThisSecond / (float) REPORT_TICKS);
                movedThisSecond = 0;
                if (f != flow) {
                    flow = f;
                    sendData();
                }
            }
        }

        // ── The build ──

        /** Reads the motor behind the drive and what the motor drives. */
        void check() {
            Kind oldKind = kind;
            String oldProblem = problem;
            suction.clear();
            discharge.clear();
            kind = Kind.NONE;
            problemArgs = new Object[0];
            problem = read();
            if (kind != oldKind || !problem.equals(oldProblem)) sendData();
        }

        private String read() {
            Direction out = getBlockState().getValue(DriveBlock.FACING), in = out.getOpposite();
            Direction[] plane = plane(out);
            // The motor: this layer round the drive, and a full layer behind it
            for (int layer = 0; layer < 2; layer++) {
                BlockPos centre = worldPosition.relative(in, layer);
                for (int a = -1; a <= 1; a++)
                    for (int b = -1; b <= 1; b++) {
                        if (layer == 0 && a == 0 && b == 0) continue;
                        BlockPos p = centre.relative(plane[0], a).relative(plane[1], b);
                        if (!(level.getBlockState(p).getBlock() instanceof MotorCasingBlock)) return fail("motor", p);
                    }
            }
            BlockPos front = worldPosition.relative(in, 2);
            if (level.getBlockState(front).getBlock() instanceof HousingBlock) {
                kind = Kind.REACTOR;
                return "";
            }
            if (!isCasingPart(level.getBlockState(front))) return fail("nothing", front);
            // The pump casing: 3x3x3 straight on past the motor
            for (int layer = 2; layer <= 4; layer++) {
                BlockPos centre = worldPosition.relative(in, layer);
                for (int a = -1; a <= 1; a++)
                    for (int b = -1; b <= 1; b++) {
                        BlockPos p = centre.relative(plane[0], a).relative(plane[1], b);
                        BlockState state = level.getBlockState(p);
                        if (!isCasingPart(state)) return fail("casing", p);
                        if (state.getBlock() instanceof NozzleBlock) {
                            Direction face = state.getValue(NozzleBlock.FACING);
                            BlockPos beyond = p.relative(face);
                            if (face == out || inBox(beyond, in, plane)) return fail("nozzle_inward", p);
                            (state.getValue(NozzleBlock.MODE) == NozzleBlock.Mode.SUCTION ? suction : discharge).add(p.immutable());
                        }
                    }
            }
            if (suction.isEmpty() || discharge.isEmpty()) {
                suction.clear();
                discharge.clear();
                return "criticality.large_pump.problem.nozzles";
            }
            kind = Kind.WATER;
            return "";
        }

        private String fail(String key, BlockPos at) {
            problemArgs = new Object[]{at.getX(), at.getY(), at.getZ()};
            return "criticality.large_pump.problem." + key;
        }

        private static boolean isCasingPart(BlockState state) {
            return state.is(Criticality.PUMP_CASING.get()) || state.getBlock() instanceof NozzleBlock;
        }

        /** Whether p lies inside the pump casing box. */
        private boolean inBox(BlockPos p, Direction in, Direction[] plane) {
            BlockPos d = p.subtract(worldPosition);
            int along = d.getX() * in.getStepX() + d.getY() * in.getStepY() + d.getZ() * in.getStepZ();
            int a = d.getX() * plane[0].getStepX() + d.getY() * plane[0].getStepY() + d.getZ() * plane[0].getStepZ();
            int b = d.getX() * plane[1].getStepX() + d.getY() * plane[1].getStepY() + d.getZ() * plane[1].getStepZ();
            return along >= 2 && along <= 4 && Math.abs(a) <= 1 && Math.abs(b) <= 1;
        }

        /** Two directions across the axis. */
        private static Direction[] plane(Direction axis) {
            return switch (axis.getAxis()) {
                case X -> new Direction[]{Direction.UP, Direction.SOUTH};
                case Y -> new Direction[]{Direction.EAST, Direction.SOUTH};
                case Z -> new Direction[]{Direction.EAST, Direction.UP};
            };
        }

        // ── Pumping ──

        /** Whether every chunk the motor and what it drives could reach into is loaded and ticking. */
        private boolean ready() {
            if (!(level instanceof net.minecraft.server.level.ServerLevel server)) return true;
            BlockPos p = getBlockPos();
            for (int cx = (p.getX() - REACH) >> 4; cx <= (p.getX() + REACH) >> 4; cx++)
                for (int cz = (p.getZ() - REACH) >> 4; cz <= (p.getZ() + REACH) >> 4; cz++)
                    if (!server.shouldTickBlocksAt(net.minecraft.world.level.ChunkPos.asLong(cx, cz))) return false;
            return true;
        }

        /** Whether every nozzle found by the last look at the build is still there. */
        private boolean nozzlesStand() {
            for (BlockPos n : suction) if (!(level.getBlockState(n).getBlock() instanceof NozzleBlock)) return false;
            for (BlockPos n : discharge) if (!(level.getBlockState(n).getBlock() instanceof NozzleBlock)) return false;
            return true;
        }

        /** Draws from what the suction nozzles' pipes reach and pushes into what the discharge nozzles' reach. */
        private int pump(int budget) {
            if (budget <= 0) return 0;
            // A nozzle broken or blown up since the last look at the build: look again now, not up to
            // CHECK_TICKS later
            if (!nozzlesStand()) {
                check();
                if (kind != Kind.WATER) return 0;
            }
            Set<IndustrialPipes.Outlet> out = new LinkedHashSet<>();
            for (BlockPos n : discharge) out.addAll(IndustrialPipes.outlets(level, n, level.getBlockState(n).getValue(NozzleBlock.FACING)));
            if (out.isEmpty()) return 0;
            List<IndustrialPipes.Outlet> in = new java.util.ArrayList<>();
            for (BlockPos n : suction) in.addAll(IndustrialPipes.outlets(level, n, level.getBlockState(n).getValue(NozzleBlock.FACING)));
            return Pressure.byPump(() -> IndustrialPipes.pump(level, in, List.copyOf(out), budget));
        }

        // ── Panel target ──

        @Override
        public void set(int percent) {
            throttle = Math.max(0, Math.min(100, percent));
            setChanged();
            sendData();
        }

        @Override
        public void step(int direction) {
            set((Math.round(throttle / 10f) + direction) * 10);
        }

        @Override
        public void press() {
            set(throttle > 0 ? 0 : 100);
        }

        @Override
        public boolean working() {
            return running();
        }

        @Override
        public boolean on() {
            return throttle > 0;
        }

        @Override
        public Component targetName() {
            return Component.translatable(kind == Kind.REACTOR ? "criticality.large_pump.internal"
                    : kind == Kind.WATER ? "criticality.large_pump.water" : "block.criticality.pump_motor_drive");
        }

        /** A Machine Gauge on the motor: what it moves, its throttle, its speed and how hard it is pulling. */
        @Override
        public boolean running() {
            return speedShare() * throttle > 0f;
        }

        /** Only a Circulating Water Pump has a flow to measure; one inside a vessel always has water around it. */
        @Override
        public boolean moving() {
            return kind != Kind.WATER || flow > 0;
        }

        @Override
        public List<Meter> meters() {
            Meter moved = kind == Kind.REACTOR
                    ? new Meter("pump_core", "CORE", Math.round(circulation() * 256) + " fuel",
                            circulation() / INTERNAL_PUMP_SHARE, Metered.Scale.LOAD)
                    : Metered.rate("pump_flow", "FLOW", flow, WATER_FLOW, Metered.Scale.LOAD);
            float load = speedShare() * throttle / 100f;
            boolean over = isOverStressed() && load == 0f;
            List<Meter> all = new ArrayList<>(List.of(moved, Metered.percent("throttle", "THROT", throttle, Metered.Scale.PLAIN),
                    Metered.rpm(speedShare() * FULL_SPEED, FULL_SPEED),
                    new Meter("motor_load", "LOAD", over ? "OVER" : Math.round(load * 100) + "%", over ? 1f : load, Metered.Scale.BUILDUP)));
            if (supply != null) all.addAll(supply.meters());
            return all;
        }

        @Override
        public Component meteredName() {
            return targetName();
        }

        // ── Goggles and saving ──

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            String indent = "    ";
            tooltip.add(Component.literal(indent).append(targetName().copy().withStyle(ChatFormatting.WHITE)));
            if (!problem.isEmpty()) {
                tooltip.add(Component.literal(indent).append(Component.translatable(problem, problemArgs).withStyle(ChatFormatting.GOLD)));
                return GoggleText.wrap(tooltip);
            }
            if (kind == Kind.WATER)
                tooltip.add(Component.literal(indent).append(Component.translatable("criticality.large_pump.flow",
                        flow, capacity()).withStyle(ChatFormatting.GRAY)));
            else
                tooltip.add(Component.literal(indent).append(Component.translatable("criticality.large_pump.core",
                        Math.round(circulation() * 256)).withStyle(ChatFormatting.GRAY)));
            if (throttle < 100)
                tooltip.add(Component.literal(indent).append(Component.translatable("criticality.industrial_pump.throttle",
                        throttle).withStyle(throttle == 0 ? ChatFormatting.RED : ChatFormatting.GOLD)));
            if (speedShare() == 0f)
                tooltip.add(Component.literal(indent).append(Component.translatable("criticality.large_pump.stopped")
                        .withStyle(ChatFormatting.RED)));
            if (supply != null) supply.addToGoggles(tooltip, shaftShare() > 0f);
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            tag.putInt("Throttle", throttle);
            // Kept on save too, so a pump runs on from where it was while its world loads
            tag.putInt("Kind", kind.ordinal());
            if (supply != null) supply.write(tag, clientPacket);
            if (clientPacket) {
                tag.putString("Problem", problem);
                if (problemArgs.length == 3) tag.putIntArray("ProblemAt", new int[]{
                        (Integer) problemArgs[0], (Integer) problemArgs[1], (Integer) problemArgs[2]});
                tag.putInt("Flow", flow);
            }
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            throttle = tag.contains("Throttle") ? tag.getInt("Throttle") : 100;
            if (supply != null) supply.read(tag, clientPacket);
            kind = Kind.values()[Math.max(0, Math.min(Kind.values().length - 1, tag.getInt("Kind")))];
            if (clientPacket) {
                problem = tag.getString("Problem");
                int[] at = tag.getIntArray("ProblemAt");
                problemArgs = at.length == 3 ? new Object[]{at[0], at[1], at[2]} : new Object[0];
                flow = tag.getInt("Flow");
            }
        }
    }
}
