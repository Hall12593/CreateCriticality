package com.createnuclearindustrys;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.Locale;

/** The numbers a reactor can show outside its panel: on Display Links and on Reactor Gauges. */
enum ReactorReadings {
    HEAT, BOILING, K, FUEL_TEMP, WATER, WATER_TEMP, PRESSURE, XENON, RODS, STATUS, BURNUP;

    /** Heat counted as full on a gauge, per fuel block: a little over full power. */
    private static final float GAUGE_HEAT_PER_FUEL = 90f;

    static ReactorReadings of(int index) {
        return values()[Math.floorMod(index, values().length)];
    }

    /** A few letters for the label on a dial. */
    String shortName() {
        return switch (this) {
            case HEAT -> "HEAT";
            case BOILING -> "STEAM";
            case K -> "k";
            case FUEL_TEMP -> "FUEL";
            case WATER -> "WATER";
            case WATER_TEMP -> "H2O°C";
            case PRESSURE -> "PRESS";
            case XENON -> "XENON";
            case RODS -> "RODS";
            case STATUS -> "STATE";
            case BURNUP -> "BURNUP";
        };
    }

    String key() {
        return "createnuclearindustrys.display_source.reactor." + name().toLowerCase(Locale.ROOT);
    }

    MutableComponent value(ReactorControllerBlockEntity reactor) {
        return switch (this) {
            case HEAT -> Component.literal(String.format(Locale.ROOT, "%.0f HU/t", reactor.power + reactor.decay));
            case BOILING -> Component.literal(Math.round(reactor.steamRate) + " mB/t");
            case K -> Component.literal(String.format(Locale.ROOT, "%.4f", reactor.k));
            case FUEL_TEMP -> Component.literal(Math.round(reactor.fuelTemp) + "°C");
            case WATER -> Component.literal(reactor.waterCapacity() <= 0 ? "0%"
                    : Math.round(100f * reactor.water / reactor.waterCapacity()) + "%");
            case WATER_TEMP -> Component.literal(Math.round(reactor.waterTemp) + "°C");
            case PRESSURE -> Component.literal(Math.round(reactor.pressure() * 100f) + "%");
            case XENON -> Component.literal(String.format(Locale.ROOT, "-%.2f%% k", reactor.xenonWorth() * 100f));
            case RODS -> Component.literal(reactor.averageRod() + "% in");
            case BURNUP -> Component.literal(Math.round(reactor.burnupAverage * 100f) + "%");
            case STATUS -> reactor.computers > 0 && !reactor.scram.isEmpty()
                    ? Component.translatable("createnuclearindustrys.display_source.reactor.scram",
                            Component.translatable("createnuclearindustrys.scram." + reactor.scram))
                    : Component.translatable("createnuclearindustrys.display_source.reactor.mode." + reactor.mode);
        };
    }

    /** How full a gauge's bar is, 0 to 1, or -1 for no bar. */
    float fraction(ReactorControllerBlockEntity reactor) {
        float full = Math.max(1f, GAUGE_HEAT_PER_FUEL * reactor.fuelBlocks);
        return switch (this) {
            case HEAT -> (reactor.power + reactor.decay) / full;
            case BOILING -> reactor.steamRate / (full * 0.86f);
            // Pinned at the ends rather than off the scale: a shut-down reactor's k is far below 0.95
            case K -> net.minecraft.util.Mth.clamp((reactor.k - 0.95f) / 0.1f, 0f, 1f);
            case FUEL_TEMP -> reactor.fuelTemp / ReactorControllerBlockEntity.MELTDOWN_TEMP;
            case WATER -> reactor.waterCapacity() <= 0 ? 0f : reactor.water / reactor.waterCapacity();
            case WATER_TEMP -> reactor.waterTemp / 285f;
            case PRESSURE -> reactor.pressure() / 1.25f;
            case XENON -> reactor.xenonWorth() / 0.06f;
            case RODS -> reactor.averageRod() / 100f;
            case STATUS -> -1f;
            case BURNUP -> Math.min(1f, reactor.burnupAverage);
        };
    }

    /** The bar's colour: blue for water, otherwise green to amber to red as it gets dangerous. */
    int colour(float fraction) {
        if (this == WATER) return fraction < 0.3f ? 0xFFE0A030 : 0xFF3F76E4;
        // Blue: too little to boil anything yet
        if (this == HEAT) return fraction < 0.12f ? 0xFF6FC3DF : fraction < 0.6f ? 0xFF5CBF3A : fraction < 0.85f ? 0xFFF0B429 : 0xFFD83A2A;
        if (this == BOILING) return fraction < 0.12f ? 0xFF6FC3DF : fraction < 0.85f ? 0xFF5CBF3A : 0xFFF0B429;
        // Rods are the other way round: all in is safe, nearly all out is not
        if (this == RODS) return fraction >= 0.66f ? 0xFF5CBF3A : fraction >= 0.33f ? 0xFFF0B429 : 0xFFD83A2A;
        if (this == K) return Math.abs(fraction - 0.5f) < 0.07f ? 0xFF5CBF3A : fraction > 0.5f ? 0xFFD83A2A : 0xFF6FC3DF;
        return fraction > 0.8f ? 0xFFD83A2A : fraction > 0.55f ? 0xFFF0B429 : 0xFF5CBF3A;
    }
}
