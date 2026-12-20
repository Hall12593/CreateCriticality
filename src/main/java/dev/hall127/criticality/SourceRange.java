package dev.hall127.criticality;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Source Range Monitor: the startup instrument of a real control room. Neutron detectors at the
 * core count the few neutrons a shut-down reactor still gives off, from about 2 counts a second
 * with the rods in to 100,000 at the top of its range, a twentieth of full power, where its high
 * voltage cuts out and it reads ABOVE RANGE. Its count-rate meter is on a log scale, its startup
 * rate meter shows how many decades a minute the count is climbing (or falling), and its old
 * speaker clicks every count, faster and faster as the reactor nears critical: the sound
 * operators pull rods to. A right-click flips its speaker switch, to silence it.
 */
public final class SourceRange {

    private SourceRange() {}

    /** Counts a second per share of full power, and the top of the range. */
    static final float CPS_PER_SHARE = 2e6f, TOP = 1e5f, TOP_DECADES = 5f;
    /** Startup rate scale, decades a minute. */
    static final float DPM_MIN = -1f, DPM_MAX = 5f;

    public static class MonitorBlock extends ControlRoom.LinkedBlock {
        public static final MapCodec<MonitorBlock> CODEC = simpleCodec(MonitorBlock::new);

        public MonitorBlock(Properties properties) {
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
            return ControlRoom.faceBox(state, -7, -7, 7, 7, 3);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new MonitorBlockEntity(Criticality.SOURCE_RANGE_BE.get(), pos, state);
        }

        /** Right-click: the speaker switch. The meters keep counting either way. */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!(level.getBlockEntity(pos) instanceof MonitorBlockEntity be)) return InteractionResult.PASS;
            if (!level.isClientSide()) {
                be.speaker(!be.speaker);
                player.displayClientMessage(Component.translatable("criticality.source_range.speaker_"
                        + (be.speaker ? "on" : "off")).withStyle(ChatFormatting.GOLD), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
    }

    public static class MonitorBlockEntity extends ControlRoom.LinkedBlockEntity implements PanelControls.Target {
        /** Counts a second (0 with no reactor), and the startup rate in decades a minute. */
        float cps, dpm;
        /** The speaker switch, kept with the block. */
        boolean speaker = true;
        private float lastLog = Float.NaN;
        // Client: the needles as drawn, easing toward the readings
        float shownCount = -1, shownRate = 0;

        public MonitorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        /** Flips the speaker switch, with its click. */
        void speaker(boolean on) {
            if (on == speaker || level == null) return;
            speaker = on;
            changed();
            level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, on ? 1.3f : 1.1f);
        }

        // A panel control works the speaker switch: a switch or lever sets it, a knob turns it on
        // (up) or off (down), a button flips it.
        @Override
        public void set(int percent) {
            speaker(percent > 0);
        }

        @Override
        public void step(int direction) {
            speaker(direction > 0);
        }

        @Override
        public void press() {
            speaker(!speaker);
        }

        @Override
        public boolean on() {
            return speaker;
        }

        @Override
        public Component targetName() {
            return Component.translatable("criticality.source_range.speaker");
        }

        boolean aboveRange() {
            return cps > TOP;
        }

        @Override
        void tick() {
            super.tick();
            if (level == null) return;
            if (level.isClientSide()) {
                clicks();
                return;
            }
            if (level.getGameTime() % 5 != 0) return;
            ReactorControllerBlockEntity r = ControlRoom.reactor(level, worldPosition);
            float nCps = r == null ? 0f : r.powerShare() * CPS_PER_SHARE;
            float log = (float) Math.log10(Math.max(1e-3f, nCps));
            // Decades per minute over these five ticks, smoothed over a few seconds as the meter's own lag
            float rate = Float.isNaN(lastLog) || r == null ? 0f : (log - lastLog) * (1200f / 5f);
            lastLog = r == null ? Float.NaN : log;
            float nDpm = dpm + (Math.max(-3f, Math.min(10f, rate)) - dpm) * 0.12f;
            if (Math.abs(nDpm) < 0.005f) nDpm = 0f;
            boolean changed = Math.abs(Math.log10(Math.max(0.01f, nCps)) - Math.log10(Math.max(0.01f, cps))) > 0.01
                    || Math.abs(nDpm - dpm) > 0.02f || (nCps > TOP) != aboveRange();
            cps = nCps;
            dpm = nDpm;
            if (changed) changed();
        }

        /**
         * Its speaker: each count a click, at random like real counts. Above a few dozen a second
         * the ear can't follow, so the rate it plays climbs ever more slowly; above range it falls
         * silent with the cut detectors.
         */
        private void clicks() {
            if (!speaker || !reached || cps <= 0f || aboveRange()) return;
            float perSecond = Math.min(60f, 1.1f * (float) Math.pow(cps, 0.55));
            float perTick = perSecond / 20f;
            int n = 0;
            // Poisson by inversion; enough for a handful a tick
            double l = Math.exp(-perTick), pr = 1.0;
            do {
                n++;
                pr *= level.random.nextDouble();
            } while (pr > l && n < 6);
            n--;
            for (int i = 0; i < Math.min(3, n); i++)
                level.playLocalSound(worldPosition, Criticality.SOURCE_RANGE_CLICK_SOUND.get(), SoundSource.BLOCKS,
                        0.45f, 0.92f + level.random.nextFloat() * 0.16f, false);
        }

        /** Readings are not saved, only the speaker switch; a Ponder scene sets readings this way. */
        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            speaker = !tag.getBoolean("SpeakerOff");
            if (tag.contains("Cps")) handleUpdateTag(tag, registries);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!speaker) tag.putBoolean("SpeakerOff", true);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            tag.putFloat("Cps", cps);
            tag.putFloat("Dpm", dpm);
            tag.putBoolean("SpeakerOff", !speaker);
            return tag;
        }

        @Override
        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
            super.handleUpdateTag(tag, registries);
            cps = tag.getFloat("Cps");
            dpm = tag.getFloat("Dpm");
            speaker = !tag.getBoolean("SpeakerOff");
        }
    }
}
