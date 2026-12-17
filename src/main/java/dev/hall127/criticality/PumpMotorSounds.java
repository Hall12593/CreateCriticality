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
 * Client side: the hum of a big pump motor while it turns, rising in pitch and loudness as it
 * runs up and dying away as it coasts down.
 */
final class PumpMotorSounds {

    private static final Map<BlockPos, Loop> PLAYING = new HashMap<>();

    private PumpMotorSounds() {}

    static void update(LargePump.DriveBlockEntity drive) {
        Loop loop = PLAYING.get(drive.getBlockPos());
        var sounds = Minecraft.getInstance().getSoundManager();
        if (loop != null && !sounds.isActive(loop)) {
            LoopRetry.dropped(drive.getBlockPos());
            loop.finish();
            loop = null;
        }
        if (loop == null && LoopRetry.mayStart(drive.getBlockPos())) {
            loop = new Loop(drive);
            PLAYING.put(drive.getBlockPos().immutable(), loop);
            sounds.play(loop);
        }
    }

    static void stop(LargePump.DriveBlockEntity drive) {
        Loop loop = PLAYING.remove(drive.getBlockPos());
        if (loop != null) loop.finish();
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        final LargePump.DriveBlockEntity drive;
        private float level;

        Loop(LargePump.DriveBlockEntity drive) {
            super(Criticality.PUMP_MOTOR_SOUND.get(), SoundSource.BLOCKS, RandomSource.create());
            this.drive = drive;
            looping = true;
            delay = 0;
            volume = 0.01f;
            attenuation = SoundInstance.Attenuation.LINEAR;
            // From the middle of the motor, a block behind the drive
            BlockPos at = drive.getBlockPos().relative(drive.getBlockState().getValue(LargePump.DriveBlock.FACING).getOpposite());
            x = at.getX() + 0.5;
            y = at.getY() + 0.5;
            z = at.getZ() + 0.5;
        }

        @Override
        public void tick() {
            if (drive.isRemoved()) {
                finish();
                return;
            }
            float share = drive.kind == LargePump.Kind.NONE ? 0f : Math.min(1f, Math.abs(drive.getSpeed()) / LargePump.FULL_SPEED);
            float want = share > 0 ? 0.25f + 0.95f * (float) Math.sqrt(share) : 0f;
            // A heavy rotor: slow to run up, slower still to coast down
            level += (want - level) * (want > level ? 0.05f : 0.02f);
            volume = Math.max(0.001f, level);
            pitch = 0.55f + 0.45f * (float) Math.sqrt(Math.max(share, level / 1.2f));
            if (want == 0 && level < 0.02f) finish();
        }

        void finish() {
            PLAYING.remove(drive.getBlockPos(), this);
            stop();
        }
    }
}
