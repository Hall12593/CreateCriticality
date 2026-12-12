package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * What a player sees, hears and feels of a reactor blowing up (see BlastPacket).
 *
 * <p>For a few seconds before, the ground trembles, with a deep rumble for those close by, while
 * steam spurts from round the vessel's lid (ReactorExplosion). The steam bursts it: the lid goes
 * up and a thick cloud pours out. In a meltdown the core goes a moment later, in a white flash, and
 * the blast travels out at the speed of sound: the ground shakes first, then the boom arrives,
 * sharp and heavy near the reactor, a long dark roll of thunder far away. Afterwards a thin pale
 * blue beam stands over the wreck for a few minutes, the air above the open core glowing, ionised
 * by its radiation, as it was seen over Chernobyl. The sounds come in three sizes, for small,
 * middling and big reactors.
 *
 * <p>The sounds play at the listener, turned toward the reactor, and not out in the world: Minecraft
 * would cut them off past their range, and sound mods that muffle what is behind walls would bury
 * them inside the vessel.
 */
@EventBusSubscriber(modid = CreateNuclearIndustrys.MODID, value = Dist.CLIENT)
public final class ClientBlast {

    /** Blocks per tick: 343 m/s. */
    private static final double SOUND_SPEED = 17.15;
    /** The ground carries the shock a few times faster than the air. */
    private static final double QUAKE_SPEED = 60;
    /** How long the ionised air over the open core glows after a meltdown, and how long it takes to fade. */
    private static final int BEAM_TICKS = 3600, BEAM_FADE = 1200;
    /** How high the beam reaches, and how fast it climbs there. */
    private static final float BEAM_HEIGHT = 420, BEAM_RISE = 6;

    private static final class Blast {
        final Vec3 at;
        final double top;
        final float radius, hear;
        final boolean meltdown;
        long warnStart = -1, warnEnd = -1, steamAt = -1, blastAt = -1;
        boolean steamHeard, blastHeard, quaked, steamQuaked, flashed;
        SoundInstance prelude;
        float seen = 1f;

        Blast(BlastPacket p) {
            at = p.at();
            top = p.top();
            radius = p.radius();
            hear = p.hear();
            meltdown = p.meltdown();
        }

        long last() {
            return Math.max(warnEnd, Math.max(steamAt, blastAt));
        }

        /** When nothing is left of it to see or hear. */
        long end() {
            return meltdown && blastAt >= 0 ? blastAt + BEAM_TICKS + BEAM_FADE : last() + 600;
        }

        /** 0 small, 1 middling, 2 big: picks the sound. */
        int size() {
            return meltdown ? (radius < 11 ? 0 : radius >= 20 ? 2 : 1) : (radius < 6 ? 0 : radius >= 10 ? 2 : 1);
        }
    }

    private static final List<Blast> BLASTS = new ArrayList<>();
    /** The camera shake, in degrees, and the white flash over the screen. */
    private static float shake, flash;

    private ClientBlast() {}

    static void handle(BlastPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        long now = mc.level.getGameTime();
        Blast blast = null;
        for (Blast b : BLASTS) if (b.at.distanceToSqr(p.at()) < 1) blast = b;
        if (blast == null) BLASTS.add(blast = new Blast(p));
        double d = mc.player.getEyePosition().distanceTo(p.at());
        switch (p.stage()) {
            case BlastPacket.WARN -> {
                blast.warnStart = now;
                blast.warnEnd = now + p.warnTicks();
                float near = near(blast, d, 6f);
                // Kept well under the explosions to come, so they stand out of it
                // A small vessel strains higher, a big one deeper
                if (near > 0) blast.prelude = play(CreateNuclearIndustrys.REACTOR_PRELUDE_SOUND.get(), blast, near * 0.3f,
                        new float[]{1.2f, 1f, 0.85f}[blast.size()]);
            }
            case BlastPacket.STEAM -> {
                blast.steamAt = now;
                if (blast.prelude != null) mc.getSoundManager().stop(blast.prelude);
                if (d < 384) steamCloud(blast);
            }
            case BlastPacket.BLAST -> blast.blastAt = now;
            default -> {}
        }
    }

    /** 1 at the reactor, falling to 0 at reach radii out. */
    private static float near(Blast b, double d, float reach) {
        return Mth.clamp(1f - (float) (d / (b.radius * reach)), 0f, 1f);
    }

