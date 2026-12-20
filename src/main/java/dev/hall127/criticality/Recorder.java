package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The Chart Recorder and the Drum Gauge. Each shows readings of machines on its Signal Cables
 * against the band the player calls normal: the recorder draws one on moving paper and keeps what it
 * drew, the gauge rolls three scales on drums behind their windows.
 */
public final class Recorder {

    private Recorder() {}

    /** Samples on the paper, and the ticks between them for each paper speed: 4 minutes, 16 minutes, an hour. */
    static final int SAMPLES = 96;
    static final int[] EVERY = {50, 200, 750};
    static final int DRUMS = 3, MAX_NAME = 24;

    /** One reading shown: what the player set, and how it stands. */
    static final class Channel {
        BlockPos link;
        /** The reading's lang key, as in {@link CustomAnnunciator.Machine}. */
        String meter = "";
        String name = "";
        /** The normal band, and the ends of the scale; NaN where the player set none. */
        float low = Float.NaN, high = Float.NaN, from = Float.NaN, to = Float.NaN;

        /** Synced: the machine as {@link CustomAnnunciator#called} writes it, the reading as the machine shows it, and its number. */
        String called = "", value = "";
        float now = Float.NaN;
        boolean signal, percent;
        /** The least and the most it has read, for a drum's own scale. */
        float least = Float.NaN, most = Float.NaN;
        /** Client: the number drawn, easing toward {@code now}. */
        float shown = Float.NaN;

        boolean set() {
            return link != null;
        }

        /** Past a limit: -1 under the low one, 1 over the high one. */
        int out() {
            return Float.isNaN(now) ? 0 : now < low ? -1 : now > high ? 1 : 0;
        }

        boolean readsAs(Channel o) {
            return java.util.Objects.equals(link, o.link) && meter.equals(o.meter);
        }

        CompoundTag save(boolean client) {
            CompoundTag tag = new CompoundTag();
            if (link != null) tag.putLong("Link", link.asLong());
            tag.putString("Meter", meter);
            tag.putString("Name", name);
            number(tag, "Low", low);
            number(tag, "High", high);
            number(tag, "From", from);
            number(tag, "To", to);
            number(tag, "Least", least);
            number(tag, "Most", most);
            tag.putString("Called", called);
            tag.putBoolean("Percent", percent);
            if (client) {
                tag.putString("Value", value);
                number(tag, "Now", now);
                tag.putBoolean("Signal", signal);
            }
            return tag;
        }

        private static void number(CompoundTag tag, String key, float n) {
            if (!Float.isNaN(n)) tag.putFloat(key, n);
        }

        private static float number(CompoundTag tag, String key) {
            return tag.contains(key) ? tag.getFloat(key) : Float.NaN;
        }

        static Channel load(CompoundTag tag) {
            Channel c = settings(tag);
            c.least = number(tag, "Least");
            c.most = number(tag, "Most");
            c.called = tag.getString("Called");
            c.percent = tag.getBoolean("Percent");
            c.value = tag.getString("Value");
            c.now = number(tag, "Now");
            c.signal = tag.getBoolean("Signal");
            return c;
        }

        /** What the player set, from a save or from a player's screen: nothing in it is trusted. */
        static Channel settings(CompoundTag tag) {
            Channel c = new Channel();
            c.link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            c.meter = tag.getString("Meter");
            if (c.meter.length() > 100) c.meter = "";
            c.name = tag.getString("Name").strip();
            if (c.name.length() > MAX_NAME) c.name = c.name.substring(0, MAX_NAME);
            c.low = finite(number(tag, "Low"));
            c.high = finite(number(tag, "High"));
            if (c.low > c.high) {
                float low = c.high;
                c.high = c.low;
                c.low = low;
            }
            c.from = finite(number(tag, "From"));
            c.to = finite(number(tag, "To"));
            if (c.from >= c.to) c.from = c.to = Float.NaN;
            return c;
        }

        private static float finite(float n) {
            return Float.isFinite(n) ? n : Float.NaN;
        }
    }

    // ── Scales ────────────────────────────────────────────────────────────────

    private static final float[] NICE = {1f, 1.5f, 2f, 3f, 4f, 5f, 6f, 8f, 10f}, STEPS = {1f, 2f, 5f, 10f};

    /** The next round number of these at or over n. */
    private static float round(float n, float[] to) {
        if (!(n > 0) || Float.isInfinite(n)) return 1f;
        float ten = (float) Math.pow(10, Math.floor(Math.log10(n)));
        for (float nice : to) if (nice * ten >= n * 0.9999f) return nice * ten;
        return 10 * ten;
    }

