package dev.hall127.criticality;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.EntityPredicate;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * What the advancements wait for, all through one trigger, criticality:milestone, told apart by name.
 * What a machine does counts for everyone near it, what a player does only for them.
 */
public final class Milestones {

    private Milestones() {}

    /** How far from a machine a player can be and still have been there. */
    static final int NEAR = 64;
    /** SU one turbine has to give to count as a big one. */
    static final float BIG_TURBINE = 2_500_000f;
    /** Seconds the automatic rods have to hold the steam on target. */
    static final int STEADY = 60;
    /** How near fresh corium counts, and the ticks to stay alive after. */
    private static final int FOOT = 3, SURVIVE = 1200;

    public static final class Trigger extends SimpleCriterionTrigger<Trigger.Instance> {
        public record Instance(Optional<ContextAwarePredicate> player, String milestone) implements SimpleInstance {
            static final Codec<Instance> CODEC = RecordCodecBuilder.create(i -> i.group(
                    EntityPredicate.ADVANCEMENT_CODEC.optionalFieldOf("player").forGetter(Instance::player),
                    Codec.STRING.fieldOf("milestone").forGetter(Instance::milestone)).apply(i, Instance::new));
        }

        @Override
        public Codec<Instance> codec() {
            return Instance.CODEC;
        }

        void reached(ServerPlayer player, String milestone) {
            trigger(player, instance -> instance.milestone.equals(milestone));
        }
    }

    static void reached(Player player, String milestone) {
        if (player instanceof ServerPlayer server) Criticality.MILESTONE.get().reached(server, milestone);
    }

    static void near(Level level, AABB machine, String milestone) {
        if (!(level instanceof ServerLevel server)) return;
        for (ServerPlayer player : server.players())
            if (!player.isSpectator() && machine.distanceToSqr(player.position()) <= NEAR * NEAR) reached(player, milestone);
    }

    static void near(Level level, BlockPos machine, String milestone) {
        near(level, new AABB(machine), milestone);
    }

    // ── Machines, looked at once a second ─────────────────────────────────────

    static void look(ReactorControllerBlockEntity r) {
        AABB box = AABB.encapsulatingFullBlocks(r.minCorner(), r.maxCorner());
        near(r.getLevel(), box, "reactor");
        if (r.k >= 1f) near(r.getLevel(), box, "critical");
        if (r.steamRate >= 1f) near(r.getLevel(), box, "steam");
        if (r.loop.pressurised() && r.pressure() >= 0.85f && r.loop.made >= 1f) near(r.getLevel(), box, "pressurised");
        // The level looks fine, the core is not: what the operators at Three Mile Island had before them
        Pressurizer.PressurizerBlockEntity vessel = r.loop.vessel();
        if (vessel != null && vessel.level() > 0.9f && r.steam > 1f && r.water < r.waterCapacity() * 0.85f) near(r.getLevel(), box, "bubble");
        boolean steady = r.computers > 0 && r.mode == ReactorControllerBlockEntity.MODE_RUNNING && r.autoControl && !r.autoRods.isEmpty()
                && r.powerTarget > 0 && Math.abs(r.steamRate - r.powerTarget) <= Math.max(r.targetBandNow(), r.powerTarget * 0.03f);
        r.steadyFor = steady ? r.steadyFor + 1 : 0;
        if (r.steadyFor >= STEADY) near(r.getLevel(), box, "steady");
    }

    static void look(TurbineBearingBlockEntity t) {
        near(t.getLevel(), t.getBlockPos(), "turbine");
        if (t.shaftSpeed() < TurbineBearingBlockEntity.TOP_SPEED) return;
        near(t.getLevel(), t.getBlockPos(), "full_speed");
        if (t.capacityGiven() * TurbineBearingBlockEntity.TOP_SPEED >= BIG_TURBINE) near(t.getLevel(), t.getBlockPos(), "big_turbine");
        if (t.hasNetwork() && t.getOrCreateNetwork().sources.keySet().stream().filter(s -> s instanceof TurbineBearingBlockEntity o && !o.isRemoved() && o.shaftSpeed() >= TurbineBearingBlockEntity.TOP_SPEED && o.capacityGiven() > 0f).count() >= 2)
            near(t.getLevel(), t.getBlockPos(), "twins");
    }

    // ── Players ───────────────────────────────────────────────────────────────

    /** When a player was last right beside fresh corium. A new body after a death is another player here. */
    private static final Map<ServerPlayer, Long> FEET = new WeakHashMap<>();

    @EventBusSubscriber(modid = Criticality.MODID)
    static final class Events {
        @SubscribeEvent
        static void onTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0) look(player);
        }
    }

    static void look(ServerPlayer player) {
        boolean suit = true;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) suit &= Criticality.isHazmat(player.getItemBySlot(slot));
        if (suit) reached(player, "suit");
        if (!player.isSpectator() && Contamination.enabled()) {
            float[] ground = Contamination.measure(player, player.position().add(0, player.getBbHeight() * 0.6, 0));
            if (ground[0] + ground[1] >= Contamination.DEADLY_TO_PLANTS) reached(player, "metal_taste");
        }
        if (player.isCreative() || player.isSpectator() || !player.isAlive()) {
            FEET.remove(player);
            return;
        }
        long now = player.level().getGameTime();
        // Only where the field says there may be some is it worth looking for
        if (RadiationDose.fieldRate(player) > 1000f && BlockPos.betweenClosedStream(player.getBoundingBox().inflate(FOOT)).anyMatch(p -> fresh(player.level().getBlockState(p)))) FEET.put(player, now);
        Long at = FEET.get(player);
        if (at == null || now - at < SURVIVE) return;
        FEET.remove(player);
        reached(player, "elephants_foot");
    }

    static boolean fresh(BlockState state) {
        return state.is(Criticality.SOLID_CORIUM.get()) ? state.getValue(SolidCoriumBlock.AGE) == 0 : state.getBlock() instanceof CoriumBlock;
    }

    /** A reading on an instrument, as it is written there. */
    static void read(Player player, String reading) {
        if (reading.replace(',', '.').startsWith("3.6")) reached(player, "not_great");
    }

    /** A player reads a log: the last thing done before a SCRAM the reactor tripped itself was their doing. */
    static void read(Player player, List<LogRecorder.Line> lines) {
        String last = "", me = player.getGameProfile().getName();
        for (LogRecorder.Line line : lines) {
            if (line.kind() == LogRecorder.Kind.ACTION && !key(line.what()).equals("criticality.log.alarms")) last = line.who();
            if (line.kind() != LogRecorder.Kind.EVENT || !key(line.after()).equals("criticality.log.scram")) continue;
            boolean byHand = line.after().getContents() instanceof TranslatableContents t && t.getArgs().length > 0 && t.getArgs()[0] instanceof Component why && key(why).equals("criticality.scram.manual");
            if (!byHand && last.equals(me)) {
                reached(player, "not_me");
                return;
            }
        }
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }
}
