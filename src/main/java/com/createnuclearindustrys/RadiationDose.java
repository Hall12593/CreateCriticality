package com.createnuclearindustrys;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Dose rate around each player and the dose their body has taken. Rates are in mSv/h and
 * doses in mSv. One real second of exposure counts as a minute, so danger is felt quickly.
 */
@EventBusSubscriber(modid = CreateNuclearIndustrys.MODID)
public final class RadiationDose {

    private static final int INTERVAL = 5;
    private static final double RANGE = 4.0;
    private static final float MSV_PER_HOUR_PER_PARTICLE = 100f;
    private static final float GAME_SECONDS_PER_SECOND = 60f;

    // Body dose thresholds in mSv
    private static final float MILD = 1000f;
    private static final float SEVERE = 2500f;
    private static final float CRITICAL = 4000f;
    /** Past this the body no longer recovers. */
    private static final float FATAL = 6000f;
    private static final float RECOVERY_PER_SECOND = 5f;
    private static final float MILK_RELIEF = 1000f;
    /** Rate reaching the body that causes nausea straight away. */
    private static final float NAUSEA_RATE = 1000f;
    /** Dose a hazmat suit soaks up per point of durability. */
    private static final float MSV_PER_DURABILITY = 25f;

    private static final Block[] VOMIT_COLORS = {
            Blocks.LIME_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE,
            Blocks.MAGENTA_CONCRETE, Blocks.ORANGE_CONCRETE};

    private static final class Reading {
        float field;    // mSv/h around the player
        float received; // mSv/h reaching the body, after the suit
        float soaked;   // mSv the suit has stopped and not yet paid for in durability
        int vomiting;   // ticks left in the current bout of vomiting
    }

    private static final Map<UUID, Reading> READINGS = new HashMap<>();

    private RadiationDose() {}

    static float fieldRate(ServerPlayer player) {
        Reading r = READINGS.get(player.getUUID());
        return r == null ? 0f : r.field;
    }

    static float receivedRate(ServerPlayer player) {
        Reading r = READINGS.get(player.getUUID());
        return r == null ? 0f : r.received;
    }

    /** Dose taken over the given real time at the given rate. */
    static float doseOver(float rate, float seconds) {
        return rate * seconds * GAME_SECONDS_PER_SECOND / 3600f;
    }

    static String formatRate(float msvPerHour) {
        if (msvPerHour >= 1000f) return String.format("%.2f Sv/h", msvPerHour / 1000f);
        if (msvPerHour >= 1f) return String.format("%.1f mSv/h", msvPerHour);
        return "0.1 \u00b5Sv/h"; // natural background
    }

    static String formatDose(float msv) {
        return msv >= 1000f ? String.format("%.2f Sv", msv / 1000f) : String.format("%.1f mSv", msv);
    }

    /** Particles around the player's body, nearer ones counting more; walls shield. */
    private static float measure(ServerPlayer player) {
        Vec3 body = player.position().add(0, player.getBbHeight() * 0.6, 0);
        float total = 0f;
        for (RadiationParticle p : RadiationManager.get(player.serverLevel()).getParticles()) {
            double distSqr = p.pos.distanceToSqr(body);
            if (distSqr > RANGE * RANGE) continue;
            HitResult hit = player.level().clip(new ClipContext(p.pos, body,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.MISS) continue;
            total += (float) (1.0 / Math.max(1.0, distSqr / 2.0));
        }
        return total * MSV_PER_HOUR_PER_PARTICLE;
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive()) return;
        Reading current = READINGS.get(player.getUUID());
        if (current != null && current.vomiting > 0) {
            current.vomiting--;
            spew(player);
        }
        if (player.tickCount % INTERVAL != 0) return;

        Reading r = READINGS.computeIfAbsent(player.getUUID(), id -> new Reading());
        // Smoothed over a couple of seconds so the needle and symptoms don't flicker
        r.field += (measure(player) - r.field) * 0.2f;
        if (r.field < 0.5f) r.field = 0f;

        // Instruments still read in creative, but the body takes nothing
        if (player.isCreative() || player.isSpectator()) {
            r.received = r.field;
            return;
        }

        float seconds = INTERVAL / 20f;
        float protection = Hazmat.protection(player);
        r.received = r.field * (1f - protection);
        float scale = Config.RADIATION_DOSE_PERCENT.get() / 100f;

        r.soaked += doseOver(r.field * protection, seconds) * scale;
        if (r.soaked >= MSV_PER_DURABILITY) {
            int points = (int) (r.soaked / MSV_PER_DURABILITY);
            r.soaked -= points * MSV_PER_DURABILITY;
            Hazmat.wear(player, points);
        }

        float dose = player.getData(CreateNuclearIndustrys.BODY_DOSE);
        float taken = doseOver(r.received, seconds) * scale;
        dose += taken;
        if (dose < FATAL && taken < RECOVERY_PER_SECOND * seconds)
            dose = Math.max(0f, dose - RECOVERY_PER_SECOND * seconds);
        player.setData(CreateNuclearIndustrys.BODY_DOSE, dose);

        applySymptoms(player, r, dose, r.received * scale);
    }

