package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

import java.util.HashMap;
import java.util.Map;

/** Client side: the roar of a venting Steam Vent, loud with its flow, fading out when it stops. */
final class SteamVentSounds {

    private static final Map<BlockPos, Loop> PLAYING = new HashMap<>();

    private SteamVentSounds() {}

    static void update(SteamVent.VentBlockEntity vent) {
        Loop loop = PLAYING.get(vent.getBlockPos());
        var sounds = Minecraft.getInstance().getSoundManager();
        if (loop != null && !sounds.isActive(loop)) {
            LoopRetry.dropped(vent.getBlockPos());
            loop.finish();
            loop = null;
        }
        if (loop == null && LoopRetry.mayStart(vent.getBlockPos())) {
            loop = new Loop(vent);
            PLAYING.put(vent.getBlockPos().immutable(), loop);
            sounds.play(loop);
        }
    }

    static void stop(SteamVent.VentBlockEntity vent) {
        Loop loop = PLAYING.remove(vent.getBlockPos());
        if (loop != null) loop.finish();
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        final SteamVent.VentBlockEntity vent;
        private float level;

        Loop(SteamVent.VentBlockEntity vent) {
            super(Criticality.STEAM_VENT_SOUND.get(), SoundSource.BLOCKS, RandomSource.create());
            this.vent = vent;
            looping = true;
            delay = 0;
            volume = 0.01f;
            attenuation = SoundInstance.Attenuation.LINEAR;
            x = vent.getBlockPos().getX() + 0.5;
            y = vent.getBlockPos().getY() + 1.0;
            z = vent.getBlockPos().getZ() + 0.5;
        }

        @Override
        public void tick() {
            if (vent.isRemoved()) {
                finish();
                return;
            }
            float share = Math.min(1f, vent.flow / (float) SteamVent.FULL_FLOW);
            float want = vent.flow > 0 ? 0.5f + 1.5f * (float) Math.sqrt(share) : 0f;
            level += (want - level) * (want > level ? 0.2f : 0.08f);
            volume = Math.max(0.001f, level);
            pitch = 0.85f + 0.25f * share;
            if (want == 0 && level < 0.02f) finish();
        }

        void finish() {
            PLAYING.remove(vent.getBlockPos(), this);
            stop();
        }
    }
}
