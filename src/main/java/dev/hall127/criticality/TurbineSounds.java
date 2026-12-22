package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.HashMap;
import java.util.Map;

/**
 * Client side: the sound of a big turbine, from the middle of its casing. Two loops: the deep roar
 * of the steam through it, as loud as the steam it takes, and the whine of the rotor, rising in
 * pitch with its speed, so it is heard running up and, when the steam stops, coasting down for half
 * a minute. In its last turns the rotor knocks once a turn as it settles.
 */
final class TurbineSounds {

    private static final Map<BlockPos, Loop[]> PLAYING = new HashMap<>();
    private static final Map<BlockPos, Long> LAST_KNOCK = new HashMap<>();
    static void forget() {
        LAST_KNOCK.clear();
    }

    /** Below this the rotor knocks once a turn. */
    private static final float KNOCK_RPM = 20f;

    private TurbineSounds() {}

    static void update(TurbineBearingBlockEntity be) {
        // Only in the world played in, not a Ponder scene's
        if (be.getLevel() != Minecraft.getInstance().level) return;
        BlockPos pos = be.getBlockPos();
        boolean on = be.formed() && (be.drawnRpm > 0.5f || be.flow > 0.05f);
        Loop[] loops = PLAYING.get(pos);
        var sounds = Minecraft.getInstance().getSoundManager();
        if (!on) {
            if (loops != null) stop(be);
            return;
        }
        if (loops != null && (!sounds.isActive(loops[0]) || !sounds.isActive(loops[1]))) {
            LoopRetry.dropped(pos);
            stop(be);
            loops = null;
        }
        if (loops == null && LoopRetry.mayStart(pos)) {
            loops = new Loop[]{new Loop(be, Criticality.TURBINE_ROAR_SOUND.get(), true),
                    new Loop(be, Criticality.TURBINE_WHINE_SOUND.get(), false)};
            PLAYING.put(pos.immutable(), loops);
            for (Loop loop : loops) sounds.play(loop);
        }
        knock(be);
    }

    static void stop(TurbineBearingBlockEntity be) {
        Loop[] loops = PLAYING.remove(be.getBlockPos());
        if (loops != null) for (Loop loop : loops) loop.end();
    }

    /** Once a turn in the rotor's last turns: a heavy, dull knock as it rolls over. */
    private static void knock(TurbineBearingBlockEntity be) {
        float rpm = be.drawnRpm;
        if (rpm < 1.5f || rpm > KNOCK_RPM) return;
        long now = be.getLevel().getGameTime();
        long every = Math.max(10, Math.round(1200f / rpm));
        Long last = LAST_KNOCK.get(be.getBlockPos());
        if (last != null && now - last < every && now >= last) return;
        LAST_KNOCK.put(be.getBlockPos().immutable(), now);
        BlockPos at = middle(be);
        float share = rpm / KNOCK_RPM;
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(Criticality.TURBINE_KNOCK_SOUND.get(),
                SoundSource.BLOCKS, 0.5f + 0.8f * share, 0.85f + 0.2f * share, RandomSource.create(),
                at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5));
    }

    private static BlockPos middle(TurbineBearingBlockEntity be) {
        Direction in = be.getBlockState().getValue(BlockStateProperties.FACING).getOpposite();
        return be.getBlockPos().relative(in, Math.max(1, (be.interiorLength() + 1) / 2));
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        final TurbineBearingBlockEntity be;
        /** The roar follows the steam; the whine the rotor's speed. */
        final boolean roar;
        private float level;

        Loop(TurbineBearingBlockEntity be, SoundEvent sound, boolean roar) {
            super(sound, SoundSource.BLOCKS, RandomSource.create());
            this.be = be;
            this.roar = roar;
            looping = true;
            delay = 0;
            volume = 0.01f;
            attenuation = SoundInstance.Attenuation.LINEAR;
            BlockPos at = middle(be);
            x = at.getX() + 0.5;
            y = at.getY() + 0.5;
            z = at.getZ() + 0.5;
        }

        @Override
        public void tick() {
            if (be.isRemoved()) {
                end();
                return;
            }
            float speed = Math.min(1f, be.drawnRpm / TurbineBearingBlockEntity.TOP_SPEED);
            // Bigger turbines are louder and heard further: past 1 the volume only carries further
            float size = 1f + Math.min(1f, be.throughput / 1500f);
            if (roar) {
                float steam = be.throughput <= 0 ? 0f : Math.min(1f, be.flow / be.throughput);
                float want = steam > 0.005f ? (0.25f + 0.75f * (float) Math.sqrt(steam)) * size : 0f;
                level += (want - level) * 0.04f;
                pitch = 0.75f + 0.3f * speed + 0.1f * steam;
            } else {
                float want = speed > 0.002f ? (0.08f + 0.92f * speed) * size * 0.9f : 0f;
                level += (want - level) * 0.1f;
                // Past full speed, a rotor running away is heard climbing
                pitch = 0.5f + 1.3f * Math.min(1.15f, be.drawnRpm / TurbineBearingBlockEntity.TOP_SPEED);
            }
            volume = Math.max(0.001f, level);
        }

        void end() {
            stop();
        }
    }
}