    /** The ends of a scale that holds everything between least and most: the player's, else round numbers. */
    static float[] scale(Channel c, float least, float most) {
        boolean k = c.meter.equals(ReactorReadings.K.key());
        least = Float.isNaN(least) ? 0 : least;
        most = Float.isNaN(most) ? 0 : most;
        if (!Float.isNaN(c.low)) least = Math.min(least, c.low);
        if (!Float.isNaN(c.high)) most = Math.max(most, c.high * 1.1f);
        float lo = !Float.isNaN(c.from) ? c.from : k ? 0.95f : least < 0 ? -round(-least, NICE) : 0;
        float hi = !Float.isNaN(c.to) ? c.to : k ? 1.05f : c.percent && least >= 0 && most <= 110 ? 100 : most > 0 ? round(most, NICE) : lo < 0 ? 0 : 1;
        return new float[]{lo, hi > lo ? hi : lo + 1};
    }

    /** The round distance between the marks of a scale this long with at most so many. */
    static float step(float length, int marks) {
        return round(length / marks, STEPS);
    }

    /** A number on a scale: no more decimals than its step needs, thousands as k. */
    static String mark(float n, float step, float top) {
        String unit = "";
        if (top >= 1_000_000) {
            unit = "M";
            n /= 1_000_000;
            step /= 1_000_000;
        } else if (top >= 10_000) {
            unit = "k";
            n /= 1000;
            step /= 1000;
        }
        int decimals = Mth.clamp((int) Math.ceil(-Math.log10(step) - 0.001), 0, 5);
        BigDecimal d = new BigDecimal(n).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros();
        return (d.signum() == 0 ? "0" : d.toPlainString()) + (d.signum() == 0 ? "" : unit);
    }

    // ── The block ─────────────────────────────────────────────────────────────

    public static class PanelBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock, com.simibubi.create.content.equipment.wrench.IWrenchable {
        final boolean drums;

        private PanelBlock(Properties properties, boolean drums) {
            super(properties);
            this.drums = drums;
        }

        public static PanelBlock chart(Properties properties) {
            return new PanelBlock(properties, false);
        }

        public static PanelBlock drums(Properties properties) {
            return new PanelBlock(properties, true);
        }

        @Override
        protected MapCodec<? extends FaceAttachedHorizontalDirectionalBlock> codec() {
            return drums ? DRUM_CODEC : CHART_CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACE, FACING);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return ControlRoom.faceBox(state, -8, -8, 8, 8, 2);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PanelBlockEntity(Criticality.RECORDER_BE.get(), pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return level.isClientSide() ? null : (l, p, s, be) -> {
                if (be instanceof PanelBlockEntity panel) panel.tick();
            };
        }

        /** Lets a wrench through to its own use. */
        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            return ControlRoom.isWrench(stack) ? ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        @Override
        public InteractionResult onWrenched(BlockState state, UseOnContext context) {
            open(context.getLevel(), context.getClickedPos(), channelAt(state, context.getClickedPos(), context.getClickLocation()), context.getPlayer());
            return InteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            open(level, pos, channelAt(state, pos, hit.getLocation()), player);
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
    }

    private static final MapCodec<PanelBlock> CHART_CODEC = Block.simpleCodec(PanelBlock::chart), DRUM_CODEC = Block.simpleCodec(PanelBlock::drums);

    /** Which reading a hit is on: the drum under it, or the one of a chart. */
    static int channelAt(BlockState state, BlockPos pos, Vec3 hit) {
        if (!(state.getBlock() instanceof PanelBlock panel) || !panel.drums) return 0;
        return Mth.clamp(Mth.floor((ControlRoom.local(state, pos, hit)[0] + 8) / (16f / DRUMS)), 0, DRUMS - 1);
    }

    /** Server: shows the player the settings of one reading, with the machines it can be of. */
    static void open(Level level, BlockPos pos, int index, Player player) {
        if (!(player instanceof ServerPlayer server) || !player.mayBuild() || !(level instanceof ServerLevel world)
                || !(level.getBlockEntity(pos) instanceof PanelBlockEntity panel)) return;
        Channel c = panel.channels[index];
        CompoundTag tag = c.save(false);
        tag.putByte("Speed", (byte) panel.speed);
        PacketDistributor.sendToPlayer(server, new CustomAnnunciatorPacket.Open(pos, index, tag,
                CustomAnnunciator.machines(world, panel.points(), pos, c.set() ? List.of(c.link) : List.of())));
    }

