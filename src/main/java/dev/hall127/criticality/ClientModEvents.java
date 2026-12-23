package dev.hall127.criticality;

import java.util.List;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import com.simibubi.create.foundation.item.ItemDescription;
import com.simibubi.create.foundation.item.TooltipModifier;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.item.BlockItem;
import net.minecraft.core.BlockPos;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

@EventBusSubscriber(modid = Criticality.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public class ClientModEvents {

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ItemProperties.register(Criticality.GEIGER_COUNTER.get(),
                    ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "needle"),
                    (stack, level, entity, seed) -> stack.getOrDefault(Criticality.NEEDLE, 0)
                            / (float) GeigerCounterItem.NEEDLE_STEPS);
            registerTooltip(Criticality.BORON_CONTROL_ROD_ITEM.get());
            registerTooltip(Criticality.URANIUM_FUEL_ROD_ITEM.get());
            registerTooltip(Criticality.MOX_FUEL_ROD_ITEM.get());
            registerTooltip(Criticality.SPENT_FUEL_ROD.get());
            registerTooltip(Criticality.COOLED_SPENT_FUEL.get());
            registerTooltip(Criticality.SPENT_FUEL_RACK_ITEM.get());
            registerTooltip(Criticality.REFUELLING_HATCH_ITEM.get());
            registerTooltip(Criticality.FUEL_HANDLING_MACHINE_ITEM.get());
            registerTooltip(Criticality.POOL_CRANE_ITEM.get());
            registerTooltip(Criticality.DRY_CASK_ITEM.get());
            registerTooltip(Criticality.LEAD_BLOCK_ITEM.get());
            registerTooltip(Criticality.DUST_FILTER.get());
            for (var item : java.util.List.of(Criticality.POTASH, Criticality.KELP_ASH, Criticality.IODIDE_TABLETS, Criticality.PRUSSIAN_BLUE,
                    Criticality.DEAD_LEAVES_ITEM)) registerTooltip(item.get());
            registerTooltip(Criticality.CRANE_RAIL_ITEM.get());
            registerTooltip(Criticality.FUEL_TRANSFER_TUBE_ITEM.get());
            registerTooltip(Criticality.FUEL_TRANSFER_PORT_ITEM.get());
            registerTooltip(Criticality.YELLOWCAKE.get());
            for (var item : java.util.List.of(Enrichment.GAS_CENTRIFUGE_ITEM, Enrichment.FLUORITE, Criticality.ENRICHED_URANIUM,
                    Enrichment.ENRICHED_URANIUM_4, Enrichment.ENRICHED_URANIUM_5)) registerTooltip(item.get());
            EnrichmentClient.itemProperties();
            registerTooltip(Criticality.DEPLETED_URANIUM.get());
            registerTooltip(Criticality.SPENT_FUEL_PELLETS.get());
            registerTooltip(Criticality.NITRIC_ACID_BUCKET.get());
            registerTooltip(Criticality.DISSOLVED_FUEL_BUCKET.get());
            registerTooltip(Criticality.REPROCESSED_URANIUM.get());
            registerTooltip(Criticality.PLUTONIUM_DIOXIDE.get());
            registerTooltip(Criticality.MOX_FUEL.get());
            registerTooltip(Criticality.HIGH_LEVEL_WASTE.get());
            registerTooltip(Criticality.VITRIFIED_WASTE.get());
            registerTooltip(Criticality.STEAM_TURBINE_ITEM.get());
            registerTooltip(Criticality.CONDENSER_ITEM.get());
            registerTooltip(Criticality.WARM_WATER_BUCKET.get());
            registerTooltip(Criticality.CONTAMINATED_WATER_BUCKET.get());
            registerTooltip(Criticality.LIGHT_WATER_BUCKET.get());
            registerTooltip(Criticality.CONTAMINATION_MONITOR_ITEM.get());
            registerTooltip(Criticality.DECONTAMINATION_SHOWER_ITEM.get());
            registerTooltip(Criticality.CONDENSER_PORT_ITEM.get());
            registerTooltip(Criticality.REACTOR_GAUGE_ITEM.get());
            registerTooltip(Criticality.ROD_GAUGE_ITEM.get());
            registerTooltip(Criticality.MACHINE_GAUGE_ITEM.get());
            registerTooltip(Criticality.SETPOINT_KEYPAD_ITEM.get());
            registerTooltip(Criticality.SPEED_LEVER_ITEM.get());
            registerTooltip(Criticality.SWITCH_LEVER_ITEM.get());
            registerTooltip(Criticality.CONTROL_KNOB_ITEM.get());
            registerTooltip(Criticality.PUSH_BUTTON_ITEM.get());
            registerTooltip(Criticality.BREAKER_CONTROL_ITEM.get());
            registerTooltip(Criticality.PANEL_RELAY_ITEM.get());
            registerTooltip(Criticality.INDUSTRIAL_VALVE_ITEM.get());
            registerTooltip(Criticality.CHECK_VALVE_ITEM.get());
            registerTooltip(Criticality.PRESSURE_TANK_ITEM.get());
            registerTooltip(Criticality.RELIEF_VALVE_ITEM.get());
            registerTooltip(Criticality.NITROGEN_GENERATOR_ITEM.get());
            registerTooltip(Criticality.PRESSURIZER_ITEM.get());
            registerTooltip(Criticality.PRESSURIZER_HEATER_ITEM.get());
            registerTooltip(Criticality.STEAM_GENERATOR_ITEM.get());
            registerTooltip(Criticality.STEAM_VENT_ITEM.get());
            registerTooltip(Criticality.STEAM_DUMP_ITEM.get());
            registerTooltip(Criticality.HEAT_DISPLAY_ITEM.get());
            registerTooltip(Criticality.MIMIC_BOARD_ITEM.get());
            registerTooltip(Criticality.CONTROL_DESK_ITEM.get());
            registerTooltip(Criticality.TRACE_PEN.get());
            registerTooltip(Criticality.PLANT_ANCHOR_ITEM.get());
            registerTooltip(Criticality.RADIO_BASE_ITEM.get());
            registerTooltip(Criticality.RADIO_MAST_ITEM.get());
            registerTooltip(Criticality.RADIO_ANTENNA_ITEM.get());
            registerTooltip(Criticality.RADIO_DETECTOR.get());
            registerTooltip(Criticality.SIGNAL_CABLE.get());
            registerTooltip(Criticality.CABLE_HUB_ITEM.get());
            registerTooltip(Criticality.LEVEL_TRANSMITTER_ITEM.get());
            registerTooltip(Criticality.REACTOR_DATA_PORT_ITEM.get());
            registerTooltip(Criticality.SCRAM_BUTTON_ITEM.get());
            registerTooltip(Criticality.TRIP_BREAKER_ITEM.get());
            registerTooltip(Criticality.SOURCE_RANGE_ITEM.get());
            registerTooltip(Criticality.SWITCH_PANEL_ITEM.get());
            registerTooltip(Criticality.ROD_SELECT_PANEL_ITEM.get());
            registerTooltip(Criticality.ROD_MOTION_CONTROLS_ITEM.get());
            registerTooltip(Criticality.MODE_PANEL_ITEM.get());
            registerTooltip(Criticality.ANNUNCIATOR_PANEL_ITEM.get());
            registerTooltip(Criticality.CUSTOM_ANNUNCIATOR_ITEM.get());
            registerTooltip(Criticality.ANNUNCIATOR_CONTROLS_ITEM.get());
            registerTooltip(Criticality.COMPUTER_TERMINAL_ITEM.get());
            registerTooltip(Criticality.PLOTTER_ITEM.get());
            registerTooltip(Criticality.CHART_RECORDER_ITEM.get());
            registerTooltip(Criticality.LOG_RECORDER_ITEM.get());
            registerTooltip(Criticality.LOG_PRINTOUT.get());
            registerTooltip(Criticality.DRUM_GAUGE_ITEM.get());
            registerTooltip(Criticality.REACTOR_ALARM_ITEM.get());
            registerTooltip(Criticality.BLACK_BOX_ITEM.get());
            registerTooltip(Criticality.BLACK_BOX_LOCATOR.get());
            registerTooltip(Criticality.COOLING_TOWER_SPRAYER_ITEM.get());
            registerTooltip(Criticality.COOLING_TOWER_FILL_ITEM.get());
            registerTooltip(Criticality.COOLING_TOWER_BASIN_ITEM.get());
            for (var item : List.of(Criticality.CONTROL_ROD_DRIVE_ITEM, Criticality.ROD_LEVER_ITEM,
                    Criticality.REACTOR_CASING_ITEM, Criticality.REACTOR_GLASS_ITEM,
                    Criticality.REACTOR_CONTROLLER_ITEM, Criticality.REACTOR_PORT_ITEM,
                    Criticality.HIGH_FLOW_REACTOR_PORT_ITEM, Criticality.INDUSTRIAL_PIPE_ITEM,
                    Criticality.PIPE_JOINER_ITEM, Criticality.PAINT_ROLLER,
                    Criticality.INDUSTRIAL_PUMP_ITEM, Criticality.PUMP_CASING_ITEM,
                    Criticality.PUMP_NOZZLE_ITEM, Criticality.PUMP_MOTOR_CASING_ITEM,
                    Criticality.PUMP_MOTOR_DRIVE_ITEM, Criticality.REACTOR_INTERNAL_PUMP_ITEM,
                    Criticality.REACTOR_COMPUTER_ITEM,
                    Criticality.TURBINE_STEAM_INLET_ITEM, Criticality.TURBINE_EXHAUST_ITEM,
                    Criticality.TURBINE_BEARING_ITEM, Criticality.TURBINE_ROTOR_BLADE_ITEM,
                    Criticality.TURBINE_STATOR_BLADE_ITEM, Criticality.MACHINED_ROTOR_BLADE_ITEM,
                    Criticality.PRECISION_ROTOR_BLADE_ITEM, Criticality.TURBINE_ALLOY_INGOT,
                    Criticality.GEIGER_COUNTER,
                    Criticality.DOSIMETER, Criticality.HAZMAT_HELMET,
                    Criticality.HAZMAT_CHESTPLATE, Criticality.HAZMAT_LEGGINGS,
                    Criticality.HAZMAT_BOOTS, Criticality.SOLID_CORIUM_ITEM,
                    Criticality.CORIUM_BUCKET)) {
                registerTooltip(item.get());
            }
        });
    }

    private static void registerTooltip(Item item) {
        TooltipModifier description = new ItemDescription.Modifier(item, FontHelper.Palette.GRAY_AND_WHITE);
        TooltipModifier.REGISTRY.register(item, MotorSupply.AVAILABLE ? description.andThen(motorRating(item)) : description);
    }

    /** What a machine's motor needs from the grid, under the item's own description; nothing for other items. */
    private static TooltipModifier motorRating(Item item) {
        boolean casing = item == Criticality.PUMP_MOTOR_CASING_ITEM.get() || item == Criticality.PUMP_CASING_ITEM.get()
                || item == Criticality.REACTOR_INTERNAL_PUMP_ITEM.get();
        if (casing || item == Criticality.PUMP_MOTOR_DRIVE_ITEM.get())
            return event -> addRating(event.getToolTip(), MotorSupply.ratedWatts(LargePump.STRESS, LargePump.FULL_SPEED), casing ? "driven" : "wire");
        if (item instanceof BlockItem block && block.getBlock() instanceof EntityBlock machine
                && machine.newBlockEntity(BlockPos.ZERO, block.getBlock().defaultBlockState()) instanceof MotorSupply.Wired wired) {
            return event -> addRating(event.getToolTip(), wired.supply().ratedWatts(), "wire");
        }
        return TooltipModifier.EMPTY;
    }

    private static void addRating(List<Component> tooltip, float watts, String how) {
        tooltip.add(MotorSupply.rating(watts).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("criticality.motor.item." + how).withStyle(ChatFormatting.DARK_GRAY));
    }

    /** The Trace Pen's nib shows the colour it draws in. */
    @SubscribeEvent
    public static void onRegisterPenColour(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> layer == 1 ? MimicBoardRenderer.colour(MimicBoard.PenItem.colour(stack)) : -1, Criticality.TRACE_PEN.get());
    }

    @SubscribeEvent
    public static void onRegisterParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(Criticality.STEAM_PARTICLE.get(), SteamParticle.Provider::new);
        event.registerSpriteSet(Criticality.BLAST_STEAM_PARTICLE.get(), BlastSteamParticle.BurstProvider::new);
        event.registerSpriteSet(Criticality.STEAM_JET_PARTICLE.get(), BlastSteamParticle.JetProvider::new);
        event.registerSpriteSet(Criticality.STEAM_PLUME_PARTICLE.get(), BlastSteamParticle.PlumeProvider::new);
        event.registerSpriteSet(Criticality.WRECK_SMOKE_PARTICLE.get(), BlastSteamParticle.SmokeProvider::new);
        event.registerSpriteSet(Criticality.TOWER_PLUME_PARTICLE.get(), BlastSteamParticle.TowerProvider::new);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Criticality.CONTROL_ROD_DRIVE_BE.get(), ControlRodDriveRenderer::new);
        event.registerBlockEntityRenderer(Criticality.REACTOR_CONTROLLER_BE.get(), ReactorControllerRenderer::new);
        event.registerBlockEntityRenderer(Criticality.GAUGE_PANEL_BE.get(), ReactorGaugeRenderer::new);
        event.registerBlockEntityRenderer(Criticality.SETPOINT_KEYPAD_BE.get(), SetpointKeypadRenderer::new);
        event.registerBlockEntityRenderer(Criticality.CONTROL_PANEL_BE.get(), PanelControlsRenderer::new);
        event.registerBlockEntityRenderer(Criticality.HEAT_DISPLAY_BE.get(), HeatDisplayRenderer::new);
        event.registerBlockEntityRenderer(Criticality.MIMIC_BOARD_BE.get(), MimicBoardRenderer::new);
        event.registerBlockEntityRenderer(
                Criticality.STEAM_TURBINE_BLOCK_ENTITY.get(),
                ShaftRenderer::new);
        event.registerBlockEntityRenderer(Criticality.PLANT_ANCHOR_BE.get(), ShaftRenderer::new);
        event.registerBlockEntityRenderer(Criticality.NITROGEN_GENERATOR_BE.get(), IndustrialPumpRenderer::new);
        event.registerBlockEntityRenderer(Criticality.PRESSURIZER_HEATER_BE.get(), IndustrialPumpRenderer::new);
        event.registerBlockEntityRenderer(Enrichment.GAS_CENTRIFUGE_BE.get(), EnrichmentClient.CentrifugeRenderer::new);
        event.registerBlockEntityRenderer(Criticality.RADIO_BASE_BE.get(), ShaftRenderer::new);
        event.registerBlockEntityRenderer(Criticality.ROD_SELECT_PANEL_BE.get(), RodSelect.PanelRenderer::new);
        event.registerBlockEntityRenderer(Criticality.ROD_MOTION_CONTROLS_BE.get(), RodSelect.MotionRenderer::new);
        event.registerBlockEntityRenderer(Criticality.ANNUNCIATOR_BE.get(), Annunciator.Renderer::new);
        event.registerBlockEntityRenderer(Criticality.CUSTOM_ANNUNCIATOR_BE.get(), CustomAnnunciator.Renderer::new);
        event.registerBlockEntityRenderer(Criticality.ANNUNCIATOR_CONTROLS_BE.get(), Annunciator.ControlsRenderer::new);
        event.registerBlockEntityRenderer(Criticality.SCRAM_BUTTON_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(Criticality.TRIP_BREAKER_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(Criticality.SOURCE_RANGE_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(Criticality.SWITCH_PANEL_BE.get(), ControlRoomRenderer::new);
        event.registerBlockEntityRenderer(Criticality.PLOTTER_BE.get(), Plotter.Renderer::new);
        event.registerBlockEntityRenderer(Criticality.RECORDER_BE.get(), Recorder.Renderer::new);
        event.registerBlockEntityRenderer(Criticality.LOG_RECORDER_BE.get(), LogRecorder.Renderer::new);
        event.registerBlockEntityRenderer(Criticality.INDUSTRIAL_PUMP_BE.get(), IndustrialPumpRenderer::new);
        event.registerBlockEntityRenderer(Criticality.PUMP_MOTOR_DRIVE_BE.get(), ShaftRenderer::new);
        event.registerBlockEntityRenderer(Criticality.TURBINE_BEARING_BE.get(), TurbineRenderer::new);
        event.registerBlockEntityRenderer(Criticality.SPENT_FUEL_RACK_BE.get(), SpentFuelRackRenderer::new);
        event.registerBlockEntityRenderer(Criticality.FUEL_MACHINE_BE.get(), FuelMachineRenderer::new);
        event.registerBlockEntityRenderer(Criticality.POOL_CRANE_BE.get(), PoolCraneRenderer::new);
    }

    /** Painted Industrial Pipes take their dye's colour over a bare grey coat (tint 0). */
    @SubscribeEvent
    public static void onBlockColors(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, tint) -> {
            if (tint != 0 || !state.hasProperty(IndustrialPipeBlock.PAINT)) return -1;
            IndustrialPipeBlock.Paint paint = state.getValue(IndustrialPipeBlock.PAINT);
            return paint.dye == null ? -1 : paint.dye.getTextureDiffuseColor();
        }, Criticality.INDUSTRIAL_PIPE.get());
    }

    @SubscribeEvent
    public static void onModifyBakingResult(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult event) {
        NuclearConnectedTextures.wrap(event);
    }

    @SubscribeEvent
    public static void onRegisterScreens(RegisterMenuScreensEvent event) {
        event.register(Criticality.FREQUENCY_MENU.get(), FrequencyScreen::new);
        event.register(Criticality.ALARM_MENU.get(), AlarmScreen::new);
        event.register(Criticality.BLACK_BOX_MENU.get(), BlackBoxScreen::new);
        event.register(Criticality.REACTOR_MENU.get(), ReactorScreen::new);
        event.register(Criticality.REACTOR_COMPUTER_MENU.get(), ReactorComputerScreen::new);
    }

    /** Names the switch or button under the crosshair. */
    @net.neoforged.bus.api.SubscribeEvent
    public static void onRegisterGuiLayers(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) {
        event.registerAboveAll(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "control_label"),
                (graphics, delta) -> ControlRoomRenderer.drawLabel(graphics));
    }
}