    /** One of a sound's three sizes, for this blast: base_small, base, base_large. */
    private static SoundInstance playSized(String base, Blast b, float volume, float pitch) {
        String name = base + switch (b.size()) { case 0 -> "_small"; case 2 -> "_large"; default -> ""; };
        return play(ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, name), b, volume, pitch);
    }

    private static SoundInstance play(SoundEvent event, Blast b, float volume, float pitch) {
        return play(event.getLocation(), b, volume, pitch);
    }

    /** A sound at the listener, a couple of blocks toward the reactor so it comes from that side. */
    private static SoundInstance play(ResourceLocation event, Blast b, float volume, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = mc.player.getEyePosition();
        Vec3 toward = b.at.subtract(eye);
        toward = toward.lengthSqr() < 1e-4 ? Vec3.ZERO : toward.normalize().scale(2);
        // Relative to the listener: the offset turns with the camera, so give it in the camera's frame
        Camera camera = mc.gameRenderer.getMainCamera();
        Vector3f look = camera.getLookVector(), up = camera.getUpVector(), left = camera.getLeftVector();
        double fx = toward.x * -left.x + toward.y * -left.y + toward.z * -left.z;
        double fy = toward.x * up.x + toward.y * up.y + toward.z * up.z;
        double fz = toward.x * -look.x + toward.y * -look.y + toward.z * -look.z;
        SoundInstance sound = new SimpleSoundInstance(event, SoundSource.BLOCKS, Mth.clamp(volume, 0f, 1f),
                pitch, RandomSource.create(), false, 0, SoundInstance.Attenuation.NONE, fx, fy, fz, true);
        mc.getSoundManager().play(sound);
        return sound;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        shake *= 0.94f;
        if (shake < 0.01f) shake = 0;
        if (mc.level == null || mc.player == null) {
            BLASTS.clear();
            return;
        }
        if (BLASTS.isEmpty()) return;
        long now = mc.level.getGameTime();
        boolean shaking = Config.MELTDOWN_SCREEN_SHAKE.get();
        BLASTS.removeIf(b -> now > b.end() || now < b.last() - 400);
        for (Blast b : BLASTS) {
            double d = mc.player.getEyePosition().distanceTo(b.at);
            long sound = (long) (d / SOUND_SPEED), quake = (long) (d / QUAKE_SPEED);
            float wide = Mth.clamp(1f - (float) (d / b.hear), 0f, 1f);

            // The build-up: the ground trembling harder
            if (b.warnEnd >= 0 && now < b.warnEnd && b.steamAt < 0) {
                float p = (now - b.warnStart) / (float) Math.max(1, b.warnEnd - b.warnStart);
                if (shaking) shake = Math.max(shake, 1.2f * p * p * near(b, d, 8f));
            }
            // The broken vessel goes on pouring steam for a few seconds after it bursts
            if (b.steamAt >= 0 && now - b.steamAt < 80 && d < 384) {
                float left = 1f - (now - b.steamAt) / 80f;
                RandomSource random = mc.level.random;
                for (int i = 0; i < (int) ((2 + b.radius / 3) * left); i++)
                    mc.level.addParticle(CreateNuclearIndustrys.BLAST_STEAM_PARTICLE.get(), true,
                            b.at.x + (random.nextDouble() - 0.5) * b.radius * 0.4, b.top + random.nextDouble(),
                            b.at.z + (random.nextDouble() - 0.5) * b.radius * 0.4,
                            (random.nextDouble() - 0.5) * 0.4, 0.4 + random.nextDouble() * 0.8 * left, (random.nextDouble() - 0.5) * 0.4);
            }
            if (b.steamAt >= 0 && !b.steamQuaked && now >= b.steamAt + quake) {
                b.steamQuaked = true;
                if (shaking) shake = Math.max(shake, (b.meltdown ? 1.5f : 3f) * wide * wide);
            }
            if (b.steamAt >= 0 && !b.steamHeard && now >= b.steamAt + sound) {
                b.steamHeard = true;
                float v = Mth.clamp(1f - (float) (d / (b.meltdown ? b.hear * 0.5f : b.hear)), 0f, 1f);
                // A meltdown's first explosion is the short steam burst, a little under the core's blast to come
                if (v > 0) {
                    if (b.meltdown) playSized("reactor_steam_burst", b, v * 0.6f, 1f);
                    else playSized("reactor_rupture", b, v, 1f);
                }
            }
            // Over the open core, steam and smoke going straight up through the glowing air, thinning out as the glow fades
            float lit = beam(b, now);
            if (lit > 0 && d < 512) {
                RandomSource random = mc.level.random;
                float rate = (1f + b.radius / 8f) * Math.max(0.25f, lit);
                for (int i = 0; i < (int) rate + (random.nextFloat() < rate % 1 ? 1 : 0); i++)
                    mc.level.addParticle(CreateNuclearIndustrys.STEAM_PLUME_PARTICLE.get(), true,
                            b.at.x + (random.nextDouble() - 0.5) * b.radius * 0.35, b.top + random.nextDouble() * 2,
                            b.at.z + (random.nextDouble() - 0.5) * b.radius * 0.35, 0, 0, 0);
            }
            if (b.blastAt < 0) continue;
            // Light is there at once
            if (!b.flashed) {
                b.flashed = true;
                // Hills and walls in the way take most of it, but some light still spills over them
                Vec3 glow = new Vec3(b.at.x, b.top + 1.5 + b.radius * 0.15, b.at.z);
                HitResult hit = mc.level.clip(new ClipContext(mc.player.getEyePosition(), glow, ClipContext.Block.VISUAL,
                        ClipContext.Fluid.NONE, CollisionContext.empty()));
                b.seen = hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(glow) < b.radius ? 1f : 0.25f;
                float f = Mth.clamp(1f - (float) (d / (b.radius * 25f)), 0f, 1f) * b.seen;
                // Blinding close by; far off, a pale flicker across the sky
                flash = Math.max(flash, f > 0 ? 0.3f + 0.65f * f * f : 0.15f * wide * b.seen);
            }
            if (!b.quaked && now >= b.blastAt + quake) {
                b.quaked = true;
                if (shaking) shake = Math.max(shake, 0.6f + 5.5f * wide * wide);
            }
            if (!b.blastHeard && now >= b.blastAt + sound) {
                b.blastHeard = true;
                float close = (float) Math.pow(near(b, d, 10f), 0.8);
                float far = (float) Math.pow(wide, 0.6) * (1f - 0.3f * close);
                if (close > 0) {
                    playSized("reactor_explosion", b, close, 1f);
                    // A second, lower copy under it: one sound alone can't go past full volume
                    playSized("reactor_explosion", b, close * 0.8f, 0.8f);
                }
                // Far off, a small one's thunder is higher and shorter, a big one's deeper and longer
                if (far > 0.02f) play(CreateNuclearIndustrys.REACTOR_EXPLOSION_FAR_SOUND.get(), b, far, new float[]{1.2f, 1f, 0.82f}[b.size()]);
                // The shock in the air shakes a close listener again as it arrives
                if (shaking) shake = Math.max(shake, 4f * close);
            }
        }
    }

    /**
     * The cloud thrown out when the vessel bursts: steam rolling out sideways over the lid and
     * a column of it going straight up, thick enough to fill a hall.
     */
    private static void steamCloud(Blast b) {
        Minecraft mc = Minecraft.getInstance();
        RandomSource random = mc.level.random;
        float scale = 0.6f + b.radius / 25f;
        int count = (int) Math.min(600, 80 + b.radius * 18);
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            // Most of it rolls out low over the vessel; a little goes up after the lid, slower, so the lid is seen clear of it
            boolean column = random.nextFloat() < 0.12f;
            double out = (column ? 0.1 + random.nextDouble() * 0.3 : 0.5 + random.nextDouble() * 1.4) * scale;
            double up = (column ? 0.5 + random.nextDouble() * 0.6 : 0.02 + random.nextDouble() * 0.3) * scale;
            double from = random.nextDouble() * b.radius * 0.25;
            mc.level.addParticle(CreateNuclearIndustrys.BLAST_STEAM_PARTICLE.get(), true,
                    b.at.x + Math.cos(angle) * from, b.top + random.nextDouble() * 1.5, b.at.z + Math.sin(angle) * from,
                    Math.cos(angle) * out, up, Math.sin(angle) * out);
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (shake <= 0) return;
        double t = (Minecraft.getInstance().level == null ? 0 : Minecraft.getInstance().level.getGameTime()) + event.getPartialTick();
        float a = Math.min(shake, 6f);
        event.setPitch(event.getPitch() + a * (float) (Math.sin(t * 2.7) * 0.6 + Math.sin(t * 6.1 + 1) * 0.4));
        event.setYaw(event.getYaw() + a * (float) (Math.sin(t * 2.3 + 2) * 0.5 + Math.sin(t * 5.3 + 4) * 0.3));
        event.setRoll(event.getRoll() + a * (float) (Math.sin(t * 3.1 + 3) * 0.4));
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (flash <= 0.003f) {
            flash = 0;
            return;
        }
        var g = event.getGuiGraphics();
        int alpha = (int) (Mth.clamp(flash, 0f, 1f) * 235);
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), (alpha << 24) | 0xFFF6E8);
        flash *= 0.93f;
    }

    // ── The glare ─────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || BLASTS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float time = mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack.Pose pose = event.getPoseStack().last();
        // The flash as the core goes, seen through everything
        VertexConsumer out = buffers.getBuffer(CherenkovGlowRenderer.GLOW);
        boolean any = false;
        for (Blast b : BLASTS) {
            float k = glare(b, time) * b.seen;
            if (k <= 0.01f) continue;
            Vec3 at = new Vec3(b.at.x, b.top + 1.5 + b.radius * 0.15, b.at.z);
            Vector3f rel = new Vector3f((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z));
            // Far off it would shrink to a dot: keep it a size the eye can find
            float r = b.radius * Math.max(1f, rel.length() / 200f);
            CherenkovGlowRenderer.sprite(out, pose, rel, camera.rotation(), r * 0.35f, k, k, k);
            CherenkovGlowRenderer.sprite(out, pose, rel, camera.rotation(), r * 1.0f, 0.8f * k, 0.75f * k, 0.7f * k);
            CherenkovGlowRenderer.sprite(out, pose, rel, camera.rotation(), r * 2.6f, 0.3f * k, 0.28f * k, 0.25f * k);
            any = true;
        }
        if (any) buffers.endBatch(CherenkovGlowRenderer.GLOW);

        // The beam over the open core, behind hills and walls like any light out in the world
        out = buffers.getBuffer(CherenkovGlowRenderer.GLOW_DEPTH);
        any = false;
        float far = mc.gameRenderer.getDepthFar() * 0.85f;
        for (Blast b : BLASTS) {
            float k = beam(b, time);
            if (k <= 0.005f) continue;
            k *= 0.92f + 0.05f * (float) Math.sin(time * 0.31 + b.hashCode()) + 0.03f * (float) Math.sin(time * 1.7);
            Vector3f base = new Vector3f((float) (b.at.x - cam.x), (float) (b.top + 0.5 - cam.y), (float) (b.at.z - cam.z));
            float distance = base.length();
            // Out past the far plane, drawn nearer and smaller, so it looks the same
            float shrink = distance > far ? far / distance : 1f;
            base.mul(shrink);
            float height = Math.min(BEAM_HEIGHT, (time - b.blastAt) * BEAM_RISE) * shrink;
            // Thin, but never thinner than a line you can see
            float half = (0.4f + b.radius * 0.035f) * Math.max(1f, distance / 180f) * shrink;
            beam(out, pose, base, camera, half, height, BEAM_HEIGHT * shrink, 0.55f * k, 0.72f * k, 1.0f * k);
            beam(out, pose, base, camera, half * 3.5f, height, BEAM_HEIGHT * shrink, 0.1f * k, 0.18f * k, 0.45f * k);
            CherenkovGlowRenderer.sprite(out, pose, base, camera.rotation(), (2f + b.radius * 0.3f) * shrink * Math.max(1f, distance / 180f),
                    0.3f * k, 0.35f * k, 0.5f * k);
            any = true;
        }
        if (any) buffers.endBatch(CherenkovGlowRenderer.GLOW_DEPTH);
    }

    /** How bright the flash over the vessel is: there for a few ticks when the core goes. */
    private static float glare(Blast b, float time) {
        if (b.blastAt < 0) return 0;
        return Math.max(0f, 1.6f * (1f - (time - b.blastAt) / 8f));
    }

    /** How bright the beam over the open core is: coming up as the blast clears, fading after a few minutes. */
    private static float beam(Blast b, float time) {
        if (!b.meltdown || b.blastAt < 0) return 0;
        float age = time - b.blastAt;
        if (age < 0) return 0;
        return Math.min(1f, age / 60f) * Mth.clamp((BEAM_TICKS + BEAM_FADE - age) / BEAM_FADE, 0f, 1f);
    }

    /**
     * An upright beam of light from at up into the sky, turned to face the camera: brightest at the
     * bottom, thinning out upward, and soft at its head while it is still climbing.
     */
    private static void beam(VertexConsumer out, PoseStack.Pose pose, Vector3f at, Camera camera, float half, float height,
                             float full, float r, float g, float b) {
        Vector3f side = new Vector3f(camera.getLeftVector()).mul(1, 0, 1);
        if (side.lengthSquared() < 1e-4f || height <= 0) return;
        side.normalize(half);
        Matrix4f matrix = pose.pose();
        int segments = 16;
        float head = Math.min(height, full * 0.08f);
        for (int i = 0; i < segments; i++) {
            float y0 = height * i / segments, y1 = height * (i + 1) / segments;
            float f0 = fade(y0, height, full, head), f1 = fade(y1, height, full, head);
            float[][] corners = {{-1, y0, 0, f0}, {-1, y1, 0, f1}, {1, y1, 1, f1}, {1, y0, 1, f0}};
            for (float[] c : corners) {
                Vector3f v = new Vector3f(side).mul(c[0]).add(0, c[1], 0).add(at);
                out.addVertex(matrix, v.x, v.y, v.z)
                        .setColor(r * c[3], g * c[3], b * c[3], 1f)
                        .setUv(c[2], 0.5f)
                        .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                        .setLight(net.minecraft.client.renderer.LightTexture.FULL_BRIGHT)
                        .setNormal(pose, 0, 1, 0);
            }
        }
    }

    /** The beam's brightness at y up it. */
    private static float fade(float y, float height, float full, float head) {
        return (float) Math.exp(-2.2 * y / full) * Mth.clamp((height - y) / Math.max(1e-3f, head), 0f, 1f);
    }
}
