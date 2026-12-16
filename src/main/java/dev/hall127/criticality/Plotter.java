package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import com.mojang.math.Axis;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * The Plotter: a chart recorder for the control room. Two pens, red and blue, each draw one of
 * the reactor's readings on a paper strip that creeps forward, so the last few minutes can be
 * read at a glance. It reads the reactor its Signal Cables reach.
 */
public final class Plotter {

    private Plotter() {}

    /** Samples on the paper, and ticks between them: 96 x 2 s, a little over three minutes. */
    static final int SAMPLES = 96, EVERY = 40;
    static final int RED = 0xFFC8231E, BLUE = 0xFF1F4FC8;

    public static class PlotterBlock extends HorizontalDirectionalBlock implements EntityBlock {
        public static final MapCodec<PlotterBlock> CODEC = simpleCodec(PlotterBlock::new);
        private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 12, 16);

        public PlotterBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PlotterBlockEntity(Criticality.PLOTTER_BE.get(), pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return level.isClientSide() ? null : (l, p, s, be) -> {
                if (be instanceof PlotterBlockEntity plotter) plotter.tick();
            };
        }

        /** Right-click picks what the red pen draws; sneak-right-click the blue pen. */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (level.getBlockEntity(pos) instanceof PlotterBlockEntity plotter) {
                int pen = player.isShiftKeyDown() ? 1 : 0;
                plotter.pens[pen] = next(plotter.pens[pen]);
                plotter.clear(pen);
                plotter.changed();
                level.playSound(null, pos, SoundEvents.UI_LOOM_SELECT_PATTERN, SoundSource.BLOCKS, 0.6f, 1.4f);
                player.displayClientMessage(Component.translatable(pen == 0 ? "criticality.plotter.red" : "criticality.plotter.blue",
                        Component.translatable(plotter.pens[pen].key())).withStyle(pen == 0 ? ChatFormatting.RED : ChatFormatting.BLUE), true);
            }
            return InteractionResult.SUCCESS;
        }

        /** The readings worth a line: the reactor's state is a word, not a number. */
        private static ReactorReadings next(ReactorReadings reading) {
            ReactorReadings n = ReactorReadings.of(reading.ordinal() + 1);
            return n == ReactorReadings.STATUS ? ReactorReadings.of(n.ordinal() + 1) : n;
        }
    }

    public static class PlotterBlockEntity extends BlockEntity {
        final ReactorReadings[] pens = {ReactorReadings.HEAT, ReactorReadings.PRESSURE};
        /** Per pen, the samples oldest first, as thousandths of full scale; -1 where there was no signal. */
        final short[][] trace = new short[2][SAMPLES];
        final String[] values = {"", ""};
        boolean reached;

        public PlotterBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
            clear(0);
            clear(1);
        }

        void clear(int pen) {
            java.util.Arrays.fill(trace[pen], (short) -1);
        }

        void tick() {
            if (level == null || level.getGameTime() % EVERY != Math.floorMod(worldPosition.hashCode(), EVERY)) return;
            ReactorControllerBlockEntity reactor = ControlRoom.reactor(level, worldPosition);
            reached = reactor != null;
            for (int pen = 0; pen < 2; pen++) {
                System.arraycopy(trace[pen], 1, trace[pen], 0, SAMPLES - 1);
                trace[pen][SAMPLES - 1] = reactor == null ? -1
                        : (short) Math.round(Math.max(0f, Math.min(1f, pens[pen].fraction(reactor))) * 1000f);
                values[pen] = reactor == null ? "" : pens[pen].value(reactor).getString();
            }
            changed();
        }

        void changed() {
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        private void write(CompoundTag tag) {
            tag.putInt("Red", pens[0].ordinal());
            tag.putInt("Blue", pens[1].ordinal());
            for (int pen = 0; pen < 2; pen++) {
                int[] t = new int[SAMPLES];
                for (int i = 0; i < SAMPLES; i++) t[i] = trace[pen][i];
                tag.putIntArray("Trace" + pen, t);
                tag.putString("Value" + pen, values[pen]);
            }
            tag.putBoolean("Reached", reached);
        }

        private void read(CompoundTag tag) {
            pens[0] = ReactorReadings.of(tag.getInt("Red"));
            pens[1] = tag.contains("Blue") ? ReactorReadings.of(tag.getInt("Blue")) : ReactorReadings.PRESSURE;
            for (int pen = 0; pen < 2; pen++) {
                int[] t = tag.getIntArray("Trace" + pen);
                for (int i = 0; i < SAMPLES; i++) trace[pen][i] = i < t.length ? (short) t[i] : -1;
                values[pen] = tag.getString("Value" + pen);
            }
            reached = tag.getBoolean("Reached");
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            write(tag);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            read(tag);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            write(tag);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            read(tag);
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void onDataPacket(net.minecraft.network.Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
            read(packet.getTag());
        }
    }

    /** Lines for the label beside the crosshair. */
    static List<Component> label(PlotterBlockEntity be) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("block.criticality.plotter"));
        if (!be.reached) {
            lines.add(Component.translatable("criticality.control.no_signal").withStyle(ChatFormatting.DARK_RED));
            return lines;
        }
        lines.add(Component.translatable(be.pens[0].key()).append(": " + be.values[0]).withStyle(ChatFormatting.RED));
        lines.add(Component.translatable(be.pens[1].key()).append(": " + be.values[1]).withStyle(ChatFormatting.BLUE));
        return lines;
    }

    // ── Drawing the paper ─────────────────────────────────────────────────────

    /**
     * Draws the paper in the window on top: across it the value, from left (0) to right (full
     * scale); along it time, the newest at the pens at the back, older lines creeping forward.
     */
    public static class Renderer implements BlockEntityRenderer<PlotterBlockEntity> {
        private final PanelMesh.Cache meshes = new PanelMesh.Cache();

        public Renderer(BlockEntityRendererProvider.Context context) {}

        @Override
        public void render(PlotterBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            long key = light;
            for (short[] t : be.trace) key = PanelMesh.mix(key, java.util.Arrays.hashCode(t));
            meshes.draw(be, key, pose, buffers, (p, b) -> lay(be, p, b, light));
        }

        private void lay(PlotterBlockEntity be, PoseStack pose, MultiBufferSource buffers, int light) {
            Direction facing = be.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
            pose.pushPose();
            pose.translate(0.5f, 12.02f / 16f, 0.5f);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
            // Mirrored in x so full scale is on the right of someone standing at the front
            pose.scale(-1 / 16f, 1 / 16f, 1 / 16f);
            // Now x across (right as seen from the front), z towards the reader at the front, y up
            Matrix4f m = pose.last().pose();
            VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
            flat(m, vc, -6f, -6f, 6f, 6f, 0f, 0xFFF2ECDC, light);
            for (int i = 1; i < 6; i++) {
                float x = -6f + i * 2f;
                flat(m, vc, x - 0.05f, -6f, x + 0.05f, 6f, 0.01f, 0xFFE3B9B0, light);
            }
            // Time lines every 30 seconds of paper
            for (int i = 1; i < 6; i++) {
                float z = -6f + i * 12f / 6f;
                flat(m, vc, -6f, z - 0.04f, 6f, z + 0.04f, 0.01f, 0xFFE8CFC9, light);
            }
            for (int pen = 0; pen < 2; pen++) trace(m, vc, be.trace[pen], pen == 0 ? RED : BLUE, light, 0.02f + pen * 0.01f);
            // The pen carriage across the back, and the pens where the last sample was
            flat(m, vc, -6.5f, -6.6f, 6.5f, -5.9f, 0.6f, 0xFF4A4F55, light);
            for (int pen = 0; pen < 2; pen++) {
                short v = be.trace[pen][SAMPLES - 1];
                if (v < 0) continue;
                float x = -6f + v / 1000f * 12f;
                flat(m, vc, x - 0.4f, -6.4f, x + 0.4f, -5.6f, 0.9f, pen == 0 ? RED : BLUE, light);
            }
            pose.popPose();
        }

        private static void trace(Matrix4f m, VertexConsumer vc, short[] t, int colour, int light, float y) {
            float step = 12f / (SAMPLES - 1);
            for (int i = 0; i + 1 < SAMPLES; i++) {
                if (t[i] < 0 || t[i + 1] < 0) continue;
                // Newest at the back (z = -6), oldest at the front (z = +6)
                float z0 = 6f - i * step, z1 = 6f - (i + 1) * step;
                float x0 = -6f + t[i] / 1000f * 12f, x1 = -6f + t[i + 1] / 1000f * 12f;
                segment(m, vc, x0, z0, x1, z1, y, 0.12f, colour, light);
            }
        }

        private static void segment(Matrix4f m, VertexConsumer vc, float x0, float z0, float x1, float z1, float y, float w,
                                    int c, int light) {
            float dx = x1 - x0, dz = z1 - z0;
            float len = (float) Math.sqrt(dx * dx + dz * dz);
            if (len < 1e-4f) return;
            float nx = -dz / len * w, nz = dx / len * w;
            vertex(m, vc, x0 + nx, y, z0 + nz, c, light);
            vertex(m, vc, x0 - nx, y, z0 - nz, c, light);
            vertex(m, vc, x1 - nx, y, z1 - nz, c, light);
            vertex(m, vc, x1 + nx, y, z1 + nz, c, light);
            vertex(m, vc, x1 + nx, y, z1 + nz, c, light);
            vertex(m, vc, x1 - nx, y, z1 - nz, c, light);
            vertex(m, vc, x0 - nx, y, z0 - nz, c, light);
            vertex(m, vc, x0 + nx, y, z0 + nz, c, light);
        }

        private static void flat(Matrix4f m, VertexConsumer vc, float x0, float z0, float x1, float z1, float y, int c, int light) {
            vertex(m, vc, x0, y, z0, c, light);
            vertex(m, vc, x0, y, z1, c, light);
            vertex(m, vc, x1, y, z1, c, light);
            vertex(m, vc, x1, y, z0, c, light);
            vertex(m, vc, x1, y, z0, c, light);
            vertex(m, vc, x1, y, z1, c, light);
            vertex(m, vc, x0, y, z1, c, light);
            vertex(m, vc, x0, y, z0, c, light);
        }

        private static void vertex(Matrix4f m, VertexConsumer vc, float x, float y, float z, int c, int light) {
            vc.addVertex(m, x, y, z).setColor(c).setLight(light);
        }
    }
}
