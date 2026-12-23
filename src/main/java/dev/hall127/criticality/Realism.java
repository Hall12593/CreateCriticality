package dev.hall127.criticality;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.TranslatableEnum;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * One setting in place of eight. Custom leaves each of them as it is set; the others answer for them without
 * touching what is written there, so going back to Custom brings a player's own settings back.
 */
public enum Realism implements TranslatableEnum {
    CUSTOM, RELAXED, NORMAL, REALISTIC;

    @Override
    public Component getTranslatedName() {
        return Component.translatable("criticality.realism." + name().toLowerCase(java.util.Locale.ROOT));
    }

    private static <T> T pick(ModConfigSpec.ConfigValue<T> own, T relaxed, T normal, T realistic) {
        return switch (Config.REALISM_LEVEL.get()) {
            case CUSTOM -> own.get();
            case RELAXED -> relaxed;
            case NORMAL -> normal;
            case REALISTIC -> realistic;
        };
    }

    static boolean realisticBlood() {
        return pick(Config.REALISTIC_BLOOD, false, false, true);
    }

    static TurbineTrip.Damage turbineDamage() {
        return pick(Config.TURBINE_DAMAGE, TurbineTrip.Damage.TRIPS, TurbineTrip.Damage.FULL, TurbineTrip.Damage.FULL);
    }

    static int fuelLifeDays() {
        return pick(Config.FUEL_LIFE_DAYS, 365, 365, 1095);
    }

    static int hazmatGammaPercent() {
        return pick(Config.HAZMAT_GAMMA, 50, 30, 5);
    }

    static int radiationDosePercent() {
        return pick(Config.RADIATION_DOSE_PERCENT, 50, 100, 100);
    }

    static int contaminationHalfLifeDays() {
        return pick(Config.CONTAMINATION_HALF_LIFE, 5, 20, 100);
    }

    static boolean electricityRequired() {
        return pick(Config.ELECTRICITY_REQUIRED, false, false, true);
    }

    // ── Fuel life, as the server has it ───────────────────────────────────────

    /** Fuel life of the server a client is on, which may have other settings than its own; 0 when on none. */
    static int serverFuelLife;

    /** Rated life in days for a text, which on a client has to be the server's. */
    static int shownFuelLife() {
        return serverFuelLife > 0 ? serverFuelLife : fuelLifeDays();
    }

    public record FuelLifePacket(int days) implements CustomPacketPayload {
        public static final Type<FuelLifePacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "fuel_life"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FuelLifePacket> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, FuelLifePacket::days, FuelLifePacket::new);

        @Override
        public Type<FuelLifePacket> type() {
            return TYPE;
        }
    }

    private static void send(Player player) {
        // Fake and test players have no channel for it
        if (player instanceof ServerPlayer sp && sp.connection != null && sp.connection.hasChannel(FuelLifePacket.TYPE))
            PacketDistributor.sendToPlayer(sp, new FuelLifePacket(fuelLifeDays()));
    }

    @EventBusSubscriber(modid = Criticality.MODID)
    static final class Events {
        @SubscribeEvent
        static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            send(event.getEntity());
        }

        @SubscribeEvent
        static void onChange(ModConfigEvent.Reloading event) {
            var server = ServerLifecycleHooks.getCurrentServer();
            if (event.getConfig().getSpec() == Config.SPEC && server != null)
                server.execute(() -> server.getPlayerList().getPlayers().forEach(Realism::send));
        }
    }
}
