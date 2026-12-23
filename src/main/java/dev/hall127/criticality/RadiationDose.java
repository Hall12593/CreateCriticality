package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Dose rate around each player and the dose their body has taken. Rates are in mSv/h and
 * doses in mSv. One real second of exposure counts as a minute, so danger is felt quickly.
 * Beta mostly burns the skin, gamma and neutrons reach the whole body, and what is breathed in
 * stays there for a while (InternalDose).
 */
@EventBusSubscriber(modid = Criticality.MODID)
public final class RadiationDose {

    private static final int INTERVAL = 5;
    static final double RANGE = 4.0;
    private static final float MSV_PER_HOUR_PER_PARTICLE = 100f;
    private static final float GAME_SECONDS_PER_SECOND = 60f;

    // Body dose thresholds in mSv
    private static final float MILD = 1000f;
    private static final float SEVERE = 2500f;
    private static final float CRITICAL = 4000f;
    /** Past this the body no longer recovers. */
    private static final float FATAL = 6000f;
    private static final float RECOVERY_PER_SECOND = 5f;
    /** How much of what fuel, waste and corium give off is beta; the rest is gamma. */
    static final float BETA_SHARE = 0.4f;
    /** Beta stops in the skin, so it counts this much towards the dose of the whole body. */
    private static final float BETA_TO_BODY = 0.3f;
    /** Neutrons do more harm than gamma for the same energy. */
    private static final float NEUTRON_WEIGHT = 4f;
    /** Beta on the skin, in mSv, that burns half a heart. It heals a little each second. */
    private static final float SKIN_BURN = 200f;
    private static final float SKIN_HEALING = 1f;
    /** Rate reaching the body that causes nausea straight away. */
    private static final float NAUSEA_RATE = 1000f;
    /** Dose a hazmat suit soaks up per point of durability. */
    private static final float MSV_PER_DURABILITY = 25f;

    private static final Block[] VOMIT_COLORS = {
            Blocks.LIME_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE,
            Blocks.MAGENTA_CONCRETE, Blocks.ORANGE_CONCRETE};

    private static final class Reading {
        final float[] particles = new float[RadiationType.values().length]; // mSv/h of each kind from particles, smoothed
        float beta, gamma, neutron; // mSv/h around the player
        float intake;   // mSv breathed in or swallowed per second
        float skin;     // mSv of beta on the skin, not yet burnt or healed
        float received; // mSv/h reaching the body, after the suit
        float soaked;   // mSv the suit has stopped and not yet paid for in durability
        int vomiting;   // ticks left in the current bout of vomiting
        float ground;   // mSv/h of the dust right underfoot
        BlockPos stood; // the block last stepped on
        float[] items; // beta and gamma from radioactive things around, in mSv/h, refreshed each second

        float field() {
            return beta + gamma + neutron;
        }
    }

    private static final Map<UUID, Reading> READINGS = new HashMap<>();

    private RadiationDose() {}

    static float fieldRate(ServerPlayer player) {
        Reading r = READINGS.get(player.getUUID());
        return r == null ? 0f : r.field();
    }

    /** What a Geiger tube counts: beta and gamma, not neutrons. */
    static float geigerRate(ServerPlayer player) {
        Reading r = READINGS.get(player.getUUID());
        return r == null ? 0f : r.beta + r.gamma;
    }

    /** Dose taken into the body in a second, in mSv. */
    static float intakeRate(ServerPlayer player) {
        Reading r = READINGS.get(player.getUUID());
        return r == null ? 0f : r.intake;
    }

    /** Dose taken over the given real time at the given rate. */
    static float doseOver(float rate, float seconds) {
        return rate * seconds * GAME_SECONDS_PER_SECOND / 3600f;
    }

    /** Natural background in mSv/h: about 0.1 µSv/h at sea level, rising gently with height. */
    static float background(double y) {
        return 0.0001f * (1f + (float) Math.max(0, y - 63) / 256f);
    }

    static String formatRate(float msvPerHour) {
        if (msvPerHour >= 1000f) return String.format("%.2f Sv/h", msvPerHour / 1000f);
        if (msvPerHour >= 1f) return String.format("%.1f mSv/h", msvPerHour);
        float micro = msvPerHour * 1000f;
        return String.format(micro < 10f ? "%.2f \u00b5Sv/h" : "%.0f \u00b5Sv/h", micro);
    }

