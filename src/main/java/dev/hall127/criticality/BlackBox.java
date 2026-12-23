package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The reactor's black box: fixed to the outside of a reactor wall, it records the last six
 * minutes of readings and a log of what happened. When the reactor blows apart it is thrown far
 * from the wreck, unbroken, with the cause and what led to it written down. A Black Box Locator
 * beeps faster the closer it gets to one.
 */
public final class BlackBox {

    private BlackBox() {}

    /** One sample every second, six minutes of them. */
    static final int EVERY = 20, SAMPLES = 360, EVENTS = 48;
    /** The channels recorded, in order. */
    static final String[] CHANNELS = {"fuel", "pressure", "water", "heat", "xenon", "rods", "k"};
    static final int FUEL = 0, PRESSURE = 1, WATER = 2, HEAT = 3, XENON = 4, RODS = 5, K = 6;

    private static final Set<BoxBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>());
    /** Black boxes holding a destroyed reactor's record, lying in the world: what locators hear. */
    static final Set<ItemEntity> BEACONS = Collections.newSetFromMap(new WeakHashMap<>());

    static boolean isRecord(ItemStack stack) {
        return stack.getItem() instanceof BoxItem && record(stack).contains("Cause");
    }

    static CompoundTag record(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound("Record");
    }

    // ── The reactor blew apart ────────────────────────────────────────────────

    /**
     * Called by the reactor as it is destroyed, before its readings are wiped: every black box
     * fixed to it writes down why, and is flung far from the wreck.
     */
    static void reactorDestroyed(ReactorControllerBlockEntity reactor, boolean meltdown, float pressure) {
        Level level = reactor.getLevel();
        if (!(level instanceof ServerLevel server)) return;
        Milestones.near(level, net.minecraft.world.phys.AABB.encapsulatingFullBlocks(reactor.minCorner(), reactor.maxCorner()), "safety_test");
        LogRecorder.event(reactor, Component.translatable(meltdown ? "criticality.log.meltdown" : "criticality.log.burst"));
        BlockPos min = reactor.minCorner(), max = reactor.maxCorner();
        Vec3 centre = Vec3.atLowerCornerOf(min).add(Vec3.atLowerCornerOf(max)).add(1, 1, 1).scale(0.5);
        for (BoxBlockEntity box : List.copyOf(LOADED)) {
            if (box.isRemoved() || box.getLevel() != level || box.link == null) continue;
            if (!reactor.isWallBlock(box.link)) {
                // A box away from the reactor, on its signal network: it writes down why and stays
                if (box.source() == reactor) {
                    box.sample(reactor);
                    writeCause(box.record, reactor, meltdown, pressure);
                    box.log("lost");
                    box.linked = false;
                    box.setChanged();
                    box.sendData();
                }
                continue;
            }
            box.sample(reactor);
            CompoundTag record = box.record.copy();
            writeCause(record, reactor, meltdown, pressure);
            record.putLong("End", level.getGameTime());
            ItemStack stack = new ItemStack(Criticality.BLACK_BOX_ITEM.get());
            CompoundTag data = new CompoundTag();
            data.put("Record", record);
            CustomData.set(DataComponents.CUSTOM_DATA, stack, data);

            BlockPos pos = box.getBlockPos();
            level.removeBlockEntity(pos);
            level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            Torn torn = Torn.of(server);
            torn.boxes.add(new Pending(stack, Vec3.atCenterOf(pos), min, max, level.getGameTime() + LAUNCH_TIMEOUT));
            torn.setDirty();
        }
    }

    /**
     * Boxes torn off a reactor, waiting for the blast to open the roof: they come out of the
     * chimney it leaves. If no explosion runs (explosions off in the config) they go anyway.
     */
    private record Pending(ItemStack stack, Vec3 from, BlockPos min, BlockPos max, long due) {}

    /** Those boxes in a level, kept with the world so quitting or crashing mid-blast doesn't lose them. */
    private static final class Torn extends SavedData {
        private final List<Pending> boxes = new java.util.ArrayList<>();

        static Torn of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Torn::new, Torn::load, null),
                    Criticality.MODID + "_torn_black_boxes");
        }

        private static Torn load(CompoundTag tag, HolderLookup.Provider registries) {
            Torn torn = new Torn();
            for (Tag t : tag.getList("Boxes", Tag.TAG_COMPOUND)) {
                CompoundTag box = (CompoundTag) t;
                ItemStack.parse(registries, box.getCompound("Item")).ifPresent(stack -> torn.boxes.add(new Pending(stack,
                        new Vec3(box.getDouble("X"), box.getDouble("Y"), box.getDouble("Z")),
                        BlockPos.of(box.getLong("Min")), BlockPos.of(box.getLong("Max")), box.getLong("Due"))));
            }
            return torn;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Pending p : boxes) {
                CompoundTag box = new CompoundTag();
                box.put("Item", p.stack().save(registries));
                box.putDouble("X", p.from().x);
                box.putDouble("Y", p.from().y);
                box.putDouble("Z", p.from().z);
                box.putLong("Min", p.min().asLong());
                box.putLong("Max", p.max().asLong());
                box.putLong("Due", p.due());
                list.add(box);
            }
            tag.put("Boxes", list);
            return tag;
        }
    }

    private static final int LAUNCH_TIMEOUT = 200;

    /** The blast of the reactor between min and max has opened the roof: out they go. */
    static void launch(ServerLevel level, BlockPos min, BlockPos max) {
        Torn torn = Torn.of(level);
        if (torn.boxes.removeIf(p -> {
            if (!p.min().equals(min) || !p.max().equals(max)) return false;
            fling(level, p);
            return true;
        })) torn.setDirty();
    }

    /**
     * Out of the top of the wreck, away from the wall it was on and steeply up: on level
     * ground it comes down about 80 to 120 blocks off.
     */
    private static void fling(ServerLevel level, Pending p) {
        Vec3 at = p.from();
        Vec3 centre = Vec3.atLowerCornerOf(p.min()).add(Vec3.atLowerCornerOf(p.max())).add(1, 1, 1).scale(0.5);
        var random = level.getRandom();
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                (int) Math.floor(centre.x), (int) Math.floor(centre.z));
        double y = Math.max(p.max().getY() + 2.5, ground + 1.0);
        ItemStack stack = p.stack();
        Vec3 away = new Vec3(at.x - centre.x, 0, at.z - centre.z);
        if (away.lengthSqr() < 0.01) away = new Vec3(random.nextGaussian(), 0, random.nextGaussian());
        // Some scatter, so two boxes on one wall land apart
        double angle = Math.atan2(away.z, away.x) + (random.nextDouble() - 0.5) * 0.8;
        double speed = 2.0 + random.nextDouble() * 0.8;
        ItemEntity item = new ItemEntity(level, centre.x, y, centre.z, stack,
                Math.cos(angle) * speed, 1.7 + random.nextDouble() * 0.5, Math.sin(angle) * speed);
        item.setUnlimitedLifetime();
        item.setInvulnerable(true);
        item.setPickUpDelay(40);
        level.addFreshEntity(item);
    }

    /** The cause, and what led to it, from the last readings. Stored as translation keys and arguments. */
    private static void writeCause(CompoundTag record, ReactorControllerBlockEntity reactor, boolean meltdown, float pressure) {
        record.putString("Cause", meltdown ? "meltdown" : "rupture");
        record.putString("CauseValue", meltdown ? Integer.toString(Math.round(ReactorControllerBlockEntity.MELTDOWN_TEMP))
                : Integer.toString(Math.round(pressure * 100)));
        ListTag factors = new ListTag();
        float water = reactor.waterCapacity() > 0 ? reactor.water / reactor.waterCapacity() : 0f;
        if (water < 0.3f) factors.add(factor("water", Math.round(water * 100)));
        if (reactor.pumpCount > 0 && reactor.pumpsRunning < reactor.pumpCount)
            factors.add(factor("pumps", reactor.pumpsRunning, reactor.pumpCount));
        int rods = reactor.averageRod();
        if (rods < 30) factors.add(factor("rods", rods));
        if (reactor.k > 1f + reactor.promptCritical()) factors.add(factor("prompt", String.format("%.4f", reactor.k)));
        if (!meltdown) factors.add(factor("steam"));
        if (meltdown && pressure > 0.5f) factors.add(factor("steam_explosion", Math.round(pressure * 100)));
        if (reactor.computers == 0) factors.add(factor("no_computer"));
        else if (!reactor.autoScram) factors.add(factor("scram_off"));
        else if (!reactor.scram.isEmpty()) factors.add(factor("scram_late", "criticality.scram." + reactor.scram));
        record.put("Factors", factors);
    }

    private static CompoundTag factor(String key, Object... args) {
        CompoundTag tag = new CompoundTag();
        tag.putString("K", "criticality.black_box.factor." + key);
        ListTag list = new ListTag();
        for (Object arg : args) list.add(StringTag.valueOf(arg.toString()));
        tag.put("A", list);
        return tag;
    }

    /** A stored line back as text: arguments that are translation keys are translated. */
    static Component line(CompoundTag tag) {
        ListTag list = tag.getList("A", Tag.TAG_STRING);
        Object[] args = new Object[list.size()];
        for (int i = 0; i < args.length; i++) {
            String a = list.getString(i);
            args[i] = a.startsWith("criticality.") ? Component.translatable(a) : a;
        }
        return Component.translatable(tag.getString("K"), args);
    }

    @EventBusSubscriber(modid = Criticality.MODID)
    static final class Events {
        @SubscribeEvent
        static void onLevelTick(net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) {
            if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
            Torn torn = Torn.of(level);
            if (torn.boxes.isEmpty()) return;
            if (torn.boxes.removeIf(p -> {
                if (level.getGameTime() < p.due() || ReactorExplosion.pending(level, p.min(), p.max())) return false;
                fling(level, p);
                return true;
            })) torn.setDirty();
        }

        @SubscribeEvent
        static void onJoin(EntityJoinLevelEvent event) {
            if (!event.getLevel().isClientSide() && event.getEntity() instanceof ItemEntity item && isRecord(item.getItem()))
                BEACONS.add(item);
        }
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class BoxBlock extends FaceAttachedHorizontalDirectionalBlock implements IBE<BoxBlockEntity> {
        public static final MapCodec<BoxBlock> CODEC = simpleCodec(BoxBlock::new);
        private static final VoxelShape FLOOR = box(3, 0, 4, 13, 8, 12), CEILING = box(3, 8, 4, 13, 16, 12),
                NORTH = box(3, 4, 8, 13, 12, 16), SOUTH = box(3, 4, 0, 13, 12, 8),
                EAST = box(0, 4, 3, 8, 12, 13), WEST = box(8, 4, 3, 16, 12, 13),
                FLOOR_X = box(4, 0, 3, 12, 8, 13), CEILING_X = box(4, 8, 3, 12, 16, 13);

        public BoxBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            boolean x = state.getValue(FACING).getAxis() == net.minecraft.core.Direction.Axis.X;
            return switch (state.getValue(FACE)) {
                case FLOOR -> x ? FLOOR_X : FLOOR;
                case CEILING -> x ? CEILING_X : CEILING;
                default -> switch (state.getValue(FACING)) {
                    case SOUTH -> SOUTH;
                    case EAST -> EAST;
                    case WEST -> WEST;
                    default -> NORTH;
                };
            };
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            super.setPlacedBy(level, pos, state, placer, stack);
            BlockPos support = pos.relative(getConnectedDirection(state).getOpposite());
            withBlockEntityDo(level, pos, be -> {
                be.link = support;
                be.setChanged();
            });
            if (!level.isClientSide() && placer instanceof Player player) {
                boolean onReactor = ReactorControllerBlockEntity.around(level, support) != null;
                player.displayClientMessage(Component.translatable(onReactor ? "criticality.black_box.attached"
                        : "criticality.black_box.not_reactor").withStyle(onReactor ? ChatFormatting.GREEN : ChatFormatting.GOLD), true);
            }
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!level.isClientSide()) withBlockEntityDo(level, pos, be -> {
                CompoundTag record = be.record.copy();
                record.putLong("End", level.getGameTime());
                record.putBoolean("Live", true);
                record.putBoolean("Linked", be.source() != null);
                Menu.open(player, record);
            });
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        @Override
        public Class<BoxBlockEntity> getBlockEntityClass() {
            return BoxBlockEntity.class;
        }

        @Override
        public BlockEntityType<? extends BoxBlockEntity> getBlockEntityType() {
            return Criticality.BLACK_BOX_BE.get();
        }
    }

    // ── The block entity: the recording ──────────────────────────────────────

    public static class BoxBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation {
        BlockPos link;
        /** Samples (one int array per channel, float bits, oldest first), their count, and the event log. */
        CompoundTag record = new CompoundTag();
        private final float[][] samples = new float[CHANNELS.length][SAMPLES];
        private int count;
        private final ListTag events = new ListTag();
        // What was last seen, to log changes
        private int lastMode = -1, lastPumps = -1, lastBreaches = -1;
        private String lastScram = "";
        private boolean lowWater, highPressure, hotFuel, prompt, linked;

        public BoxBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        /**
         * The reactor it records: the one it is fixed to, or else the one whose Reactor Computer
         * is on its signal network.
         */
        ReactorControllerBlockEntity source() {
            if (link != null && level.isLoaded(link)) {
                ReactorControllerBlockEntity on = ReactorControllerBlockEntity.around(level, link);
                if (on != null) return on;
            }
            if (!SignalNetwork.required()) return null;
            List<ReactorControllerBlockEntity> reached = SignalNetwork.reactors(level, List.of(worldPosition));
            return reached.isEmpty() ? null : reached.get(0);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        @Override
        public void initialize() {
            super.initialize();
            if (level != null && !level.isClientSide()) LOADED.add(this);
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null || level.isClientSide() || link == null || level.getGameTime() % EVERY != 0) return;
            ReactorControllerBlockEntity reactor = source();
            if (reactor == null) {
                if (linked) {
                    log("lost");
                    linked = false;
                    sendData();
                }
                return;
            }
            if (!linked) {
                log("found");
                for (String key : CAUSE) record.remove(key);
                linked = true;
                sendData();
            }
            sample(reactor);
        }

        void sample(ReactorControllerBlockEntity reactor) {
            float water = reactor.waterCapacity() > 0 ? reactor.water / reactor.waterCapacity() : 0f;
            float[] now = {reactor.fuelTemp, reactor.pressure(), water, reactor.power + reactor.decay,
                    reactor.xenonWorth(), reactor.averageRod(), reactor.k};
            for (int c = 0; c < now.length; c++) {
                System.arraycopy(samples[c], 1, samples[c], 0, SAMPLES - 1);
                samples[c][SAMPLES - 1] = now[c];
            }
            count = Math.min(SAMPLES, count + 1);

            if (reactor.mode != lastMode && reactor.computers > 0) {
                if (lastMode >= 0) log("mode", "criticality.mode." + reactor.mode);
                lastMode = reactor.mode;
            }
            if (!reactor.scram.equals(lastScram)) {
                if (reactor.scram.isEmpty()) log("scram_reset");
                else log("scram", "criticality.scram." + reactor.scram);
                lastScram = reactor.scram;
            }
            if (reactor.pumpsRunning != lastPumps) {
                if (lastPumps >= 0) log("pumps", reactor.pumpsRunning, reactor.pumpCount);
                lastPumps = reactor.pumpsRunning;
            }
            if (reactor.breachCount != lastBreaches) {
                if (lastBreaches >= 0 && reactor.breachCount > lastBreaches) log("breach", reactor.breachCount,
                        reactor.firstBreach.getX(), reactor.firstBreach.getY(), reactor.firstBreach.getZ());
                else if (lastBreaches > 0 && reactor.breachCount == 0) log("sealed");
                lastBreaches = reactor.breachCount;
            }
            lowWater = edge(lowWater, water < 0.3f, water > 0.4f, "water_low", Math.round(water * 100));
            highPressure = edge(highPressure, reactor.pressure() >= 1f, reactor.pressure() < 0.9f, "pressure_high",
                    Math.round(reactor.pressure() * 100));
            hotFuel = edge(hotFuel, reactor.fuelTemp >= 1000f, reactor.fuelTemp < 900f, "fuel_hot", Math.round(reactor.fuelTemp));
            prompt = edge(prompt, reactor.k > 1f + reactor.promptCritical(), reactor.k < 1f + reactor.promptCritical() / 2f, "prompt", String.format("%.4f", reactor.k));
            writeRecord();
            setChanged();
        }

        /** Logs a reading crossing into danger once, until it is well clear again. */
        private boolean edge(boolean was, boolean enter, boolean leave, String key, Object arg) {
            if (!was && enter) {
                log(key, arg);
                return true;
            }
            return was && !leave;
        }

        private void log(String key, Object... args) {
            CompoundTag tag = factor(key, args);
            tag.putString("K", "criticality.black_box.event." + key);
            tag.putLong("T", level.getGameTime());
            events.add(tag);
            while (events.size() > EVENTS) events.remove(0);
        }

        private static final String[] CAUSE = {"Cause", "CauseValue", "Factors"};

        private void writeRecord() {
            CompoundTag old = record;
            record = new CompoundTag();
            // Why a reactor it watched was lost stays in it until it finds one again
            for (String key : CAUSE) if (old.contains(key)) record.put(key, old.get(key).copy());
            for (int c = 0; c < CHANNELS.length; c++) {
                int[] bits = new int[count];
                for (int i = 0; i < count; i++) bits[i] = Float.floatToIntBits(samples[c][SAMPLES - count + i]);
                record.putIntArray(CHANNELS[c], bits);
            }
            record.putInt("Every", EVERY);
            record.put("Events", events.copy());
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(Component.translatable("block.criticality.black_box")));
            tooltip.add(Component.literal("    ").append(Component.translatable(linked ? "criticality.black_box.recording"
                    : "criticality.black_box.idle")).withStyle(ChatFormatting.GRAY));
            return GoggleText.wrap(tooltip);
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (link != null) tag.putLong("Link", link.asLong());
            tag.putBoolean("Linked", linked);
            if (clientPacket) return;
            writeRecord();
            tag.put("Record", record);
            tag.putInt("LastMode", lastMode);
            tag.putInt("LastPumps", lastPumps);
            tag.putString("LastScram", lastScram);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            linked = tag.getBoolean("Linked");
            if (clientPacket || !tag.contains("Record")) return;
            record = tag.getCompound("Record");
            count = 0;
            for (int c = 0; c < CHANNELS.length; c++) {
                int[] bits = record.getIntArray(CHANNELS[c]);
                int n = Math.min(SAMPLES, bits.length);
                count = Math.max(count, n);
                for (int i = 0; i < n; i++) samples[c][SAMPLES - n + i] = Float.intBitsToFloat(bits[bits.length - n + i]);
            }
            events.clear();
            events.addAll(record.getList("Events", Tag.TAG_COMPOUND));
            lastMode = tag.getInt("LastMode");
            lastPumps = tag.getInt("LastPumps");
            lastScram = tag.getString("LastScram");
        }
    }

    // ── The items ─────────────────────────────────────────────────────────────

    /** A black box: placed, it records; holding a destroyed reactor's record, it opens the report. */
    public static class BoxItem extends BlockItem {
        public BoxItem(Block block, Item.Properties properties) {
            super(block, properties);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            if (isRecord(context.getItemInHand())) {
                if (!context.getLevel().isClientSide() && context.getPlayer() != null)
                    Menu.open(context.getPlayer(), record(context.getItemInHand()));
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
            return super.useOn(context);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (!isRecord(stack)) return super.use(level, player, hand);
            if (!level.isClientSide()) Menu.open(player, record(stack));
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        @Override
        public boolean isFoil(ItemStack stack) {
            return false;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            if (isRecord(stack)) {
                CompoundTag record = record(stack);
                tooltip.add(Component.translatable("criticality.black_box.cause." + record.getString("Cause"),
                        record.getString("CauseValue")).withStyle(ChatFormatting.RED));
                tooltip.add(Component.translatable("criticality.black_box.read").withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /** Beeps, faster and higher the nearer a thrown black box is, while held. */
    public static class LocatorItem extends Item {
        static final double RANGE = 256;
        private static final WeakHashMap<Player, Long> NEXT = new WeakHashMap<>();

        public LocatorItem(Properties properties) {
            super(properties.stacksTo(1));
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            if (level.isClientSide() || !(entity instanceof Player player)) return;
            if (!selected && player.getOffhandItem() != stack) return;
            long now = level.getGameTime();
            Long next = NEXT.get(player);
            if (next != null && now < next && next - now <= 60) return;

            double best = RANGE * RANGE;
            ItemEntity nearest = null;
            for (ItemEntity box : List.copyOf(BEACONS)) {
                if (!box.isAlive() || box.level() != level || !isRecord(box.getItem())) {
                    BEACONS.remove(box);
                    continue;
                }
                double d = box.distanceToSqr(player);
                if (d < best) {
                    best = d;
                    nearest = box;
                }
            }
            if (nearest == null) {
                NEXT.put(player, now + 40);
                player.displayClientMessage(Component.translatable("criticality.locator.none")
                        .withStyle(ChatFormatting.DARK_GRAY), true);
                return;
            }
            double distance = Math.sqrt(best);
            float closeness = (float) (1 - distance / RANGE);
            // From one beep every two seconds far off, to a near-constant tone on top of it
            int interval = Mth.clamp((int) Math.round(distance / 4), 2, 40);
            NEXT.put(player, now + interval);
            player.playNotifySound(Criticality.LOCATOR_BEEP_SOUND.get(), SoundSource.PLAYERS, 0.6f,
                    0.7f + 1.1f * closeness * closeness);
            int bars = Mth.clamp((int) Math.ceil(closeness * 5), 1, 5);
            player.displayClientMessage(Component.translatable("criticality.locator.signal",
                    "▌".repeat(bars) + "·".repeat(5 - bars)).withStyle(bars >= 4 ? ChatFormatting.GREEN
                    : bars >= 2 ? ChatFormatting.YELLOW : ChatFormatting.GOLD), true);
        }
    }

    // ── The report screen's menu: no slots, just the record ───────────────────

    public static class Menu extends AbstractContainerMenu {
        final CompoundTag record;

        Menu(int id, Inventory inventory, CompoundTag record) {
            super(Criticality.BLACK_BOX_MENU.get(), id);
            this.record = record == null ? new CompoundTag() : record;
        }

        static void open(Player player, CompoundTag record) {
            player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new Menu(id, inventory, record),
                    Component.translatable("block.criticality.black_box")), buffer -> buffer.writeNbt(record));
        }

        @Override
        public ItemStack quickMoveStack(Player player, int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }
    }
}
