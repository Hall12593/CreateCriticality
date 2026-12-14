package com.createnuclearindustrys;

import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.DeferredHolder;

import static com.createnuclearindustrys.CreateNuclearIndustrys.*;

/** Hold W over any of the mod's blocks or items to see how it works. */
public class NuclearPonderPlugin implements PonderPlugin {

    @Override
    public String getModId() {
        return MODID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        PonderSceneRegistrationHelper<DeferredHolder<?, ?>> h = helper.withKeyFunction(DeferredHolder::getId);
        h.forComponents(REACTOR_CASING_ITEM, REACTOR_GLASS_ITEM, REACTOR_CONTROLLER_ITEM, REACTOR_PORT_ITEM)
                .addStoryBoard("reactor/vessel", NuclearPonderScenes::vessel);
        h.forComponents(REACTOR_CASING_ITEM, REACTOR_GLASS_ITEM, REACTOR_CONTROLLER_ITEM)
                .addStoryBoard("reactor/round", NuclearPonderScenes::round);
        h.forComponents(URANIUM_FUEL_ROD_ITEM, BORON_CONTROL_ROD_ITEM, REACTOR_CONTROLLER_ITEM)
                .addStoryBoard("reactor/core", NuclearPonderScenes::core);
        h.forComponents(CONTROL_ROD_DRIVE_ITEM, ROD_LEVER_ITEM, BORON_CONTROL_ROD_ITEM)
                .addStoryBoard("reactor/rods", NuclearPonderScenes::rods);
        h.forComponents(REACTOR_INTERNAL_PUMP_ITEM, PUMP_MOTOR_DRIVE_ITEM, PUMP_MOTOR_CASING_ITEM)
                .addStoryBoard("reactor/internal_pump", NuclearPonderScenes::internalPump);
        h.forComponents(PUMP_CASING_ITEM, PUMP_NOZZLE_ITEM, PUMP_MOTOR_DRIVE_ITEM, PUMP_MOTOR_CASING_ITEM)
                .addStoryBoard("pumps/water_pump", NuclearPonderScenes::waterPump);
        h.forComponents(STEAM_TURBINE_ITEM, CONDENSER_ITEM, REACTOR_PORT_ITEM)
                .addStoryBoard("reactor/steam", NuclearPonderScenes::steam);
        h.forComponents(TURBINE_BEARING_ITEM, TURBINE_CASING_ITEM, TURBINE_SHAFT_ITEM, TURBINE_STEAM_INLET_ITEM,
                        TURBINE_EXHAUST_ITEM, TURBINE_ROTOR_BLADE_ITEM, TURBINE_STATOR_BLADE_ITEM)
                .addStoryBoard("turbine/big_turbine", NuclearPonderScenes::bigTurbine);
        h.forComponents(TURBINE_ROTOR_BLADE_ITEM, TURBINE_STATOR_BLADE_ITEM, TURBINE_BEARING_ITEM)
                .addStoryBoard("turbine/big_turbine", NuclearPonderScenes::turbineBlades);
        h.forComponents(INDUSTRIAL_PIPE_ITEM, PIPE_JOINER_ITEM, PAINT_ROLLER)
                .addStoryBoard("pipes/painting", NuclearPonderScenes::painting);
        h.forComponents(HIGH_FLOW_REACTOR_PORT_ITEM, INDUSTRIAL_PIPE_ITEM, INDUSTRIAL_PUMP_ITEM)
                .addStoryBoard("pipes/industrial", NuclearPonderScenes::industrialPiping);
        h.forComponents(CONDENSER_ITEM, CONDENSER_PORT_ITEM, WARM_WATER_BUCKET, CONTAMINATED_WATER_BUCKET)
                .addStoryBoard("condenser/group", NuclearPonderScenes::condensers);
        h.forComponents(COOLING_TOWER_SPRAYER_ITEM, COOLING_TOWER_FILL_ITEM, COOLING_TOWER_BASIN_ITEM, WARM_WATER_BUCKET)
                .addStoryBoard("cooling_tower/tower", NuclearPonderScenes::coolingTower);
        h.forComponents(REACTOR_COMPUTER_ITEM, REACTOR_CONTROLLER_ITEM)
                .addStoryBoard("reactor/computer", NuclearPonderScenes::computer);
        h.forComponents(REACTOR_GAUGE_ITEM, ROD_GAUGE_ITEM)
                .addStoryBoard("reactor/gauges", NuclearPonderScenes::gauges);
        h.forComponents(MACHINE_GAUGE_ITEM, SETPOINT_KEYPAD_ITEM)
                .addStoryBoard("control_room/plant_gauges", NuclearPonderScenes::plantGauges);
        h.forComponents(SIGNAL_CABLE, CABLE_HUB_ITEM)
                .addStoryBoard("signal_cable/network", NuclearPonderScenes::signalNetwork);
        h.forComponents(SPEED_LEVER_ITEM, SWITCH_LEVER_ITEM, CONTROL_KNOB_ITEM, PUSH_BUTTON_ITEM, PANEL_RELAY_ITEM)
                .addStoryBoard("signal_cable/network", NuclearPonderScenes::panelControls);
        h.forComponents(INDUSTRIAL_VALVE_ITEM, STEAM_VENT_ITEM, INDUSTRIAL_PUMP_ITEM)
                .addStoryBoard("signal_cable/network", NuclearPonderScenes::valveAndVent);
        h.forComponents(SCRAM_BUTTON_ITEM, ANNUNCIATOR_PANEL_ITEM, ANNUNCIATOR_CONTROLS_ITEM, MODE_PANEL_ITEM, SWITCH_PANEL_ITEM, COMPUTER_TERMINAL_ITEM, PLOTTER_ITEM)
                .addStoryBoard("control_room/controls", NuclearPonderScenes::controlRoom);
        h.forComponents(TRIP_BREAKER_ITEM)
                .addStoryBoard("reactor/gauges", NuclearPonderScenes::tripBreaker);
        h.forComponents(SOURCE_RANGE_ITEM)
                .addStoryBoard("reactor/gauges", NuclearPonderScenes::sourceRange);
        h.forComponents(RADIO_BASE_ITEM, RADIO_MAST_ITEM, RADIO_ANTENNA_ITEM)
                .addStoryBoard("radio/mast", NuclearPonderScenes::radio);
        h.forComponents(PLANT_ANCHOR_ITEM)
                .addStoryBoard("plant_anchor/anchor", NuclearPonderScenes::plantAnchor);
        h.forComponents(HEAT_DISPLAY_ITEM)
                .addStoryBoard("reactor/gauges", NuclearPonderScenes::heatDisplay);
        h.forComponents(REACTOR_ALARM_ITEM)
                .addStoryBoard("reactor/gauges", NuclearPonderScenes::alarm);
        h.forComponents(BLACK_BOX_ITEM, BLACK_BOX_LOCATOR)
                .addStoryBoard("reactor/gauges", NuclearPonderScenes::blackBox);
        h.forComponents(GEIGER_COUNTER, DOSIMETER, HAZMAT_HELMET, HAZMAT_CHESTPLATE, HAZMAT_LEGGINGS, HAZMAT_BOOTS,
                        URANIUM_ORE_BLOCK_ITEM, SOLID_CORIUM_ITEM, CORIUM_BUCKET)
                .addStoryBoard("radiation/basics", NuclearPonderScenes::radiation);
    }
}
