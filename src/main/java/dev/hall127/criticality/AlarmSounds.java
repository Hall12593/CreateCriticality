package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

import java.util.HashMap;
import java.util.Map;

/** Client side: one looping sound per sounding alarm, started and stopped as it changes. */
final class AlarmSounds {

    private static final Map<BlockPos, Loop> PLAYING = new HashMap<>();

    private AlarmSounds() {}

    static void update(ReactorAlarm.AlarmBlockEntity alarm) {
        BlockPos pos = alarm.getBlockPos();
        Loop loop = PLAYING.get(pos);
        var sounds = Minecraft.getInstance().getSoundManager();
        if (!alarm.active) {
            if (loop != null) stop(alarm);
            return;
        }
        if (loop != null && (loop.tone != alarm.tone || !sounds.isActive(loop))) {
            if (loop.tone == alarm.tone) LoopRetry.dropped(pos);
            loop.finish();
            PLAYING.remove(pos);
            loop = null;
        }
        if (loop == null && LoopRetry.mayStart(pos)) {
            loop = new Loop(alarm);
            PLAYING.put(pos, loop);
            sounds.play(loop);
        }
    }

    static void stop(ReactorAlarm.AlarmBlockEntity alarm) {
        Loop loop = PLAYING.remove(alarm.getBlockPos());
        if (loop != null) loop.finish();
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        final ReactorAlarm.AlarmBlockEntity alarm;
        final ReactorAlarm.Tone tone;

        Loop(ReactorAlarm.AlarmBlockEntity alarm) {
            super(alarm.tone.event(), SoundSource.BLOCKS, RandomSource.create());
            this.alarm = alarm;
            this.tone = alarm.tone;
            looping = true;
            delay = 0;
            volume = 1.5f;
            attenuation = SoundInstance.Attenuation.LINEAR;
            x = alarm.getBlockPos().getX() + 0.5;
            y = alarm.getBlockPos().getY() + 0.5;
            z = alarm.getBlockPos().getZ() + 0.5;
        }

        @Override
        public void tick() {
            if (alarm.isRemoved() || !alarm.active || alarm.tone != tone) finish();
        }

        void finish() {
            stop();
        }
    }
}
