package com.createnuclearindustrys;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.particles.ParticleTypes;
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
 * <p>For a few seconds before, a blue-white glare builds over the vessel and the ground starts to
 * tremble, with a deep rumble for those close by. Then the glare is gone in a white flash, and
 * the blast travels out at the speed of sound: the ground shakes first, then the boom arrives,
 * sharp and heavy near the reactor, a long dark roll of thunder far away.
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
                if (near > 0) blast.prelude = play(CreateNuclearIndustrys.REACTOR_PRELUDE_SOUND.get(), blast, near, 1f);
            }
            case BlastPacket.STEAM -> {
                blast.steamAt = now;
                if (blast.prelude != null) mc.getSoundManager().stop(blast.prelude);
            }
            case BlastPacket.BLAST -> blast.blastAt = now;
            default -> {}
        }
    }

    /** 1 at the reactor, falling to 0 at reach radii out. */
    private static float near(Blast b, double d, float reach) {
        return Mth.clamp(1f - (float) (d / (b.radius * reach)), 0f, 1f);
    }

    /** A sound at the listener, a couple of blocks toward the reactor so it comes from that side. */
    private static SoundInstance play(SoundEvent event, Blast b, float volume, float pitch) {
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
        SoundInstance sound = new SimpleSoundInstance(event.getLocation(), SoundSource.BLOCKS, Mth.clamp(volume, 0f, 1f),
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
        BLASTS.removeIf(b -> now - b.last() > 600 || now < b.last() - 400);
        for (Blast b : BLASTS) {
            double d = mc.player.getEyePosition().distanceTo(b.at);
            long sound = (long) (d / SOUND_SPEED), quake = (long) (d / QUAKE_SPEED);
            float wide = Mth.clamp(1f - (float) (d / b.hear), 0f, 1f);

            // The build-up: the ground trembling harder, and the glare's light thrown about near it
            if (b.warnEnd >= 0 && now < b.warnEnd && b.steamAt < 0) {
                float p = (now - b.warnStart) / (float) Math.max(1, b.warnEnd - b.warnStart);
                if (shaking) shake = Math.max(shake, 1.2f * p * p * near(b, d, 8f));
                if (d < 160 && mc.level.random.nextFloat() < 0.6f + p) {
                    double spread = b.radius * 0.4;
                    mc.level.addParticle(ParticleTypes.END_ROD, b.at.x + (mc.level.random.nextDouble() - 0.5) * spread, b.top + 0.5,
                            b.at.z + (mc.level.random.nextDouble() - 0.5) * spread, 0, 0.15 + p * 0.5, 0);
                }
            }
            if (b.steamAt >= 0 && !b.steamQuaked && now >= b.steamAt + quake) {
                b.steamQuaked = true;
                if (shaking) shake = Math.max(shake, (b.meltdown ? 1.5f : 3f) * wide * wide);
            }
            if (b.steamAt >= 0 && !b.steamHeard && now >= b.steamAt + sound) {
                b.steamHeard = true;
                float v = Mth.clamp(1f - (float) (d / (b.meltdown ? b.hear * 0.5f : b.hear)), 0f, 1f);
                if (v > 0) play(CreateNuclearIndustrys.REACTOR_RUPTURE_SOUND.get(), b, v, b.meltdown ? 0.9f : 1f);
            }
            if (b.blastAt < 0) continue;
            // Light is there at once
            if (!b.flashed) {
                b.flashed = true;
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
                float far = (float) Math.pow(wide, 0.6) * (1f - 0.6f * close);
                if (close > 0) play(CreateNuclearIndustrys.REACTOR_EXPLOSION_SOUND.get(), b, close, 1f);
                if (far > 0.02f) play(CreateNuclearIndustrys.REACTOR_EXPLOSION_FAR_SOUND.get(), b, far, 1f);
                // The shock in the air shakes a close listener again as it arrives
                if (shaking) shake = Math.max(shake, 4f * close);
            }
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
        VertexConsumer out = buffers.getBuffer(CherenkovGlowRenderer.GLOW);
        PoseStack.Pose pose = event.getPoseStack().last();
        boolean any = false;
        for (Blast b : BLASTS) {
            float k = glare(b, time);
            if (k <= 0.01f) continue;
            Vec3 at = new Vec3(b.at.x, b.top + 1.5 + b.radius * 0.15, b.at.z);
            // Hills and walls in the way take most of it, but some light still spills over them
            if (((long) time + b.hashCode()) % 10 == 0) {
                HitResult hit = mc.level.clip(new ClipContext(cam, at, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty()));
                b.seen = hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(at) < b.radius ? 1f : 0.25f;
            }
            k *= b.seen;
            float flicker = 0.85f + 0.15f * (float) Math.sin(time * 1.7 + b.hashCode());
            Vector3f rel = new Vector3f((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z));
            // Far off it would shrink to a dot: keep it a size the eye can find
            float grow = Math.max(1f, rel.length() / 200f);
            float r = b.radius * grow;
            boolean white = b.steamAt >= 0 && b.meltdown;
            CherenkovGlowRenderer.sprite(out, pose, rel, camera.rotation(), r * 0.35f, k * flicker, k * flicker, k);
            CherenkovGlowRenderer.sprite(out, pose, rel, camera.rotation(), r * 1.0f,
                    (white ? 0.8f : 0.25f) * k, (white ? 0.7f : 0.5f) * k, k);
            CherenkovGlowRenderer.sprite(out, pose, rel, camera.rotation(), r * 2.6f, 0.08f * k, 0.18f * k, 0.5f * k);
            pillar(out, pose, rel, camera, r * 0.18f, b.radius * 3f * grow, 0.45f * k, 0.6f * k, k);
            any = true;
        }
        if (!any) return;
        RenderSystem.disableDepthTest();
        buffers.endBatch(CherenkovGlowRenderer.GLOW);
    }

    /** How bright the glare is: building through the warning, burning on through the steam, gone after the blast. */
    private static float glare(Blast b, float time) {
        if (b.warnStart < 0) return 0;
        if (b.blastAt >= 0 || (!b.meltdown && b.steamAt >= 0)) {
            long end = b.blastAt >= 0 ? b.blastAt : b.steamAt;
            return Math.max(0f, 1.6f * (1f - (time - end) / 6f));
        }
        if (b.steamAt >= 0) return 1.6f;
        float p = Mth.clamp((time - b.warnStart) / Math.max(1, b.warnEnd - b.warnStart), 0f, 1f);
        return 0.15f + 1.2f * p * p;
    }

    /** An upright beam of light from the glare up into the sky, turned to face the camera. */
    private static void pillar(VertexConsumer out, PoseStack.Pose pose, Vector3f at, Camera camera, float half, float height,
                               float r, float g, float b) {
        Vector3f side = new Vector3f(camera.getLeftVector()).mul(1, 0, 1);
        if (side.lengthSquared() < 1e-4f) return;
        side.normalize(half);
        Matrix4f matrix = pose.pose();
        float[][] corners = {{-1, 0, 0, 1}, {-1, 1, 0, 0}, {1, 1, 1, 0}, {1, 0, 1, 1}};
        for (float[] c : corners) {
            Vector3f v = new Vector3f(side).mul(c[0]).add(0, c[1] * height - height * 0.1f, 0).add(at);
            float fade = c[1] > 0 ? 0.15f : 1f;
            out.addVertex(matrix, v.x, v.y, v.z)
                    .setColor(r * fade, g * fade, b * fade, 1f)
                    .setUv(c[2], 0.5f)
                    .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                    .setLight(net.minecraft.client.renderer.LightTexture.FULL_BRIGHT)
                    .setNormal(pose, 0, 1, 0);
        }
    }
}
