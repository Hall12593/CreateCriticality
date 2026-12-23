package dev.hall127.criticality;

import com.simibubi.create.api.stress.BlockStressValues;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.DirectionalBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Mod-bus event subscriber for common (server + client) setup that
 * doesn't belong in the main mod class — capability registrations live here.
 */
@EventBusSubscriber(modid = Criticality.MODID, bus = EventBusSubscriber.Bus.MOD)
public class CommonModEvents {

    /**
     * Register the fluid handler capabilities so Create pipes
     * (and any other mod using Capabilities.FluidHandler.BLOCK) can pump water in
     * and steam out automatically.
     */
    // Both sides must register the payload, or a dedicated server cannot send it.
    // The client class in the handler is only loaded when a client receives one.
    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("3").playToClient(
                RadiationBirthsPacket.TYPE,
                RadiationBirthsPacket.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> ClientRadiationRenderer.handleBirths(pkt)));
        event.registrar("1").playToClient(
                Realism.FuelLifePacket.TYPE,
                Realism.FuelLifePacket.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> Realism.serverFuelLife = pkt.days()));
        event.registrar("2").playToClient(
                BlastPacket.TYPE,
                BlastPacket.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> ClientBlast.handle(pkt)));
        event.registrar("2").playToClient(
                SignalNetwork.WiresPacket.TYPE,
                SignalNetwork.WiresPacket.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> SignalWireRenderer.handle(pkt)));
        event.registrar("2").playToClient(
                ControlSetupPacket.Open.TYPE,
                ControlSetupPacket.Open.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> ControlSetupScreen.open(pkt)));
        event.registrar("2").playToServer(
                ControlSetupPacket.Set.TYPE,
                ControlSetupPacket.Set.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> ControlSetupPacket.Set.handle(pkt, ctx)));
        event.registrar("2").playToServer(
                MimicPacket.Pen.TYPE,
                MimicPacket.Pen.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> MimicPacket.Pen.handle(pkt, ctx)));
        event.registrar("2").playToServer(
                MimicPacket.Keep.TYPE,
                MimicPacket.Keep.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> MimicPacket.Keep.handle(pkt, ctx)));
        event.registrar("2").playToServer(
                MimicPacket.Undo.TYPE,
                MimicPacket.Undo.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> MimicPacket.Undo.handle(ctx)));
        event.registrar("2").playToServer(
                MimicPacket.Label.TYPE,
                MimicPacket.Label.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> MimicPacket.Label.handle(pkt, ctx)));
        event.registrar("2").playToClient(
                MimicLinkPacket.Open.TYPE,
                MimicLinkPacket.Open.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> MimicLinkScreen.open(pkt)));
        event.registrar("2").playToServer(
                MimicLinkPacket.Set.TYPE,
                MimicLinkPacket.Set.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> MimicLinkPacket.Set.handle(pkt, ctx)));
        event.registrar("2").playToClient(
                LogPacket.Open.TYPE,
                LogPacket.Open.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> LogScreen.open(pkt)));
        event.registrar("2").playToServer(
                LogPacket.Tear.TYPE,
                LogPacket.Tear.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> LogPacket.Tear.handle(pkt, ctx)));
        event.registrar("2").playToClient(
                CustomAnnunciatorPacket.Open.TYPE,
                CustomAnnunciatorPacket.Open.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> CustomAnnunciatorScreen.open(pkt)));
        event.registrar("2").playToServer(
                CustomAnnunciatorPacket.Set.TYPE,
                CustomAnnunciatorPacket.Set.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> CustomAnnunciatorPacket.Set.handle(pkt, ctx)));
        event.registrar("2").playToServer(
                AnnunciatorPacket.TYPE,
                AnnunciatorPacket.STREAM_CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> AnnunciatorPacket.handle(pkt, ctx)));
    }

    @SubscribeEvent
    public static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                Criticality.STEAM_TURBINE_BLOCK_ENTITY.get(),
                (be, side) -> {
                    if (side == null) return be.getOutputHandler();
                    Direction facing = be.getBlockState().getValue(DirectionalBlock.FACING);
                    // Back face = steam inlet (fill-only)
                    if (side == facing.getOpposite()) return be.getInputHandler();
                    // All other faces = steam outlet (drain-only)
                    return be.getOutputHandler();
                }
        );
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                Criticality.REACTOR_PORT_BE.get(),
                (be, side) -> be.getFluidHandler()
        );
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Criticality.SPENT_FUEL_RACK_BE.get(),
                (be, side) -> be.automation());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Criticality.FUEL_MACHINE_BE.get(),
                (be, side) -> be.automation());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Criticality.TRANSFER_PORT_BE.get(),
                (be, side) -> be.automation());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Criticality.POOL_CRANE_BE.get(),
                (be, side) -> be.automation());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Criticality.DRY_CASK_BE.get(),
                (be, side) -> be.automation());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.INDUSTRIAL_VALVE_BE.get(),
                (be, side) -> be.handler(side));
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.STEAM_DUMP_BE.get(),
                (be, side) -> be.handler(side));
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.CHECK_VALVE_BE.get(),
                (be, side) -> be.handler(side));
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.NITROGEN_GENERATOR_BE.get(),
                (be, side) -> be.handler(side));
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Enrichment.GAS_CENTRIFUGE_BE.get(),
                (be, side) -> be.handler(side));
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Enrichment.GAS_CENTRIFUGE_BE.get(),
                (be, side) -> be.items);
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.DECONTAMINATION_SHOWER_BE.get(),
                (be, side) -> be.handler());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.PRESSURE_TANK_BE.get(),
                (be, side) -> be.getFluidHandler());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.PRESSURIZER_BE.get(),
                (be, side) -> be.handler());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.STEAM_GENERATOR_BE.get(),
                (be, side) -> be.handler());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.STEAM_VENT_BE.get(),
                (be, side) -> be.handler(side));
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.COOLING_TOWER_SPRAYER_BE.get(),
                (be, side) -> be.getFluidHandler());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, Criticality.COOLING_TOWER_BASIN_BE.get(),
                (be, side) -> be.getFluidHandler());
        // Pipes reach condensers only through Condenser Ports, each set to one job. Asked without a
        // side (Jade and the like, never a pipe), a condenser shows its group's tanks, read-only
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,
                Criticality.CONDENSER_BLOCK_ENTITY.get(),
                (be, side) -> side == null ? be.getReadOnlyHandler() : null);
        // Pipes reach condensers only through Condenser Ports, each set to one job
        event.registerBlock(Capabilities.FluidHandler.BLOCK,
                (level, pos, state, be, side) -> CondenserPortBlock.handler(level, pos, state),
                Criticality.CONDENSER_PORT.get());
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                Criticality.TURBINE_PORT_BE.get(),
                (be, side) -> be.getFluidHandler()
        );
    }

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            // A Display Link on any part of a reactor's walls, lid or floor reads the reactor
            for (var block : java.util.List.of(Criticality.REACTOR_CASING, Criticality.REACTOR_GLASS,
                    Criticality.REACTOR_CONTROLLER, Criticality.REACTOR_PORT,
                    Criticality.HIGH_FLOW_REACTOR_PORT, Criticality.REACTOR_INTERNAL_PUMP,
                    Criticality.REACTOR_COMPUTER, Criticality.CONTROL_ROD_DRIVE))
                com.simibubi.create.api.behaviour.display.DisplaySource.BY_BLOCK.add(block.get(),
                        Criticality.REACTOR_DISPLAY_SOURCE.get());
            BlockStressValues.IMPACTS.register(Criticality.CONTROL_ROD_DRIVE.get(), () -> 4.0);
            BlockStressValues.IMPACTS.register(Criticality.FUEL_HANDLING_MACHINE.get(), () -> 8.0);
            BlockStressValues.IMPACTS.register(Criticality.POOL_CRANE.get(), () -> 8.0);
            // Twice a Create pump's load: it moves ten times the fluid
            BlockStressValues.IMPACTS.register(Criticality.INDUSTRIAL_PUMP.get(), () -> IndustrialPumpBlockEntity.STRESS);
            // A big motor: 24,000 mB/t of cooling water, or 512 blocks of fuel, for 36 SU per RPM
            BlockStressValues.IMPACTS.register(Criticality.PUMP_MOTOR_DRIVE.get(), () -> LargePump.STRESS);
            // Holding chunks is heavy: 4096 SU at 256 RPM, 512 at 32
            BlockStressValues.IMPACTS.register(Criticality.PLANT_ANCHOR.get(), () -> 16.0);
            BlockStressValues.IMPACTS.register(Criticality.NITROGEN_GENERATOR.get(), () -> NitrogenGenerator.STRESS);
            BlockStressValues.IMPACTS.register(Criticality.PRESSURIZER_HEATER.get(), () -> Pressurizer.HeaterBlockEntity.STRESS);
            BlockStressValues.IMPACTS.register(Enrichment.GAS_CENTRIFUGE.get(), () -> GasCentrifuge.STRESS);
            BlockStressValues.IMPACTS.register(Criticality.RADIO_BASE.get(), () -> 8.0);
        });
    }
}
