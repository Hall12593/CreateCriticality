package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.BuiltInPackSource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.AddPackFindersEvent;

import java.util.Optional;

/** Settings of how things look, each player's own. */
@EventBusSubscriber(modid = Criticality.MODID, value = Dist.CLIENT)
public final class ClientConfig {

    private ClientConfig() {}

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue GREY_FUEL_RODS = BUILDER
            .comment("Fuel rods look as they do in a real plant: bundles of thin grey metal tubes, with an orange ring on MOX.",
                    "Also on when your own realismLevel is REALISTIC. Only for you. Changing it reloads the textures, which takes a few seconds.")
            .define("greyFuelRods", false);

    static final ModConfigSpec SPEC = BUILDER.build();

    private static final String GREY_PACK = "resourcepacks/grey_fuel_rods";
    /** Whether the textures in use are the grey ones. */
    private static boolean grey;

    private static boolean wanted() {
        return SPEC.isLoaded() && GREY_FUEL_RODS.get() || Config.SPEC.isLoaded() && Config.REALISM_LEVEL.get() == Realism.REALISTIC;
    }

    /** The grey textures are a pack that is only there while the setting is on; the game asks again at every reload. */
    @SubscribeEvent
    static void onPacks(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        var path = ModList.get().getModFileById(Criticality.MODID).getFile().findResource(GREY_PACK);
        var place = new PackLocationInfo(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "grey_fuel_rods").toString(),
                Component.translatable("criticality.pack.grey_fuel_rods"), PackSource.BUILT_IN, Optional.empty());
        event.addRepositorySource(packs -> {
            grey = wanted();
            if (!grey) return;
            Pack pack = Pack.readMetaAndCreate(place, BuiltInPackSource.fromName(info -> new PathPackResources(info, path)),
                    PackType.CLIENT_RESOURCES, new PackSelectionConfig(true, Pack.Position.TOP, false));
            if (pack != null) packs.accept(pack.hidden());
        });
    }

    @SubscribeEvent
    static void onChange(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() != SPEC && event.getConfig().getSpec() != Config.SPEC) return;
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (wanted() != grey) mc.reloadResourcePacks();
        });
    }

    @SubscribeEvent
    static void onLeave(ClientPlayerNetworkEvent.LoggingOut event) {
        Realism.serverFuelLife = 0;
    }
}