    private static void applySymptoms(ServerPlayer player, Reading r, float dose, float rate) {
        if (rate >= NAUSEA_RATE)
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 120, 0, false, false));
        if (dose < MILD) return;

        int stage = dose >= FATAL ? 3 : dose >= CRITICAL ? 2 : dose >= SEVERE ? 1 : 0;
        MobEffectInstance current = player.getEffect(CreateNuclearIndustrys.RADIATION_SICKNESS);
        // Renewed before it runs out, so the effect never blinks
        if (current == null || current.getAmplifier() != stage || current.getDuration() < 100) {
            if (current != null && current.getAmplifier() > stage)
                player.removeEffect(CreateNuclearIndustrys.RADIATION_SICKNESS);
            player.addEffect(new MobEffectInstance(CreateNuclearIndustrys.RADIATION_SICKNESS, 200, stage, false, true, true));
        }

        // Radiation burns, every 2 seconds, growing with the dose
        float burn = burnDamage(dose);
        if (burn > 0f && player.tickCount % 40 == 0) player.hurt(player.damageSources().magic(), burn);

        // Bouts of vomiting, more often the worse it is
        if (stage > 0 && r.vomiting == 0 && player.getRandom().nextInt(32 / stage) == 0) {
            r.vomiting = 20;
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_BURP,
                    SoundSource.PLAYERS, 1.0f, 0.6f);
        }
    }

    /** Health points lost per burn: half a heart at 2.5 Sv up to four hearts at 6 Sv. */
    private static float burnDamage(float dose) {
        if (dose >= 6000f) return 8f;
        if (dose >= 5000f) return 6f;
        if (dose >= 4000f) return 4f;
        if (dose >= 3250f) return 2f;
        return dose >= 2500f ? 1f : 0f;
    }

    /** One tick of vomit: a stream of falling specks from the mouth. */
    private static void spew(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 mouth = player.getEyePosition().add(look.scale(0.35)).add(0, -0.2, 0);
        for (int i = 0; i < 8; i++) {
            Block block = Config.REALISTIC_BLOOD.get() ? Blocks.REDSTONE_BLOCK
                    : VOMIT_COLORS[player.getRandom().nextInt(VOMIT_COLORS.length)];
            // Count 0 sends the offsets as the particle's velocity; block crumbs then fall
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, block.defaultBlockState()),
                    mouth.x, mouth.y, mouth.z, 0,
                    look.x + player.getRandom().nextGaussian() * 0.12,
                    look.y - 0.2 + player.getRandom().nextGaussian() * 0.12,
                    look.z + player.getRandom().nextGaussian() * 0.12, 1.0);
        }
    }

    /** Milk eases a survivable dose. */
    @SubscribeEvent
    public static void onFinishUsingItem(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !event.getItem().is(Items.MILK_BUCKET)) return;
        float dose = player.getData(CreateNuclearIndustrys.BODY_DOSE);
        if (dose < FATAL) player.setData(CreateNuclearIndustrys.BODY_DOSE, Math.max(0f, dose - MILK_RELIEF));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        READINGS.remove(event.getEntity().getUUID());
    }
}