    /** Server: what a player set in the screen. */
    static void set(ServerLevel level, PanelBlockEntity panel, int index, CompoundTag tag) {
        if (index < 0 || index >= panel.channels.length) return;
        Channel now = Channel.settings(tag), old = panel.channels[index];
        if (now.link != null) now.link = CustomAnnunciator.canonical(level, now.link);
        if (now.readsAs(old)) {
            now.least = old.least;
            now.most = old.most;
        } else Arrays.fill(panel.trace, Float.NaN);
        panel.channels[index] = now;
        panel.speed(Mth.clamp(tag.getByte("Speed"), 0, EVERY.length - 1));
        panel.read(level);
        panel.changed();
    }

    // ── The block entity ──────────────────────────────────────────────────────

    public static class PanelBlockEntity extends BlockEntity {
        final Channel[] channels;
        /** A chart's samples, oldest first; NaN where there was no reading. */
        final float[] trace = new float[SAMPLES];
        /** Which of {@link #EVERY} the paper runs at, when the last sample was due, and how many there were. */
        int speed, count;
        private long sampled = Long.MIN_VALUE;
        private List<BlockPos> points = List.of();
        private long pointsAt = Long.MIN_VALUE;

        public PanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
            channels = new Channel[drums() ? DRUMS : 1];
            for (int i = 0; i < channels.length; i++) channels[i] = new Channel();
            Arrays.fill(trace, Float.NaN);
        }

        boolean drums() {
            return getBlockState().getBlock() instanceof PanelBlock panel && panel.drums;
        }

        void tick() {
            if (!(level instanceof ServerLevel server)) return;
            boolean dirty = !drums() && sample(level.getGameTime());
            // The whole paper goes along with every update, so a chart is read half as often as a drum
            int every = drums() ? 10 : 20;
            if (level.getGameTime() % every == Math.floorMod(worldPosition.hashCode(), every)) dirty |= read(server);
            if (dirty) changed();
        }

        /** Moves the paper on to this time; true if it moved. Time nothing was read for, as while the chunk was not loaded, stays blank. */
        boolean sample(long time) {
            int every = EVERY[speed];
            if (sampled == Long.MIN_VALUE || time < sampled) sampled = time;
            long due = (time - sampled) / every;
            if (due <= 0) return false;
            sampled += due * every;
            int by = (int) Math.min(due, SAMPLES);
            System.arraycopy(trace, by, trace, 0, SAMPLES - by);
            Arrays.fill(trace, SAMPLES - by, SAMPLES, Float.NaN);
            trace[SAMPLES - 1] = channels[0].now;
            count = (int) ((count + due) % 1_000_000);
            return true;
        }

        /** Runs the paper at another speed; what is on it is drawn together or apart to fit. */
        void speed(int to) {
            if (to == speed) return;
            float[] was = trace.clone();
            for (int age = 0; age < SAMPLES; age++) {
                int at = Math.round(age * (float) EVERY[to] / EVERY[speed]);
                trace[SAMPLES - 1 - age] = at < SAMPLES ? was[SAMPLES - 1 - at] : Float.NaN;
            }
            speed = to;
        }

        /** Reads every machine again; true if anything shows differently. */
        boolean read(ServerLevel server) {
            boolean dirty = false;
            for (Channel c : channels) {
                if (!c.set()) continue;
                CustomAnnunciator.Machine machine = CustomAnnunciator.read(server, points(), c.link, true);
                boolean signal = machine.status() > MimicLive.LOST;
                String value = signal && machine.value(c.meter) instanceof String s ? s : "";
                dirty |= signal != c.signal || !value.equals(c.value) || signal && !machine.name().equals(c.called);
                c.signal = signal;
                c.value = value;
                c.now = value.isEmpty() ? Float.NaN : CustomAnnunciator.number(value);
                if (signal) c.called = machine.name();
                if (!value.isEmpty()) c.percent = value.contains("%");
                if (Float.isFinite(c.now)) {
                    if (!(c.now >= c.least)) c.least = c.now;
                    if (!(c.now <= c.most)) c.most = c.now;
                }
            }
            return dirty;
        }

        /** The blocks of this and the recorders beside it that have a cable; this block if none has. Looked up every two seconds. */
        List<BlockPos> points() {
            if (!SignalNetwork.required()) return List.of(worldPosition);
            if (pointsAt != Long.MIN_VALUE && level.getGameTime() >= pointsAt && level.getGameTime() - pointsAt < 40) return points;
            pointsAt = level.getGameTime();
            BlockState mine = getBlockState();
            List<BlockPos> found = CustomAnnunciator.surface(level, worldPosition, mine, s -> s.getBlock() instanceof PanelBlock
                    && s.getValue(PanelBlock.FACE) == mine.getValue(PanelBlock.FACE) && s.getValue(PanelBlock.FACING) == mine.getValue(PanelBlock.FACING))
                    .stream().filter(p -> SignalNetwork.cabled(level, p)).toList();
            return points = found.isEmpty() ? List.of(worldPosition) : found;
        }