    static String formatDose(float msv) {
        return msv >= 1000f ? String.format("%.2f Sv", msv / 1000f) : String.format("%.1f mSv", msv);
    }

    // One block of liquid corium: Sv/h by distance in blocks (1 = touching), joined smoothly
    private static final double[] CORIUM_DISTANCE = {1, 5, 10, 20, 50, 100, 160};
    private static final double[] CORIUM_SV       = {900, 250, 150, 50, 15, 3, 0.5};
    private static final int CORIUM_RANGE = 160;
    /** How far, in blocks, the fumes of molten corium can be breathed in. */
    private static final double FUME_RANGE = 48;
    private static final float CORIUM_SUBMERGED = 15_000_000f; // mSv/h
    private static final int SUBMERGED_WEAR_PER_SECOND = 50;

    private static boolean submerged(ServerPlayer player) {
        return player.isInFluidType(Criticality.CORIUM_FLUID_TYPE.get());
    }

    private static double coriumSieverts(double distance) {
        if (distance >= CORIUM_RANGE) return 0;
        int i = 1;
        while (distance > CORIUM_DISTANCE[i]) i++;
        double t = Math.log(distance / CORIUM_DISTANCE[i - 1]) / Math.log(CORIUM_DISTANCE[i] / CORIUM_DISTANCE[i - 1]);
        return CORIUM_SV[i - 1] * Math.pow(CORIUM_SV[i] / CORIUM_SV[i - 1], t);
    }

    /**
     * Corium around the player: beta and gamma in mSv/h, and how thick its fumes are, 0 to 1. Blocks add as a root of squares, so a pool is worse
     * than one block without growing without limit. Solid corium gives a fifth, and less as it ages.
     */
    private static float[] measureCorium(ServerPlayer player) {
        if (submerged(player)) return new float[]{CORIUM_SUBMERGED * BETA_SHARE, CORIUM_SUBMERGED * (1f - BETA_SHARE), 1f};
        Vec3 body = body(player);
        AABB box = player.getBoundingBox();
        // Neighbouring blocks share one shielding ray, which keeps big pools cheap
        Map<Long, Through> shielding = new HashMap<>();
        double beta = 0, gamma = 0, fumes = 0;
        for (BlockPos pos : RadiationManager.get(player.serverLevel())
                .coriumNear(player.serverLevel(), body, CORIUM_RANGE)) {
            // Gap between the player and the block, so touching counts as touching from any side
            double dx = Math.max(0, Math.max(pos.getX() - box.maxX, box.minX - pos.getX() - 1));
            double dy = Math.max(0, Math.max(pos.getY() - box.maxY, box.minY - pos.getY() - 1));
            double dz = Math.max(0, Math.max(pos.getZ() - box.maxZ, box.minZ - pos.getZ() - 1));
            double gap = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double rate = coriumSieverts(1 + gap);
            BlockState state = player.level().getBlockState(pos);
            boolean solid = state.getBlock() instanceof SolidCoriumBlock;
            if (solid) rate *= SolidCoriumBlock.strength(state) / 5;
            long cell = BlockPos.asLong(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
            Through through = shielding.computeIfAbsent(cell, c -> shielding(player.level(), Vec3.atCenterOf(pos), body));
            double b = rate * BETA_SHARE * through.beta(), g = rate * (1 - BETA_SHARE) * through.gamma();
            beta += b * b;
            gamma += g * g;
            // Only molten corium boils off iodine and caesium. Walls slow the fumes, they do not seal them out
            if (!solid && gap < FUME_RANGE) fumes = Math.max(fumes, (1 - gap / FUME_RANGE) * Math.sqrt(through.gamma()));
        }
        return new float[]{(float) Math.min(CORIUM_SUBMERGED, Math.sqrt(beta) * 1000),
                (float) Math.min(CORIUM_SUBMERGED, Math.sqrt(gamma) * 1000), (float) fumes};
    }

    /** Standing in steam, exhaust or contaminated water from the reactor, in mSv/h. */
    private static final float REACTOR_FLUID_SUBMERGED = 600f;
    /** Each block of it touching the player, in mSv/h, up to the submerged rate. */
    private static final float REACTOR_FLUID_NEARBY = 150f;

    /** Water a shower has used carries a tenth of what comes from the reactor. */
    private static final float LIGHT_WATER = 0.1f;

    static boolean isReactorFluid(net.minecraft.world.level.material.FluidState fluid) {
        net.minecraft.world.level.material.Fluid type = fluid.getType();
        return !fluid.isEmpty() && (type.isSame(Criticality.STEAM_STILL.get())
                || type.isSame(Criticality.EXHAUST_STEAM_STILL.get())
                || type.isSame(Criticality.CONTAMINATED_WATER_STILL.get())
                || type.isSame(Criticality.LIGHT_WATER_STILL.get())
                || Reprocessing.isDissolvedFuel(type));
    }

    /**
     * Fluids that have been through the reactor carry a little of its radiation: about as much as
     * standing beside uranium. Kept in tanks and pipes they are harmless; let out, they are not.
     */
    private static float measureReactorFluids(ServerPlayer player) {
        Level level = player.level();
        AABB box = player.getBoundingBox();
        BlockPos min = BlockPos.containing(box.minX - 1, box.minY - 1, box.minZ - 1);
        BlockPos max = BlockPos.containing(box.maxX + 1, box.maxY + 1, box.maxZ + 1);
        float inside = 0, touching = 0;
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            var fluid = level.getFluidState(pos);
            if (!isReactorFluid(fluid)) continue;
            float strength = fluid.getType().isSame(Criticality.LIGHT_WATER_STILL.get()) ? LIGHT_WATER : 1f;
            if (box.intersects(new AABB(pos))) inside = Math.max(inside, strength * REACTOR_FLUID_SUBMERGED);
            else touching = Math.min(REACTOR_FLUID_SUBMERGED * Math.max(strength, touching / REACTOR_FLUID_SUBMERGED), touching + strength * REACTOR_FLUID_NEARBY);
        }
        return Math.max(inside, touching);
    }

