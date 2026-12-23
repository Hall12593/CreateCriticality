package dev.hall127.criticality;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Gameplay and performance settings. */
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.EnumValue<Realism> REALISM_LEVEL = BUILDER
            .comment("How realistic the mod is, in one setting. CUSTOM uses the settings below as they are.",
                    "The others stand in for turbineDamage, fuelLifeDays, radiationDosePercent, hazmatGammaPercent,",
                    "contaminationHalfLifeDays, electricityRequired and realisticBlood, and leave what you set there alone.",
                    "RELAXED: turbines only trip, half the dose, better suits, contamination fades sooner.",
                    "NORMAL: all of them at their defaults.",
                    "REALISTIC: fuel lasts three Minecraft years, suits stop hardly any gamma, contamination stays longer,",
                    "machines need electricity if Create: Power Grid is installed, red blood and grey fuel rods.",
                    "On a server its own setting counts; only the look of the fuel rods is each player's.")
            .defineEnum("realismLevel", Realism.CUSTOM);

    public static final ModConfigSpec.IntValue MAX_PARTICLES = BUILDER
            .comment("Most radiation particles alive at once in one dimension. Lower values lag less,",
                    "but very large reactors then heat more slowly.")
            .defineInRange("maxParticles", 4000, 0, 100000);

    public static final ModConfigSpec.IntValue PARTICLE_SYNC_RADIUS = BUILDER
            .comment("Players only receive particles emitted within this many blocks")
            .defineInRange("particleSyncRadius", 64, 16, 256);

    public static final ModConfigSpec.IntValue RADIATION_DOSE_PERCENT = BUILDER
            .comment("How much dose radiation gives players. 0 disables sickness.",
                    "Only used when realismLevel is CUSTOM.")
            .defineInRange("radiationDosePercent", 100, 0, 1000);

    public static final ModConfigSpec.BooleanValue REALISTIC_BLOOD = BUILDER
            .comment("Severe radiation sickness sprays red instead of coloured specks",
                    "Only used when realismLevel is CUSTOM.")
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

    public static final ModConfigSpec.IntValue MELTDOWN_HEARING_RANGE = BUILDER
            .comment("Farthest, in blocks, a reactor explosion is heard and felt. A blast reaches about 32 times its crater radius, up to this.")
            .defineInRange("meltdownHearingRange", 1024, 64, 4096);
    public static final ModConfigSpec.BooleanValue MELTDOWN_SCREEN_SHAKE = BUILDER
            .comment("Whether a reactor explosion shakes the camera of players who feel it")
            .define("meltdownScreenShake", true);

    public static final ModConfigSpec.BooleanValue MELTDOWN_FLING_BLOCKS = BUILDER
            .comment("Whether a reactor explosion throws its lid, blocks and pieces of the core")
            .define("meltdownFlingsBlocks", true);

    public static final ModConfigSpec.EnumValue<TurbineTrip.Damage> TURBINE_DAMAGE = BUILDER
            .comment("What a big turbine suffers when it loses its load at once or is overstressed at speed.",
                    "FULL: it can break its blades, burn or be thrown apart. Nothing else is broken. TRIPS: it only trips. OFF: neither, and no trips at all.",
                    "Only used when realismLevel is CUSTOM.")
            .defineEnum("turbineDamage", TurbineTrip.Damage.FULL);

    public static final ModConfigSpec.BooleanValue TURBINE_SCRAM_TRIP = BUILDER
            .comment("Whether a reactor SCRAM trips the big turbines on Signal Cable with its computer.",
                    "Only if the steam has another way out: a Steam Dump Valve on the same cable, or an open Steam Vent.")
            .define("turbineTripsOnScram", true);

    public static final ModConfigSpec.IntValue TURBINE_MAX_SU = BUILDER
            .comment("Stress capacity of a Steam Turbine at full steam flow")
            .defineInRange("turbineMaxStressUnits", 10000, 0, 1000000);

    public static final ModConfigSpec.IntValue HAZMAT_PROTECTION = BUILDER
            .comment("Percent of beta radiation, radioactive dust and vapour stopped by a full, undamaged hazmat suit")
            .defineInRange("hazmatProtectionPercent", 98, 0, 100);

    public static final ModConfigSpec.IntValue HAZMAT_GAMMA = BUILDER
            .comment("Percent of gamma radiation stopped by the lead in a full, undamaged hazmat suit. Nothing worn stops neutrons.",
                    "Only used when realismLevel is CUSTOM.")
            .defineInRange("hazmatGammaPercent", 30, 0, 100);

    public static final ModConfigSpec.BooleanValue SIGNAL_CABLES_REQUIRED = BUILDER
            .comment("Whether Rod Levers reach their drives, and gauges, Core Heat Displays, alarms and Black Boxes away from",
                    "the reactor read it, only through Signal Cables and Cable Hubs. Off, they all work over the air as before.",
                    "Drives still answer Create's own Redstone Links either way.")
            .define("signalCablesRequired", true);

    public static final ModConfigSpec.BooleanValue ANNUNCIATOR_LAYERED = BUILDER
            .comment("Annunciator Panels sound the tones of every unacknowledged window at once; off, only the most serious one")
            .define("annunciatorLayeredTones", true);

    public static final ModConfigSpec.IntValue RADIO_BASE_RANGE = BUILDER
            .comment("Range, in blocks, of a Radio Base with just its Antenna on top")
            .defineInRange("radioBaseRange", 16, 4, 4096);

    public static final ModConfigSpec.IntValue RADIO_MIN_SPEED = BUILDER
            .comment("RPM a Radio Base needs to send at all, with just its Antenna")
            .defineInRange("radioMinSpeed", 16, 1, 256);

    public static final ModConfigSpec.IntValue RADIO_SPEED_PER_SECTION = BUILDER
            .comment("RPM each Radio Mast section adds to what the base needs to drive the whole mast;",
                    "turning slower, it only drives as many sections as its speed allows")
            .defineInRange("radioSpeedPerSection", 6, 0, 64);

    public static final ModConfigSpec.IntValue RADIO_RANGE_PER_SECTION = BUILDER
            .comment("Range, in blocks, each Radio Mast section under the Antenna adds (up to 40 sections)")
            .defineInRange("radioRangePerSection", 24, 0, 1024);

    public static final ModConfigSpec.IntValue SIGNAL_CABLE_SPAN = BUILDER
            .comment("Longest span, in blocks, of one Signal Cable between two ends")
            .defineInRange("signalCableSpan", 24, 4, 64);

    public static final ModConfigSpec.IntValue ROD_LINK_RANGE = BUILDER
            .comment("With signalCablesRequired off: how far, in blocks, Rod Levers reach drives on their frequencies.",
                    "0 is the whole dimension. Both ends must still be in loaded, ticking chunks.")
            .defineInRange("rodLinkRange", 1024, 0, 100000);

    public static final ModConfigSpec.BooleanValue PLANT_ANCHOR_ENABLED = BUILDER
            .comment("Whether a turning Plant Anchor keeps the chunks around it running with no player near")
            .define("plantAnchorEnabled", true);

    public static final ModConfigSpec.IntValue PLANT_ANCHOR_RADIUS = BUILDER
            .comment("Chunks a Plant Anchor keeps running around its own, each way: 1 is 3 x 3 chunks, 2 is 5 x 5")
            .defineInRange("plantAnchorRadius", 1, 0, 4);

    public static final ModConfigSpec.EnumValue<PlantKeepAlive.Mode> REACTOR_KEEP_LOADED = BUILDER
            .comment("What a reactor out of Shutdown keeps running with no player near:",
                    "OFF: nothing (it pauses, rods held, when the player walks away; Plant Anchors still work)",
                    "REACTOR: its own vessel and the few blocks round it",
                    "NETWORK: that, and everything on the Signal Cable networks wired to it (control room, machines)",
                    "NETWORK_AND_PIPES: that, and the whole steam and cooling circuit on its ports: pipes, pumps, turbines,",
                    "condensers and cooling towers, also in Shutdown while pumps still move something round it")
            .defineEnum("reactorKeepLoaded", PlantKeepAlive.Mode.NETWORK_AND_PIPES);

    public static final ModConfigSpec.IntValue REACTOR_KEEP_LOADED_MAX = BUILDER
            .comment("Most chunks one reactor keeps running that way; its own come first, then its steam and cooling circuit, then the rest")
            .defineInRange("reactorKeepLoadedMaxChunks", 64, 1, 1024);

    public static final ModConfigSpec.IntValue FUEL_LIFE_DAYS = BUILDER
            .comment("Rated life of a fuel rod, in Minecraft days at full power (a day is 20 minutes).",
                    "Burnup counts the energy made: nothing burns while a reactor is shut down or its world is off,",
                    "and at half power a rod lasts twice as long. Past its rated life a rod's reactor coasts down",
                    "rather than stopping. 365 is one Minecraft year, about 122 hours of play at full power;",
                    "1095 (three years) is closer to a real reactor's cycle and leaves a plant alone for longer.",
                    "Only used when realismLevel is CUSTOM.")
            .defineInRange("fuelLifeDays", 365, 1, 100000);

    public static final ModConfigSpec.BooleanValue ELECTRICITY_REQUIRED = BUILDER
            .comment("With Create: Power Grid installed, whether the machines with terminals (pumps, rod drives, cranes, the",
                    "Plant Anchor, Radio Base, Nitrogen Generator, Pressurizer Heater and Gas Centrifuge) run only from electricity. Off, a shaft",
                    "turns them as well, as it does without that mod.",
                    "Only used when realismLevel is CUSTOM.")
            .define("electricityRequired", false);

    public static final ModConfigSpec.IntValue CONTAMINATION_HALF_LIFE = BUILDER
            .comment("Minecraft days in which radioactive dust on the ground fades to half. Around exposed fuel, leaks, corium",
                    "and a wrecked reactor the ground becomes contaminated. 0 turns contamination off.",
                    "Only used when realismLevel is CUSTOM.")
            .defineInRange("contaminationHalfLifeDays", 20, 0, 100000);

    public static final ModConfigSpec.BooleanValue CONTAMINATION_KILLS_PLANTS = BUILDER
            .comment("Whether grass, plants and leaves slowly die on badly contaminated ground")
            .define("contaminationKillsPlants", true);

    public static final ModConfigSpec.BooleanValue CONTAMINATED_FOOTPRINTS = BUILDER
            .comment("Whether players with contaminated boots leave faint traces on the floor, which fade in about a Minecraft day")
            .define("contaminatedFootprints", true);

    static final ModConfigSpec SPEC = BUILDER.build();
}
