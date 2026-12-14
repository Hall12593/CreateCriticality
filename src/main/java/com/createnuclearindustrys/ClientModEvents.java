package com.createnuclearindustrys;

import java.util.List;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import com.simibubi.create.foundation.item.ItemDescription;
import com.simibubi.create.foundation.item.TooltipModifier;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.world.item.Item;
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
            ItemProperties.register(CreateNuclearIndustrys.GEIGER_COUNTER.get(),
                    ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "needle"),
                    (stack, level, entity, seed) -> stack.getOrDefault(CreateNuclearIndustrys.NEEDLE, 0)
                            / (float) GeigerCounterItem.NEEDLE_STEPS);
            registerTooltip(CreateNuclearIndustrys.BORON_CONTROL_ROD_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.URANIUM_FUEL_ROD_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.MOX_FUEL_ROD_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.SPENT_FUEL_ROD.get());
            registerTooltip(CreateNuclearIndustrys.COOLED_SPENT_FUEL.get());
            registerTooltip(CreateNuclearIndustrys.SPENT_FUEL_RACK_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.REFUELLING_HATCH_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.FUEL_HANDLING_MACHINE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.POOL_CRANE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.DRY_CASK_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.LEAD_BLOCK_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.DUST_FILTER.get());
            registerTooltip(CreateNuclearIndustrys.CRANE_RAIL_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.FUEL_TRANSFER_TUBE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.FUEL_TRANSFER_PORT_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.YELLOWCAKE.get());
            registerTooltip(CreateNuclearIndustrys.DEPLETED_URANIUM.get());
            registerTooltip(CreateNuclearIndustrys.SPENT_FUEL_PELLETS.get());
            registerTooltip(CreateNuclearIndustrys.NITRIC_ACID_BUCKET.get());
            registerTooltip(CreateNuclearIndustrys.DISSOLVED_FUEL_BUCKET.get());
            registerTooltip(CreateNuclearIndustrys.REPROCESSED_URANIUM.get());
            registerTooltip(CreateNuclearIndustrys.PLUTONIUM_DIOXIDE.get());
            registerTooltip(CreateNuclearIndustrys.MOX_FUEL.get());
            registerTooltip(CreateNuclearIndustrys.HIGH_LEVEL_WASTE.get());
            registerTooltip(CreateNuclearIndustrys.VITRIFIED_WASTE.get());
            registerTooltip(CreateNuclearIndustrys.STEAM_TURBINE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.CONDENSER_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.WARM_WATER_BUCKET.get());
            registerTooltip(CreateNuclearIndustrys.CONTAMINATED_WATER_BUCKET.get());
            registerTooltip(CreateNuclearIndustrys.CONDENSER_PORT_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.REACTOR_GAUGE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.ROD_GAUGE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.MACHINE_GAUGE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.SETPOINT_KEYPAD_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.SPEED_LEVER_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.SWITCH_LEVER_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.CONTROL_KNOB_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.PUSH_BUTTON_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.PANEL_RELAY_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.INDUSTRIAL_VALVE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.STEAM_VENT_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.HEAT_DISPLAY_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.PLANT_ANCHOR_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.RADIO_BASE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.RADIO_MAST_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.RADIO_ANTENNA_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.RADIO_DETECTOR.get());
            registerTooltip(CreateNuclearIndustrys.SIGNAL_CABLE.get());
            registerTooltip(CreateNuclearIndustrys.CABLE_HUB_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.REACTOR_DATA_PORT_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.SCRAM_BUTTON_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.TRIP_BREAKER_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.SOURCE_RANGE_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.SWITCH_PANEL_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.MODE_PANEL_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.ANNUNCIATOR_PANEL_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.ANNUNCIATOR_CONTROLS_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.COMPUTER_TERMINAL_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.PLOTTER_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.REACTOR_ALARM_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.BLACK_BOX_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.BLACK_BOX_LOCATOR.get());
            registerTooltip(CreateNuclearIndustrys.COOLING_TOWER_SPRAYER_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.COOLING_TOWER_FILL_ITEM.get());
            registerTooltip(CreateNuclearIndustrys.COOLING_TOWER_BASIN_ITEM.get());
            for (var item : List.of(CreateNuclearIndustrys.CONTROL_ROD_DRIVE_ITEM, CreateNuclearIndustrys.ROD_LEVER_ITEM,
                    CreateNuclearIndustrys.REACTOR_CASING_ITEM, CreateNuclearIndustrys.REACTOR_GLASS_ITEM,
                    CreateNuclearIndustrys.REACTOR_CONTROLLER_ITEM, CreateNuclearIndustrys.REACTOR_PORT_ITEM,
                    CreateNuclearIndustrys.HIGH_FLOW_REACTOR_PORT_ITEM, CreateNuclearIndustrys.INDUSTRIAL_PIPE_ITEM,
                    CreateNuclearIndustrys.PIPE_JOINER_ITEM, CreateNuclearIndustrys.PAINT_ROLLER,
                    CreateNuclearIndustrys.INDUSTRIAL_PUMP_ITEM, CreateNuclearIndustrys.PUMP_CASING_ITEM,
                    CreateNuclearIndustrys.PUMP_NOZZLE_ITEM, CreateNuclearIndustrys.PUMP_MOTOR_CASING_ITEM,
                    CreateNuclearIndustrys.PUMP_MOTOR_DRIVE_ITEM, CreateNuclearIndustrys.REACTOR_INTERNAL_PUMP_ITEM,
                    CreateNuclearIndustrys.REACTOR_COMPUTER_ITEM,
                    CreateNuclearIndustrys.TURBINE_STEAM_INLET_ITEM, CreateNuclearIndustrys.TURBINE_EXHAUST_ITEM,
                    CreateNuclearIndustrys.TURBINE_BEARING_ITEM, CreateNuclearIndustrys.TURBINE_ROTOR_BLADE_ITEM,
                    CreateNuclearIndustrys.TURBINE_STATOR_BLADE_ITEM, CreateNuclearIndustrys.MACHINED_ROTOR_BLADE_ITEM,
                    CreateNuclearIndustrys.PRECISION_ROTOR_BLADE_ITEM, CreateNuclearIndustrys.TURBINE_ALLOY_INGOT,
                    CreateNuclearIndustrys.GEIGER_COUNTER,
                    CreateNuclearIndustrys.DOSIMETER, CreateNuclearIndustrys.HAZMAT_HELMET,
                    CreateNuclearIndustrys.HAZMAT_CHESTPLATE, CreateNuclearIndustrys.HAZMAT_LEGGINGS,
                    CreateNuclearIndustrys.HAZMAT_BOOTS, CreateNuclearIndustrys.SOLID_CORIUM_ITEM,
                    CreateNuclearIndustrys.CORIUM_BUCKET)) {
                registerTooltip(item.get());
            }
        });
    }

    private static void registerTooltip(Item item) {
        TooltipModifier.REGISTRY.register(item,
                new ItemDescription.Modifier(item, FontHelper.Palette.GRAY_AND_WHITE));
    }

    @SubscribeEvent
    public static void onRegisterParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(CreateNuclearIndustrys.STEAM_PARTICLE.get(), SteamParticle.Provider::new);
        event.registerSpriteSet(CreateNuclearIndustrys.BLAST_STEAM_PARTICLE.get(), BlastSteamParticle.BurstProvider::new);
        event.registerSpriteSet(CreateNuclearIndustrys.STEAM_JET_PARTICLE.get(), BlastSteamParticle.JetProvider::new);
        event.registerSpriteSet(CreateNuclearIndustrys.STEAM_PLUME_PARTICLE.get(), BlastSteamParticle.PlumeProvider::new);
        event.registerSpriteSet(CreateNuclearIndustrys.TOWER_PLUME_PARTICLE.get(), BlastSteamParticle.TowerProvider::new);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.CONTROL_ROD_DRIVE_BE.get(), ControlRodDriveRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.REACTOR_CONTROLLER_BE.get(), ReactorControllerRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.GAUGE_PANEL_BE.get(), ReactorGaugeRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.SETPOINT_KEYPAD_BE.get(), SetpointKeypadRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.CONTROL_PANEL_BE.get(), PanelControlsRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.HEAT_DISPLAY_BE.get(), HeatDisplayRenderer::new);
        event.registerBlockEntityRenderer(
                CreateNuclearIndustrys.STEAM_TURBINE_BLOCK_ENTITY.get(),
                ShaftRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.PLANT_ANCHOR_BE.get(), ShaftRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.RADIO_BASE_BE.get(), ShaftRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.ANNUNCIATOR_BE.get(), Annunciator.Renderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.ANNUNCIATOR_CONTROLS_BE.get(), Annunciator.ControlsRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.SCRAM_BUTTON_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.TRIP_BREAKER_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.SOURCE_RANGE_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.SWITCH_PANEL_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.PLOTTER_BE.get(), Plotter.Renderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.INDUSTRIAL_PUMP_BE.get(), IndustrialPumpRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.PUMP_MOTOR_DRIVE_BE.get(), ShaftRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.TURBINE_BEARING_BE.get(), TurbineRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.SPENT_FUEL_RACK_BE.get(), SpentFuelRackRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.FUEL_MACHINE_BE.get(), FuelMachineRenderer::new);
        event.registerBlockEntityRenderer(CreateNuclearIndustrys.POOL_CRANE_BE.get(), PoolCraneRenderer::new);
    }

    /** Painted Industrial Pipes take their dye's colour over a bare grey coat (tint 0). */
    @SubscribeEvent
    public static void onBlockColors(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, tint) -> {
            if (tint != 0 || !state.hasProperty(IndustrialPipeBlock.PAINT)) return -1;
            IndustrialPipeBlock.Paint paint = state.getValue(IndustrialPipeBlock.PAINT);
            return paint.dye == null ? -1 : paint.dye.getTextureDiffuseColor();
        }, CreateNuclearIndustrys.INDUSTRIAL_PIPE.get());
    }

    @SubscribeEvent
    public static void onModifyBakingResult(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult event) {
        NuclearConnectedTextures.wrap(event);
    }

    @SubscribeEvent
    public static void onRegisterScreens(RegisterMenuScreensEvent event) {
        event.register(CreateNuclearIndustrys.FREQUENCY_MENU.get(), FrequencyScreen::new);
        event.register(CreateNuclearIndustrys.ALARM_MENU.get(), AlarmScreen::new);
        event.register(CreateNuclearIndustrys.BLACK_BOX_MENU.get(), BlackBoxScreen::new);
        event.register(CreateNuclearIndustrys.REACTOR_MENU.get(), ReactorScreen::new);
        event.register(CreateNuclearIndustrys.REACTOR_COMPUTER_MENU.get(), ReactorComputerScreen::new);
    }

    /** Names the switch or button under the crosshair. */
    @net.neoforged.bus.api.SubscribeEvent
    public static void onRegisterGuiLayers(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) {
        event.registerAboveAll(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "control_label"),
                (graphics, delta) -> ControlRoomRenderer.drawLabel(graphics));
    }
}