    /** Blocks that shield as lead does: lead blocks from this mod or any other. */
    static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> LEAD_SHIELDING =
            net.minecraft.tags.BlockTags.create(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "lead_shielding"));
    /** On top of the half of the gamma every solid block stops, a lead block lets through only this much: 1/16 in all, like four blocks of stone. */
    static final double LEAD_FACTOR = 0.125;

    /** Fractions of beta and gamma that get through what is in the way. */
    record Through(double beta, double gamma) {}

    static Through shielding(Level level, Vec3 from, Vec3 to) {
        Vec3 line = to.subtract(from);
        int steps = (int) Math.ceil(line.length() * 4);
        BlockPos source = BlockPos.containing(from);
        BlockPos last = source;
        int layers = 0, water = 0, lead = 0;
        for (int i = 1; i < steps && layers < 24; i++) {
            BlockPos pos = BlockPos.containing(from.add(line.scale((double) i / steps)));
            if (pos.equals(last)) continue;
            last = pos;
            if (pos.equals(source) || !level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof SolidCoriumBlock) continue;
            if (state.getCollisionShape(level, pos).isEmpty()) {
                // Water shields too, less than a solid block
                if (level.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER)) water++;
                continue;
            }
            layers++;
            if (state.is(LEAD_SHIELDING)) lead++;
        }
        // Beta also dies away in the air itself
        return new Through(Math.pow(0.05, layers + water) * Math.exp(-line.length() / 6),
                Math.pow(0.5, layers) * Math.pow(LEAD_FACTOR, lead) * Math.pow(0.7, water));
    }

    private static Vec3 body(ServerPlayer player) {
        return player.position().add(0, player.getBbHeight() * 0.6, 0);
    }

    private static boolean blocked(ServerPlayer player, Vec3 from, Vec3 to) {
        return player.level().clip(new ClipContext(from, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS;
    }

    /** Dose rate of a uranium or solid corium stack in contact, in mSv/h. */
    static float uraniumRate(ItemStack stack) {
        // Burnt fuel is full of fission products: far worse than fresh, and worst straight out of the core
        FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
        if (fuel != null && stack.getItem() instanceof FuelRodItem)
            return fuelRate(fuel.burnup(), fuel.decayAt(gameTime()), fuel.mox()) * stack.getCount();
        // Spent fuel with no history, as /give hands it out: at its rated life, as its tooltip says
        if (stack.is(Criticality.SPENT_FUEL_ROD.get())) return fuelRate(1f, 0f) * stack.getCount();
        float each = stack.is(Criticality.URANIUM_FUEL_ROD_ITEM.get()) ? 20f
                : stack.is(Criticality.MOX_FUEL_ROD_ITEM.get()) ? 20f * MOX_RADIATION
                : stack.is(Criticality.COOLED_SPENT_FUEL.get()) ? 120f
                : stack.is(Criticality.YELLOWCAKE.get()) ? 0.5f
                : stack.is(Criticality.CRUSHED_URANIUM.get()) ? 1f
                : stack.is(Criticality.DEPLETED_URANIUM.get()) ? 0.5f
                : stack.is(Criticality.ENRICHED_URANIUM.get()) || stack.is(Enrichment.ENRICHED_URANIUM_4.get()) || stack.is(Enrichment.ENRICHED_URANIUM_5.get()) ? 18f
                : stack.is(Criticality.ENRICHED_URANIUM_NUGGET.get()) ? 2f
                : stack.is(Criticality.SOLID_CORIUM_ITEM.get()) ? 50f * SolidCoriumBlock.strength(stack)
                // Reprocessing: a rod's 120 shared out between what it is split into
                : stack.is(Criticality.SPENT_FUEL_PELLETS.get()) ? 30f
                : stack.is(Criticality.HIGH_LEVEL_WASTE.get()) ? 50f
                : stack.is(Criticality.VITRIFIED_WASTE.get()) ? 90f
                : stack.is(Criticality.PLUTONIUM_DIOXIDE.get()) ? 3f
                : stack.is(Criticality.MOX_FUEL.get()) ? 25f
                : stack.is(Criticality.REPROCESSED_URANIUM.get()) ? 0.5f
                : stack.is(Criticality.DISSOLVED_FUEL_BUCKET.get()) ? 1000 * Reprocessing.DISSOLVED_RATE_PER_MB
                : stack.is(Criticality.URANIUM_ORE.get())
                  || stack.is(Criticality.URANIUM_ORE_BLOCK_ITEM.get())
                  || stack.is(Criticality.DEEPSLATE_URANIUM_ORE_ITEM.get()) ? 1f : 0f;
        return each * stack.getCount();
    }

    /** One fuel rod at a block's distance, in mSv/h, by burnup and decay heat. */
    static float fuelRate(float burnup, float decay) {
        return fuelRate(burnup, decay, false);
    }

    /** Plutonium and the americium and curium MOX breeds make it more radioactive, fresh or spent. */
    static final float MOX_RADIATION = 1.5f;

    static float fuelRate(float burnup, float decay, boolean mox) {
        return (20f + 120f * Math.min(1.5f, burnup) + 400f * decay) * (mox ? MOX_RADIATION : 1f);
    }

    private static final float CORIUM_BUCKET_RATE = 3000f;

    private static long gameTime() {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? 0L : server.overworld().getGameTime();
    }

    static boolean isRadioactive(ItemStack stack) {
        return uraniumRate(stack) > 0f || stack.is(Criticality.CORIUM_BUCKET.get());
    }

    /** Radioactive things around that are not reactor blocks; worked out once a second. */
    private static float[] measureItems(ServerPlayer player, Reading r) {
        if (player.tickCount % 20 == 0 || r.items == null) {
            r.items = RadiationSources.measure(player, body(player));
            float[] ground = Contamination.measure(player, body(player));
            r.items[0] += ground[0];
            r.items[1] += ground[1];
            r.ground = ground[2];
        }
        return r.items;
    }

    /** Dumped radioactive items do not simply despawn. */
    @SubscribeEvent
    public static void onItemEntityJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof ItemEntity item && isRadioactive(item.getItem()))
            item.setUnlimitedLifetime();
    }

    /** Uranium and dusty armour carried in the inventory, worn or not. */
    private static float carriedUranium(ServerPlayer player) {
        float total = 0f;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            total += uraniumRate(player.getInventory().getItem(i))
                    + BodyDust.on(player.getInventory().getItem(i), player.level().getGameTime()) * BodyDust.SHARE;
        return Math.min(600f, total);
    }

    /** Whether anything in the inventory is radioactive in itself, dust on armour aside. */
    static boolean carries(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            if (isRadioactive(player.getInventory().getItem(i))) return true;
        return false;
    }

    /** Buckets of corium. */
    private static float carriedCorium(ServerPlayer player) {
        return Math.min(2, player.getInventory().countItem(Criticality.CORIUM_BUCKET.get())) * CORIUM_BUCKET_RATE;
    }

    /** Particles around the player's body, nearer ones counting more; walls shield. */
    private static float[] measure(ServerPlayer player) {
        Vec3 body = player.position().add(0, player.getBbHeight() * 0.6, 0);
        float[] total = new float[RadiationType.values().length];
        for (RadiationParticle p : RadiationManager.get(player.serverLevel()).getParticles()) {
            double distSqr = p.pos.distanceToSqr(body);
            if (distSqr > RANGE * RANGE) continue;
            HitResult hit = player.level().clip(new ClipContext(p.pos, body,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.MISS) continue;
            total[p.type.ordinal()] += (float) (MSV_PER_HOUR_PER_PARTICLE / Math.max(1.0, distSqr / 2.0))
                    * (p.type == RadiationType.NEUTRON ? NEUTRON_WEIGHT : 1f);
        }
        return total;
    }

    // Taken in per real second without a filter, in mSv
    private static final float FUMES_IODINE = 10f, FUMES_CAESIUM = 6f;
    private static final float FLUID_IODINE = 3f, FLUID_CAESIUM = 1.5f;
    /** Caesium stirred up by walking, for each mSv/h of the ground underfoot. */
    private static final float GROUND_CAESIUM = 0.002f;
    /** The same for each mSv/h of the dust on the body and its clothes. */
    private static final float BODY_CAESIUM = 0.001f;
    /** Share of the dust in the hand that one breathes from the rest of the inventory. */
    private static final float DUST_CARRIED = 0.1f;

    /** Dust a powder gives off when handled, in mSv breathed per second. Whole pellets and rods give off none. */
    private static float dust(ItemStack stack) {
        return stack.is(Criticality.PLUTONIUM_DIOXIDE.get()) ? 5f
                : stack.is(Criticality.HIGH_LEVEL_WASTE.get()) ? 3f
                : stack.is(Criticality.YELLOWCAKE.get()) || stack.is(Criticality.REPROCESSED_URANIUM.get())
                  || stack.is(Criticality.CRUSHED_URANIUM.get()) ? 1f : 0f;
    }

    /** The dustiest powder in hand or, far less, in the inventory. */
    private static float dustAround(ServerPlayer player) {
        float dust = Math.max(dust(player.getMainHandItem()), dust(player.getOffhandItem()));
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            dust = Math.max(dust, dust(player.getInventory().getItem(i)) * DUST_CARRIED);
        return dust;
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
        boolean immune = player.isCreative() || player.isSpectator();
        float cloth = immune ? 0f : Hazmat.protection(player);
        float lead = immune ? 0f : Hazmat.gammaProtection(player);

        // The particle count is smoothed so the needle and symptoms don't flicker
        float[] particles = measure(player);
        for (int i = 0; i < particles.length; i++) {
            r.particles[i] += (particles[i] - r.particles[i]) * 0.2f;
            if (r.particles[i] < 0.001f) r.particles[i] = 0f;
        }

        float[] corium = measureCorium(player);
        float[] items = measureItems(player, r);
        float fluid = measureReactorFluids(player);
        if (player.tickCount % 20 == 0) BodyDust.second(player, r.ground, fluid / REACTOR_FLUID_SUBMERGED, corium[2], dustAround(player));
        BlockPos on = player.getOnPos();
        if (player.onGround() && !on.equals(r.stood)) {
            if (r.stood != null && !immune) BodyDust.step(player, on);
            r.stood = on;
        }
        float close = fluid + carriedUranium(player) + carriedCorium(player) + BodyDust.skinRate(player);
        r.beta = r.particles[RadiationType.BETA.ordinal()] + corium[0] + items[0] + close * BETA_SHARE;
        r.gamma = r.particles[RadiationType.GAMMA.ordinal()] + corium[1] + items[1] + close * (1f - BETA_SHARE);
        r.neutron = r.particles[RadiationType.NEUTRON.ordinal()];
        float skin = r.beta * (1f - cloth);
        r.received = skin * BETA_TO_BODY + r.gamma * (1f - lead) + r.neutron;
        r.intake = 0f;

        // Instruments still read in creative, but the body takes nothing
        if (player.isCreative() || player.isSpectator()) return;

        float seconds = INTERVAL / 20f;
        float scale = Realism.radiationDosePercent() / 100f;

        if (submerged(player)) {
            // Cooking: every piece loses durability fast, whatever the dose
            Hazmat.scorch(player, Math.round(SUBMERGED_WEAR_PER_SECOND * seconds));
        } else {
            r.soaked += doseOver(r.beta * cloth + r.gamma * lead, seconds) * scale;
        }
        // However fierce the field, dose alone wears off at most a few points a second
        r.soaked = Math.min(r.soaked, MSV_PER_DURABILITY);
        if (r.soaked >= MSV_PER_DURABILITY) {
            int points = (int) (r.soaked / MSV_PER_DURABILITY);
            r.soaked -= points * MSV_PER_DURABILITY;
            Hazmat.wear(player, points);
        }

        float dose = player.getData(Criticality.BODY_DOSE);
        float taken = doseOver(r.received, seconds) * scale;
        dose += taken;
        if (dose < FATAL && taken < RECOVERY_PER_SECOND * seconds)
            dose = Math.max(0f, dose - RECOVERY_PER_SECOND * seconds);
        player.setData(Criticality.BODY_DOSE, dose);

        InternalDose inside = takeIn(player, r, corium[2], fluid / REACTOR_FLUID_SUBMERGED, seconds, scale);
        burnSkin(player, r, doseOver(skin, seconds) * scale, seconds);
        applySymptoms(player, r, dose + inside.total(), r.received * scale);
    }

    /** What the player breathes in and swallows, and what fades of what they had. */
    private static InternalDose takeIn(ServerPlayer player, Reading r, float fumes, float fluid, float seconds, float scale) {
        float unfiltered = (1f - Hazmat.filter(player)) * seconds * scale;
        float iodine = (fumes * FUMES_IODINE + fluid * FLUID_IODINE) * unfiltered;
        // A thyroid full of ordinary iodine has no room for more
        if (player.hasEffect(Criticality.IODINE_PROTECTION)) {
            if (iodine > 0f) Milestones.reached(player, "iodine");
            iodine *= 0.02f;
        }
        float caesium = (fumes * FUMES_CAESIUM + fluid * FLUID_CAESIUM + r.ground * GROUND_CAESIUM
                + BodyDust.total(player) * BODY_CAESIUM) * unfiltered;
        float dust = dustAround(player) * unfiltered;

        InternalDose before = player.getData(Criticality.INTERNAL_DOSE);
        InternalDose after = before.plus(iodine, caesium, dust);
        r.intake = (after.total() - before.total()) / seconds;
        after = after.fade(seconds, player.hasEffect(Criticality.CAESIUM_BINDING));
        if (!after.equals(before)) player.setData(Criticality.INTERNAL_DOSE, after);
        return after;
    }

    /** Beta burns the skin it reaches, long before the body as a whole is sick. */
    private static void burnSkin(ServerPlayer player, Reading r, float taken, float seconds) {
        r.skin = Math.max(0f, r.skin + taken - SKIN_HEALING * seconds);
        if (r.skin < SKIN_BURN) return;
        r.skin = 0f;
        player.hurt(player.damageSources().magic(), 1f);
    }

    private static void applySymptoms(ServerPlayer player, Reading r, float dose, float rate) {
        if (rate >= NAUSEA_RATE)
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 120, 0, false, false));
        if (dose < MILD) return;

        int stage = dose >= FATAL ? 3 : dose >= CRITICAL ? 2 : dose >= SEVERE ? 1 : 0;
        MobEffectInstance current = player.getEffect(Criticality.RADIATION_SICKNESS);
        // Renewed before it runs out, so the effect never blinks
        if (current == null || current.getAmplifier() != stage || current.getDuration() < 100) {
            if (current != null && current.getAmplifier() > stage)
                player.removeEffect(Criticality.RADIATION_SICKNESS);
            player.addEffect(new MobEffectInstance(Criticality.RADIATION_SICKNESS, 200, stage, false, true, true));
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
            Block block = Realism.realisticBlood() ? Blocks.REDSTONE_BLOCK
                    : VOMIT_COLORS[player.getRandom().nextInt(VOMIT_COLORS.length)];
            // Count 0 sends the offsets as the particle's velocity; block crumbs then fall
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, block.defaultBlockState()),
                    mouth.x, mouth.y, mouth.z, 0,
                    look.x + player.getRandom().nextGaussian() * 0.12,
                    look.y - 0.2 + player.getRandom().nextGaussian() * 0.12,
                    look.z + player.getRandom().nextGaussian() * 0.12, 1.0);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        READINGS.remove(event.getEntity().getUUID());
    }
}
