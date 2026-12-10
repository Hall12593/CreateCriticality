package com.createnuclearindustrys;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Gameplay and performance settings. */
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.IntValue MAX_PARTICLES = BUILDER
            .comment("Most radiation particles alive at once in one dimension. Lower values lag less,",
                    "but very large reactors then heat more slowly.")
            .defineInRange("maxParticles", 4000, 0, 100000);

    public static final ModConfigSpec.IntValue PARTICLE_SYNC_RADIUS = BUILDER
            .comment("Players only receive particles emitted within this many blocks")
            .defineInRange("particleSyncRadius", 64, 16, 256);

    public static final ModConfigSpec.IntValue RADIATION_DOSE_PERCENT = BUILDER
            .comment("How much dose radiation gives players. 0 disables sickness.")
            .defineInRange("radiationDosePercent", 100, 0, 1000);

    public static final ModConfigSpec.BooleanValue REALISTIC_BLOOD = BUILDER
            .comment("Severe radiation sickness sprays red instead of coloured specks")
            .define("realisticBlood", false);

    public static final ModConfigSpec.BooleanValue MELTDOWN_EXPLOSIONS = BUILDER
            .comment("Whether a reactor that melts down or bursts blows a crater. The fuel turns into corium either way.")
            .define("meltdownExplosions", true);

    public static final ModConfigSpec.IntValue MELTDOWN_MAX_POWER = BUILDER
            .comment("Largest explosion power of a corium steam explosion (TNT is 4)")
            .defineInRange("meltdownMaxExplosionPower", 20, 1, 20);

    public static final ModConfigSpec.IntValue MELTDOWN_MAX_RADIUS = BUILDER
            .comment("Largest crater radius, in blocks, of a reactor explosion. It grows with the reactor's fuel, size and pressure up to this.")
            .defineInRange("meltdownMaxRadius", 32, 4, 64);

    public static final ModConfigSpec.IntValue MELTDOWN_STRENGTH = BUILDER
            .comment("Scales every reactor explosion: its crater, the hole up through the roof and how far the pressure wave breaks walls. 100 is normal, 200 twice as big (still capped by meltdownMaxRadius).")
            .defineInRange("meltdownStrengthPercent", 100, 25, 400);

    public static final ModConfigSpec.BooleanValue MELTDOWN_FLING_BLOCKS = BUILDER
            .comment("Whether a reactor explosion throws its lid, blocks and pieces of the core")
            .define("meltdownFlingsBlocks", true);

    public static final ModConfigSpec.IntValue TURBINE_MAX_SU = BUILDER
            .comment("Stress capacity of a Steam Turbine at full steam flow")
            .defineInRange("turbineMaxStressUnits", 10000, 0, 1000000);

    public static final ModConfigSpec.IntValue HAZMAT_PROTECTION = BUILDER
            .comment("Percent of radiation stopped by a full, undamaged hazmat suit")
            .defineInRange("hazmatProtectionPercent", 98, 0, 100);

    static final ModConfigSpec SPEC = BUILDER.build();
}