        /** Saves, and tells the players near by. */
        void changed() {
            setChanged();
            if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        private void write(CompoundTag tag, boolean client) {
            ListTag list = new ListTag();
            for (Channel c : channels) list.add(c.save(client));
            tag.put("Readings", list);
            if (drums()) return;
            tag.putByte("Speed", (byte) speed);
            tag.putInt("Count", count);
            tag.putLong("Sampled", sampled);
            int[] bits = new int[SAMPLES];
            for (int i = 0; i < SAMPLES; i++) bits[i] = Float.floatToIntBits(trace[i]);
            tag.putIntArray("Trace", bits);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            write(tag, false);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            ListTag list = tag.getList("Readings", Tag.TAG_COMPOUND);
            for (int i = 0; i < channels.length; i++) {
                Channel old = channels[i];
                channels[i] = i < list.size() ? Channel.load(list.getCompound(i)) : new Channel();
                // Kept, so that an update rolls the drum rather than snapping it
                if (channels[i].readsAs(old)) channels[i].shown = old.shown;
            }
            speed = Mth.clamp(tag.getByte("Speed"), 0, EVERY.length - 1);
            count = tag.getInt("Count");
            sampled = tag.contains("Sampled") ? tag.getLong("Sampled") : Long.MIN_VALUE;
            int[] bits = tag.getIntArray("Trace");
            for (int i = 0; i < SAMPLES; i++) trace[i] = i < bits.length ? Float.intBitsToFloat(bits[i]) : Float.NaN;
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            write(tag, true);
            return tag;
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        /** The scale one of its readings is drawn on. */
        float[] scale(int index) {
            Channel c = channels[index];
            if (drums()) return Recorder.scale(c, c.least, c.most);
            float least = Float.isFinite(c.now) ? c.now : Float.NaN, most = least;
            for (float n : trace) {
                if (!Float.isFinite(n)) continue;
                if (!(n >= least)) least = n;
                if (!(n <= most)) most = n;
            }
            return Recorder.scale(c, least, most);
        }
    }

    // ── What the player sees aimed at one ─────────────────────────────────────

    /** Lines for the label beside the crosshair. */
    static List<Component> label(PanelBlockEntity be, BlockState state, BlockHitResult hit) {
        Channel c = be.channels[channelAt(state, hit.getBlockPos(), hit.getLocation())];
        List<Component> lines = new ArrayList<>();
        if (!c.set()) {
            lines.add(state.getBlock().getName().withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("criticality.recorder.set_up").withStyle(ChatFormatting.GRAY));
            return lines;
        }
        lines.add((c.name.isEmpty() ? CustomAnnunciator.shown(c.called, false) : Component.literal(c.name)).withStyle(ChatFormatting.GOLD));
        if (!c.signal) lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
        else {
            int out = c.out();
            lines.add(Component.translatable(c.meter).append(": " + (c.value.isEmpty() ? "-" : c.value)).withStyle(out == 0 ? ChatFormatting.WHITE : ChatFormatting.RED));
            if (out != 0) lines.add(Component.translatable(out < 0 ? "criticality.recorder.under" : "criticality.recorder.over").withStyle(ChatFormatting.RED));
        }
        MutableComponent normal = normal(c);
        if (normal != null) lines.add(normal.withStyle(ChatFormatting.GREEN));
        if (!be.drums()) lines.add(Component.translatable("criticality.recorder.speed." + be.speed).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("criticality.recorder.change").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    private static MutableComponent normal(Channel c) {
        boolean low = !Float.isNaN(c.low), high = !Float.isNaN(c.high);
        return low && high ? Component.translatable("criticality.recorder.normal.between", CustomAnnunciator.figure(c.low), CustomAnnunciator.figure(c.high))
                : low ? Component.translatable("criticality.recorder.normal.over", CustomAnnunciator.figure(c.low))
                : high ? Component.translatable("criticality.recorder.normal.under", CustomAnnunciator.figure(c.high)) : null;
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    /** Draws both in pixels of the face from its centre: x right, y down, z out of the wall. */
    public static class Renderer implements BlockEntityRenderer<PanelBlockEntity> {
        private static final int PLATE = 0xFF3E4246, RIM = 0xFF1E2022, CARD = 0xFFE8E2CC, INK = 0xFF1C1C1C, DARK = 0xFF15181A,
                PAPER = 0xFFF0E9D2, PAPER_NORMAL = 0xFFD3E2B4, LINE = 0xFFD6CBAA, TRACE = 0xFF27407E,
                GREEN = 0xFF4E9A3C, RED = 0xFFC2301F, GREY = 0xFF8C8C80, GLOW = 0xFFFFC860;
        private final Font font;
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public Renderer(BlockEntityRendererProvider.Context context) {
            font = context.getFont();
        }

        @Override
        public void render(PanelBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            boolean drums = be.drums(), blink = (System.currentTimeMillis() / 400) % 2 == 0;
            long key = PanelMesh.mix(light, be.count);
            float[][] scales = new float[be.channels.length][];
            for (int i = 0; i < be.channels.length; i++) {
                Channel c = be.channels[i];
                float[] scale = scales[i] = be.scale(i);
                float length = scale[1] - scale[0], target = Float.isNaN(c.now) ? Float.NaN : Mth.clamp(c.now, scale[0], scale[1]), off = target - c.shown;
                c.shown = Float.isNaN(off) || Math.abs(off) < length * 0.0015f ? target : c.shown + off * 0.12f;
                key = PanelMesh.mix(key, Float.floatToIntBits(c.shown));
                key = PanelMesh.mix(key, Arrays.hashCode(new Object[]{c.low, c.high, c.name, c.called, c.meter, c.value, c.signal, c.set(), c.out() != 0 && blink, scale[0], scale[1]}));
            }
            if (!drums) key = PanelMesh.mix(key, Arrays.hashCode(be.trace));
            meshes.draw(be, key, pose, buffers, (p, b) -> {
                ReactorGauge.Frame frame = ReactorGauge.Frame.of(be.getBlockState());
                p.pushPose();
                p.translate(0.5f, 0.5f, 0.5f);
                p.translate(frame.normal().x * -0.5f, frame.normal().y * -0.5f, frame.normal().z * -0.5f);
                p.last().pose().mul(new Matrix4f(
                        frame.right().x, frame.right().y, frame.right().z, 0,
                        frame.down().x, frame.down().y, frame.down().z, 0,
                        frame.normal().x, frame.normal().y, frame.normal().z, 0,
                        0, 0, 0, 1));
                p.scale(1 / 16f, 1 / 16f, 1 / 16f);
                VertexConsumer vc = b.getBuffer(RenderType.textBackground());
                ControlRoomRenderer.plate(p.last().pose(), vc, -8, -8, 8, 8, 0, 1.2f, PLATE, light);
                if (drums) for (int i = 0; i < DRUMS; i++) drum(p, b, vc, be.channels[i], scales[i], (i - 1) * 4.9f, blink, light);
                else chart(p, b, vc, be, scales[0], blink, light);
                p.popPose();
            });
        }

        /** A frame that stands out round a window, so what is in it lies deeper. */
        private static void window(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, int light) {
            ControlRoomRenderer.box(m, vc, x0 - 0.5f, y0 - 0.5f, x1 + 0.5f, y0, 1.2f, 2f, RIM, light);
            ControlRoomRenderer.box(m, vc, x0 - 0.5f, y1, x1 + 0.5f, y1 + 0.5f, 1.2f, 2f, RIM, light);
            ControlRoomRenderer.box(m, vc, x0 - 0.5f, y0, x0, y1, 1.2f, 2f, RIM, light);
            ControlRoomRenderer.box(m, vc, x1, y0, x1 + 0.5f, y1, 1.2f, 2f, RIM, light);
        }

        private static void flat(Matrix4f m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int colour, int light) {
            ControlRoomRenderer.quad(m, vc, x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z, colour, light);
        }

        /** The colour beside a scale at this number: green where it is normal, red past a limit, grey with no limits set. */
        private static int zone(Channel c, float n) {
            return Float.isNaN(c.low) && Float.isNaN(c.high) ? GREY : n < c.low || n > c.high ? RED : GREEN;
        }

        private static final float LEFT = -6.6f, PEN = 3f, TOP = -4.4f, BOTTOM = 3.6f;

        /** Where a number is on the paper, in whole eighths of a pixel. */
        private static float height(float n, float[] scale) {
            float part = Mth.clamp((n - scale[0]) / (scale[1] - scale[0]), 0f, 1f);
            return BOTTOM - Math.round(part * (BOTTOM - TOP) * 8) / 8f;
        }

        private void chart(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, PanelBlockEntity be, float[] scale, boolean blink, int light) {
            Matrix4f m = pose.last().pose();
            Channel c = be.channels[0];
            ControlRoomRenderer.box(m, vc, -7f, -7f, 7f, -5.4f, 1.2f, 1.5f, CARD, light);
            text(pose, buffers, title(c, true), 0, -6.15f, 0.15f, 13.4f, 1.52f, 1f, INK, light);
            window(m, vc, LEFT, TOP, 6.6f, BOTTOM, light);
            flat(m, vc, LEFT, TOP, PEN, BOTTOM, 1.25f, PAPER, light);
            flat(m, vc, PEN, TOP, 6.6f, BOTTOM, 1.25f, CARD, light);
            boolean low = !Float.isNaN(c.low), high = !Float.isNaN(c.high);
            float top = high ? height(c.high, scale) : TOP, bottom = low ? height(c.low, scale) : BOTTOM;
            if (low || high) flat(m, vc, LEFT, top, PEN, bottom, 1.27f, PAPER_NORMAL, light);
            // The marks on the scale, and their lines on the paper
            float step = step(scale[1] - scale[0], 5), far = Math.max(Math.abs(scale[0]), Math.abs(scale[1]));
            for (int i = Math.round((float) Math.ceil(scale[0] / step - 0.001)); i * step <= scale[1] + step * 0.001f; i++) {
                float y = height(i * step, scale);
                flat(m, vc, LEFT, Math.max(TOP, y - 0.04f), PEN, Math.min(BOTTOM, y + 0.04f), 1.29f, LINE, light);
                flat(m, vc, 3.95f, Math.max(TOP, y - 0.07f), 4.3f, Math.min(BOTTOM, y + 0.07f), 1.31f, INK, light);
                text(pose, buffers, mark(i * step, step, far), 5.45f, Mth.clamp(y, TOP + 0.5f, BOTTOM - 0.5f), 0.1f, 2.2f, 1.31f, 1f, INK, light);
            }
            // Time lines, printed on the paper and so moving with it
            float wide = (PEN - LEFT) / SAMPLES;
            for (int i = 0; i < SAMPLES; i++) if (Math.floorMod(be.count + i, 12) == 0)
                flat(m, vc, LEFT + i * wide, TOP, LEFT + i * wide + 0.08f, BOTTOM, 1.29f, LINE, light);
            for (float limit : new float[]{c.low, c.high}) if (limit >= scale[0] && limit <= scale[1]) {
                float y = height(limit, scale);
                flat(m, vc, LEFT, Math.max(TOP, y - 0.08f), PEN, Math.min(BOTTOM, y + 0.08f), 1.31f, RED, light);
            }
            strip(m, vc, c, scale, light);
            // The trace: each sample a column down or up to the next, equal ones drawn as one
            for (int i = 0, n; i < SAMPLES; i += n) {
                n = 1;
                if (Float.isNaN(be.trace[i])) continue;
                float y = height(be.trace[i], scale);
                boolean out = be.trace[i] < c.low || be.trace[i] > c.high;
                while (i + n < SAMPLES && height(be.trace[i + n], scale) == y && !Float.isNaN(be.trace[i + n]) && (be.trace[i + n] < c.low || be.trace[i + n] > c.high) == out) n++;
                float next = i + n < SAMPLES && !Float.isNaN(be.trace[i + n]) ? height(be.trace[i + n], scale) : y, x = LEFT + i * wide, end = x + n * wide;
                int ink = out ? 0xFFB3241A : TRACE;
                flat(m, vc, x, Math.max(TOP, y - 0.13f), end, Math.min(BOTTOM, y + 0.13f), 1.34f, ink, light);
                if (next != y) flat(m, vc, end - 0.2f, Math.max(TOP, Math.min(y, next) - 0.13f), end, Math.min(BOTTOM, Math.max(y, next) + 0.13f), 1.34f, ink, light);
            }
            // The pen on its rail
            ControlRoomRenderer.box(m, vc, 3.15f, TOP, 3.4f, BOTTOM, 1.25f, 1.45f, 0xFF6E747A, light);
            if (!Float.isNaN(c.shown)) {
                float y = Mth.clamp(height(c.shown, scale), TOP + 0.3f, BOTTOM - 0.3f);
                ControlRoomRenderer.box(m, vc, 2.9f, y - 0.3f, 3.75f, y + 0.3f, 1.35f, 1.9f, c.out() != 0 ? RED : 0xFF2C3036, light);
                ControlRoomRenderer.box(m, vc, 2.55f, y - 0.12f, 2.9f, y + 0.12f, 1.35f, 1.7f, 0xFF2C3036, light);
            }
            ControlRoomRenderer.box(m, vc, -7f, 4.7f, 4.6f, 7f, 1.2f, 1.5f, DARK, light);
            if (!c.set()) text(pose, buffers, Component.translatable("criticality.gauge.not_linked").getString(), -1.2f, 5.85f, 0.17f, 10.8f, 1.52f, 1f, GREY, light);
            else if (!c.signal) text(pose, buffers, Component.translatable("criticality.gauge.no_signal").getString(), -1.2f, 5.85f, 0.17f, 10.8f, 1.52f, 1f, 0xFFE8503A, light);
            else {
                text(pose, buffers, Component.translatable(c.meter).getString(), -4.1f, 5.85f, 0.12f, 5.2f, 1.52f, 1f, CARD, light);
                text(pose, buffers, c.value.isEmpty() ? "-" : c.value, 1.6f, 5.85f, 0.17f, 5.4f, 1.52f, 1f, GLOW, LightTexture.FULL_BRIGHT);
            }
            lamp(m, vc, 5.85f, 5.85f, 1.1f, c.out() != 0, blink, light);
        }

        /** The band beside the chart's scale: red, green, red. */
        private static void strip(Matrix4f m, VertexConsumer vc, Channel c, float[] scale, int light) {
            float high = Float.isNaN(c.high) ? TOP : height(c.high, scale), low = Float.isNaN(c.low) ? BOTTOM : height(c.low, scale);
            boolean none = Float.isNaN(c.low) && Float.isNaN(c.high);
            if (high > TOP) flat(m, vc, 3.5f, TOP, 3.95f, high, 1.3f, RED, light);
            if (low > high) flat(m, vc, 3.5f, high, 3.95f, low, 1.3f, none ? GREY : GREEN, light);
            if (low < BOTTOM) flat(m, vc, 3.5f, low, 3.95f, BOTTOM, 1.3f, RED, light);
        }

        /** A drum: how far round it is from the pointer to the edge of the window, and how far one mark is from the next. */
        private static final float EDGE = 1.25f, TURN = 0.52f;
        private static final int ROWS = 16;

        private void drum(PoseStack pose, MultiBufferSource buffers, VertexConsumer vc, Channel c, float[] scale, float cx, boolean blink, int light) {
            Matrix4f m = pose.last().pose();
            float half = 1.9f, top = -3.9f, bottom = 4.1f, middle = (top + bottom) / 2, radius = (bottom - top) / 2 / Mth.sin(EDGE);
            ControlRoomRenderer.box(m, vc, cx - 2.2f, -7f, cx + 2.2f, -4.8f, 1.2f, 1.5f, CARD, light);
            String[] lines = split(title(c, false));
            if (lines.length == 1) text(pose, buffers, lines[0], cx, -5.9f, 0.11f, 4.1f, 1.52f, 1f, INK, light);
            else for (int i = 0; i < 2; i++) text(pose, buffers, lines[i], cx, -6.35f + i * 0.95f, 0.09f, 4.1f, 1.52f, 1f, INK, light);
            window(m, vc, cx - half, top, cx + half, bottom, light);
            boolean live = !Float.isNaN(c.shown);
            float step = step(scale[1] - scale[0], 10), far = Math.max(Math.abs(scale[0]), Math.abs(scale[1]));
            // The drum, a row of pixels at a time: darker where it turns away
            float tall = (bottom - top) / ROWS;
            for (int r = 0; r < ROWS; r++) {
                float y = top + r * tall, angle = (float) Math.asin((middle - y - tall / 2) / radius), shade = 0.42f + 0.58f * Mth.cos(angle);
                float n = live ? c.shown + angle / TURN * step : 0;
                boolean on = live && n >= scale[0] - step * 0.12f && n <= scale[1] + step * 0.12f;
                flat(m, vc, cx - half, y, cx + half, y + tall, 1.25f, ControlRoomRenderer.shade(CARD, shade), light);
                if (on) flat(m, vc, cx - half, y, cx - half + 0.6f, y + tall, 1.27f, ControlRoomRenderer.shade(zone(c, n), shade), light);
            }
            if (live) {
                int first = Math.round((float) Math.ceil(scale[0] / step * 2 - 0.001)), last = Math.round((float) Math.floor(scale[1] / step * 2 + 0.001));
                // Only those that are round the front
                int at = Math.round(c.shown / step * 2);
                for (int i = Math.max(first, at - 6); i <= Math.min(last, at + 6); i++) {
                    float angle = (i * step / 2 - c.shown) / step * TURN;
                    if (Math.abs(angle) > EDGE - 0.02f) continue;
                    float y = middle - Mth.sin(angle) * radius, flat = Mth.cos(angle);
                    boolean whole = i % 2 == 0;
                    int ink = ControlRoomRenderer.shade(INK, 0.6f + 0.4f * flat);
                    flat(m, vc, cx - half + 0.6f, Math.max(top, y - 0.1f * flat), cx - half + (whole ? 1.2f : 0.95f), Math.min(bottom, y + 0.1f * flat), 1.29f, ink, light);
                    if (whole && Math.abs(angle) < EDGE - 0.2f) text(pose, buffers, mark(i / 2 * step, step, far), cx + 0.55f, y, 0.13f, 2.4f, 1.29f, flat, ink, light);
                }
                // The pointer: a red line over the glass between two black wedges
                flat(m, vc, cx - half, middle - 0.07f, cx + half, middle + 0.07f, 1.6f, RED, light);
            }
            for (int side = -1; side <= 1; side += 2) {
                float x = cx + side * half;
                ControlRoomRenderer.box(m, vc, Math.min(x, x + side * 0.5f), middle - 0.55f, Math.max(x, x + side * 0.5f), middle + 0.55f, 2f, 2.2f, 0xFFD8D2BC, light);
                ControlRoomRenderer.box(m, vc, Math.min(x, x - side * 0.3f), middle - 0.25f, Math.max(x, x - side * 0.3f), middle + 0.25f, 1.6f, 2.1f, 0xFFD8D2BC, light);
            }
            ControlRoomRenderer.box(m, vc, cx - 2.2f, 5.1f, cx + 2.2f, 7f, 1.2f, 1.5f, DARK, light);
            lamp(m, vc, cx + 1.5f, 6.05f, 0.6f, c.out() != 0, blink, light);
            String value = c.set() && !c.signal ? Component.translatable("criticality.gauge.no_signal").getString() : !c.set() || c.value.isEmpty() ? "-" : c.value;
            text(pose, buffers, value, cx - 0.65f, 6.05f, 0.11f, 2.8f, 1.52f, 1f, c.set() && !c.signal ? 0xFFE8503A : GLOW, c.signal ? LightTexture.FULL_BRIGHT : light);
        }

        /** A square red lamp that blinks while its reading is past a limit. */
        private static void lamp(Matrix4f m, VertexConsumer vc, float cx, float cy, float r, boolean out, boolean blink, int light) {
            boolean lit = out && blink;
            ControlRoomRenderer.box(m, vc, cx - r, cy - r, cx + r, cy + r, 1.2f, 1.6f, RIM, light);
            float s = r * 0.65f;
            ControlRoomRenderer.box(m, vc, cx - s, cy - s, cx + s, cy + s, 1.6f, 1.95f, lit ? 0xFFFF4A36 : 0xFF55201A, lit ? LightTexture.FULL_BRIGHT : light);
        }

        /** What is written over a reading: the player's name for it, else its machine, and on a drum the reading too. */
        private static String title(Channel c, boolean chart) {
            if (!c.name.isEmpty()) return c.name;
            if (!c.set()) return "";
            String machine = CustomAnnunciator.shown(c.called, false).getString();
            return chart || c.meter.isEmpty() ? machine : machine + "\n" + Component.translatable(c.meter).getString();
        }

        /** Words over one line or two, broken where the halves come out closest. */
        private String[] split(String s) {
            if (s.indexOf('\n') >= 0) return s.split("\n", 2);
            if (font.width(s) * 0.09f <= 4.1f) return new String[]{s};
            int best = -1, least = Integer.MAX_VALUE;
            for (int i = s.indexOf(' '); i >= 0; i = s.indexOf(' ', i + 1)) {
                int wide = Math.max(font.width(s.substring(0, i)), font.width(s.substring(i + 1)));
                if (wide < least) {
                    least = wide;
                    best = i;
                }
            }
            return best < 0 ? new String[]{s} : new String[]{s.substring(0, best), s.substring(best + 1)};
        }

        /** Text with its middle at cx, cy, squeezed to fit the width, and flattened for a drum that turns away. */
        private void text(PoseStack pose, MultiBufferSource buffers, String s, float cx, float cy, float size, float width, float z, float flat, int colour, int light) {
            if (s.isEmpty()) return;
            float scale = Math.min(size, width / font.width(s));
            pose.pushPose();
            pose.translate(cx, cy, z);
            pose.scale(scale, scale * flat, scale);
            font.drawInBatch(s, -font.width(s) / 2f, -3.5f, colour, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
            pose.popPose();
        }
    }
}
