package dev.hall127.criticality;

import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.PonderStoryBoard;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.DeferredHolder;

import static dev.hall127.criticality.Criticality.*;

/** Hold W over any of the mod's blocks or items to see how it works. */
public class NuclearPonderPlugin implements PonderPlugin {

    @Override
    public String getModId() {
        return MODID;
    }

    /** One scene: its schematic, how it plays, and the items it is mainly about. */
    private record Scene(String schematic, PonderStoryBoard board, DeferredHolder<?, ?>... items) {}

    /**
     * Scenes grouped by topic. An item opens on its own scenes, then goes on ("Up next") through the
     * rest of each topic they belong to, so related scenes always lead to one another.
     */
    private static List<List<Scene>> topics() {
        List<List<Scene>> topics = new ArrayList<>(always());
        if (MotorSupply.AVAILABLE) {
            List<Scene> pumps = new ArrayList<>(topics.get(2));
            pumps.add(1, new Scene("pumps/water_pump", NuclearPonderScenes::electricMotors, PUMP_MOTOR_DRIVE_ITEM, PUMP_MOTOR_CASING_ITEM,
                    INDUSTRIAL_PUMP_ITEM, NITROGEN_GENERATOR_ITEM, PRESSURIZER_HEATER_ITEM, Enrichment.GAS_CENTRIFUGE_ITEM, CONTROL_ROD_DRIVE_ITEM, FUEL_HANDLING_MACHINE_ITEM, POOL_CRANE_ITEM,
                    PLANT_ANCHOR_ITEM, RADIO_BASE_ITEM));
            topics.set(2, pumps);
        }
        return topics;
    }

