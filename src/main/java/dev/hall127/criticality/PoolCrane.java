package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.BlockGetter;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * The Spent Fuel Pool Crane. Two lines of Crane Rail run along opposite sides of the pool; the
 * crane stands at the start of one of them and runs on rotation. Its bridge rides the rails over
 * the water, a trolley runs along the bridge, and a grapple goes down to the Spent Fuel Racks on
 * the floor, however deep. Spent rods it is given go into the racks, the hottest spread apart;
 * rods that have cooled come back out to it, ready to go on. The rods stay under water all the
 * way, the water shielding them, as in real pools.
 */
public final class PoolCrane {

    private PoolCrane() {}

    static final int INPUT = 9, OUTPUT = 16;
    /** Longest rail, and widest span between the rails. */
    static final int MAX_LENGTH = 64, MAX_SPAN = 32;
    /** Deepest a rack can be under the rails. */
    static final int MAX_DEPTH = 32;
    /** Ticks the grapple takes to grip or let go. */
    static final int ACT = 16;

    // ── Rail ─────────────────────────────────────────────────────────────────

    public static class RailBlock extends Block {
        public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
        private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 6, 16);

        public RailBlock(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(AXIS);
        }

        /** Runs the way the player faces; next to a rail or the crane, it lines up with it. */
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockState next = context.getLevel().getBlockState(context.getClickedPos().relative(dir));
                if (next.getBlock() instanceof RailBlock && next.getValue(AXIS) == dir.getAxis()
                        || next.getBlock() instanceof CraneBlock)
                    return defaultBlockState().setValue(AXIS, dir.getAxis());
            }
            return defaultBlockState().setValue(AXIS, context.getHorizontalDirection().getAxis());
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }
    }

    // ── Crane block ──────────────────────────────────────────────────────────

    public static class CraneBlock extends DirectionalKineticBlock implements IBE<CraneBlockEntity> {

        public CraneBlock(Properties properties) {
            super(properties);
        }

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

        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                  Player player, InteractionHand hand, BlockHitResult hit) {
            if (!SpentFuelRack.accepts(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            CraneBlockEntity be = getBlockEntity(level, pos);
            if (be == null) return ItemInteractionResult.FAIL;
            ItemStack left = be.automation.insertItem(0, stack.copy(), false);
            if (left.getCount() == stack.getCount()) return ItemInteractionResult.FAIL;
            if (!player.isCreative()) stack.setCount(left.getCount());
            return ItemInteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            CraneBlockEntity be = getBlockEntity(level, pos);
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
            if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof CraneBlockEntity be) {
                for (int i = 0; i < INPUT + OUTPUT; i++) Block.popResource(level, pos, be.inventory.getStackInSlot(i));
                Block.popResource(level, pos, be.carried);
            }
            super.onRemove(state, level, pos, newState, moving);
        }

        @Override
        public Class<CraneBlockEntity> getBlockEntityClass() {
            return CraneBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends CraneBlockEntity> getBlockEntityType() {
            return Criticality.POOL_CRANE_BE.get();
        }
    }

    // ── Crane block entity ───────────────────────────────────────────────────

    public static class CraneBlockEntity extends KineticBlockEntity implements IHaveGoggleInformation, RadiationSources.Shielded, MotorSupply.Wired {
        /** Slots 0..8 rods to put away, 9..24 cooled fuel taken out. */
        final ItemStackHandler inventory = new ItemStackHandler(INPUT + OUTPUT) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return slot >= INPUT || stack.getItem() instanceof FuelRodItem;
            }

            @Override
            protected void onContentsChanged(int slot) {
                setChanged();
                if (level != null && !level.isClientSide()) sendData();
            }
        };

        /** Funnels, arms and chutes: rods in, cooled fuel out. */
        final IItemHandler automation = new IItemHandler() {
            @Override public int getSlots() { return INPUT + OUTPUT; }
            @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot); }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return slot < INPUT && stack.getItem() instanceof FuelRodItem; }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (!(stack.getItem() instanceof FuelRodItem)) return stack;
                ItemStack left = stack;
                for (int i = 0; i < INPUT && !left.isEmpty(); i++) left = inventory.insertItem(i, left, simulate);
                return left;
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return slot < INPUT ? ItemStack.EMPTY : inventory.extractItem(slot, amount, simulate);
            }
        };

        // The pool, as found: rail direction, span direction, length and width
        Direction along = null, across = null;
        int length, span;
        final List<BlockPos> racks = new ArrayList<>();
        String status = "idle";

        // The job under way, synced for the renderer. Positions are offsets from the crane:
        // s along the rails, t across, and the rack's depth below the rails
        BlockPos target;
        boolean placing;
        int targetSlot;
        long startedAt;
        float ticksPerBlock = 4f;
        ItemStack carried = ItemStack.EMPTY;
        private boolean acted;
        /** Where the bridge and trolley rest between jobs: beside the crane, over the near rail. */
        static final float restS = 1f, restT = 0f;

        final MotorSupply supply = MotorSupply.of(8f, 64f);

        @Override
        public MotorSupply supply() {
            return supply;
        }

        public CraneBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        IItemHandler automation() {
            return automation;
        }

        @Override
        public void tick() {
            super.tick();
            if (supply != null && level != null && level.isClientSide()) supply.spin();
            if (level == null || level.isClientSide()) return;
            String was = status;
            long now = level.getGameTime();
            if (now % 10 == 3) exchangeWithPorts();
            if (target != null) continueJob();
            else if (now % 20 == 0) think();
            if (!status.equals(was)) sendData();
        }

        /** Rods arriving at a Fuel Transfer Port beside it come in. Cooled fuel is left for funnels and arms: a port would send it back. */
        private void exchangeWithPorts() {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                if (!(level.getBlockEntity(worldPosition.relative(dir)) instanceof FuelTransfer.PortBlockEntity port)) continue;
                IItemHandler theirs = port.automation();
                for (int i = FuelTransfer.SEND; i < FuelTransfer.SEND + FuelTransfer.RECEIVED; i++) {
                    ItemStack offer = theirs.extractItem(i, 64, true);
                    if (offer.isEmpty() || !(offer.getItem() instanceof FuelRodItem)) continue;
                    ItemStack left = automation.insertItem(0, offer, false);
                    theirs.extractItem(i, offer.getCount() - left.getCount(), false);
                }
            }
        }

        /** Finds the rails and the racks under them. */
        void survey() {
            along = across = null;
            length = span = 0;
            racks.clear();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockState first = level.getBlockState(worldPosition.relative(dir));
                if (!(first.getBlock() instanceof RailBlock) || first.getValue(RailBlock.AXIS) != dir.getAxis()) continue;
                int n = 0;
                while (n < MAX_LENGTH && isRail(worldPosition.relative(dir, n + 1), dir.getAxis())) n++;
                // The other rail: the nearest parallel one across, as long as this
                for (Direction side : new Direction[]{dir.getClockWise(), dir.getCounterClockWise()}) {
                    for (int w = 2; w <= MAX_SPAN; w++) {
                        BlockPos start = worldPosition.relative(dir).relative(side, w);
                        if (!isRail(start, dir.getAxis())) continue;
                        int m = 0;
                        while (m < n && isRail(start.relative(dir, m), dir.getAxis())) m++;
                        if (m < 2) continue;
                        along = dir;
                        across = side;
                        length = m;
                        span = w;
                        break;
                    }
                    if (along != null) break;
                }
                if (along != null) break;
            }
            if (along == null) return;
            for (int s = 1; s <= length; s++)
                for (int t = 1; t < span; t++) {
                    BlockPos column = worldPosition.relative(along, s).relative(across, t);
                    for (int d = 1; d <= MAX_DEPTH; d++) {
                        BlockPos at = column.below(d);
                        BlockState state = level.getBlockState(at);
                        if (state.getBlock() instanceof SpentFuelRack.RackBlock) {
                            // A stack of racks is worked whole: the grapple reaches down through them
                            while (level.getBlockState(at).getBlock() instanceof SpentFuelRack.RackBlock && d <= MAX_DEPTH) {
                                racks.add(at.immutable());
                                at = at.below();
                                d++;
                            }
                            break;
                        }
                        if (!state.getFluidState().isEmpty() || state.isAir()) continue;
                        break;
                    }
                }
        }

        private boolean isRail(BlockPos pos, Direction.Axis axis) {
            BlockState state = level.getBlockState(pos);
            return state.getBlock() instanceof RailBlock && state.getValue(RailBlock.AXIS) == axis;
        }

        private float speedTicks() {
            float rpm = motorRpm();
            return rpm <= 0f ? 0f : Math.max(1f, 4f * 64f / rpm);
        }

        private void think() {
            survey();
            if (along == null) {
                status = "no_rails";
                return;
            }
            if (racks.isEmpty()) {
                status = "no_racks";
                return;
            }
            if (speedTicks() <= 0f) {
                status = "no_power";
                return;
            }
            // Put away first: hot rods should not wait in the open
            boolean full = false;
            for (int i = 0; i < INPUT; i++) {
                ItemStack stack = inventory.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                BlockPos rack = coolestRackWithRoom();
                if (rack == null) {
                    full = true;
                    break;
                }
                SpentFuelRack.RackBlockEntity be = (SpentFuelRack.RackBlockEntity) level.getBlockEntity(rack);
                start(rack, true, be.firstFree(), inventory.extractItem(i, 1, false));
                return;
            }
            // Then fetch what has cooled
            if (firstFreeOutput() >= 0)
                for (BlockPos rack : racks) {
                    if (!(level.getBlockEntity(rack) instanceof SpentFuelRack.RackBlockEntity be)) continue;
                    for (int slot = 0; slot < SpentFuelRack.SLOTS; slot++)
                        if (be.inventory.getStackInSlot(slot).is(Criticality.COOLED_SPENT_FUEL.get())) {
                            start(rack, false, slot, ItemStack.EMPTY);
                            return;
                        }
                }
            else if (!full) {
                status = "output_full";
                return;
            }
            status = full ? "racks_full" : "idle";
        }

        /** The rack under water with room whose rods give the least heat, so hot rods spread out. */
        private BlockPos coolestRackWithRoom() {
            BlockPos best = null;
            float bestHeat = Float.MAX_VALUE;
            long now = level.getGameTime();
            for (BlockPos rack : racks) {
                if (!(level.getBlockEntity(rack) instanceof SpentFuelRack.RackBlockEntity be) || !be.underWater()) continue;
                boolean room = false;
                float heat = 0f;
                for (int i = 0; i < SpentFuelRack.SLOTS; i++) {
                    ItemStack stack = be.inventory.getStackInSlot(i);
                    if (stack.isEmpty()) room = true;
                    FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
                    if (fuel != null) heat += fuel.decayAt(now);
                }
                if (room && heat < bestHeat) {
                    bestHeat = heat;
                    best = rack;
                }
            }
            return best;
        }

        private int firstFreeOutput() {
            for (int i = INPUT; i < INPUT + OUTPUT; i++) if (inventory.getStackInSlot(i).isEmpty()) return i;
            return -1;
        }

        private void start(BlockPos rack, boolean place, int slot, ItemStack rod) {
            target = rack.immutable();
            placing = place;
            targetSlot = slot;
            carried = rod;
            acted = false;
            startedAt = level.getGameTime();
            ticksPerBlock = speedTicks();
            status = "working";
            level.playSound(null, worldPosition, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 0.6f, 0.7f);
            setChanged();
            sendData();
        }

        /** Offsets of a rack from the crane: along the rails, across, and down from the rails. */
        float[] offsets(BlockPos rack) {
            if (along == null) return new float[]{0, 0, 1};
            BlockPos d = rack.subtract(worldPosition);
            float s = d.getX() * along.getStepX() + d.getZ() * along.getStepZ();
            float t = d.getX() * across.getStepX() + d.getZ() * across.getStepZ();
            return new float[]{s, t, -d.getY()};
        }

        // Phases: travel from rest to over the rack, lower, act, raise, travel back to rest
        private float travelTicks(float[] o) {
            return Math.max(Math.abs(o[0] - restS), Math.abs(o[1] - restT)) * ticksPerBlock;
        }

        private void continueJob() {
            if (!(level.getBlockEntity(target) instanceof SpentFuelRack.RackBlockEntity rack)) {
                abort();
                return;
            }
            float[] o = offsets(target);
            float a = travelTicks(o), d = o[2] * ticksPerBlock;
            long t = level.getGameTime() - startedAt;
            if (!acted && t >= a + d + ACT / 2f) {
                acted = true;
                if (placing) {
                    ItemStack left = rack.inventory.insertItem(targetSlot, carried, false);
                    if (!left.isEmpty()) left = rack.automation().insertItem(0, left, false);
                    carried = left;
                } else {
                    carried = rack.inventory.extractItem(targetSlot, 1, false);
                }
                level.playSound(null, target, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.5f, 0.6f);
                sendData();
            }
            if (t >= 2 * a + 2 * d + ACT) {
                // Back at rest: what it brought out goes to the output; anything it could not put down, back in
                if (!carried.isEmpty()) {
                    ItemStack left = carried;
                    int from = placing ? 0 : INPUT, to = placing ? INPUT : INPUT + OUTPUT;
                    for (int i = from; i < to && !left.isEmpty(); i++) left = inventory.insertItem(i, left, false);
                    if (!left.isEmpty()) Block.popResource(level, worldPosition.above(), left);
                }
                target = null;
                carried = ItemStack.EMPTY;
                status = "idle";
                setChanged();
                sendData();
            }
        }

        private void abort() {
            if (!carried.isEmpty()) {
                ItemStack left = carried;
                for (int i = 0; i < INPUT + OUTPUT && !left.isEmpty(); i++) left = inventory.insertItem(i, left, false);
                if (!left.isEmpty()) Block.popResource(level, worldPosition.above(), left);
            }
            target = null;
            carried = ItemStack.EMPTY;
            setChanged();
            sendData();
        }

        /**
         * Where the bridge, trolley and grapple are now, for drawing: {s, t, depth below the rails,
         * holding}. Between jobs it rests beside the crane, where it hands rods over.
         */
        float[] grapple(float partial) {
            if (target == null || level == null) return new float[]{restS, restT, 1f, 0f};
            float[] o = offsets(target);
            float a = travelTicks(o), d = o[2] * ticksPerBlock;
            float t = level.getGameTime() - startedAt + partial;
            float h, v;
            if (t < a) { h = t / Math.max(1, a); v = 0; }
            else if (t < a + d) { h = 1; v = (t - a) / Math.max(1, d); }
            else if (t < a + d + ACT) { h = 1; v = 1; }
            else if (t < a + 2 * d + ACT) { h = 1; v = 1 - (t - a - d - ACT) / Math.max(1, d); }
            else { h = Math.max(0, 1 - (t - a - 2 * d - ACT) / Math.max(1, a)); v = 0; }
            boolean holding = placing ? t < a + d + ACT / 2f : t >= a + d + ACT / 2f;
            // Out of the water the rod rides just under the surface: one block under the rails
            float depth = 1f + v * (o[2] - 1f);
            return new float[]{restS + (o[0] - restS) * h, restT + (o[1] - restT) * h, depth, holding ? 1f : 0f};
        }

        @Override
        public void emit(RadiationSources.Sink sink) {
            // Its casing shields a tenth through; a rod on the grapple is under water, which shields it
            sink.leak(Vec3.atCenterOf(worldPosition), RadiationSources.rate(inventory) * 0.1f);
            if (!carried.isEmpty() && target != null && along != null) {
                float[] g = grapple(0f);
                Vec3 at = Vec3.atCenterOf(worldPosition)
                        .add(Vec3.atLowerCornerOf(along.getNormal()).scale(g[0]))
                        .add(Vec3.atLowerCornerOf(across.getNormal()).scale(g[1]))
                        .add(0, -g[2], 0);
                sink.open(at, RadiationSources.rate(carried));
            }
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            String p = "criticality.pool_crane.";
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.pool_crane")));
            boolean bad = !status.equals("working") && !status.equals("idle");
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "status." + status)
                    .withStyle(status.equals("working") ? ChatFormatting.GREEN : bad ? ChatFormatting.GOLD : ChatFormatting.GRAY)));
            if (along != null)
                tooltip.add(Component.literal("    ").append(Component.translatable(p + "pool", length, span - 1, clientRacks)
                        .withStyle(ChatFormatting.GRAY)));
            tooltip.add(Component.literal("    ").append(Component.translatable(p + "contents", clientIn, clientOut).withStyle(ChatFormatting.GRAY)));
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            if (supply != null) supply.addToGoggles(tooltip, shaftRpm() > 0f);
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected AABB createRenderBoundingBox() {
            return new AABB(worldPosition).inflate(MAX_LENGTH);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (supply != null) supply.write(tag, clientPacket);
            tag.putString("Status", status);
            if (along != null) {
                tag.putInt("Along", along.get3DDataValue());
                tag.putInt("Across", across.get3DDataValue());
                tag.putInt("Length", length);
                tag.putInt("Span", span);
                tag.putInt("Racks", racks.size());
            }
            if (target != null) {
                tag.putLong("Target", target.asLong());
                tag.putBoolean("Placing", placing);
                tag.putInt("Slot", targetSlot);
                tag.putLong("StartedAt", startedAt);
                tag.putFloat("TicksPerBlock", ticksPerBlock);
                tag.putBoolean("Acted", acted);
                if (!carried.isEmpty()) tag.put("Carried", carried.save(registries));
            }
            int in = 0, out = 0;
            for (int i = 0; i < INPUT; i++) in += inventory.getStackInSlot(i).getCount();
            for (int i = INPUT; i < INPUT + OUTPUT; i++) out += inventory.getStackInSlot(i).getCount();
            tag.putInt("RodsIn", in);
            tag.putInt("RodsOut", out);
            if (!clientPacket) tag.put("Inventory", inventory.serializeNBT(registries));
        }

        /** Client copies of the counts, for the goggles. */
        int clientIn, clientOut, clientRacks;

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            if (supply != null) supply.read(tag, clientPacket);
            status = tag.contains("Status") ? tag.getString("Status") : "idle";
            if (tag.contains("Along")) {
                along = Direction.from3DDataValue(tag.getInt("Along"));
                across = Direction.from3DDataValue(tag.getInt("Across"));
                length = tag.getInt("Length");
                span = tag.getInt("Span");
                clientRacks = tag.getInt("Racks");
            } else {
                along = across = null;
            }
            if (tag.contains("Target")) {
                target = BlockPos.of(tag.getLong("Target"));
                placing = tag.getBoolean("Placing");
                targetSlot = tag.getInt("Slot");
                startedAt = tag.getLong("StartedAt");
                ticksPerBlock = tag.getFloat("TicksPerBlock");
                acted = tag.getBoolean("Acted");
                carried = tag.contains("Carried") ? ItemStack.parseOptional(registries, tag.getCompound("Carried")) : ItemStack.EMPTY;
            } else {
                target = null;
                carried = ItemStack.EMPTY;
            }
            clientIn = tag.getInt("RodsIn");
            clientOut = tag.getInt("RodsOut");
            if (!clientPacket) inventory.deserializeNBT(registries, tag.getCompound("Inventory"));
        }
    }
}
