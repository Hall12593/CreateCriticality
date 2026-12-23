package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

import java.util.HashMap;
import java.util.Map;

/**
 * Client side: the drone of spinning Gas Centrifuges. They stand in rows, so one speaks for those
 * close round it: a loop each would be loud, and use up the sounds the game can play at once.
 */
final class CentrifugeSounds {

    private static final Map<BlockPos, Loop> PLAYING = new HashMap<>();
    /** How near another has to be, in blocks, to be heard for this one too. */
    private static final double SHARED = 4.5;

    private CentrifugeSounds() {}

    static void update(GasCentrifuge.CentrifugeBlockEntity be) {
        // Only in the world played in, not a Ponder scene's
        if (be.getLevel() != Minecraft.getInstance().level) return;
        BlockPos pos = be.getBlockPos();
        Loop loop = PLAYING.get(pos);
        var sounds = Minecraft.getInstance().getSoundManager();
        if (loop != null && sounds.isActive(loop)) return;
        if (loop != null) {
            LoopRetry.dropped(pos);
            loop.finish();
        }
        for (Loop other : PLAYING.values())
            if (other.be.getLevel() == be.getLevel() && other.be.motorRpm() > 0f && other.be.getBlockPos().closerThan(pos, SHARED)) return;
        if (!LoopRetry.mayStart(pos)) return;
        loop = new Loop(be);
        PLAYING.put(pos.immutable(), loop);
        sounds.play(loop);
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        final GasCentrifuge.CentrifugeBlockEntity be;
        private float level, speed;

        Loop(GasCentrifuge.CentrifugeBlockEntity be) {
            super(Criticality.GAS_CENTRIFUGE_SOUND.get(), SoundSource.BLOCKS, RandomSource.create());
            this.be = be;
            looping = true;
            delay = 0;
            volume = 0.01f;
            attenuation = SoundInstance.Attenuation.LINEAR;
            x = be.getBlockPos().getX() + 0.5;
            y = be.getBlockPos().getY() + 0.5;
            z = be.getBlockPos().getZ() + 0.5;
        }

        @Override
        public void tick() {
            if (be.isRemoved() || be.getLevel() != Minecraft.getInstance().level) {
                finish();
                return;
            }
            float now = Math.min(1f, be.motorRpm() / GasCentrifuge.FULL_SPEED);
            // A light rotor that hardly rubs on anything: soon up to speed, long in stopping
            speed += (now - speed) * (now > speed ? 0.05f : 0.02f);
            level += ((now > 0f ? 0.15f + 0.4f * now : 0f) - level) * (now > 0f ? 0.05f : 0.02f);
            volume = Math.max(0.001f, level);
            pitch = 0.5f + 0.5f * speed;
            if (now == 0f && level < 0.02f) finish();
        }

        void finish() {
            PLAYING.remove(be.getBlockPos(), this);
            stop();
        }
    }
}