    private static List<List<Scene>> always() {
        return List.of(
                List.of(new Scene("reactor/vessel", NuclearPonderScenes::vessel, REACTOR_CASING_ITEM, REACTOR_GLASS_ITEM, REACTOR_CONTROLLER_ITEM, REACTOR_PORT_ITEM),
                        new Scene("reactor/round", NuclearPonderScenes::round, REACTOR_CASING_ITEM, REACTOR_GLASS_ITEM, REACTOR_CONTROLLER_ITEM),
                        new Scene("reactor/core", NuclearPonderScenes::core, URANIUM_FUEL_ROD_ITEM, MOX_FUEL_ROD_ITEM, BORON_CONTROL_ROD_ITEM, REACTOR_CONTROLLER_ITEM),
                        new Scene("fuel/spent_fuel_pool", NuclearPonderScenes::spentFuel, SPENT_FUEL_RACK_ITEM, SPENT_FUEL_ROD, COOLED_SPENT_FUEL,
                                URANIUM_FUEL_ROD_ITEM),
                        new Scene("fuel/pool_crane", NuclearPonderScenes::poolCrane, POOL_CRANE_ITEM, CRANE_RAIL_ITEM, SPENT_FUEL_RACK_ITEM),
                        new Scene("fuel/dry_cask", NuclearPonderScenes::dryCask, DRY_CASK_ITEM, LEAD_BLOCK_ITEM, COOLED_SPENT_FUEL, VITRIFIED_WASTE),
                        new Scene("fuel/reprocessing", NuclearPonderScenes::reprocessing, COOLED_SPENT_FUEL, SPENT_FUEL_PELLETS, NITRIC_ACID_BUCKET,
                                DISSOLVED_FUEL_BUCKET, REPROCESSED_URANIUM, PLUTONIUM_DIOXIDE, MOX_FUEL, MOX_FUEL_ROD_ITEM, HIGH_LEVEL_WASTE, VITRIFIED_WASTE),
                        new Scene("fuel/enrichment", NuclearPonderScenes::enrichment, Enrichment.GAS_CENTRIFUGE_ITEM, Enrichment.FLUORITE, YELLOWCAKE,
                                DEPLETED_URANIUM, ENRICHED_URANIUM, Enrichment.ENRICHED_URANIUM_4, Enrichment.ENRICHED_URANIUM_5),
                        new Scene("fuel/transfer_tube", NuclearPonderScenes::transferTube, FUEL_TRANSFER_TUBE_ITEM, FUEL_TRANSFER_PORT_ITEM),
                        new Scene("fuel/refuelling", NuclearPonderScenes::refuelling, FUEL_HANDLING_MACHINE_ITEM, REFUELLING_HATCH_ITEM,
                                URANIUM_FUEL_ROD_ITEM, SPENT_FUEL_ROD),
                        new Scene("reactor/rods", NuclearPonderScenes::rods, CONTROL_ROD_DRIVE_ITEM, ROD_LEVER_ITEM, BORON_CONTROL_ROD_ITEM),
                        new Scene("reactor/internal_pump", NuclearPonderScenes::internalPump, REACTOR_INTERNAL_PUMP_ITEM, PUMP_MOTOR_DRIVE_ITEM, PUMP_MOTOR_CASING_ITEM),
                        new Scene("reactor/pwr", NuclearPonderScenes::pressurisedReactor, PRESSURIZER_ITEM, PRESSURIZER_HEATER_ITEM, STEAM_GENERATOR_ITEM),
                        new Scene("reactor/computer", NuclearPonderScenes::computer, REACTOR_COMPUTER_ITEM, REACTOR_CONTROLLER_ITEM)),
                List.of(new Scene("turbine/big_turbine", NuclearPonderScenes::bigTurbine, TURBINE_BEARING_ITEM, TURBINE_CASING_ITEM, TURBINE_SHAFT_ITEM,
                                TURBINE_STEAM_INLET_ITEM, TURBINE_EXHAUST_ITEM),
                        new Scene("turbine/big_turbine", NuclearPonderScenes::turbineBlades, TURBINE_ROTOR_BLADE_ITEM, TURBINE_STATOR_BLADE_ITEM,
                                MACHINED_ROTOR_BLADE_ITEM, PRECISION_ROTOR_BLADE_ITEM),
                        new Scene("turbine/big_turbine", NuclearPonderScenes::turbineTrips, TURBINE_BEARING_ITEM, STEAM_DUMP_ITEM),
                        new Scene("reactor/steam", NuclearPonderScenes::steam, STEAM_TURBINE_ITEM, CONDENSER_ITEM, REACTOR_PORT_ITEM)),
                List.of(new Scene("pumps/water_pump", NuclearPonderScenes::waterPump, PUMP_CASING_ITEM, PUMP_NOZZLE_ITEM, PUMP_MOTOR_DRIVE_ITEM, PUMP_MOTOR_CASING_ITEM),
                        new Scene("pipes/industrial", NuclearPonderScenes::industrialPiping, HIGH_FLOW_REACTOR_PORT_ITEM, INDUSTRIAL_PIPE_ITEM, INDUSTRIAL_PUMP_ITEM),
                        new Scene("pipes/painting", NuclearPonderScenes::painting, INDUSTRIAL_PIPE_ITEM, PIPE_JOINER_ITEM, PAINT_ROLLER),
                        new Scene("signal_cable/network", NuclearPonderScenes::valveAndVent, INDUSTRIAL_VALVE_ITEM, STEAM_VENT_ITEM, INDUSTRIAL_PUMP_ITEM),
                        new Scene("pipes/pressure_tank", NuclearPonderScenes::pressureTank, PRESSURE_TANK_ITEM, NITROGEN_GENERATOR_ITEM, CHECK_VALVE_ITEM, RELIEF_VALVE_ITEM),
                        new Scene("condenser/group", NuclearPonderScenes::condensers, CONDENSER_ITEM, CONDENSER_PORT_ITEM, WARM_WATER_BUCKET, CONTAMINATED_WATER_BUCKET),
                        new Scene("cooling_tower/tower", NuclearPonderScenes::coolingTower, COOLING_TOWER_SPRAYER_ITEM, COOLING_TOWER_FILL_ITEM,
                                COOLING_TOWER_BASIN_ITEM, WARM_WATER_BUCKET)),
                List.of(new Scene("signal_cable/network", NuclearPonderScenes::signalNetwork, SIGNAL_CABLE, CABLE_HUB_ITEM),
                        new Scene("control_room/controls", NuclearPonderScenes::controlRoom, SCRAM_BUTTON_ITEM, ANNUNCIATOR_PANEL_ITEM,
                                ANNUNCIATOR_CONTROLS_ITEM, MODE_PANEL_ITEM, SWITCH_PANEL_ITEM, COMPUTER_TERMINAL_ITEM, PLOTTER_ITEM),
                        new Scene("control_room/custom_annunciator", NuclearPonderScenes::customAnnunciator, CUSTOM_ANNUNCIATOR_ITEM, ANNUNCIATOR_CONTROLS_ITEM),
                        new Scene("control_room/log_recorder", NuclearPonderScenes::logRecorder, LOG_RECORDER_ITEM, LOG_PRINTOUT),
                        new Scene("control_room/recorders", NuclearPonderScenes::recorders, CHART_RECORDER_ITEM, DRUM_GAUGE_ITEM),
                        new Scene("control_room/rod_select", NuclearPonderScenes::rodSelect, ROD_SELECT_PANEL_ITEM, ROD_MOTION_CONTROLS_ITEM, ROD_LEVER_ITEM),
                        new Scene("control_room/mimic_board", NuclearPonderScenes::mimicBoard, MIMIC_BOARD_ITEM, TRACE_PEN),
                        new Scene("control_room/control_desk", NuclearPonderScenes::controlDesk, CONTROL_DESK_ITEM),
                        new Scene("control_room/control_desk", NuclearPonderScenes::deskPanels, CONTROL_DESK_ITEM, MIMIC_BOARD_ITEM,
                                ROD_SELECT_PANEL_ITEM, ROD_MOTION_CONTROLS_ITEM, SETPOINT_KEYPAD_ITEM, SOURCE_RANGE_ITEM, MODE_PANEL_ITEM,
                                SWITCH_PANEL_ITEM, ANNUNCIATOR_CONTROLS_ITEM, ROD_LEVER_ITEM),
                        new Scene("reactor/gauges", NuclearPonderScenes::gauges, REACTOR_GAUGE_ITEM, ROD_GAUGE_ITEM),
                        new Scene("control_room/plant_gauges", NuclearPonderScenes::plantGauges, MACHINE_GAUGE_ITEM, SETPOINT_KEYPAD_ITEM),
                        new Scene("control_room/tank_level", NuclearPonderScenes::tankLevel, LEVEL_TRANSMITTER_ITEM, MACHINE_GAUGE_ITEM),
                        new Scene("signal_cable/network", NuclearPonderScenes::panelControls, SPEED_LEVER_ITEM, SWITCH_LEVER_ITEM, CONTROL_KNOB_ITEM,
                                PUSH_BUTTON_ITEM, BREAKER_CONTROL_ITEM, PANEL_RELAY_ITEM),
                        new Scene("reactor/gauges", NuclearPonderScenes::tripBreaker, TRIP_BREAKER_ITEM),
                        new Scene("reactor/gauges", NuclearPonderScenes::sourceRange, SOURCE_RANGE_ITEM),
                        new Scene("reactor/gauges", NuclearPonderScenes::heatDisplay, HEAT_DISPLAY_ITEM),
                        new Scene("reactor/gauges", NuclearPonderScenes::alarm, REACTOR_ALARM_ITEM),
                        new Scene("reactor/gauges", NuclearPonderScenes::blackBox, BLACK_BOX_ITEM, BLACK_BOX_LOCATOR),
                        new Scene("radio/mast", NuclearPonderScenes::radio, RADIO_BASE_ITEM, RADIO_MAST_ITEM, RADIO_ANTENNA_ITEM),
                        new Scene("plant_anchor/anchor", NuclearPonderScenes::plantAnchor, PLANT_ANCHOR_ITEM)),
                List.of(new Scene("radiation/basics", NuclearPonderScenes::radiation, GEIGER_COUNTER, DOSIMETER, IODIDE_TABLETS, PRUSSIAN_BLUE, HAZMAT_HELMET, HAZMAT_CHESTPLATE,
                        HAZMAT_LEGGINGS, HAZMAT_BOOTS, URANIUM_ORE_BLOCK_ITEM, SOLID_CORIUM_ITEM, CORIUM_BUCKET),
                        new Scene("radiation/basics", NuclearPonderScenes::decontamination, CONTAMINATION_MONITOR_ITEM, DECONTAMINATION_SHOWER_ITEM, LIGHT_WATER_BUCKET,
                                DEAD_LEAVES_ITEM, HAZMAT_BOOTS, DOSIMETER)));
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        PonderSceneRegistrationHelper<DeferredHolder<?, ?>> h = helper.withKeyFunction(DeferredHolder::getId);
        List<List<Scene>> topics = topics();
        // Every item, in the order first met
        Map<DeferredHolder<?, ?>, List<Scene>> plan = new LinkedHashMap<>();
        for (List<Scene> topic : topics)
            for (Scene scene : topic)
                for (DeferredHolder<?, ?> item : scene.items()) plan.computeIfAbsent(item, k -> new ArrayList<>()).add(scene);
        for (Map.Entry<DeferredHolder<?, ?>, List<Scene>> entry : plan.entrySet()) {
            List<Scene> own = entry.getValue(), order = new ArrayList<>(own);
            for (List<Scene> topic : topics) {
                if (topic.stream().noneMatch(own::contains)) continue;
                for (Scene scene : topic) if (!order.contains(scene)) order.add(scene);
            }
            for (Scene scene : order) h.addStoryBoard(entry.getKey(), scene.schematic(), scene.board());
        }
    }
}
