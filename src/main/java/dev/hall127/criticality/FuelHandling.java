package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.INamedIconOptions;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour;
import com.simibubi.create.foundation.gui.AllIcons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Refuelling. A Refuelling Hatch in a reactor's lid, and the Fuel Handling Machine that sits on
 * it: a grapple on a mast hanging from a trolley that runs under the lid. With the reactor shut
 * down, every rod in, the fuel cold, no pressure and the vessel full of water (the water shields
 * the work), it opens the hatch and works column by column, as fuel assemblies are handled:
 * lifting rods out from the top down and lowering fresh ones in from the bottom up. Fresh rods
 * come from its input, spent ones go to its output, for funnels, chutes and belts.
 */
public final class FuelHandling {

    private FuelHandling() {}

    /** What the machine does in one outage. */
    public enum Mode implements INamedIconOptions {
        STOP(AllIcons.I_PAUSE),
        REFUEL_SPENT(AllIcons.I_REFRESH),
        REFUEL_THIRD(AllIcons.I_PRIORITY_HIGH),
        UNLOAD(AllIcons.I_CLEAR),
        LOAD(AllIcons.I_ADD);

        private final AllIcons icon;

        Mode(AllIcons icon) {
            this.icon = icon;
        }

        @Override
        public AllIcons getIcon() {
            return icon;
        }

