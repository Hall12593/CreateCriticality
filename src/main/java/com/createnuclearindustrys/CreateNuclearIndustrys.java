package com.createnuclearindustrys;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.api.registry.CreateRegistries;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import java.util.stream.IntStream;
import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(CreateNuclearIndustrys.MODID)
public class CreateNuclearIndustrys {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "createnuclearindustrys";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    public static final DeferredRegister<MobEffect> MOB_EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, MODID);
    public static final DeferredRegister<FluidType> FLUID_TYPES = DeferredRegister.create(NeoForgeRegistries.FLUID_TYPES, MODID);
    public static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, MODID);
    public static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, MODID);

    // ── Create Display Sources ─────────────────────────────────────────────────
    // Must be in CreateBuiltInRegistries.DISPLAY_SOURCE so Create's Display Link
    // can find the source by its ResourceLocation and generate a translation key.
    public static final DeferredRegister<DisplaySource> DISPLAY_SOURCES =
            DeferredRegister.create(CreateRegistries.DISPLAY_SOURCE, MODID);

    public static final DeferredHolder<DisplaySource, HeatGaugeDisplaySource> HEAT_GAUGE_DISPLAY_SOURCE =
            DISPLAY_SOURCES.register("heat_gauge_temperature", HeatGaugeDisplaySource::new);

    public static final DeferredHolder<MobEffect, RadiationSicknessEffect> RADIATION_SICKNESS =
            MOB_EFFECTS.register("radiation_sickness", RadiationSicknessEffect::new);

    // ── Steam fluid ───────────────────────────────────────────────────────────

    public static final DeferredHolder<FluidType, SteamFluidType> STEAM_FLUID_TYPE =
            FLUID_TYPES.register("steam", () -> new SteamFluidType(
                    FluidType.Properties.create()
                            .density(-200)       // rises (negative = lighter than air)
                            .viscosity(200)
                            .temperature(400)));

    public static final DeferredHolder<Fluid, SteamFluid.Still> STEAM_STILL =
            FLUIDS.register("steam", () -> new SteamFluid.Still(SteamFluid.PROPERTIES));
    public static final DeferredHolder<Fluid, SteamFluid.Flowing> STEAM_FLOWING =
            FLUIDS.register("flowing_steam", () -> new SteamFluid.Flowing(SteamFluid.PROPERTIES));

    public static final DeferredBlock<LiquidBlock> STEAM_BLOCK =
            BLOCKS.registerBlock("steam_fluid",
                    p -> new SteamFluidBlock(STEAM_STILL.get(), p),
                    BlockBehaviour.Properties.of()
                            .noCollission().strength(100f).noLootTable().replaceable());

    public static final DeferredItem<BucketItem> STEAM_BUCKET =
            ITEMS.register("steam_bucket",
                    () -> new BucketItem(STEAM_STILL.get(),
                            new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    // ── Exhaust steam (turbine output) ────────────────────────────────────────

    public static final DeferredHolder<FluidType, SteamFluidType> EXHAUST_STEAM_FLUID_TYPE =
            FLUID_TYPES.register("exhaust_steam", () -> new SteamFluidType(
                    FluidType.Properties.create().density(-100).viscosity(200).temperature(373)));
    public static final DeferredHolder<Fluid, SteamFluid.Still> EXHAUST_STEAM_STILL =
            FLUIDS.register("exhaust_steam", () -> new SteamFluid.Still(SteamFluid.EXHAUST_PROPERTIES));
    public static final DeferredHolder<Fluid, SteamFluid.Flowing> EXHAUST_STEAM_FLOWING =
            FLUIDS.register("flowing_exhaust_steam", () -> new SteamFluid.Flowing(SteamFluid.EXHAUST_PROPERTIES));
    public static final DeferredBlock<LiquidBlock> EXHAUST_STEAM_BLOCK =
            BLOCKS.registerBlock("exhaust_steam_fluid",
                    p -> new SteamFluidBlock(EXHAUST_STEAM_STILL.get(), p),
                    BlockBehaviour.Properties.of()
                            .noCollission().strength(100f).noLootTable().replaceable());
    public static final DeferredItem<BucketItem> EXHAUST_STEAM_BUCKET =
            ITEMS.register("exhaust_steam_bucket",
                    () -> new BucketItem(EXHAUST_STEAM_STILL.get(),
                            new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    // ── Corium (molten core) ──────────────────────────────────────────────────

    public static final DeferredHolder<FluidType, CoriumFluidType> CORIUM_FLUID_TYPE =
            FLUID_TYPES.register("corium", () -> new CoriumFluidType(FluidType.Properties.create()
                    .density(3000).viscosity(6000).temperature(2800).lightLevel(15)
                    .canSwim(false).canDrown(false)));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> CORIUM_STILL =
            FLUIDS.register("corium", () -> new BaseFlowingFluid.Source(coriumProperties()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> CORIUM_FLOWING =
            FLUIDS.register("flowing_corium", () -> new BaseFlowingFluid.Flowing(coriumProperties()));
    public static final DeferredBlock<CoriumBlock> CORIUM_BLOCK =
            BLOCKS.registerBlock("corium", p -> new CoriumBlock(CORIUM_STILL.get(), p),
                    BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_GREEN).noCollission()
                            .strength(100f).lightLevel(s -> 15).noLootTable().replaceable()
                            .pushReaction(PushReaction.DESTROY));
    public static final DeferredItem<BucketItem> CORIUM_BUCKET =
            ITEMS.register("corium_bucket", () -> new BucketItem(CORIUM_STILL.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    public static final DeferredBlock<SolidCoriumBlock> SOLID_CORIUM = BLOCKS.registerBlock("solid_corium",
            SolidCoriumBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK)
                    .strength(30f, 1200f).requiresCorrectToolForDrops().lightLevel(s -> 5));
    public static final DeferredItem<BlockItem> SOLID_CORIUM_ITEM = ITEMS.registerSimpleBlockItem("solid_corium", SOLID_CORIUM);

    private static BaseFlowingFluid.Properties coriumProperties() {
        return new BaseFlowingFluid.Properties(() -> CORIUM_FLUID_TYPE.get(), () -> CORIUM_STILL.get(), () -> CORIUM_FLOWING.get())
                .block(() -> CORIUM_BLOCK.get()).bucket(() -> CORIUM_BUCKET.get())
                .levelDecreasePerBlock(2).slopeFindDistance(2).tickRate(30).explosionResistance(100f);
    }

    // ── Control rod drive ─────────────────────────────────────────────────────

    public static final DeferredBlock<ControlRodDriveBlock> CONTROL_ROD_DRIVE = BLOCKS.registerBlock("control_rod_drive",
            ControlRodDriveBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE)
                    .strength(2.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> CONTROL_ROD_DRIVE_ITEM =
            ITEMS.registerSimpleBlockItem("control_rod_drive", CONTROL_ROD_DRIVE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ControlRodDriveBlockEntity>> CONTROL_ROD_DRIVE_BE =
            BLOCK_ENTITY_TYPES.register("control_rod_drive", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ControlRodDriveBlockEntity(CreateNuclearIndustrys.CONTROL_ROD_DRIVE_BE.get(), pos, state),
                    CONTROL_ROD_DRIVE.get()).build(null));

    public static final DeferredBlock<RodLeverBlock> ROD_LEVER = BLOCKS.registerBlock("rod_lever",
            RodLeverBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.0f).noCollission().noOcclusion());
    public static final DeferredItem<BlockItem> ROD_LEVER_ITEM = ITEMS.registerSimpleBlockItem("rod_lever", ROD_LEVER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RodLeverBlockEntity>> ROD_LEVER_BE =
            BLOCK_ENTITY_TYPES.register("rod_lever", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new RodLeverBlockEntity(CreateNuclearIndustrys.ROD_LEVER_BE.get(), pos, state),
                    ROD_LEVER.get()).build(null));

    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<ReactorMenu>> REACTOR_MENU =
            MENUS.register("reactor", () -> IMenuTypeExtension.create(
                    (id, inventory, data) -> new ReactorMenu(id, data.readBlockPos())));
    public static final DeferredHolder<MenuType<?>, MenuType<ReactorMenu>> REACTOR_COMPUTER_MENU =
            MENUS.register("reactor_computer", () -> IMenuTypeExtension.create(
                    (id, inventory, data) -> new ReactorMenu(CreateNuclearIndustrys.REACTOR_COMPUTER_MENU.get(), id, data.readBlockPos())));
    public static final DeferredHolder<MenuType<?>, MenuType<FrequencyMenu>> FREQUENCY_MENU =
            MENUS.register("frequency", () -> IMenuTypeExtension.create(
                    (id, inventory, data) -> new FrequencyMenu(id, inventory, data.readBlockPos(), data.readVarInt())));

    // ── Reactor structure ─────────────────────────────────────────────────────

    public static final DeferredBlock<Block> REACTOR_CASING = BLOCKS.registerSimpleBlock("reactor_casing",
            BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(4.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> REACTOR_CASING_ITEM = ITEMS.registerSimpleBlockItem("reactor_casing", REACTOR_CASING);
    public static final DeferredBlock<TransparentBlock> REACTOR_GLASS = BLOCKS.registerBlock("reactor_glass",
            TransparentBlock::new, BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops()
                    .noOcclusion().isRedstoneConductor((s, l, p) -> false).isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false));
    public static final DeferredItem<BlockItem> REACTOR_GLASS_ITEM = ITEMS.registerSimpleBlockItem("reactor_glass", REACTOR_GLASS);
    public static final DeferredBlock<ReactorControllerBlock> REACTOR_CONTROLLER = BLOCKS.registerBlock("reactor_controller",
            ReactorControllerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> REACTOR_CONTROLLER_ITEM =
            ITEMS.registerSimpleBlockItem("reactor_controller", REACTOR_CONTROLLER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorControllerBlockEntity>> REACTOR_CONTROLLER_BE =
            BLOCK_ENTITY_TYPES.register("reactor_controller", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorControllerBlockEntity(CreateNuclearIndustrys.REACTOR_CONTROLLER_BE.get(), pos, state),
                    REACTOR_CONTROLLER.get()).build(null));

    public static final DeferredBlock<ReactorPortBlock> REACTOR_PORT = BLOCKS.registerBlock("reactor_port",
            ReactorPortBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> REACTOR_PORT_ITEM = ITEMS.registerSimpleBlockItem("reactor_port", REACTOR_PORT);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorPortBlockEntity>> REACTOR_PORT_BE =
            BLOCK_ENTITY_TYPES.register("reactor_port", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorPortBlockEntity(CreateNuclearIndustrys.REACTOR_PORT_BE.get(), pos, state),
                    REACTOR_PORT.get()).build(null));

    public static final DeferredBlock<ReactorPumpBlock> REACTOR_PUMP = BLOCKS.registerBlock("reactor_pump",
            ReactorPumpBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> REACTOR_PUMP_ITEM = ITEMS.registerSimpleBlockItem("reactor_pump", REACTOR_PUMP);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorPumpBlockEntity>> REACTOR_PUMP_BE =
            BLOCK_ENTITY_TYPES.register("reactor_pump", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorPumpBlockEntity(CreateNuclearIndustrys.REACTOR_PUMP_BE.get(), pos, state),
                    REACTOR_PUMP.get()).build(null));

    public static final DeferredBlock<ReactorComputerBlock> REACTOR_COMPUTER = BLOCKS.registerBlock("reactor_computer",
            ReactorComputerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops().lightLevel(s -> 4));
    public static final DeferredItem<BlockItem> REACTOR_COMPUTER_ITEM = ITEMS.registerSimpleBlockItem("reactor_computer", REACTOR_COMPUTER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorComputerBlockEntity>> REACTOR_COMPUTER_BE =
            BLOCK_ENTITY_TYPES.register("reactor_computer", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorComputerBlockEntity(CreateNuclearIndustrys.REACTOR_COMPUTER_BE.get(), pos, state),
                    REACTOR_COMPUTER.get()).build(null));

    // ── Steam particle ────────────────────────────────────────────────────────

    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> STEAM_PARTICLE =
            PARTICLE_TYPES.register("steam", () -> new SimpleParticleType(false));

    public static final DeferredBlock<HeatGaugeBlock> HEAT_GAUGE = BLOCKS.registerBlock("heat_gauge",
            HeatGaugeBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(2.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> HEAT_GAUGE_ITEM = ITEMS.registerSimpleBlockItem("heat_gauge", HEAT_GAUGE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HeatGaugeBlockEntity>> HEAT_GAUGE_BLOCK_ENTITY =
            BLOCK_ENTITY_TYPES.register("heat_gauge", () -> BlockEntityType.Builder.of(
                    HeatGaugeBlockEntity::new, HEAT_GAUGE.get()).build(null));

    public static final DeferredBlock<BoronControlRod> BORON_CONTROL_ROD = BLOCKS.registerBlock("boron_control_rod",
            BoronControlRod::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(2.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> BORON_CONTROL_ROD_ITEM = ITEMS.registerSimpleBlockItem("boron_control_rod", BORON_CONTROL_ROD);

    public static final DeferredBlock<UraniumFuelRod> URANIUM_FUEL_ROD = BLOCKS.registerBlock("uranium_fuel_rod",
            UraniumFuelRod::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GREEN).strength(1.5f, 6.0f).requiresCorrectToolForDrops().noOcclusion()
                    .lightLevel(UraniumFuelRod::lightLevel));
    public static final DeferredItem<BlockItem> URANIUM_FUEL_ROD_ITEM = ITEMS.registerSimpleBlockItem("uranium_fuel_rod", URANIUM_FUEL_ROD);

    public static final DeferredBlock<HeatPipeBlock> HEAT_PIPE = BLOCKS.registerBlock("heat_pipe",
            HeatPipeBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(1.5f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> HEAT_PIPE_ITEM = ITEMS.registerSimpleBlockItem("heat_pipe", HEAT_PIPE);

    public static final DeferredBlock<UraniumOreBlock> URANIUM_ORE_BLOCK = BLOCKS.registerBlock("uranium_ore_block",
            UraniumOreBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(3.0f, 3.0f).requiresCorrectToolForDrops().randomTicks());
    public static final DeferredItem<BlockItem> URANIUM_ORE_BLOCK_ITEM = ITEMS.registerSimpleBlockItem("uranium_ore_block", URANIUM_ORE_BLOCK);

    public static final DeferredItem<Item> URANIUM_ORE = ITEMS.registerSimpleItem("uranium_ore", new Item.Properties());
    public static final DeferredItem<Item> ENRICHED_URANIUM_NUGGET = ITEMS.registerSimpleItem("enriched_uranium_nugget", new Item.Properties());
    public static final DeferredItem<Item> ENRICHED_URANIUM = ITEMS.registerSimpleItem("enriched_uranium", new Item.Properties());

    public static final DeferredBlock<SteamTurbineBlock> STEAM_TURBINE = BLOCKS.registerBlock("steam_turbine",
            SteamTurbineBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(3.0f, 8.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> STEAM_TURBINE_ITEM = ITEMS.registerSimpleBlockItem("steam_turbine", STEAM_TURBINE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteamTurbineBlockEntity>> STEAM_TURBINE_BLOCK_ENTITY =
            BLOCK_ENTITY_TYPES.register("steam_turbine", () -> BlockEntityType.Builder.of(
                    SteamTurbineBlockEntity::new, STEAM_TURBINE.get()).build(null));

    // ── Big turbine ──────────────────────────────────────────────────────────

    private static BlockBehaviour.Properties turbinePart() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(4.0f, 6.0f).requiresCorrectToolForDrops();
    }

    public static final DeferredBlock<Block> TURBINE_CASING = BLOCKS.registerSimpleBlock("turbine_casing", turbinePart());
    public static final DeferredItem<BlockItem> TURBINE_CASING_ITEM = ITEMS.registerSimpleBlockItem("turbine_casing", TURBINE_CASING);
    public static final DeferredBlock<RotatedPillarBlock> TURBINE_SHAFT = BLOCKS.registerBlock("turbine_shaft",
            RotatedPillarBlock::new, turbinePart());
    public static final DeferredItem<BlockItem> TURBINE_SHAFT_ITEM = ITEMS.registerSimpleBlockItem("turbine_shaft", TURBINE_SHAFT);
    public static final DeferredBlock<Block> TURBINE_ROTOR_BLADE = BLOCKS.registerSimpleBlock("turbine_rotor_blade",
            turbinePart().noOcclusion());
    public static final DeferredItem<BlockItem> TURBINE_ROTOR_BLADE_ITEM =
            ITEMS.registerSimpleBlockItem("turbine_rotor_blade", TURBINE_ROTOR_BLADE);
    public static final DeferredBlock<Block> TURBINE_STATOR_BLADE = BLOCKS.registerSimpleBlock("turbine_stator_blade",
            turbinePart().noOcclusion());
    public static final DeferredItem<BlockItem> TURBINE_STATOR_BLADE_ITEM =
            ITEMS.registerSimpleBlockItem("turbine_stator_blade", TURBINE_STATOR_BLADE);
    public static final DeferredBlock<TurbinePortBlock> TURBINE_STEAM_INLET = BLOCKS.registerBlock("turbine_steam_inlet",
            p -> new TurbinePortBlock(p, false), turbinePart());
    public static final DeferredItem<BlockItem> TURBINE_STEAM_INLET_ITEM =
            ITEMS.registerSimpleBlockItem("turbine_steam_inlet", TURBINE_STEAM_INLET);
    public static final DeferredBlock<TurbinePortBlock> TURBINE_EXHAUST = BLOCKS.registerBlock("turbine_exhaust",
            p -> new TurbinePortBlock(p, true), turbinePart());
    public static final DeferredItem<BlockItem> TURBINE_EXHAUST_ITEM = ITEMS.registerSimpleBlockItem("turbine_exhaust", TURBINE_EXHAUST);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TurbinePortBlockEntity>> TURBINE_PORT_BE =
            BLOCK_ENTITY_TYPES.register("turbine_port", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new TurbinePortBlockEntity(CreateNuclearIndustrys.TURBINE_PORT_BE.get(), pos, state),
                    TURBINE_STEAM_INLET.get(), TURBINE_EXHAUST.get()).build(null));
    public static final DeferredBlock<TurbineBearingBlock> TURBINE_BEARING = BLOCKS.registerBlock("turbine_bearing",
            TurbineBearingBlock::new, turbinePart().noOcclusion());
    public static final DeferredItem<BlockItem> TURBINE_BEARING_ITEM = ITEMS.registerSimpleBlockItem("turbine_bearing", TURBINE_BEARING);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TurbineBearingBlockEntity>> TURBINE_BEARING_BE =
            BLOCK_ENTITY_TYPES.register("turbine_bearing", () -> BlockEntityType.Builder.of(
                    TurbineBearingBlockEntity::new, TURBINE_BEARING.get()).build(null));

    public static final DeferredBlock<BoilerBlock> BOILER = BLOCKS.registerBlock("boiler",
            BoilerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.QUARTZ).strength(3.0f, 8.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> BOILER_ITEM = ITEMS.registerSimpleBlockItem("boiler", BOILER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BoilerBlockEntity>> BOILER_BLOCK_ENTITY =
            BLOCK_ENTITY_TYPES.register("boiler", () -> BlockEntityType.Builder.of(
                    BoilerBlockEntity::new, BOILER.get()).build(null));

    public static final DeferredBlock<CreativeHeatSourceBlock> CREATIVE_HEAT_SOURCE = BLOCKS.registerBlock("creative_heat_source",
            CreativeHeatSourceBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).strength(-1.0f, 3600000.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> CREATIVE_HEAT_SOURCE_ITEM = ITEMS.registerSimpleBlockItem("creative_heat_source", CREATIVE_HEAT_SOURCE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CreativeHeatSourceBlockEntity>> CREATIVE_HEAT_SOURCE_BLOCK_ENTITY =
            BLOCK_ENTITY_TYPES.register("creative_heat_source", () -> BlockEntityType.Builder.of(
                    CreativeHeatSourceBlockEntity::new, CREATIVE_HEAT_SOURCE.get()).build(null));

    public static final DeferredBlock<CondenserBlock> CONDENSER = BLOCKS.registerBlock("condenser",
            CondenserBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(3.0f, 8.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> CONDENSER_ITEM = ITEMS.registerSimpleBlockItem("condenser", CONDENSER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CondenserBlockEntity>> CONDENSER_BLOCK_ENTITY =
            BLOCK_ENTITY_TYPES.register("condenser", () -> BlockEntityType.Builder.of(
                    CondenserBlockEntity::new, CONDENSER.get()).build(null));

    public static final DeferredItem<GeigerCounterItem> GEIGER_COUNTER =
            ITEMS.register("geiger_counter", () -> new GeigerCounterItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<DosimeterItem> DOSIMETER =
            ITEMS.register("dosimeter", () -> new DosimeterItem(new Item.Properties().stacksTo(1)));

    // ── Radiation data ────────────────────────────────────────────────────────

    public static final DeferredRegister<DataComponentType<?>> DATA_COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, MODID);
    /** Geiger needle position. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> NEEDLE =
            DATA_COMPONENTS.register("needle", () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT).build());
    /** Dose counted by a dosimeter, in mSv. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Float>> DOSE =
            DATA_COMPONENTS.register("dose", () -> DataComponentType.<Float>builder()
                    .persistent(Codec.FLOAT).networkSynchronized(ByteBufCodecs.FLOAT).build());

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, MODID);
    /** Dose a player's body has taken, in mSv. Not kept through death. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Float>> BODY_DOSE =
            ATTACHMENTS.register("body_dose", () -> AttachmentType.builder(() -> 0f).serialize(Codec.FLOAT).build());

    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, MODID);
    public static final DeferredHolder<SoundEvent, SoundEvent> GEIGER_CLICK =
            SOUNDS.register("geiger_click", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "geiger_click")));
    public static final List<DeferredHolder<SoundEvent, SoundEvent>> GEIGER_SOUNDS =
            IntStream.range(0, 4).mapToObj(i -> SOUNDS.register("geiger_" + i, () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "geiger_" + i)))).toList();

    // ── Hazmat suit ───────────────────────────────────────────────────────────

    public static final DeferredRegister<ArmorMaterial> ARMOR_MATERIALS =
            DeferredRegister.create(Registries.ARMOR_MATERIAL, MODID);
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> HAZMAT_MATERIAL =
            ARMOR_MATERIALS.register("hazmat", () -> new ArmorMaterial(
                    Map.of(ArmorItem.Type.HELMET, 1, ArmorItem.Type.CHESTPLATE, 2,
                            ArmorItem.Type.LEGGINGS, 1, ArmorItem.Type.BOOTS, 1),
                    5, SoundEvents.ARMOR_EQUIP_LEATHER,
                    () -> Ingredient.of(Items.DRIED_KELP),
                    List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(MODID, "hazmat"))),
                    0f, 0f));
    public static final DeferredItem<ArmorItem> HAZMAT_HELMET = hazmat("hazmat_helmet", ArmorItem.Type.HELMET);
    public static final DeferredItem<ArmorItem> HAZMAT_CHESTPLATE = hazmat("hazmat_chestplate", ArmorItem.Type.CHESTPLATE);
    public static final DeferredItem<ArmorItem> HAZMAT_LEGGINGS = hazmat("hazmat_leggings", ArmorItem.Type.LEGGINGS);
    public static final DeferredItem<ArmorItem> HAZMAT_BOOTS = hazmat("hazmat_boots", ArmorItem.Type.BOOTS);

    // Each point of durability soaks up a fixed dose, see RadiationDose
    private static DeferredItem<ArmorItem> hazmat(String name, ArmorItem.Type type) {
        return ITEMS.register(name, () -> new ArmorItem(HAZMAT_MATERIAL, type, new Item.Properties().durability(600)));
    }

    static boolean isHazmat(ItemStack stack) {
        return stack.getItem() instanceof ArmorItem armor && armor.getMaterial().is(HAZMAT_MATERIAL.getKey());
    }

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> EXAMPLE_TAB = CREATIVE_MODE_TABS.register("example_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.createnuclearindustrys")) //The language key for the title of your CreativeModeTab
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> URANIUM_FUEL_ROD_ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(URANIUM_ORE_BLOCK_ITEM.get());
                output.accept(URANIUM_ORE.get());
                output.accept(ENRICHED_URANIUM_NUGGET.get());
                output.accept(ENRICHED_URANIUM.get());
                output.accept(URANIUM_FUEL_ROD_ITEM.get());
                output.accept(BORON_CONTROL_ROD_ITEM.get());
                output.accept(CONTROL_ROD_DRIVE_ITEM.get());
                output.accept(ROD_LEVER_ITEM.get());
                output.accept(REACTOR_CASING_ITEM.get());
                output.accept(REACTOR_GLASS_ITEM.get());
                output.accept(REACTOR_CONTROLLER_ITEM.get());
                output.accept(REACTOR_PORT_ITEM.get());
                output.accept(REACTOR_PUMP_ITEM.get());
                output.accept(REACTOR_COMPUTER_ITEM.get());
                output.accept(TURBINE_CASING_ITEM.get());
                output.accept(TURBINE_SHAFT_ITEM.get());
                output.accept(TURBINE_ROTOR_BLADE_ITEM.get());
                output.accept(TURBINE_STATOR_BLADE_ITEM.get());
                output.accept(TURBINE_STEAM_INLET_ITEM.get());
                output.accept(TURBINE_EXHAUST_ITEM.get());
                output.accept(TURBINE_BEARING_ITEM.get());
                output.accept(HEAT_GAUGE_ITEM.get());
                output.accept(HEAT_PIPE_ITEM.get());
                output.accept(STEAM_TURBINE_ITEM.get());
                output.accept(BOILER_ITEM.get());
                output.accept(CONDENSER_ITEM.get());
                output.accept(GEIGER_COUNTER.get());
                output.accept(DOSIMETER.get());
                output.accept(HAZMAT_HELMET.get());
                output.accept(HAZMAT_CHESTPLATE.get());
                output.accept(HAZMAT_LEGGINGS.get());
                output.accept(HAZMAT_BOOTS.get());
                output.accept(CREATIVE_HEAT_SOURCE_ITEM.get());
                output.accept(STEAM_BUCKET.get());
                output.accept(EXHAUST_STEAM_BUCKET.get());
                output.accept(CORIUM_BUCKET.get());
                output.accept(SOLID_CORIUM_ITEM.get());
            }).build());

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public CreateNuclearIndustrys(IEventBus modEventBus, ModContainer modContainer) {
        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);

        // Register the Deferred Register to the mod event bus so blocks get registered
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);
        ARMOR_MATERIALS.register(modEventBus);
        DATA_COMPONENTS.register(modEventBus);
        ATTACHMENTS.register(modEventBus);
        SOUNDS.register(modEventBus);
        MENUS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so tabs get registered
        CREATIVE_MODE_TABS.register(modEventBus);
        // Register block entity types
        BLOCK_ENTITY_TYPES.register(modEventBus);
        // Register mob effects
        MOB_EFFECTS.register(modEventBus);
        // Register fluids and fluid types
        FLUID_TYPES.register(modEventBus);
        FLUIDS.register(modEventBus);
        // Register particle types
        PARTICLE_TYPES.register(modEventBus);
        // Register display sources into Create's registry
        DISPLAY_SOURCES.register(modEventBus);

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Map the registered DisplaySource instance to the Heat Gauge block entity type
        // so Create's Display Link can discover it when pointed at the gauge.
        // Must use the registered holder (.get()) so getTranslationKey() works in the GUI.
        event.enqueueWork(() ->
            DisplaySource.BY_BLOCK_ENTITY.register(
                HEAT_GAUGE_BLOCK_ENTITY.get(),
                List.of(HEAT_GAUGE_DISPLAY_SOURCE.get())
            )
        );
    }
}
