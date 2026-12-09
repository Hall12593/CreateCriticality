package com.createnuclearindustrys;

import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import com.simibubi.create.foundation.item.ItemDescription;
import com.simibubi.create.foundation.item.TooltipModifier;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.world.item.Item;
import com.simibubi.create.content.contraptions.pulley.PulleyRenderer;
import com.simibubi.create.content.contraptions.pulley.RopePulleyVisual;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

@EventBusSubscriber(modid = CreateNuclearIndustrys.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public class ClientModEvents {

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            SimpleBlockEntityVisualizer.builder(CreateNuclearIndustrys.CONTROL_ROD_DRIVE_BE.get())
                    .factory(RopePulleyVisual::new)
                    .apply();
            ItemProperties.register(CreateNuclearIndustrys.GEIGER_COUNTER.get(),
                    ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "needle"),
                    (stack, level, entity, seed) -> stack.getOrDefault(CreateNuclearIndustrys.NEEDLE, 0)
                            / (float) GeigerCounterItem.NEEDLE_STEPS);
            registerTooltip(CreateNuclearIndustrys.BORON_CONTROL_ROD_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.URANIUM_FUEL_ROD_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.HEAT_GAUGE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.HEAT_PIPE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.STEAM_TURBINE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.BOILER_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.CONDENSER_ITEM.get());
        });
    }

    private static void registerTooltip(Item item) {
        TooltipModifier.REGISTRY.register(item,
                new ItemDescription.Modifier(item, FontHelper.Palette.GRAY_AND_WHITE));
    }

    @SubscribeEvent
    public static void onRegisterParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(CreateNuclearIndustrys.STEAM_PARTICLE.get(), SteamParticle.Provider::new);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.CONTROL_ROD_DRIVE_BE.get(), PulleyRenderer::new);
        event.registerBlockEntityRenderer(
                CreateNuclearIndustrys.STEAM_TURBINE_BLOCK_ENTITY.get(),
                SteamTurbineRenderer::new);
    }

    @SubscribeEvent
    public static void onRegisterScreens(RegisterMenuScreensEvent event) {
        event.register(CreateNuclearIndustrys.FREQUENCY_MENU.get(), FrequencyScreen::new);
    }
}