        @Override
        public String getTranslationKey() {
            return "criticality.fuel_machine.mode." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** k past which loading stops: the core must stay well short of critical with every rod in. */
    static final float SHUTDOWN_MARGIN_K = 0.98f;
    static final int INPUT = 9, OUTPUT = 16;
    /** Ticks the grapple takes to grip or let go. */
    static final int ACT = 20;

    // ── Hatch ────────────────────────────────────────────────────────────────

    public static class HatchBlock extends Block {
        public static final BooleanProperty OPEN = BooleanProperty.create("open");

        public HatchBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(OPEN, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(OPEN);
        }
    }

    // ── Machine block ────────────────────────────────────────────────────────

    public static class MachineBlock extends DirectionalKineticBlock implements IBE<MachineBlockEntity> {

        public MachineBlock(Properties properties) {
            super(properties);
        }

        /** It stands on the hatch with its shaft on top, always. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, Direction.UP);
        }

        @Override
        public Direction.Axis getRotationAxis(BlockState state) {
            return Direction.Axis.Y;
        }

        @Override
        public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
            return face == Direction.UP;
        }

        /** A rod in hand goes into the input; an empty hand takes from the output. */
        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                  Player player, InteractionHand hand, BlockHitResult hit) {
            if (!(stack.getItem() instanceof FuelRodItem)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            MachineBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return ItemInteractionResult.FAIL;
            ItemStack left = be.automation.insertItem(0, stack.copy(), false);
            if (left.getCount() == stack.getCount()) return ItemInteractionResult.FAIL;
            if (!player.isCreative()) stack.setCount(left.getCount());
            return ItemInteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            MachineBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return InteractionResult.PASS;
            for (int i = INPUT + OUTPUT - 1; i >= 0; i--) {
                ItemStack out = be.inventory.extractItem(i, 64, false);
                if (out.isEmpty()) continue;
                if (!player.addItem(out)) Block.popResource(level, pos.above(), out);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        @Override
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof MachineBlockEntity be) {
                be.abort();
                for (int i = 0; i < INPUT + OUTPUT; i++) Block.popResource(level, pos, be.inventory.getStackInSlot(i));
            }
            super.onRemove(state, level, pos, newState, moving);
        }

        @Override
        public Class<MachineBlockEntity> getBlockEntityClass() {
            return MachineBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends MachineBlockEntity> getBlockEntityType() {
            return Criticality.FUEL_MACHINE_BE.get();
        }
    }

    // ── Machine block entity ─────────────────────────────────────────────────

    public static class MachineBlockEntity extends KineticBlockEntity implements IHaveGoggleInformation, RadiationSources.Shielded, MotorSupply.Wired {
        /** Shielded like a transfer cask: a tenth of what it holds gets out. */
        @Override
        public void emit(RadiationSources.Sink sink) {
            sink.leak(net.minecraft.world.phys.Vec3.atCenterOf(worldPosition), RadiationSources.rate(inventory) * 0.1f);
        }


        ScrollOptionBehaviour<Mode> mode;

        /** Slots 0..8 fresh rods in, 9..24 rods taken out. */
        final ItemStackHandler inventory = new ItemStackHandler(INPUT + OUTPUT) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return slot >= INPUT || stack.getItem() instanceof FuelRodItem && !stack.is(Criticality.SPENT_FUEL_ROD.get());
            }

            @Override
            protected void onContentsChanged(int slot) {
                setChanged();
                if (level != null && !level.isClientSide()) sendData();
            }
        };

        /** Funnels and chutes: fresh rods into the input, anything out of the output. */
        final IItemHandler automation = new IItemHandler() {
            @Override public int getSlots() { return INPUT + OUTPUT; }
            @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot); }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return slot < INPUT && inventory.isItemValid(slot, stack); }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (!inventory.isItemValid(0, stack)) return stack;
                ItemStack left = stack;
                for (int i = 0; i < INPUT && !left.isEmpty(); i++) left = inventory.insertItem(i, left, simulate);
                return left;
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return slot < INPUT ? ItemStack.EMPTY : inventory.extractItem(slot, amount, simulate);
            }
        };

        // The outage's plan: columns still to do, and the one being worked
        private final List<Long> columns = new ArrayList<>();
        /** The column being worked: its rods still to come out (top first), then the heights to fill (bottom first). */
        private final List<Integer> lift = new ArrayList<>(), fill = new ArrayList<>();
        private long column = Long.MIN_VALUE;
        /** Whether this outage's plan has been made; cleared once the reactor is no longer ready. */
        private boolean planned;
        String status = "idle";
        /** Rod counts for the goggles on the client. */
        int rodsIn, rodsOut;
        int done, total;

        // The move under way, synced for the renderer
        BlockPos target;
        boolean inserting;
        long startedAt;
        float ticksPerBlock = 4f;
        /** What the grapple carries: empty, or the rod going in, or the rod coming out once gripped. */
        ItemStack carried = ItemStack.EMPTY;
        private boolean acted;

        final MotorSupply supply = MotorSupply.of(8f, 64f);

        @Override
        public MotorSupply supply() {
            return supply;
        }

        public MachineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            super.addBehaviours(behaviours);
            mode = new ScrollOptionBehaviour<>(Mode.class,
                    Component.translatable("criticality.fuel_machine.mode"), this,
                    new CenteredSideValueBoxTransform((state, side) -> side.getAxis().isHorizontal()));
            mode.withCallback(i -> {
                planned = false;
                columns.clear();
            });
            behaviours.add(mode);
        }

        IItemHandler automation() {
            return automation;
        }

        BlockPos hatch() {
            return worldPosition.below();
        }

        ReactorControllerBlockEntity reactor() {
            if (level == null || !(level.getBlockState(hatch()).getBlock() instanceof HatchBlock)) return null;
            ReactorControllerBlockEntity r = ReactorControllerBlockEntity.around(level, hatch());
            return r != null && hatch().getY() == r.max().getY() + 1 ? r : null;
        }

        /** Why the reactor may not be opened now, or null when it may. */
        static String unsafe(ReactorControllerBlockEntity r) {
            if (r.mode != ReactorControllerBlockEntity.MODE_SHUTDOWN) return "not_shutdown";
            for (int i = 0; i < r.mapKind.length && i < r.mapRod.length; i++)
                if (r.mapKind[i] == ReactorControllerBlockEntity.MAP_ROD && !r.rodsIn(i)) return "rods_out";
            if (r.fuelTemp >= 100f) return "fuel_hot";
            if (r.pressure() > 0.01f) return "pressure";
            if (r.waterCapacity() <= 0 || !r.fuelCovered()) return "water_low";
            return null;
        }

        private float speedTicks() {
            float rpm = motorRpm();
            return rpm <= 0f ? 0f : Math.max(1f, 4f * 64f / rpm);
        }

        @Override
        public void tick() {
            super.tick();
            if (supply != null && level != null && level.isClientSide()) supply.spin();
            if (!(level instanceof ServerLevel server)) return;
            ReactorControllerBlockEntity r = reactor();
            String was = status;
            if (level.getGameTime() % 10 == 5) pushToPorts();
            if (target != null) {
                continueMove(server, r);
            } else if (level.getGameTime() % 10 == 0) {
                think(r);
            }
            if (!status.equals(was)) sendData();
        }

        /** What it lifts out goes straight into a Fuel Transfer Port beside it, if there is one. */
        private void pushToPorts() {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                if (!(level.getBlockEntity(worldPosition.relative(dir)) instanceof FuelTransfer.PortBlockEntity port)) continue;
                for (int i = INPUT; i < INPUT + OUTPUT; i++) {
                    ItemStack stack = inventory.getStackInSlot(i);
                    if (stack.isEmpty()) continue;
                    ItemStack left = port.automation().insertItem(0, stack.copy(), false);
                    if (left.getCount() != stack.getCount()) inventory.setStackInSlot(i, left);
                }
            }
        }

        /** Between moves: is it safe, is there work, and what next. */
        private void think(ReactorControllerBlockEntity r) {
            if (r == null) {
                status = level.getBlockState(hatch()).getBlock() instanceof HatchBlock ? "no_reactor" : "no_hatch";
                closeHatch();
                return;
            }
            String unsafe = unsafe(r);
            if (unsafe != null) {
                // The reactor has come back into service: the next outage gets a new plan
                if (!unsafe.equals("water_low")) planned = false;
                status = unsafe;
                closeHatch();
                return;
            }
            if (mode.get() == Mode.STOP) {
                status = "stopped";
                closeHatch();
                return;
            }
            if (speedTicks() <= 0f) {
                status = "no_power";
                return;
            }
            // Load, unload and replacing spent columns only ever pick columns still to do, so between
            // moves they look again: columns marked or rods fed after the outage began are taken
            // up. Replacing the most burnt third is once per outage, or it would never end
            if (!planned || mode.get() != Mode.REFUEL_THIRD && columns.isEmpty() && column == Long.MIN_VALUE) {
                int doneBefore = done, totalBefore = total;
                String statusBefore = status;
                boolean again = planned;
                plan(r);
                if (again) {
                    // Keep the outage's tally: new columns add to it, none leaves it as it was
                    done = doneBefore;
                    if (total > 0) total += totalBefore;
                    else { total = totalBefore; if (totalBefore > 0) status = statusBefore.equals("working") ? "done" : statusBefore; }
                }
            }
            if (!nextMove(r)) {
                if (status.equals("working")) status = "done";
                closeHatch();
            }
        }

        /** The columns this outage works, by mode. */
        private void plan(ReactorControllerBlockEntity r) {
            planned = true;
            columns.clear();
            lift.clear();
            fill.clear();
            column = Long.MIN_VALUE;
            done = 0;
            BlockPos min = r.min(), max = r.max();
            List<long[]> found = new ArrayList<>();   // {packed column, burnup x 1000}
            for (int x = min.getX(); x <= max.getX(); x++)
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    if (!r.insideColumn(x - min.getX(), z - min.getZ())) continue;
                    float sum = 0, most = 0;
                    int rods = 0;
                    for (int y = min.getY(); y <= max.getY(); y++)
                        if (level.getBlockEntity(new BlockPos(x, y, z)) instanceof FuelRodBlockEntity rod) {
                            sum += rod.burnup;
                            most = Math.max(most, rod.burnup);
                            rods++;
                        }
                    long packed = BlockPos.asLong(x, 0, z);
                    int columnIndex = (x - min.getX()) * (max.getZ() - min.getZ() + 1) + z - min.getZ();
                    switch (mode.get()) {
                        case REFUEL_SPENT -> { if (rods > 0 && most >= 1f) found.add(new long[]{packed, (long) (sum / rods * 1000)}); }
                        case REFUEL_THIRD, UNLOAD -> { if (rods > 0) found.add(new long[]{packed, (long) (sum / rods * 1000)}); }
                        case LOAD -> {
                            // A marked column that does not match its count: short of it (empty, or set
                            // higher since), or with rods above it (set lower since)
                            if (!r.fuelPlan.contains(columnIndex)) break;
                            int top = Math.min(max.getY(), min.getY() + r.fuelHeight(columnIndex) - 1);
                            for (int y = min.getY(); y <= max.getY(); y++) {
                                BlockState at = level.getBlockState(new BlockPos(x, y, z));
                                if (y <= top ? ReactorStructure.isFree(at) : at.getBlock() instanceof UraniumFuelRod) {
                                    found.add(new long[]{packed, 0});
                                    break;
                                }
                            }
                        }
                        default -> {}
                    }
                }
            // Most burnt first
            found.sort((a, b) -> Long.compare(b[1], a[1]));
            int count = found.size();
            if (mode.get() == Mode.REFUEL_THIRD) {
                // Only columns that have burnt at all, and a third of the core at most
                found.removeIf(c -> c[1] < 50);
                count = Math.min(found.size(), (int) Math.ceil(r.fuelBlocks > 0 ? countFuelColumns(r) / 3.0 : 0));
            }
            for (int i = 0; i < count; i++) columns.add(found.get(i)[0]);
            total = columns.size();
            status = total == 0 ? "nothing" : "working";
        }

        private int countFuelColumns(ReactorControllerBlockEntity r) {
            int n = 0;
            for (byte kind : r.mapKind) if (kind == ReactorControllerBlockEntity.MAP_FUEL) n++;
            return n;
        }

        /** Starts the next lift or fill; false when there is nothing it can do now. */
        private boolean nextMove(ReactorControllerBlockEntity r) {
            BlockPos min = r.min(), max = r.max();
            while (true) {
                if (column == Long.MIN_VALUE) {
                    if (columns.isEmpty()) return false;
                    column = columns.remove(0);
                    int x = BlockPos.getX(column), z = BlockPos.getZ(column);
                    lift.clear();
                    fill.clear();
                    List<Integer> heights = new ArrayList<>();
                    for (int y = max.getY(); y >= min.getY(); y--)
                        if (level.getBlockState(new BlockPos(x, y, z)).getBlock() instanceof UraniumFuelRod) heights.add(y);
                    if (mode.get() == Mode.LOAD) {
                        // From the floor up, as many rods as the column was set for on the map, or by
                        // default as long as the control rods
                        int columnIndex = (x - min.getX()) * (max.getZ() - min.getZ() + 1) + z - min.getZ();
                        int top = Math.min(max.getY(), min.getY() + r.fuelHeight(columnIndex) - 1);
                        // Rods above the count come out first, from the top down
                        for (int y : heights) if (y > top) lift.add(y);
                        for (int y = min.getY(); y <= top; y++)
                            if (ReactorStructure.isFree(level.getBlockState(new BlockPos(x, y, z)))) fill.add(y);
                    } else {
                        lift.addAll(heights);
                        if (mode.get() != Mode.UNLOAD) for (int i = heights.size() - 1; i >= 0; i--) fill.add(heights.get(i));
                    }
                }
                int x = BlockPos.getX(column), z = BlockPos.getZ(column);
                if (!lift.isEmpty()) {
                    if (firstFreeOutput() < 0) {
                        status = "output_full";
                        return false;
                    }
                    start(new BlockPos(x, lift.get(0), z), false, ItemStack.EMPTY);
                    return true;
                }
                if (!fill.isEmpty()) {
                    if (mode.get() == Mode.LOAD && r.kShutdown() > SHUTDOWN_MARGIN_K) {
                        status = "margin";
                        columns.clear();
                        fill.clear();
                        column = Long.MIN_VALUE;
                        return false;
                    }
                    ItemStack rod = takeFresh();
                    if (rod.isEmpty()) {
                        status = "input_empty";
                        return false;
                    }
                    start(new BlockPos(x, fill.get(0), z), true, rod);
                    return true;
                }
                done++;
                column = Long.MIN_VALUE;
            }
        }

        private int topOfFuel(ReactorControllerBlockEntity r) {
            int top = Integer.MIN_VALUE;
            BlockPos min = r.min(), max = r.max();
            for (BlockPos pos : BlockPos.betweenClosed(min, max))
                if (level.getBlockState(pos).getBlock() instanceof UraniumFuelRod) top = Math.max(top, pos.getY());
            return top == Integer.MIN_VALUE ? max.getY() - 1 : top;
        }

        private void start(BlockPos to, boolean in, ItemStack rod) {
            openHatch();
            target = to.immutable();
            inserting = in;
            carried = rod;
            acted = false;
            startedAt = level.getGameTime();
            ticksPerBlock = speedTicks();
            status = "working";
            setChanged();
            sendData();
        }

        /** Ticks the whole move takes: across, down, grip, up, back. */
        int duration() {
            return Math.round(2 * (across() + down()) * ticksPerBlock) + ACT;
        }

        float across() {
            return target == null ? 0 : (float) Math.sqrt(Math.pow(target.getX() - worldPosition.getX(), 2) + Math.pow(target.getZ() - worldPosition.getZ(), 2));
        }

        float down() {
            return target == null ? 0 : hatch().getY() - target.getY();
        }

        private void continueMove(ServerLevel server, ReactorControllerBlockEntity r) {
            // Interlock: anything going wrong stops the work at once
            String unsafe = r == null ? "no_reactor" : unsafe(r);
            if (unsafe != null || speedTicks() <= 0f) {
                status = unsafe != null ? unsafe : "no_power";
                abort();
                return;
            }
            long elapsed = level.getGameTime() - startedAt;
            int half = Math.round((across() + down()) * ticksPerBlock) + ACT / 2;
            if (!acted && elapsed >= half) {
                acted = true;
                if (inserting) insert(server);
                else remove(server);
                sendData();
            }
            if (elapsed >= duration()) {
                if (!carried.isEmpty()) {
                    // A rod brought up goes to the output
                    ItemStack left = carried;
                    for (int i = INPUT; i < INPUT + OUTPUT && !left.isEmpty(); i++) left = inventory.insertItem(i, left, false);
                    if (!left.isEmpty()) Block.popResource(level, worldPosition.above(), left);
                }
                carried = ItemStack.EMPTY;
                target = null;
                setChanged();
                sendData();
            }
        }

        private void remove(ServerLevel server) {
            if (!lift.isEmpty()) lift.remove(0);
            BlockState state = level.getBlockState(target);
            if (!(state.getBlock() instanceof UraniumFuelRod)) return;
            ItemStack rod = UraniumFuelRod.itemFor(state);
            if (level.getBlockEntity(target) instanceof FuelRodBlockEntity be) rod.applyComponents(be.collectComponents());
            level.setBlock(target, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            server.playSound(null, target, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 0.8f, 0.7f);
            carried = rod;
        }

        private void insert(ServerLevel server) {
            if (!fill.isEmpty()) fill.remove(0);
            if (!ReactorStructure.isFree(level.getBlockState(target))) {
                // Something took the place: the rod comes back up
                return;
            }
            level.setBlock(target, Criticality.URANIUM_FUEL_ROD.get().defaultBlockState(), Block.UPDATE_ALL);
            if (level.getBlockEntity(target) instanceof FuelRodBlockEntity be) be.fromItem(carried);
            server.playSound(null, target, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 0.8f, 0.7f);
            carried = ItemStack.EMPTY;
        }

        private ItemStack takeFresh() {
            for (int i = 0; i < INPUT; i++) {
                ItemStack out = inventory.extractItem(i, 1, false);
                if (!out.isEmpty()) return out;
            }
            return ItemStack.EMPTY;
        }

        private int firstFreeOutput() {
            for (int i = INPUT; i < INPUT + OUTPUT; i++) if (inventory.getStackInSlot(i).isEmpty()) return i;
            return -1;
        }

        /** Stops the move under way: whatever the grapple holds goes back into the machine. */
        void abort() {
            if (!carried.isEmpty() && level != null) {
                ItemStack left = carried;
                int from = inserting && !acted ? 0 : INPUT;
                for (int i = from; i < INPUT + OUTPUT && !left.isEmpty(); i++) left = inventory.insertItem(i, left, false);
                if (!left.isEmpty()) Block.popResource(level, worldPosition.above(), left);
                // A rod on its way in, not yet placed, is still to be placed
                if (inserting && !acted && target != null && !fill.contains(target.getY())) fill.add(0, target.getY());
                // A rod gripped on its way out is out; one not yet gripped stays to be lifted
                if (!inserting && !acted && target != null && !lift.contains(target.getY())) lift.add(0, target.getY());
            }
            carried = ItemStack.EMPTY;
            target = null;
            closeHatch();
            setChanged();
            sendData();
        }

        private void openHatch() {
            BlockState hatch = level.getBlockState(hatch());
            if (hatch.getBlock() instanceof HatchBlock && !hatch.getValue(HatchBlock.OPEN)) {
                level.setBlock(hatch(), hatch.setValue(HatchBlock.OPEN, true), Block.UPDATE_ALL);
                level.playSound(null, hatch(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 1f, 0.6f);
            }
        }

        private void closeHatch() {
            if (level == null) return;
            BlockState hatch = level.getBlockState(hatch());
            if (hatch.getBlock() instanceof HatchBlock && hatch.getValue(HatchBlock.OPEN)) {
                level.setBlock(hatch(), hatch.setValue(HatchBlock.OPEN, false), Block.UPDATE_ALL);
                level.playSound(null, hatch(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1f, 0.6f);
            }
        }

        /** Where the grapple is at this moment, from the machine's own block, for drawing. */
        float[] grapple(float partialTicks) {
            if (target == null || level == null) return null;
            float t = level.getGameTime() - startedAt + partialTicks;
            float a = across() * ticksPerBlock, d = down() * ticksPerBlock;
            float dx = target.getX() - worldPosition.getX(), dz = target.getZ() - worldPosition.getZ();
            // Share of the way across, and of the way down: from the top layer of the core (just
            // under the lid) to the target
            float h, v;
            if (t < a) { h = t / Math.max(1, a); v = 0; }
            else if (t < a + d) { h = 1; v = (t - a) / Math.max(1, d); }
            else if (t < a + d + ACT) { h = 1; v = 1; }
            else if (t < a + 2 * d + ACT) { h = 1; v = 1 - (t - a - d - ACT) / Math.max(1, d); }
            else { h = Math.max(0, 1 - (t - a - 2 * d - ACT) / Math.max(1, a)); v = 0; }
            boolean holding = inserting ? !acted : acted;
            // The bottom of the held rod, from the machine's own block: the top layer is two below
            return new float[]{dx * h, -2 - v * (down() - 1), dz * h, holding ? 1 : 0};
        }

        @Override
        protected AABB createRenderBoundingBox() {
            return new AABB(worldPosition).inflate(26, 18, 26);
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            String p = "criticality.fuel_machine.";
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.fuel_handling_machine")));
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "mode." + mode.get().name().toLowerCase(java.util.Locale.ROOT))
                    .withStyle(ChatFormatting.GRAY)));
            boolean bad = !status.equals("working") && !status.equals("done") && !status.equals("idle") && !status.equals("nothing") && !status.equals("stopped");
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "status." + status, done, total)
                    .withStyle(status.equals("working") ? ChatFormatting.GREEN : bad ? ChatFormatting.GOLD : ChatFormatting.GRAY)));
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "contents", rodsIn, rodsOut).withStyle(ChatFormatting.GRAY)));
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (supply != null) supply.write(tag, clientPacket);
            tag.putString("Status", status);
            int in = 0, out = 0;
            for (int i = 0; i < INPUT; i++) in += inventory.getStackInSlot(i).getCount();
            for (int i = INPUT; i < INPUT + OUTPUT; i++) out += inventory.getStackInSlot(i).getCount();
            tag.putInt("RodsIn", in);
            tag.putInt("RodsOut", out);
            tag.putInt("Done", done);
            tag.putInt("Total", total);
            if (target != null) {
                tag.putLong("Target", target.asLong());
                tag.putBoolean("Inserting", inserting);
                tag.putLong("StartedAt", startedAt);
                tag.putFloat("TicksPerBlock", ticksPerBlock);
                tag.putBoolean("Acted", acted);
                if (!carried.isEmpty()) tag.put("Carried", carried.save(registries));
            }
            if (!clientPacket) {
                tag.put("Inventory", inventory.serializeNBT(registries));
                tag.putLongArray("Columns", columns.stream().mapToLong(Long::longValue).toArray());
                tag.putIntArray("Lift", lift.stream().mapToInt(Integer::intValue).toArray());
                tag.putIntArray("Fill", fill.stream().mapToInt(Integer::intValue).toArray());
                tag.putLong("Column", column);
                tag.putBoolean("Planned", planned);
            }
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            if (supply != null) supply.read(tag, clientPacket);
            status = tag.contains("Status") ? tag.getString("Status") : "idle";
            rodsIn = tag.getInt("RodsIn");
            rodsOut = tag.getInt("RodsOut");
            done = tag.getInt("Done");
            total = tag.getInt("Total");
            if (tag.contains("Target")) {
                target = BlockPos.of(tag.getLong("Target"));
                inserting = tag.getBoolean("Inserting");
                startedAt = tag.getLong("StartedAt");
                ticksPerBlock = tag.getFloat("TicksPerBlock");
                acted = tag.getBoolean("Acted");
                carried = tag.contains("Carried") ? ItemStack.parseOptional(registries, tag.getCompound("Carried")) : ItemStack.EMPTY;
            } else {
                target = null;
                carried = ItemStack.EMPTY;
            }
            if (!clientPacket) {
                inventory.deserializeNBT(registries, tag.getCompound("Inventory"));
                columns.clear();
                for (long c : tag.getLongArray("Columns")) columns.add(c);
                lift.clear();
                for (int y : tag.getIntArray("Lift")) lift.add(y);
                fill.clear();
                for (int y : tag.getIntArray("Fill")) fill.add(y);
                column = tag.contains("Column") ? tag.getLong("Column") : Long.MIN_VALUE;
                planned = tag.getBoolean("Planned");
            }
        }
    }

    /** Lets Mechanical Arms feed the machine fresh rods and take out what it lifts. */
    public static class ArmPoint extends com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPointType {
        @Override
        public boolean canCreatePoint(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
            return state.getBlock() instanceof MachineBlock || state.getBlock() instanceof FuelTransfer.PortBlock
                    || state.getBlock() instanceof PoolCrane.CraneBlock || state.getBlock() instanceof SpentFuelRack.RackBlock
                    || state.getBlock() instanceof DryCask.CaskBlock;
        }

        @Override
        public com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint createPoint(
                net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
            return new com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint(this, level, pos, state);
        }
    }
}
