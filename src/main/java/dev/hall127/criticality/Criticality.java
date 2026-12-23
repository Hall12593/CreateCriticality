package dev.hall127.criticality;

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
@Mod(Criticality.MODID)
public class Criticality {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "criticality";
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

    public static final DeferredHolder<MobEffect, RadiationSicknessEffect> RADIATION_SICKNESS =
            MOB_EFFECTS.register("radiation_sickness", RadiationSicknessEffect::new);
    /** The thyroid is full of ordinary iodine and takes up next to none of the radioactive kind. */
    public static final DeferredHolder<MobEffect, MedicineEffect> IODINE_PROTECTION =
            MOB_EFFECTS.register("iodine_protection", () -> new MedicineEffect(0xe8e4d8));
    /** Binds caesium in the gut, so the body gets rid of it much sooner. */
    public static final DeferredHolder<MobEffect, MedicineEffect> CAESIUM_BINDING =
            MOB_EFFECTS.register("caesium_binding", () -> new MedicineEffect(0x1f3f8f));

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

    // ── Nitrogen: only ever in tanks and pipes, so without a block or a bucket ─

    public static final DeferredHolder<FluidType, SteamFluidType> NITROGEN_FLUID_TYPE =
            FLUID_TYPES.register("nitrogen", () -> new SteamFluidType(
                    FluidType.Properties.create().density(-50).viscosity(200).temperature(293), 0x88C8D4DC));
    public static final DeferredHolder<Fluid, SteamFluid.Still> NITROGEN_STILL =
            FLUIDS.register("nitrogen", () -> new SteamFluid.Still(SteamFluid.NITROGEN_PROPERTIES));
    public static final DeferredHolder<Fluid, SteamFluid.Flowing> NITROGEN_FLOWING =
            FLUIDS.register("flowing_nitrogen", () -> new SteamFluid.Flowing(SteamFluid.NITROGEN_PROPERTIES));

    // ── Steam from a Steam Generator: never been near the fuel. Only in tanks and pipes ─

    public static final DeferredHolder<FluidType, SteamFluidType> CLEAN_STEAM_FLUID_TYPE =
            FLUID_TYPES.register("clean_steam", () -> new SteamFluidType(
                    FluidType.Properties.create().density(-200).viscosity(200).temperature(400)));
    public static final DeferredHolder<Fluid, SteamFluid.Still> CLEAN_STEAM_STILL =
            FLUIDS.register("clean_steam", () -> new SteamFluid.Still(SteamFluid.CLEAN_PROPERTIES));
    public static final DeferredHolder<Fluid, SteamFluid.Flowing> CLEAN_STEAM_FLOWING =
            FLUIDS.register("flowing_clean_steam", () -> new SteamFluid.Flowing(SteamFluid.CLEAN_PROPERTIES));
    public static final DeferredHolder<FluidType, SteamFluidType> CLEAN_EXHAUST_FLUID_TYPE =
            FLUID_TYPES.register("clean_exhaust_steam", () -> new SteamFluidType(
                    FluidType.Properties.create().density(-100).viscosity(200).temperature(373)));
    public static final DeferredHolder<Fluid, SteamFluid.Still> CLEAN_EXHAUST_STILL =
            FLUIDS.register("clean_exhaust_steam", () -> new SteamFluid.Still(SteamFluid.CLEAN_EXHAUST_PROPERTIES));
    public static final DeferredHolder<Fluid, SteamFluid.Flowing> CLEAN_EXHAUST_FLOWING =
            FLUIDS.register("flowing_clean_exhaust_steam", () -> new SteamFluid.Flowing(SteamFluid.CLEAN_EXHAUST_PROPERTIES));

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

    // ── Warm water (a condenser's spent cooling water) ────────────────────────

    public static final DeferredHolder<FluidType, WarmWater.Type> WARM_WATER_FLUID_TYPE =
            FLUID_TYPES.register("warm_water", () -> new WarmWater.Type(FluidType.Properties.create()
                    .density(990).viscosity(1000).temperature(320).canSwim(true).canDrown(true)
                    .canExtinguish(true).supportsBoating(true), 0xCC4FA8B8));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> WARM_WATER_STILL =
            FLUIDS.register("warm_water", () -> new BaseFlowingFluid.Source(warmWaterProperties()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> WARM_WATER_FLOWING =
            FLUIDS.register("flowing_warm_water", () -> new BaseFlowingFluid.Flowing(warmWaterProperties()));
    public static final DeferredBlock<WarmWater.Block> WARM_WATER_BLOCK =
            BLOCKS.registerBlock("warm_water", p -> new WarmWater.Block(WARM_WATER_STILL.get(), p),
                    BlockBehaviour.Properties.of().mapColor(MapColor.WATER).noCollission().strength(100f)
                            .noLootTable().replaceable().liquid().pushReaction(PushReaction.DESTROY).randomTicks());
    public static final DeferredItem<WarmWater.Bucket> WARM_WATER_BUCKET =
            ITEMS.register("warm_water_bucket", () -> new WarmWater.Bucket(WARM_WATER_STILL.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    private static BaseFlowingFluid.Properties warmWaterProperties() {
        return new BaseFlowingFluid.Properties(() -> WARM_WATER_FLUID_TYPE.get(), () -> WARM_WATER_STILL.get(),
                () -> WARM_WATER_FLOWING.get()).block(() -> WARM_WATER_BLOCK.get()).bucket(() -> WARM_WATER_BUCKET.get());
    }

    // ── Contaminated water (water that has been through the reactor) ───────────

    public static final DeferredHolder<FluidType, WarmWater.Type> CONTAMINATED_WATER_FLUID_TYPE =
            FLUID_TYPES.register("contaminated_water", () -> new WarmWater.Type(FluidType.Properties.create()
                    .density(1000).viscosity(1000).canSwim(true).canDrown(true).canExtinguish(true)
                    .supportsBoating(true), 0xCC7FB84A));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> CONTAMINATED_WATER_STILL =
            FLUIDS.register("contaminated_water", () -> new BaseFlowingFluid.Source(contaminatedWaterProperties()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> CONTAMINATED_WATER_FLOWING =
            FLUIDS.register("flowing_contaminated_water", () -> new BaseFlowingFluid.Flowing(contaminatedWaterProperties()));
    public static final DeferredBlock<LiquidBlock> CONTAMINATED_WATER_BLOCK =
            BLOCKS.registerBlock("contaminated_water", p -> new WarmWater.ContaminatedBlock(CONTAMINATED_WATER_STILL.get(), p),
                    BlockBehaviour.Properties.of().mapColor(MapColor.WATER).noCollission().strength(100f)
                            .noLootTable().replaceable().liquid().pushReaction(PushReaction.DESTROY));
    public static final DeferredItem<BucketItem> CONTAMINATED_WATER_BUCKET =
            ITEMS.register("contaminated_water_bucket", () -> new BucketItem(CONTAMINATED_WATER_STILL.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    private static BaseFlowingFluid.Properties contaminatedWaterProperties() {
        return new BaseFlowingFluid.Properties(() -> CONTAMINATED_WATER_FLUID_TYPE.get(), () -> CONTAMINATED_WATER_STILL.get(),
                () -> CONTAMINATED_WATER_FLOWING.get()).block(() -> CONTAMINATED_WATER_BLOCK.get())
                .bucket(() -> CONTAMINATED_WATER_BUCKET.get());
    }

    /** What a decontamination shower lets out: a tenth as radioactive as water from the reactor. */
    public static final DeferredHolder<FluidType, WarmWater.Type> LIGHT_WATER_FLUID_TYPE =
            FLUID_TYPES.register("lightly_contaminated_water", () -> new WarmWater.Type(FluidType.Properties.create()
                    .density(1000).viscosity(1000).canSwim(true).canDrown(true).canExtinguish(true)
                    .supportsBoating(true), 0xCC5F9FA0));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> LIGHT_WATER_STILL =
            FLUIDS.register("lightly_contaminated_water", () -> new BaseFlowingFluid.Source(lightWaterProperties()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> LIGHT_WATER_FLOWING =
            FLUIDS.register("flowing_lightly_contaminated_water", () -> new BaseFlowingFluid.Flowing(lightWaterProperties()));
    public static final DeferredBlock<LiquidBlock> LIGHT_WATER_BLOCK =
            BLOCKS.registerBlock("lightly_contaminated_water", p -> new WarmWater.LightBlock(LIGHT_WATER_STILL.get(), p),
                    BlockBehaviour.Properties.of().mapColor(MapColor.WATER).noCollission().strength(100f)
                            .noLootTable().replaceable().liquid().pushReaction(PushReaction.DESTROY).randomTicks());
    public static final DeferredItem<BucketItem> LIGHT_WATER_BUCKET =
            ITEMS.register("lightly_contaminated_water_bucket", () -> new BucketItem(LIGHT_WATER_STILL.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    private static BaseFlowingFluid.Properties lightWaterProperties() {
        return new BaseFlowingFluid.Properties(() -> LIGHT_WATER_FLUID_TYPE.get(), () -> LIGHT_WATER_STILL.get(),
                () -> LIGHT_WATER_FLOWING.get()).block(() -> LIGHT_WATER_BLOCK.get()).bucket(() -> LIGHT_WATER_BUCKET.get());
    }

    // ── The way out of a controlled area ────────────────────────────────────────

    public static final DeferredBlock<Decontamination.MonitorBlock> CONTAMINATION_MONITOR = BLOCKS.registerBlock("contamination_monitor", Decontamination.MonitorBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion().pushReaction(PushReaction.BLOCK)
                    .lightLevel(s -> s.getValue(Decontamination.MonitorBlock.VERDICT) == Decontamination.Verdict.IDLE ? 0 : 6));
    public static final DeferredItem<BlockItem> CONTAMINATION_MONITOR_ITEM = ITEMS.registerSimpleBlockItem("contamination_monitor", CONTAMINATION_MONITOR);
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Decontamination.MonitorBlockEntity>> CONTAMINATION_MONITOR_BE =
            BLOCK_ENTITY_TYPES.register("contamination_monitor", () -> BlockEntityType.Builder.of(Decontamination.MonitorBlockEntity::new, CONTAMINATION_MONITOR.get()).build(null));
    public static final DeferredBlock<Decontamination.ShowerBlock> DECONTAMINATION_SHOWER = BLOCKS.registerBlock("decontamination_shower", Decontamination.ShowerBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion().pushReaction(PushReaction.BLOCK));
    public static final DeferredItem<BlockItem> DECONTAMINATION_SHOWER_ITEM = ITEMS.registerSimpleBlockItem("decontamination_shower", DECONTAMINATION_SHOWER);
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Decontamination.ShowerBlockEntity>> DECONTAMINATION_SHOWER_BE =
            BLOCK_ENTITY_TYPES.register("decontamination_shower", () -> BlockEntityType.Builder.of(Decontamination.ShowerBlockEntity::new, DECONTAMINATION_SHOWER.get()).build(null));

    // ── Reprocessing fluids: nitric acid, and spent fuel dissolved in it ────────

    public static final DeferredHolder<FluidType, WarmWater.Type> NITRIC_ACID_FLUID_TYPE =
            FLUID_TYPES.register("nitric_acid", () -> new WarmWater.Type(FluidType.Properties.create()
                    .density(1500).viscosity(1100).canSwim(true).canDrown(true), 0xCCE6DDA0));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> NITRIC_ACID_STILL =
            FLUIDS.register("nitric_acid", () -> new BaseFlowingFluid.Source(nitricAcidProperties()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> NITRIC_ACID_FLOWING =
            FLUIDS.register("flowing_nitric_acid", () -> new BaseFlowingFluid.Flowing(nitricAcidProperties()));
    public static final DeferredBlock<Reprocessing.AcidBlock> NITRIC_ACID_BLOCK =
            BLOCKS.registerBlock("nitric_acid", p -> new Reprocessing.AcidBlock(NITRIC_ACID_STILL.get(), p, false),
                    BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).noCollission().strength(100f)
                            .noLootTable().replaceable().liquid().pushReaction(PushReaction.DESTROY));
    public static final DeferredItem<BucketItem> NITRIC_ACID_BUCKET =
            ITEMS.register("nitric_acid_bucket", () -> new BucketItem(NITRIC_ACID_STILL.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    private static BaseFlowingFluid.Properties nitricAcidProperties() {
        return new BaseFlowingFluid.Properties(() -> NITRIC_ACID_FLUID_TYPE.get(), () -> NITRIC_ACID_STILL.get(),
                () -> NITRIC_ACID_FLOWING.get()).block(() -> NITRIC_ACID_BLOCK.get()).bucket(() -> NITRIC_ACID_BUCKET.get());
    }

    public static final DeferredHolder<FluidType, WarmWater.Type> DISSOLVED_FUEL_FLUID_TYPE =
            FLUID_TYPES.register("dissolved_fuel", () -> new WarmWater.Type(FluidType.Properties.create()
                    .density(1800).viscosity(1300).temperature(340).canSwim(true).canDrown(true), 0xDDB8C43A));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> DISSOLVED_FUEL_STILL =
            FLUIDS.register("dissolved_fuel", () -> new BaseFlowingFluid.Source(dissolvedFuelProperties()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> DISSOLVED_FUEL_FLOWING =
            FLUIDS.register("flowing_dissolved_fuel", () -> new BaseFlowingFluid.Flowing(dissolvedFuelProperties()));
    public static final DeferredBlock<Reprocessing.AcidBlock> DISSOLVED_FUEL_BLOCK =
            BLOCKS.registerBlock("dissolved_fuel", p -> new Reprocessing.AcidBlock(DISSOLVED_FUEL_STILL.get(), p, true),
                    BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_GREEN).noCollission().strength(100f)
                            .noLootTable().replaceable().liquid().pushReaction(PushReaction.DESTROY).lightLevel(s -> 4));
    public static final DeferredItem<BucketItem> DISSOLVED_FUEL_BUCKET =
            ITEMS.register("dissolved_fuel_bucket", () -> new BucketItem(DISSOLVED_FUEL_STILL.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    private static BaseFlowingFluid.Properties dissolvedFuelProperties() {
        return new BaseFlowingFluid.Properties(() -> DISSOLVED_FUEL_FLUID_TYPE.get(), () -> DISSOLVED_FUEL_STILL.get(),
                () -> DISSOLVED_FUEL_FLOWING.get()).block(() -> DISSOLVED_FUEL_BLOCK.get()).bucket(() -> DISSOLVED_FUEL_BUCKET.get());
    }

    // ── Condenser port ────────────────────────────────────────────────────────

    public static final DeferredBlock<CondenserPortBlock> CONDENSER_PORT = BLOCKS.registerBlock("condenser_port",
            CondenserPortBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> CONDENSER_PORT_ITEM = ITEMS.registerSimpleBlockItem("condenser_port", CONDENSER_PORT);

    // ── Reactor alarm ─────────────────────────────────────────────────────────

    public static final DeferredBlock<ReactorAlarm.AlarmBlock> REACTOR_ALARM = BLOCKS.registerBlock("reactor_alarm",
            ReactorAlarm.AlarmBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(1.5f)
                    .noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL)
                    .lightLevel(state -> state.getValue(ReactorAlarm.LIT) ? 12 : 0));
    public static final DeferredItem<ReactorAlarm.AlarmItem> REACTOR_ALARM_ITEM = ITEMS.register("reactor_alarm",
            () -> new ReactorAlarm.AlarmItem(REACTOR_ALARM.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorAlarm.AlarmBlockEntity>> REACTOR_ALARM_BE =
            BLOCK_ENTITY_TYPES.register("reactor_alarm", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorAlarm.AlarmBlockEntity(Criticality.REACTOR_ALARM_BE.get(), pos, state),
                    REACTOR_ALARM.get()).build(null));

    // ── Black box ─────────────────────────────────────────────────────────────

    public static final DeferredBlock<BlackBox.BoxBlock> BLACK_BOX = BLOCKS.registerBlock("black_box",
            BlackBox.BoxBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(5f, 1200f)
                    .noOcclusion().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlackBox.BoxItem> BLACK_BOX_ITEM = ITEMS.register("black_box",
            () -> new BlackBox.BoxItem(BLACK_BOX.get(), new Item.Properties().stacksTo(1).fireResistant()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BlackBox.BoxBlockEntity>> BLACK_BOX_BE =
            BLOCK_ENTITY_TYPES.register("black_box", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new BlackBox.BoxBlockEntity(Criticality.BLACK_BOX_BE.get(), pos, state),
                    BLACK_BOX.get()).build(null));
    public static final DeferredItem<BlackBox.LocatorItem> BLACK_BOX_LOCATOR = ITEMS.register("black_box_locator",
            () -> new BlackBox.LocatorItem(new Item.Properties()));

    // ── Mimic Board ───────────────────────────────────────────────────────────

    public static final DeferredBlock<MimicBoard.BoardBlock> MIMIC_BOARD = BLOCKS.registerBlock("mimic_board",
            MimicBoard.BoardBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2f, 6f).noOcclusion()
                    .requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<MimicBoard.BoardItem> MIMIC_BOARD_ITEM = ITEMS.register("mimic_board",
            () -> new MimicBoard.BoardItem(MIMIC_BOARD.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MimicBoard.BoardBlockEntity>> MIMIC_BOARD_BE =
            BLOCK_ENTITY_TYPES.register("mimic_board", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new MimicBoard.BoardBlockEntity(Criticality.MIMIC_BOARD_BE.get(), pos, state),
                    MIMIC_BOARD.get(), Criticality.CONTROL_DESK.get()).build(null));
    public static final DeferredBlock<ControlDesk.DeskBlock> CONTROL_DESK = BLOCKS.registerBlock("control_desk",
            ControlDesk.DeskBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2f, 6f).noOcclusion()
                    .requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<MimicBoard.BoardItem> CONTROL_DESK_ITEM = ITEMS.register("control_desk",
            () -> new MimicBoard.BoardItem(CONTROL_DESK.get(), new Item.Properties()));
    public static final DeferredItem<MimicBoard.PenItem> TRACE_PEN = ITEMS.registerItem("trace_pen",
            MimicBoard.PenItem::new, new Item.Properties().stacksTo(1));

    // ── Core heat display ─────────────────────────────────────────────────────

    public static final DeferredBlock<HeatDisplay.DisplayBlock> HEAT_DISPLAY = BLOCKS.registerBlock("core_heat_display",
            HeatDisplay.DisplayBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2f, 6f)
                    .requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<HeatDisplay.DisplayItem> HEAT_DISPLAY_ITEM = ITEMS.register("core_heat_display",
            () -> new HeatDisplay.DisplayItem(HEAT_DISPLAY.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HeatDisplay.DisplayBlockEntity>> HEAT_DISPLAY_BE =
            BLOCK_ENTITY_TYPES.register("core_heat_display", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new HeatDisplay.DisplayBlockEntity(Criticality.HEAT_DISPLAY_BE.get(), pos, state),
                    HEAT_DISPLAY.get()).build(null));

    // ── Control room gauges ───────────────────────────────────────────────────

    public static final DeferredBlock<ReactorGauge.PanelBlock> GAUGE_PANEL = BLOCKS.registerBlock("gauge_panel",
            ReactorGauge.PanelBlock::new, gaugeProperties());
    public static final DeferredItem<ReactorGauge.GaugeItem> REACTOR_GAUGE_ITEM = ITEMS.register("reactor_gauge",
            () -> new ReactorGauge.GaugeItem(false, new Item.Properties()));
    public static final DeferredItem<ReactorGauge.GaugeItem> ROD_GAUGE_ITEM = ITEMS.register("rod_gauge",
            () -> new ReactorGauge.GaugeItem(true, new Item.Properties()));
    public static final DeferredItem<ReactorGauge.GaugeItem> MACHINE_GAUGE_ITEM = ITEMS.register("machine_gauge",
            () -> new ReactorGauge.GaugeItem(false, true, new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorGauge.PanelBlockEntity>> GAUGE_PANEL_BE =
            BLOCK_ENTITY_TYPES.register("gauge_panel", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorGauge.PanelBlockEntity(Criticality.GAUGE_PANEL_BE.get(), pos, state),
                    GAUGE_PANEL.get()).build(null));

    // ── Setpoint Keypad ───────────────────────────────────────────────────────

    public static final DeferredBlock<SetpointKeypad.KeypadBlock> SETPOINT_KEYPAD = BLOCKS.registerBlock("setpoint_keypad",
            SetpointKeypad.KeypadBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f)
                    .noOcclusion().sound(net.minecraft.world.level.block.SoundType.COPPER));
    public static final DeferredItem<SetpointKeypad.KeypadItem> SETPOINT_KEYPAD_ITEM = ITEMS.register("setpoint_keypad",
            () -> new SetpointKeypad.KeypadItem(SETPOINT_KEYPAD.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SetpointKeypad.KeypadBlockEntity>> SETPOINT_KEYPAD_BE =
            BLOCK_ENTITY_TYPES.register("setpoint_keypad", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SetpointKeypad.KeypadBlockEntity(Criticality.SETPOINT_KEYPAD_BE.get(), pos, state),
                    SETPOINT_KEYPAD.get()).build(null));

    // ── Panel controls ────────────────────────────────────────────────────────

    public static final DeferredBlock<PanelControls.PanelBlock> CONTROL_PANEL = BLOCKS.registerBlock("control_panel",
            PanelControls.PanelBlock::new, gaugeProperties());
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PanelControls.PanelBlockEntity>> CONTROL_PANEL_BE =
            BLOCK_ENTITY_TYPES.register("control_panel", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new PanelControls.PanelBlockEntity(Criticality.CONTROL_PANEL_BE.get(), pos, state),
                    CONTROL_PANEL.get()).build(null));
    public static final DeferredItem<PanelControls.ControlItem> SPEED_LEVER_ITEM = ITEMS.register("speed_lever",
            () -> new PanelControls.ControlItem(PanelControls.Kind.SPEED_LEVER, new Item.Properties()));
    public static final DeferredItem<PanelControls.ControlItem> SWITCH_LEVER_ITEM = ITEMS.register("switch_lever",
            () -> new PanelControls.ControlItem(PanelControls.Kind.SWITCH, new Item.Properties()));
    public static final DeferredItem<PanelControls.ControlItem> CONTROL_KNOB_ITEM = ITEMS.register("control_knob",
            () -> new PanelControls.ControlItem(PanelControls.Kind.KNOB, new Item.Properties()));
    public static final DeferredItem<PanelControls.ControlItem> BREAKER_CONTROL_ITEM = ITEMS.register("breaker_control",
            () -> new PanelControls.ControlItem(PanelControls.Kind.BREAKER, new Item.Properties()));
    public static final DeferredItem<PanelControls.ControlItem> PUSH_BUTTON_ITEM = ITEMS.register("push_button",
            () -> new PanelControls.ControlItem(PanelControls.Kind.BUTTON, new Item.Properties()));
    public static final DeferredBlock<PanelRelay.RelayBlock> PANEL_RELAY = BLOCKS.registerBlock("panel_relay",
            PanelRelay.RelayBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f, 6.0f)
                    .requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> PANEL_RELAY_ITEM = ITEMS.registerSimpleBlockItem("panel_relay", PANEL_RELAY);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PanelRelay.RelayBlockEntity>> PANEL_RELAY_BE =
            BLOCK_ENTITY_TYPES.register("panel_relay", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new PanelRelay.RelayBlockEntity(Criticality.PANEL_RELAY_BE.get(), pos, state),
                    PANEL_RELAY.get()).build(null));

    public static final DeferredBlock<IndustrialValve.ValveBlock> INDUSTRIAL_VALVE = BLOCKS.registerBlock("industrial_valve",
            IndustrialValve.ValveBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> INDUSTRIAL_VALVE_ITEM = ITEMS.registerSimpleBlockItem("industrial_valve", INDUSTRIAL_VALVE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<IndustrialValve.ValveBlockEntity>> INDUSTRIAL_VALVE_BE =
            BLOCK_ENTITY_TYPES.register("industrial_valve", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new IndustrialValve.ValveBlockEntity(Criticality.INDUSTRIAL_VALVE_BE.get(), pos, state),
                    INDUSTRIAL_VALVE.get()).build(null));
    public static final DeferredBlock<PressureTank.TankBlock> PRESSURE_TANK = BLOCKS.registerBlock("pressure_tank",
            PressureTank.TankBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> PRESSURE_TANK_ITEM = ITEMS.registerSimpleBlockItem("pressure_tank", PRESSURE_TANK);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressureTank.TankBlockEntity>> PRESSURE_TANK_BE =
            BLOCK_ENTITY_TYPES.register("pressure_tank", () -> BlockEntityType.Builder.of(PressureTank.TankBlockEntity::new, PRESSURE_TANK.get()).build(null));
    public static final DeferredBlock<PressureTank.ReliefBlock> RELIEF_VALVE = BLOCKS.registerBlock("relief_valve",
            PressureTank.ReliefBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 8.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> RELIEF_VALVE_ITEM = ITEMS.registerSimpleBlockItem("relief_valve", RELIEF_VALVE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressureTank.ReliefBlockEntity>> RELIEF_VALVE_BE =
            BLOCK_ENTITY_TYPES.register("relief_valve", () -> BlockEntityType.Builder.of(PressureTank.ReliefBlockEntity::new, RELIEF_VALVE.get()).build(null));
    public static final DeferredBlock<CheckValve.CheckBlock> CHECK_VALVE = BLOCKS.registerBlock("check_valve",
            CheckValve.CheckBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 8.0f).requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> CHECK_VALVE_ITEM = ITEMS.registerSimpleBlockItem("check_valve", CHECK_VALVE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CheckValve.CheckBlockEntity>> CHECK_VALVE_BE =
            BLOCK_ENTITY_TYPES.register("check_valve", () -> BlockEntityType.Builder.of(CheckValve.CheckBlockEntity::new, CHECK_VALVE.get()).build(null));
    public static final DeferredBlock<SteamDump.DumpBlock> STEAM_DUMP = BLOCKS.registerBlock("steam_dump_valve",
            SteamDump.DumpBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 8.0f).requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> STEAM_DUMP_ITEM = ITEMS.registerSimpleBlockItem("steam_dump_valve", STEAM_DUMP);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteamDump.DumpBlockEntity>> STEAM_DUMP_BE =
            BLOCK_ENTITY_TYPES.register("steam_dump_valve", () -> BlockEntityType.Builder.of(SteamDump.DumpBlockEntity::new, STEAM_DUMP.get()).build(null));
    public static final DeferredBlock<NitrogenGenerator.GeneratorBlock> NITROGEN_GENERATOR = BLOCKS.registerBlock("nitrogen_generator",
            NitrogenGenerator.GeneratorBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> NITROGEN_GENERATOR_ITEM = ITEMS.registerSimpleBlockItem("nitrogen_generator", NITROGEN_GENERATOR);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NitrogenGenerator.GeneratorBlockEntity>> NITROGEN_GENERATOR_BE =
            BLOCK_ENTITY_TYPES.register("nitrogen_generator", () -> BlockEntityType.Builder.of(
                    MotorSupply::nitrogen, NITROGEN_GENERATOR.get()).build(null));
    // ── Pressurised water reactor ────────────────────────────────────────────

    public static final DeferredBlock<Pressurizer.PressurizerBlock> PRESSURIZER = BLOCKS.registerBlock("pressurizer",
            Pressurizer.PressurizerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> PRESSURIZER_ITEM = ITEMS.registerSimpleBlockItem("pressurizer", PRESSURIZER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Pressurizer.PressurizerBlockEntity>> PRESSURIZER_BE =
            BLOCK_ENTITY_TYPES.register("pressurizer", () -> BlockEntityType.Builder.of(Pressurizer.PressurizerBlockEntity::new, PRESSURIZER.get()).build(null));
    public static final DeferredBlock<Pressurizer.HeaterBlock> PRESSURIZER_HEATER = BLOCKS.registerBlock("pressurizer_heater",
            Pressurizer.HeaterBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> PRESSURIZER_HEATER_ITEM = ITEMS.registerSimpleBlockItem("pressurizer_heater", PRESSURIZER_HEATER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Pressurizer.HeaterBlockEntity>> PRESSURIZER_HEATER_BE =
            BLOCK_ENTITY_TYPES.register("pressurizer_heater", () -> BlockEntityType.Builder.of(MotorSupply::heater, PRESSURIZER_HEATER.get()).build(null));
    public static final DeferredBlock<SteamGenerator.GeneratorBlock> STEAM_GENERATOR = BLOCKS.registerBlock("steam_generator",
            SteamGenerator.GeneratorBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> STEAM_GENERATOR_ITEM = ITEMS.registerSimpleBlockItem("steam_generator", STEAM_GENERATOR);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteamGenerator.GeneratorBlockEntity>> STEAM_GENERATOR_BE =
            BLOCK_ENTITY_TYPES.register("steam_generator", () -> BlockEntityType.Builder.of(SteamGenerator.GeneratorBlockEntity::new, STEAM_GENERATOR.get()).build(null));

    public static final DeferredBlock<SteamVent.VentBlock> STEAM_VENT = BLOCKS.registerBlock("steam_vent",
            SteamVent.VentBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> STEAM_VENT_ITEM = ITEMS.registerSimpleBlockItem("steam_vent", STEAM_VENT);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteamVent.VentBlockEntity>> STEAM_VENT_BE =
            BLOCK_ENTITY_TYPES.register("steam_vent", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SteamVent.VentBlockEntity(Criticality.STEAM_VENT_BE.get(), pos, state),
                    STEAM_VENT.get()).build(null));

    private static BlockBehaviour.Properties gaugeProperties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f).noOcclusion().noLootTable()
                .sound(net.minecraft.world.level.block.SoundType.COPPER);
    }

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
                    .strength(30f, 1200f).requiresCorrectToolForDrops().lightLevel(s -> 5 - s.getValue(SolidCoriumBlock.AGE) / 2));
    public static final DeferredItem<BlockItem> SOLID_CORIUM_ITEM = ITEMS.registerSimpleBlockItem("solid_corium", SOLID_CORIUM);

    /** Leaves killed by contaminated ground. */
    public static final DeferredBlock<DeadLeavesBlock> DEAD_LEAVES = BLOCKS.registerBlock("dead_leaves", DeadLeavesBlock::new,
            BlockBehaviour.Properties.ofFullCopy(net.minecraft.world.level.block.Blocks.OAK_LEAVES).mapColor(MapColor.TERRACOTTA_BROWN));
    public static final DeferredItem<BlockItem> DEAD_LEAVES_ITEM = ITEMS.registerSimpleBlockItem("dead_leaves", DEAD_LEAVES);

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
    public static final DeferredBlock<RodDriveLine> ROD_DRIVE_LINE = BLOCKS.registerBlock("rod_drive_line",
            p -> new RodDriveLine(p, false), BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f)
                    .noOcclusion().noLootTable().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredBlock<RodDriveLine> ROD_GRIPPER = BLOCKS.registerBlock("rod_gripper",
            p -> new RodDriveLine(p, true), BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f)
                    .noOcclusion().noLootTable().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ControlRodDriveBlockEntity>> CONTROL_ROD_DRIVE_BE =
            BLOCK_ENTITY_TYPES.register("control_rod_drive", () -> BlockEntityType.Builder.of(
                    MotorSupply::rodDrive,
                    CONTROL_ROD_DRIVE.get()).build(null));

    public static final DeferredBlock<RodLeverBlock> ROD_LEVER = BLOCKS.registerBlock("rod_lever",
            RodLeverBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.0f).noCollission().noOcclusion());
    public static final DeferredItem<BlockItem> ROD_LEVER_ITEM = ITEMS.register("rod_lever",
            () -> new FacePanel.PanelItem(ROD_LEVER.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RodLeverBlockEntity>> ROD_LEVER_BE =
            BLOCK_ENTITY_TYPES.register("rod_lever", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new RodLeverBlockEntity(Criticality.ROD_LEVER_BE.get(), pos, state),
                    ROD_LEVER.get()).build(null));

    public static final DeferredRegister<net.minecraft.advancements.CriterionTrigger<?>> TRIGGERS = DeferredRegister.create(Registries.TRIGGER_TYPE, MODID);
    public static final DeferredHolder<net.minecraft.advancements.CriterionTrigger<?>, Milestones.Trigger> MILESTONE = TRIGGERS.register("milestone", Milestones.Trigger::new);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<ReactorMenu>> REACTOR_MENU =
            MENUS.register("reactor", () -> IMenuTypeExtension.create(
                    (id, inventory, data) -> new ReactorMenu(id, data.readBlockPos(),
                            data.readableBytes() > 0 ? data.readVarInt() : -1)));
    public static final DeferredHolder<MenuType<?>, MenuType<ReactorMenu>> REACTOR_COMPUTER_MENU =
            MENUS.register("reactor_computer", () -> IMenuTypeExtension.create(
                    (id, inventory, data) -> new ReactorMenu(Criticality.REACTOR_COMPUTER_MENU.get(), id, data.readBlockPos())));
    public static final DeferredHolder<MenuType<?>, MenuType<ReactorAlarm.AlarmMenu>> ALARM_MENU =
            MENUS.register("reactor_alarm", () -> IMenuTypeExtension.create(
                    (id, inventory, data) -> new ReactorAlarm.AlarmMenu(id, inventory, data.readBlockPos())));
    public static final DeferredHolder<MenuType<?>, MenuType<BlackBox.Menu>> BLACK_BOX_MENU =
            MENUS.register("black_box", () -> IMenuTypeExtension.create(
                    (id, inventory, data) -> new BlackBox.Menu(id, inventory, data.readNbt())));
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
                    (pos, state) -> new ReactorControllerBlockEntity(Criticality.REACTOR_CONTROLLER_BE.get(), pos, state),
                    REACTOR_CONTROLLER.get()).build(null));

    public static final DeferredBlock<ReactorPortBlock> REACTOR_PORT = BLOCKS.registerBlock("reactor_port",
            p -> new ReactorPortBlock(p, false), BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> REACTOR_PORT_ITEM = ITEMS.registerSimpleBlockItem("reactor_port", REACTOR_PORT);
    public static final DeferredBlock<ReactorPortBlock> HIGH_FLOW_REACTOR_PORT = BLOCKS.registerBlock("high_flow_reactor_port",
            p -> new ReactorPortBlock(p, true), BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> HIGH_FLOW_REACTOR_PORT_ITEM =
            ITEMS.registerSimpleBlockItem("high_flow_reactor_port", HIGH_FLOW_REACTOR_PORT);
    public static final DeferredBlock<IndustrialPipeBlock> INDUSTRIAL_PIPE = BLOCKS.registerBlock("industrial_pipe",
            IndustrialPipeBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> INDUSTRIAL_PIPE_ITEM = ITEMS.registerSimpleBlockItem("industrial_pipe", INDUSTRIAL_PIPE);
    public static final DeferredBlock<PipeJoinerBlock> PIPE_JOINER = BLOCKS.registerBlock("industrial_pipe_joiner",
            PipeJoinerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> PIPE_JOINER_ITEM = ITEMS.registerSimpleBlockItem("industrial_pipe_joiner", PIPE_JOINER);
    public static final DeferredItem<PaintRollerItem> PAINT_ROLLER = ITEMS.registerItem("paint_roller",
            PaintRollerItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredBlock<CoolingTower.SprayerBlock> COOLING_TOWER_SPRAYER = BLOCKS.registerBlock(
            "cooling_tower_sprayer", CoolingTower.SprayerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> COOLING_TOWER_SPRAYER_ITEM =
            ITEMS.registerSimpleBlockItem("cooling_tower_sprayer", COOLING_TOWER_SPRAYER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CoolingTower.SprayerBlockEntity>> COOLING_TOWER_SPRAYER_BE =
            BLOCK_ENTITY_TYPES.register("cooling_tower_sprayer", () -> BlockEntityType.Builder.of(
                    CoolingTower.SprayerBlockEntity::new, COOLING_TOWER_SPRAYER.get()).build(null));
    public static final DeferredBlock<CoolingTower.Fill> COOLING_TOWER_FILL = BLOCKS.registerBlock(
            "cooling_tower_fill", CoolingTower.Fill::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY)
                    .strength(1.5f).sound(net.minecraft.world.level.block.SoundType.SCAFFOLDING).noOcclusion());
    public static final DeferredItem<BlockItem> COOLING_TOWER_FILL_ITEM =
            ITEMS.registerSimpleBlockItem("cooling_tower_fill", COOLING_TOWER_FILL);
    public static final DeferredBlock<CoolingTower.BasinBlock> COOLING_TOWER_BASIN = BLOCKS.registerBlock(
            "cooling_tower_basin", CoolingTower.BasinBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> COOLING_TOWER_BASIN_ITEM =
            ITEMS.registerSimpleBlockItem("cooling_tower_basin", COOLING_TOWER_BASIN);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CoolingTower.BasinBlockEntity>> COOLING_TOWER_BASIN_BE =
            BLOCK_ENTITY_TYPES.register("cooling_tower_basin", () -> BlockEntityType.Builder.of(
                    CoolingTower.BasinBlockEntity::new, COOLING_TOWER_BASIN.get()).build(null));
    public static final DeferredBlock<IndustrialPumpBlock> INDUSTRIAL_PUMP = BLOCKS.registerBlock("industrial_pump",
            IndustrialPumpBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> INDUSTRIAL_PUMP_ITEM = ITEMS.registerSimpleBlockItem("industrial_pump", INDUSTRIAL_PUMP);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<IndustrialPumpBlockEntity>> INDUSTRIAL_PUMP_BE =
            BLOCK_ENTITY_TYPES.register("industrial_pump", () -> BlockEntityType.Builder.of(
                    MotorSupply::pump,
                    INDUSTRIAL_PUMP.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorPortBlockEntity>> REACTOR_PORT_BE =
            BLOCK_ENTITY_TYPES.register("reactor_port", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorPortBlockEntity(Criticality.REACTOR_PORT_BE.get(), pos, state),
                    REACTOR_PORT.get(), HIGH_FLOW_REACTOR_PORT.get()).build(null));

    public static final DeferredItem<SignalNetwork.CableItem> SIGNAL_CABLE = ITEMS.registerItem("signal_cable",
            SignalNetwork.CableItem::new, new Item.Properties());
    public static final DeferredBlock<ControlRoom.ScramButtonBlock> SCRAM_BUTTON = BLOCKS.registerBlock("scram_button",
            ControlRoom.ScramButtonBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED)
                    .strength(2.0f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> SCRAM_BUTTON_ITEM = ITEMS.register("scram_button",
            () -> new ControlRoom.ScramItem(SCRAM_BUTTON.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ControlRoom.LinkedBlockEntity>> SCRAM_BUTTON_BE =
            BLOCK_ENTITY_TYPES.register("scram_button", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ControlRoom.LinkedBlockEntity(Criticality.SCRAM_BUTTON_BE.get(), pos, state),
                    SCRAM_BUTTON.get()).build(null));
    public static final DeferredBlock<TripBreaker.TripBreakerBlock> TRIP_BREAKER = BLOCKS.registerBlock("trip_breaker",
            TripBreaker.TripBreakerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).noOcclusion().requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> TRIP_BREAKER_ITEM = ITEMS.registerSimpleBlockItem("trip_breaker", TRIP_BREAKER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TripBreaker.TripBreakerBlockEntity>> TRIP_BREAKER_BE =
            BLOCK_ENTITY_TYPES.register("trip_breaker", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new TripBreaker.TripBreakerBlockEntity(Criticality.TRIP_BREAKER_BE.get(), pos, state),
                    TRIP_BREAKER.get()).build(null));
    public static final DeferredBlock<SourceRange.MonitorBlock> SOURCE_RANGE = BLOCKS.registerBlock("source_range_monitor",
            SourceRange.MonitorBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> SOURCE_RANGE_ITEM = ITEMS.register("source_range_monitor",
            () -> new FacePanel.PanelItem(SOURCE_RANGE.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SourceRange.MonitorBlockEntity>> SOURCE_RANGE_BE =
            BLOCK_ENTITY_TYPES.register("source_range_monitor", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SourceRange.MonitorBlockEntity(Criticality.SOURCE_RANGE_BE.get(), pos, state),
                    SOURCE_RANGE.get()).build(null));
    public static final DeferredBlock<ControlRoom.SwitchPanelBlock> SWITCH_PANEL = BLOCKS.registerBlock("switch_panel",
            ControlRoom.SwitchPanelBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> SWITCH_PANEL_ITEM = ITEMS.register("switch_panel",
            () -> new FacePanel.PanelItem(SWITCH_PANEL.get(), new Item.Properties()));
    public static final DeferredBlock<Annunciator.PanelBlock> ANNUNCIATOR_PANEL = BLOCKS.registerBlock("annunciator_panel",
            Annunciator.PanelBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().lightLevel(s -> 4).sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> ANNUNCIATOR_PANEL_ITEM = ITEMS.registerSimpleBlockItem("annunciator_panel", ANNUNCIATOR_PANEL);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Annunciator.PanelBlockEntity>> ANNUNCIATOR_BE =
            BLOCK_ENTITY_TYPES.register("annunciator_panel", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new Annunciator.PanelBlockEntity(Criticality.ANNUNCIATOR_BE.get(), pos, state),
                    ANNUNCIATOR_PANEL.get()).build(null));
    public static final DeferredBlock<CustomAnnunciator.PanelBlock> CUSTOM_ANNUNCIATOR = BLOCKS.registerBlock("custom_annunciator",
            CustomAnnunciator.PanelBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().lightLevel(s -> 4).sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> CUSTOM_ANNUNCIATOR_ITEM = ITEMS.registerSimpleBlockItem("custom_annunciator", CUSTOM_ANNUNCIATOR);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CustomAnnunciator.PanelBlockEntity>> CUSTOM_ANNUNCIATOR_BE =
            BLOCK_ENTITY_TYPES.register("custom_annunciator", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new CustomAnnunciator.PanelBlockEntity(Criticality.CUSTOM_ANNUNCIATOR_BE.get(), pos, state),
                    CUSTOM_ANNUNCIATOR.get()).build(null));
    public static final DeferredBlock<Annunciator.ControlsBlock> ANNUNCIATOR_CONTROLS = BLOCKS.registerBlock("annunciator_controls",
            Annunciator.ControlsBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> ANNUNCIATOR_CONTROLS_ITEM = ITEMS.register("annunciator_controls",
            () -> new FacePanel.PanelItem(ANNUNCIATOR_CONTROLS.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Annunciator.ControlsBlockEntity>> ANNUNCIATOR_CONTROLS_BE =
            BLOCK_ENTITY_TYPES.register("annunciator_controls", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new Annunciator.ControlsBlockEntity(Criticality.ANNUNCIATOR_CONTROLS_BE.get(), pos, state),
                    ANNUNCIATOR_CONTROLS.get()).build(null));
    public static final DeferredBlock<RodSelect.PanelBlock> ROD_SELECT_PANEL = BLOCKS.registerBlock("rod_select_panel",
            RodSelect.PanelBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().dynamicShape().lightLevel(s -> 3).sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> ROD_SELECT_PANEL_ITEM = ITEMS.register("rod_select_panel",
            () -> new FacePanel.PanelItem(ROD_SELECT_PANEL.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RodSelect.PanelBlockEntity>> ROD_SELECT_PANEL_BE =
            BLOCK_ENTITY_TYPES.register("rod_select_panel", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new RodSelect.PanelBlockEntity(Criticality.ROD_SELECT_PANEL_BE.get(), pos, state),
                    ROD_SELECT_PANEL.get()).build(null));
    public static final DeferredBlock<RodSelect.MotionBlock> ROD_MOTION_CONTROLS = BLOCKS.registerBlock("rod_motion_controls",
            RodSelect.MotionBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().dynamicShape().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> ROD_MOTION_CONTROLS_ITEM = ITEMS.register("rod_motion_controls",
            () -> new FacePanel.PanelItem(ROD_MOTION_CONTROLS.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RodSelect.MotionBlockEntity>> ROD_MOTION_CONTROLS_BE =
            BLOCK_ENTITY_TYPES.register("rod_motion_controls", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new RodSelect.MotionBlockEntity(Criticality.ROD_MOTION_CONTROLS_BE.get(), pos, state),
                    ROD_MOTION_CONTROLS.get()).build(null));
    public static final DeferredBlock<ControlRoom.ModePanelBlock> MODE_PANEL = BLOCKS.registerBlock("mode_panel",
            ControlRoom.ModePanelBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> MODE_PANEL_ITEM = ITEMS.register("mode_panel",
            () -> new FacePanel.PanelItem(MODE_PANEL.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ControlRoom.LinkedBlockEntity>> SWITCH_PANEL_BE =
            BLOCK_ENTITY_TYPES.register("switch_panel", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ControlRoom.LinkedBlockEntity(Criticality.SWITCH_PANEL_BE.get(), pos, state),
                    SWITCH_PANEL.get(), MODE_PANEL.get()).build(null));
    public static final DeferredBlock<ControlRoom.TerminalBlock> COMPUTER_TERMINAL = BLOCKS.registerBlock("computer_terminal",
            ControlRoom.TerminalBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().lightLevel(s -> s.getValue(ControlRoom.OPEN) ? 5 : 0)
                    .sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> COMPUTER_TERMINAL_ITEM = ITEMS.registerSimpleBlockItem("computer_terminal", COMPUTER_TERMINAL);
    public static final DeferredBlock<Plotter.PlotterBlock> PLOTTER = BLOCKS.registerBlock("plotter",
            Plotter.PlotterBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.5f, 6.0f).requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> PLOTTER_ITEM = ITEMS.registerSimpleBlockItem("plotter", PLOTTER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Plotter.PlotterBlockEntity>> PLOTTER_BE =
            BLOCK_ENTITY_TYPES.register("plotter", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new Plotter.PlotterBlockEntity(Criticality.PLOTTER_BE.get(), pos, state),
                    PLOTTER.get()).build(null));
    public static final DeferredBlock<Recorder.PanelBlock> CHART_RECORDER = BLOCKS.registerBlock("chart_recorder",
            Recorder.PanelBlock::chart, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> CHART_RECORDER_ITEM = ITEMS.registerSimpleBlockItem("chart_recorder", CHART_RECORDER);
    public static final DeferredBlock<Recorder.PanelBlock> DRUM_GAUGE = BLOCKS.registerBlock("drum_gauge",
            Recorder.PanelBlock::drums, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> DRUM_GAUGE_ITEM = ITEMS.registerSimpleBlockItem("drum_gauge", DRUM_GAUGE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Recorder.PanelBlockEntity>> RECORDER_BE =
            BLOCK_ENTITY_TYPES.register("recorder", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new Recorder.PanelBlockEntity(Criticality.RECORDER_BE.get(), pos, state),
                    CHART_RECORDER.get(), DRUM_GAUGE.get()).build(null));
    public static final DeferredBlock<LogRecorder.PanelBlock> LOG_RECORDER = BLOCKS.registerBlock("log_recorder",
            LogRecorder.PanelBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> LOG_RECORDER_ITEM = ITEMS.registerSimpleBlockItem("log_recorder", LOG_RECORDER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LogRecorder.PanelBlockEntity>> LOG_RECORDER_BE =
            BLOCK_ENTITY_TYPES.register("log_recorder", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new LogRecorder.PanelBlockEntity(Criticality.LOG_RECORDER_BE.get(), pos, state),
                    LOG_RECORDER.get()).build(null));
    public static final DeferredItem<LogRecorder.PrintoutItem> LOG_PRINTOUT = ITEMS.register("log_printout",
            () -> new LogRecorder.PrintoutItem(new Item.Properties().stacksTo(1).fireResistant()));
    public static final DeferredBlock<LevelTransmitter.TransmitterBlock> LEVEL_TRANSMITTER = BLOCKS.registerBlock("level_transmitter",
            LevelTransmitter.TransmitterBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE)
                    .strength(1.5f, 6.0f).noOcclusion().sound(net.minecraft.world.level.block.SoundType.COPPER)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY));
    public static final DeferredItem<BlockItem> LEVEL_TRANSMITTER_ITEM = ITEMS.registerSimpleBlockItem("level_transmitter", LEVEL_TRANSMITTER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LevelTransmitter.TransmitterBlockEntity>> LEVEL_TRANSMITTER_BE =
            BLOCK_ENTITY_TYPES.register("level_transmitter", () -> BlockEntityType.Builder.of(LevelTransmitter.TransmitterBlockEntity::new,
                    LEVEL_TRANSMITTER.get()).build(null));
    public static final DeferredBlock<SignalNetwork.DataPortBlock> REACTOR_DATA_PORT = BLOCKS.registerBlock("reactor_data_port",
            SignalNetwork.DataPortBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops().lightLevel(s -> 3));
    public static final DeferredItem<BlockItem> REACTOR_DATA_PORT_ITEM = ITEMS.registerSimpleBlockItem("reactor_data_port", REACTOR_DATA_PORT);
    public static final DeferredBlock<SignalNetwork.HubBlock> CABLE_HUB = BLOCKS.registerBlock("cable_hub",
            SignalNetwork.HubBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY)
                    .strength(2.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.COPPER));
    public static final DeferredItem<BlockItem> CABLE_HUB_ITEM = ITEMS.registerSimpleBlockItem("cable_hub", CABLE_HUB);
    public static final DeferredBlock<Radio.BaseBlock> RADIO_BASE = BLOCKS.registerBlock("radio_base",
            Radio.BaseBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> RADIO_BASE_ITEM = ITEMS.registerSimpleBlockItem("radio_base", RADIO_BASE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Radio.BaseBlockEntity>> RADIO_BASE_BE =
            BLOCK_ENTITY_TYPES.register("radio_base", () -> BlockEntityType.Builder.of(
                    MotorSupply::radio,
                    RADIO_BASE.get()).build(null));
    public static final DeferredBlock<Radio.MastBlock> RADIO_MAST = BLOCKS.registerBlock("radio_mast",
            Radio.MastBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> RADIO_MAST_ITEM = ITEMS.registerSimpleBlockItem("radio_mast", RADIO_MAST);
    public static final DeferredBlock<Radio.AntennaBlock> RADIO_ANTENNA = BLOCKS.registerBlock("radio_antenna",
            Radio.AntennaBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion().lightLevel(s -> 7)
                    .sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> RADIO_ANTENNA_ITEM = ITEMS.registerSimpleBlockItem("radio_antenna", RADIO_ANTENNA);
    public static final DeferredItem<Radio.DetectorItem> RADIO_DETECTOR = ITEMS.registerItem("radio_detector",
            Radio.DetectorItem::new, new Item.Properties());
    public static final DeferredBlock<PlantAnchor.AnchorBlock> PLANT_ANCHOR = BLOCKS.registerBlock("plant_anchor",
            PlantAnchor.AnchorBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> PLANT_ANCHOR_ITEM = ITEMS.registerSimpleBlockItem("plant_anchor", PLANT_ANCHOR);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PlantAnchor.AnchorBlockEntity>> PLANT_ANCHOR_BE =
            BLOCK_ENTITY_TYPES.register("plant_anchor", () -> BlockEntityType.Builder.of(
                    MotorSupply::anchor,
                    PLANT_ANCHOR.get()).build(null));

    // The big pumps: a motor of Pump Motor Casing round a Pump Motor Drive, on a Pump Casing or a Reactor Internal Pump
    public static final DeferredBlock<Block> PUMP_CASING = BLOCKS.registerBlock("pump_casing",
            Block::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> PUMP_CASING_ITEM = ITEMS.registerSimpleBlockItem("pump_casing", PUMP_CASING);
    public static final DeferredBlock<LargePump.NozzleBlock> PUMP_NOZZLE = BLOCKS.registerBlock("pump_nozzle",
            LargePump.NozzleBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> PUMP_NOZZLE_ITEM = ITEMS.registerSimpleBlockItem("pump_nozzle", PUMP_NOZZLE);
    public static final DeferredBlock<LargePump.MotorCasingBlock> PUMP_MOTOR_CASING = BLOCKS.registerBlock("pump_motor_casing",
            LargePump.MotorCasingBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> PUMP_MOTOR_CASING_ITEM = ITEMS.registerSimpleBlockItem("pump_motor_casing", PUMP_MOTOR_CASING);
    public static final DeferredBlock<LargePump.DriveBlock> PUMP_MOTOR_DRIVE = BLOCKS.registerBlock("pump_motor_drive",
            LargePump.DriveBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> PUMP_MOTOR_DRIVE_ITEM = ITEMS.registerSimpleBlockItem("pump_motor_drive", PUMP_MOTOR_DRIVE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LargePump.DriveBlockEntity>> PUMP_MOTOR_DRIVE_BE =
            BLOCK_ENTITY_TYPES.register("pump_motor_drive", () -> BlockEntityType.Builder.of(
                    MotorSupply::drive,
                    PUMP_MOTOR_DRIVE.get()).build(null));
    public static final DeferredBlock<LargePump.HousingBlock> REACTOR_INTERNAL_PUMP = BLOCKS.registerBlock("reactor_internal_pump",
            LargePump.HousingBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 8.0f).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<BlockItem> REACTOR_INTERNAL_PUMP_ITEM = ITEMS.registerSimpleBlockItem("reactor_internal_pump", REACTOR_INTERNAL_PUMP);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LargePump.HousingBlockEntity>> REACTOR_INTERNAL_PUMP_BE =
            BLOCK_ENTITY_TYPES.register("reactor_internal_pump", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new LargePump.HousingBlockEntity(Criticality.REACTOR_INTERNAL_PUMP_BE.get(), pos, state),
                    REACTOR_INTERNAL_PUMP.get()).build(null));

    public static final DeferredBlock<ReactorComputerBlock> REACTOR_COMPUTER = BLOCKS.registerBlock("reactor_computer",
            ReactorComputerBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0f, 6.0f).requiresCorrectToolForDrops().lightLevel(s -> 4));
    public static final DeferredItem<BlockItem> REACTOR_COMPUTER_ITEM = ITEMS.registerSimpleBlockItem("reactor_computer", REACTOR_COMPUTER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReactorComputerBlockEntity>> REACTOR_COMPUTER_BE =
            BLOCK_ENTITY_TYPES.register("reactor_computer", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new ReactorComputerBlockEntity(Criticality.REACTOR_COMPUTER_BE.get(), pos, state),
                    REACTOR_COMPUTER.get()).build(null));

    // ── Steam particle ────────────────────────────────────────────────────────

    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> STEAM_PARTICLE =
            PARTICLE_TYPES.register("steam", () -> new SimpleParticleType(false));
    /** Steam thrown out of a reactor vessel bursting, and spurting from its seams before (BlastSteamParticle). */
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> BLAST_STEAM_PARTICLE =
            PARTICLE_TYPES.register("blast_steam", () -> new SimpleParticleType(true));
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> STEAM_JET_PARTICLE =
            PARTICLE_TYPES.register("steam_jet", () -> new SimpleParticleType(true));
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> STEAM_PLUME_PARTICLE =
            PARTICLE_TYPES.register("steam_plume", () -> new SimpleParticleType(true));
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> WRECK_SMOKE_PARTICLE =
            PARTICLE_TYPES.register("wreck_smoke", () -> new SimpleParticleType(true));
    /** The vapour plume over a working cooling tower, seen from far off. */
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> TOWER_PLUME_PARTICLE =
            PARTICLE_TYPES.register("tower_plume", () -> new SimpleParticleType(true));

    public static final DeferredBlock<BoronControlRod> BORON_CONTROL_ROD = BLOCKS.registerBlock("boron_control_rod",
            BoronControlRod::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(2.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion());
    public static final DeferredItem<BlockItem> BORON_CONTROL_ROD_ITEM = ITEMS.registerSimpleBlockItem("boron_control_rod", BORON_CONTROL_ROD);

    public static final DeferredBlock<UraniumFuelRod> URANIUM_FUEL_ROD = BLOCKS.registerBlock("uranium_fuel_rod",
            UraniumFuelRod::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GREEN).strength(1.5f, 6.0f).requiresCorrectToolForDrops().noOcclusion()
                    .lightLevel(UraniumFuelRod::lightLevel));
    public static final DeferredItem<FuelRodItem> URANIUM_FUEL_ROD_ITEM = ITEMS.register("uranium_fuel_rod",
            () -> new FuelRodItem(URANIUM_FUEL_ROD.get(), new Item.Properties(), false));
    /** The same block past its rated life: an item of its own, so recipes and racks can tell it apart. */
    public static final DeferredItem<FuelRodItem> SPENT_FUEL_ROD = ITEMS.register("spent_fuel_rod",
            () -> new FuelRodItem(URANIUM_FUEL_ROD.get(), new Item.Properties(), true));
    public static final DeferredItem<FuelRodItem> MOX_FUEL_ROD_ITEM = ITEMS.register("mox_fuel_rod",
            () -> new FuelRodItem(URANIUM_FUEL_ROD.get(), new Item.Properties(), false, true));
    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_MOX_ROD = incomplete("incomplete_mox_fuel_rod");
    public static final DeferredItem<Item> COOLED_SPENT_FUEL = ITEMS.registerSimpleItem("cooled_spent_fuel", new Item.Properties());
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FuelRodBlockEntity>> FUEL_ROD_BE =
            BLOCK_ENTITY_TYPES.register("uranium_fuel_rod", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new FuelRodBlockEntity(Criticality.FUEL_ROD_BE.get(), pos, state),
                    URANIUM_FUEL_ROD.get()).build(null));
    /** Boron carbide, the neutron absorber packed into control rods. */
    public static final DeferredItem<Item> BORON_CARBIDE = ITEMS.registerSimpleItem("boron_carbide", new Item.Properties());
    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_BORON_ROD = incomplete("incomplete_boron_control_rod");
    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_CONTROLLER = incomplete("incomplete_reactor_controller");
    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_COMPUTER = incomplete("incomplete_reactor_computer");
    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_ROD_SELECT = incomplete("incomplete_rod_select_panel");

    private static DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> incomplete(String name) {
        return ITEMS.register(name, () -> new com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem(new Item.Properties()));
    }

    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_FUEL_ROD =
            ITEMS.register("incomplete_uranium_fuel_rod",
                    () -> new com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem(new Item.Properties()));

    public static final DeferredBlock<FuelHandling.HatchBlock> REFUELLING_HATCH = BLOCKS.registerBlock("refuelling_hatch",
            FuelHandling.HatchBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(5.0f, 1200.0f)
                    .requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> REFUELLING_HATCH_ITEM = ITEMS.registerSimpleBlockItem("refuelling_hatch", REFUELLING_HATCH);
    public static final DeferredBlock<FuelHandling.MachineBlock> FUEL_HANDLING_MACHINE = BLOCKS.registerBlock("fuel_handling_machine",
            FuelHandling.MachineBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(4.0f, 8.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> FUEL_HANDLING_MACHINE_ITEM = ITEMS.registerSimpleBlockItem("fuel_handling_machine", FUEL_HANDLING_MACHINE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FuelHandling.MachineBlockEntity>> FUEL_MACHINE_BE =
            BLOCK_ENTITY_TYPES.register("fuel_handling_machine", () -> BlockEntityType.Builder.of(
                    MotorSupply::fuelMachine,
                    FUEL_HANDLING_MACHINE.get()).build(null));

    public static final DeferredBlock<FuelTransfer.TubeBlock> FUEL_TRANSFER_TUBE = BLOCKS.registerBlock("fuel_transfer_tube",
            FuelTransfer.TubeBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5.0f, 12.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> FUEL_TRANSFER_TUBE_ITEM = ITEMS.registerSimpleBlockItem("fuel_transfer_tube", FUEL_TRANSFER_TUBE);
    public static final DeferredBlock<FuelTransfer.PortBlock> FUEL_TRANSFER_PORT = BLOCKS.registerBlock("fuel_transfer_port",
            FuelTransfer.PortBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(5.0f, 12.0f)
                    .requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> FUEL_TRANSFER_PORT_ITEM = ITEMS.registerSimpleBlockItem("fuel_transfer_port", FUEL_TRANSFER_PORT);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FuelTransfer.PortBlockEntity>> TRANSFER_PORT_BE =
            BLOCK_ENTITY_TYPES.register("fuel_transfer_port", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new FuelTransfer.PortBlockEntity(Criticality.TRANSFER_PORT_BE.get(), pos, state),
                    FUEL_TRANSFER_PORT.get()).build(null));

    // ── Lead ─────────────────────────────────────────────────────────────────

    public static final DeferredBlock<Block> LEAD_ORE = BLOCKS.registerBlock("lead_ore", Block::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(3.0f, 3.0f).requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> LEAD_ORE_ITEM = ITEMS.registerSimpleBlockItem("lead_ore", LEAD_ORE);
    public static final DeferredBlock<Block> DEEPSLATE_LEAD_ORE = BLOCKS.registerBlock("deepslate_lead_ore", Block::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.DEEPSLATE).strength(4.5f, 3.0f).requiresCorrectToolForDrops()
                    .sound(net.minecraft.world.level.block.SoundType.DEEPSLATE));
    public static final DeferredItem<BlockItem> DEEPSLATE_LEAD_ORE_ITEM = ITEMS.registerSimpleBlockItem("deepslate_lead_ore", DEEPSLATE_LEAD_ORE);
    /** Lead is soft but dense: easy to mine, the best shield a block can be. */
    public static final DeferredBlock<Block> LEAD_BLOCK = BLOCKS.registerBlock("lead_block", Block::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(4.0f, 9.0f).requiresCorrectToolForDrops()
                    .sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> LEAD_BLOCK_ITEM = ITEMS.registerSimpleBlockItem("lead_block", LEAD_BLOCK);
    public static final DeferredItem<Item> RAW_LEAD = ITEMS.registerSimpleItem("raw_lead", new Item.Properties());
    public static final DeferredItem<Item> LEAD_INGOT = ITEMS.registerSimpleItem("lead_ingot", new Item.Properties());
    public static final DeferredItem<Item> LEAD_NUGGET = ITEMS.registerSimpleItem("lead_nugget", new Item.Properties());
    public static final DeferredItem<Item> LEAD_SHEET = ITEMS.registerSimpleItem("lead_sheet", new Item.Properties());
    /** The hazmat helmet's breathing filter. */
    public static final DeferredItem<Item> DUST_FILTER = ITEMS.registerSimpleItem("dust_filter", new Item.Properties());
    /** Potassium carbonate leached from burnt leaves. */
    public static final DeferredItem<Item> POTASH = ITEMS.registerSimpleItem("potash", new Item.Properties());
    /** Ash of dried kelp, rich in iodine. */
    public static final DeferredItem<Item> KELP_ASH = ITEMS.registerSimpleItem("kelp_ash", new Item.Properties());
    /** One lasts a Minecraft day. */
    public static final DeferredItem<MedicineItem> IODIDE_TABLETS = ITEMS.register("potassium_iodide",
            () -> new MedicineItem(IODINE_PROTECTION, 24000, new Item.Properties().stacksTo(16)));
    /** One lasts five minutes. */
    public static final DeferredItem<MedicineItem> PRUSSIAN_BLUE = ITEMS.register("prussian_blue",
            () -> new MedicineItem(CAESIUM_BINDING, 6000, new Item.Properties().stacksTo(16)));

    public static final DeferredBlock<DryCask.CaskBlock> DRY_CASK = BLOCKS.registerBlock("dry_cask",
            DryCask.CaskBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(8.0f, 1200.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.NETHERITE_BLOCK));
    public static final DeferredItem<DryCask.CaskItem> DRY_CASK_ITEM = ITEMS.register("dry_cask",
            () -> new DryCask.CaskItem(DRY_CASK.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DryCask.CaskBlockEntity>> DRY_CASK_BE =
            BLOCK_ENTITY_TYPES.register("dry_cask", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new DryCask.CaskBlockEntity(Criticality.DRY_CASK_BE.get(), pos, state),
                    DRY_CASK.get()).build(null));

    /** Parts the crane and the Fuel Handling Machine draw; never placed in the world. */
    public static final DeferredBlock<Block> CRANE_GIRDER = part("crane_girder");
    public static final DeferredBlock<Block> CRANE_TRUCK = part("crane_truck");
    public static final DeferredBlock<Block> CRANE_TROLLEY = part("crane_trolley");
    public static final DeferredBlock<Block> GRAPPLE = part("grapple");

    private static DeferredBlock<Block> part(String name) {
        return BLOCKS.registerBlock(name, Block::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                .strength(1.5f).noOcclusion().noLootTable().sound(net.minecraft.world.level.block.SoundType.METAL));
    }

    public static final DeferredBlock<PoolCrane.RailBlock> CRANE_RAIL = BLOCKS.registerBlock("crane_rail",
            PoolCrane.RailBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(4.0f, 8.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> CRANE_RAIL_ITEM = ITEMS.registerSimpleBlockItem("crane_rail", CRANE_RAIL);
    public static final DeferredBlock<PoolCrane.CraneBlock> POOL_CRANE = BLOCKS.registerBlock("pool_crane",
            PoolCrane.CraneBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(4.0f, 8.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> POOL_CRANE_ITEM = ITEMS.registerSimpleBlockItem("pool_crane", POOL_CRANE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PoolCrane.CraneBlockEntity>> POOL_CRANE_BE =
            BLOCK_ENTITY_TYPES.register("pool_crane", () -> BlockEntityType.Builder.of(
                    MotorSupply::crane,
                    POOL_CRANE.get()).build(null));

    public static final DeferredBlock<SpentFuelRack.RackBlock> SPENT_FUEL_RACK = BLOCKS.registerBlock("spent_fuel_rack",
            SpentFuelRack.RackBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(4.0f, 8.0f)
                    .requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> SPENT_FUEL_RACK_ITEM = ITEMS.registerSimpleBlockItem("spent_fuel_rack", SPENT_FUEL_RACK);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SpentFuelRack.RackBlockEntity>> SPENT_FUEL_RACK_BE =
            BLOCK_ENTITY_TYPES.register("spent_fuel_rack", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SpentFuelRack.RackBlockEntity(Criticality.SPENT_FUEL_RACK_BE.get(), pos, state),
                    SPENT_FUEL_RACK.get()).build(null));

    public static final DeferredBlock<UraniumOreBlock> URANIUM_ORE_BLOCK = BLOCKS.registerBlock("uranium_ore_block",
            UraniumOreBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(3.0f, 3.0f).requiresCorrectToolForDrops().randomTicks());
    public static final DeferredItem<BlockItem> URANIUM_ORE_BLOCK_ITEM = ITEMS.registerSimpleBlockItem("uranium_ore_block", URANIUM_ORE_BLOCK);
    public static final DeferredBlock<UraniumOreBlock> DEEPSLATE_URANIUM_ORE = BLOCKS.registerBlock("deepslate_uranium_ore",
            UraniumOreBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.DEEPSLATE)
                    .strength(4.5f, 3.0f).sound(net.minecraft.world.level.block.SoundType.DEEPSLATE).requiresCorrectToolForDrops().randomTicks());
    public static final DeferredItem<BlockItem> DEEPSLATE_URANIUM_ORE_ITEM = ITEMS.registerSimpleBlockItem("deepslate_uranium_ore", DEEPSLATE_URANIUM_ORE);

    public static final DeferredItem<Item> URANIUM_ORE = ITEMS.registerSimpleItem("uranium_ore", new Item.Properties());
    public static final DeferredItem<Item> CRUSHED_URANIUM = ITEMS.registerSimpleItem("crushed_raw_uranium", new Item.Properties());
    public static final DeferredItem<Item> YELLOWCAKE = ITEMS.registerSimpleItem("yellowcake", new Item.Properties());
    public static final DeferredItem<Item> DEPLETED_URANIUM = ITEMS.registerSimpleItem("depleted_uranium", new Item.Properties());
    public static final DeferredItem<Item> ENRICHED_URANIUM_NUGGET = ITEMS.registerSimpleItem("enriched_uranium_nugget", new Item.Properties());
    public static final DeferredItem<Item> ENRICHED_URANIUM = ITEMS.registerSimpleItem("enriched_uranium", new Item.Properties());

    // Reprocessing: spent fuel chopped, dissolved and split into uranium, plutonium and waste
    public static final DeferredItem<Item> SPENT_FUEL_PELLETS = ITEMS.registerSimpleItem("spent_fuel_pellets", new Item.Properties());
    public static final DeferredItem<Item> REPROCESSED_URANIUM = ITEMS.registerSimpleItem("reprocessed_uranium", new Item.Properties());
    public static final DeferredItem<Item> PLUTONIUM_DIOXIDE = ITEMS.registerSimpleItem("plutonium_dioxide", new Item.Properties());
    public static final DeferredItem<Item> HIGH_LEVEL_WASTE = ITEMS.registerSimpleItem("high_level_waste", new Item.Properties());
    public static final DeferredItem<Item> VITRIFIED_WASTE = ITEMS.registerSimpleItem("vitrified_waste", new Item.Properties().stacksTo(16));
    public static final DeferredItem<Item> MOX_FUEL = ITEMS.registerSimpleItem("mox_fuel", new Item.Properties());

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
    public static final DeferredBlock<TurbinePartBlock.Shaft> TURBINE_SHAFT = BLOCKS.registerBlock("turbine_shaft",
            TurbinePartBlock.Shaft::new, turbinePart().noOcclusion());
    public static final DeferredItem<BlockItem> TURBINE_SHAFT_ITEM = ITEMS.registerSimpleBlockItem("turbine_shaft", TURBINE_SHAFT);
    public static final DeferredBlock<TurbinePartBlock> TURBINE_ROTOR_BLADE = BLOCKS.registerBlock("turbine_rotor_blade",
            p -> new TurbinePartBlock(p, true, TurbinePartBlock.STEEL), turbinePart().noOcclusion());
    public static final DeferredBlock<TurbinePartBlock> MACHINED_ROTOR_BLADE = BLOCKS.registerBlock("machined_turbine_rotor_blade",
            p -> new TurbinePartBlock(p, true, TurbinePartBlock.MACHINED), turbinePart().noOcclusion());
    public static final DeferredItem<BlockItem> MACHINED_ROTOR_BLADE_ITEM =
            ITEMS.registerSimpleBlockItem("machined_turbine_rotor_blade", MACHINED_ROTOR_BLADE);
    public static final DeferredBlock<TurbinePartBlock> PRECISION_ROTOR_BLADE = BLOCKS.registerBlock("precision_turbine_rotor_blade",
            p -> new TurbinePartBlock(p, true, TurbinePartBlock.PRECISION), turbinePart().noOcclusion());
    public static final DeferredItem<BlockItem> PRECISION_ROTOR_BLADE_ITEM =
            ITEMS.registerSimpleBlockItem("precision_turbine_rotor_blade", PRECISION_ROTOR_BLADE);
    /** Half-made blades, between the steps of their sequenced assembly. */
    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_MACHINED_BLADE =
            ITEMS.register("incomplete_machined_turbine_rotor_blade",
                    () -> new com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem(new Item.Properties()));
    public static final DeferredItem<com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem> INCOMPLETE_PRECISION_BLADE =
            ITEMS.register("incomplete_precision_turbine_rotor_blade",
                    () -> new com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem(new Item.Properties()));
    /** A heat-resisting alloy for the precision blades, and the sheet pressed from it. */
    public static final DeferredItem<Item> TURBINE_ALLOY_INGOT = ITEMS.registerSimpleItem("turbine_alloy_ingot", new Item.Properties());
    public static final DeferredItem<Item> TURBINE_ALLOY_SHEET = ITEMS.registerSimpleItem("turbine_alloy_sheet", new Item.Properties());
    public static final DeferredItem<BlockItem> TURBINE_ROTOR_BLADE_ITEM =
            ITEMS.registerSimpleBlockItem("turbine_rotor_blade", TURBINE_ROTOR_BLADE);
    public static final DeferredBlock<TurbinePartBlock> TURBINE_STATOR_BLADE = BLOCKS.registerBlock("turbine_stator_blade",
            p -> new TurbinePartBlock(p, false, TurbinePartBlock.STEEL), turbinePart().noOcclusion());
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
                    (pos, state) -> new TurbinePortBlockEntity(Criticality.TURBINE_PORT_BE.get(), pos, state),
                    TURBINE_STEAM_INLET.get(), TURBINE_EXHAUST.get()).build(null));
    public static final DeferredBlock<TurbineBearingBlock> TURBINE_BEARING = BLOCKS.registerBlock("turbine_bearing",
            TurbineBearingBlock::new, turbinePart().noOcclusion());
    public static final DeferredItem<BlockItem> TURBINE_BEARING_ITEM = ITEMS.registerSimpleBlockItem("turbine_bearing", TURBINE_BEARING);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TurbineBearingBlockEntity>> TURBINE_BEARING_BE =
            BLOCK_ENTITY_TYPES.register("turbine_bearing", () -> BlockEntityType.Builder.of(
                    TurbineBearingBlockEntity::new, TURBINE_BEARING.get()).build(null));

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
    /** A fuel rod's burnup and decay heat, carried on the item. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<FuelRodBlockEntity.Fuel>> FUEL =
            DATA_COMPONENTS.register("fuel", () -> DataComponentType.<FuelRodBlockEntity.Fuel>builder()
                    .persistent(FuelRodBlockEntity.Fuel.CODEC).networkSynchronized(FuelRodBlockEntity.Fuel.STREAM_CODEC).build());
    /** Dose counted by a dosimeter, in mSv. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Float>> DOSE =
            DATA_COMPONENTS.register("dose", () -> DataComponentType.<Float>builder()
                    .persistent(Codec.FLOAT).networkSynchronized(ByteBufCodecs.FLOAT).build());

    /** Radioactive dust on a piece of armour. */
    static final DeferredHolder<DataComponentType<?>, DataComponentType<BodyDust.Dust>> DUST =
            DATA_COMPONENTS.register("dust", () -> DataComponentType.<BodyDust.Dust>builder()
                    .persistent(BodyDust.Dust.CODEC).networkSynchronized(BodyDust.Dust.STREAM_CODEC).build());

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, MODID);
    /** Dose a player's body has taken, in mSv. Not kept through death. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Float>> BODY_DOSE =
            ATTACHMENTS.register("body_dose", () -> AttachmentType.builder(() -> 0f).serialize(Codec.FLOAT).build());
    /** Radioactive iodine, caesium and dust inside a player's body. Not kept through death. */
    static final DeferredHolder<AttachmentType<?>, AttachmentType<InternalDose>> INTERNAL_DOSE =
            ATTACHMENTS.register("internal_dose", () -> AttachmentType.builder(() -> InternalDose.NONE).serialize(InternalDose.CODEC).build());

    /** Radioactive dust on a player's skin. Not kept through death. */
    static final DeferredHolder<AttachmentType<?>, AttachmentType<BodyDust.Skin>> SKIN_DUST =
            ATTACHMENTS.register("skin_dust", () -> AttachmentType.builder(() -> BodyDust.Skin.CLEAN).serialize(BodyDust.Skin.CODEC).build());

    /** Radioactive dust on a chunk's ground. */
    static final DeferredHolder<AttachmentType<?>, AttachmentType<Contamination>> CONTAMINATION =
            ATTACHMENTS.register("contamination", () -> AttachmentType.builder(() -> new Contamination()).serialize(Contamination.CODEC).build());

    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, MODID);
    public static final DeferredRegister<com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPointType> ARM_POINTS =
            DeferredRegister.create(com.simibubi.create.api.registry.CreateRegistries.ARM_INTERACTION_POINT_TYPE, MODID);
    public static final DeferredHolder<com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPointType, FuelHandling.ArmPoint> FUEL_MACHINE_ARM_POINT =
            ARM_POINTS.register("fuel_handling_machine", FuelHandling.ArmPoint::new);

    public static final DeferredRegister<com.simibubi.create.api.behaviour.display.DisplaySource> DISPLAY_SOURCES =
            DeferredRegister.create(com.simibubi.create.api.registry.CreateRegistries.DISPLAY_SOURCE, MODID);
    public static final DeferredHolder<com.simibubi.create.api.behaviour.display.DisplaySource, ReactorDisplaySource> REACTOR_DISPLAY_SOURCE =
            DISPLAY_SOURCES.register("reactor", ReactorDisplaySource::new);
    public static final DeferredHolder<SoundEvent, SoundEvent> GEIGER_CLICK =
            SOUNDS.register("geiger_click", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "geiger_click")));
    public static final List<DeferredHolder<SoundEvent, SoundEvent>> GEIGER_SOUNDS =
            IntStream.range(0, 4).mapToObj(i -> SOUNDS.register("geiger_" + i, () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "geiger_" + i)))).toList();

    /** Heard across a base: the explosion is meant to be. */
    public static final DeferredHolder<SoundEvent, SoundEvent> REACTOR_EXPLOSION_SOUND =
            SOUNDS.register("reactor_explosion", () -> SoundEvent.createFixedRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "reactor_explosion"), 256f));
    /** The blast from far away, and the seconds before it; both played at the listener (see ClientBlast). */
    public static final DeferredHolder<SoundEvent, SoundEvent> REACTOR_EXPLOSION_FAR_SOUND =
            SOUNDS.register("reactor_explosion_far", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "reactor_explosion_far")));
    public static final DeferredHolder<SoundEvent, SoundEvent> REACTOR_STEAM_BURST_SOUND =
            SOUNDS.register("reactor_steam_burst", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "reactor_steam_burst")));
    public static final DeferredHolder<SoundEvent, SoundEvent> REACTOR_PRELUDE_SOUND =
            SOUNDS.register("reactor_prelude", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "reactor_prelude")));
    public static final DeferredHolder<SoundEvent, SoundEvent> VALVE_MOTOR_SOUND = SOUNDS.register("valve_motor",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "valve_motor")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PUMP_MOTOR_SOUND = SOUNDS.register("pump_motor",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "pump_motor")));
    public static final DeferredHolder<SoundEvent, SoundEvent> GAS_CENTRIFUGE_SOUND = SOUNDS.register("gas_centrifuge",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "gas_centrifuge")));
    public static final DeferredHolder<SoundEvent, SoundEvent> TURBINE_ROAR_SOUND = SOUNDS.register("turbine_roar",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "turbine_roar")));
    public static final DeferredHolder<SoundEvent, SoundEvent> TURBINE_WHINE_SOUND = SOUNDS.register("turbine_whine",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "turbine_whine")));
    public static final DeferredHolder<SoundEvent, SoundEvent> TURBINE_KNOCK_SOUND = SOUNDS.register("turbine_knock",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "turbine_knock")));
    public static final DeferredHolder<SoundEvent, SoundEvent> VALVE_HANDWHEEL_SOUND = SOUNDS.register("valve_handwheel",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "valve_handwheel")));
    public static final DeferredHolder<SoundEvent, SoundEvent> STEAM_VENT_SOUND = SOUNDS.register("steam_vent",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "steam_vent")));
    public static final DeferredHolder<SoundEvent, SoundEvent> CONTROL_LEVER_SOUND = SOUNDS.register("control_lever",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "control_lever")));
    public static final DeferredHolder<SoundEvent, SoundEvent> CONTROL_SWITCH_SOUND = SOUNDS.register("control_switch",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "control_switch")));
    public static final DeferredHolder<SoundEvent, SoundEvent> CONTROL_KNOB_SOUND = SOUNDS.register("control_knob",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "control_knob")));
    public static final DeferredHolder<SoundEvent, SoundEvent> CONTROL_BUTTON_SOUND = SOUNDS.register("control_button",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "control_button")));
    public static final DeferredHolder<SoundEvent, SoundEvent> LOG_PRINT_SOUND = SOUNDS.register("log_print",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "log_print")));
    public static final DeferredHolder<SoundEvent, SoundEvent> SOURCE_RANGE_CLICK_SOUND = SOUNDS.register("source_range_click",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "source_range_click")));
    public static final DeferredHolder<SoundEvent, SoundEvent> TRIP_BREAKER_CHARGE_SOUND = SOUNDS.register("trip_breaker_charge",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "trip_breaker_charge")));
    public static final DeferredHolder<SoundEvent, SoundEvent> TRIP_BREAKER_CLOSE_SOUND = SOUNDS.register("trip_breaker_close",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "trip_breaker_close")));
    public static final DeferredHolder<SoundEvent, SoundEvent> TRIP_BREAKER_TRIP_SOUND = SOUNDS.register("trip_breaker_trip",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "trip_breaker_trip")));
    public static final DeferredHolder<SoundEvent, SoundEvent> REACTOR_RUPTURE_SOUND =
            SOUNDS.register("reactor_rupture", () -> SoundEvent.createFixedRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "reactor_rupture"), 160f));
    public static final DeferredHolder<SoundEvent, SoundEvent> LOCATOR_BEEP_SOUND =
            SOUNDS.register("locator_beep", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MODID, "locator_beep")));
    /** Tones of the annunciator windows: scram, breach, heat, pressure, water, pump, surge, chime and so on. New ones go last: saved panels keep their number. */
    public static final List<DeferredHolder<SoundEvent, SoundEvent>> ANNUNCIATOR_SOUNDS =
            java.util.stream.Stream.of("scram", "breach", "heat", "pressure", "water", "pump", "surge", "chime",
                    "turbine", "overspeed", "valve", "rod", "electric", "bypass", "level", "exhaust", "signal").map(n -> SOUNDS.register("annunciator_" + n,
                    () -> SoundEvent.createFixedRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "annunciator_" + n), 48f))).toList();
    /** In the order of ReactorAlarm.Tone. */
    public static final List<DeferredHolder<SoundEvent, SoundEvent>> ALARM_SOUNDS =
            java.util.stream.Stream.of("klaxon", "siren", "buzzer", "bell", "whoop").map(n -> SOUNDS.register("alarm_" + n,
                    () -> SoundEvent.createFixedRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, "alarm_" + n), 64f))).toList();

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
            .title(Component.translatable("itemGroup.criticality")) //The language key for the title of your CreativeModeTab
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> URANIUM_FUEL_ROD_ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(URANIUM_ORE_BLOCK_ITEM.get());
                output.accept(DEEPSLATE_URANIUM_ORE_ITEM.get());
                output.accept(LEAD_ORE_ITEM.get());
                output.accept(DEEPSLATE_LEAD_ORE_ITEM.get());
                output.accept(RAW_LEAD.get());
                output.accept(LEAD_INGOT.get());
                output.accept(LEAD_NUGGET.get());
                output.accept(LEAD_SHEET.get());
                output.accept(LEAD_BLOCK_ITEM.get());
                output.accept(URANIUM_ORE.get());
                output.accept(CRUSHED_URANIUM.get());
                output.accept(YELLOWCAKE.get());
                output.accept(BORON_CARBIDE.get());
                output.accept(Enrichment.FLUORITE.get());
                output.accept(Enrichment.GAS_CENTRIFUGE_ITEM.get());
                output.accept(ENRICHED_URANIUM.get());
                output.accept(Enrichment.ENRICHED_URANIUM_4.get());
                output.accept(Enrichment.ENRICHED_URANIUM_5.get());
                output.accept(DEPLETED_URANIUM.get());
                output.accept(URANIUM_FUEL_ROD_ITEM.get());
                output.accept(Enrichment.rod(4));
                output.accept(Enrichment.rod(5));
                output.accept(MOX_FUEL_ROD_ITEM.get());
                output.accept(COOLED_SPENT_FUEL.get());
                output.accept(SPENT_FUEL_PELLETS.get());
                output.accept(NITRIC_ACID_BUCKET.get());
                output.accept(DISSOLVED_FUEL_BUCKET.get());
                output.accept(REPROCESSED_URANIUM.get());
                output.accept(PLUTONIUM_DIOXIDE.get());
                output.accept(MOX_FUEL.get());
                output.accept(HIGH_LEVEL_WASTE.get());
                output.accept(VITRIFIED_WASTE.get());
                output.accept(SPENT_FUEL_RACK_ITEM.get());
                output.accept(REFUELLING_HATCH_ITEM.get());
                output.accept(FUEL_HANDLING_MACHINE_ITEM.get());
                output.accept(FUEL_TRANSFER_TUBE_ITEM.get());
                output.accept(FUEL_TRANSFER_PORT_ITEM.get());
                output.accept(POOL_CRANE_ITEM.get());
                output.accept(DRY_CASK_ITEM.get());
                output.accept(CRANE_RAIL_ITEM.get());
                output.accept(BORON_CONTROL_ROD_ITEM.get());
                output.accept(CONTROL_ROD_DRIVE_ITEM.get());
                output.accept(ROD_LEVER_ITEM.get());
                output.accept(REACTOR_CASING_ITEM.get());
                output.accept(REACTOR_GLASS_ITEM.get());
                output.accept(REACTOR_CONTROLLER_ITEM.get());
                output.accept(REACTOR_PORT_ITEM.get());
                output.accept(HIGH_FLOW_REACTOR_PORT_ITEM.get());
                output.accept(INDUSTRIAL_PIPE_ITEM.get());
                output.accept(PIPE_JOINER_ITEM.get());
                output.accept(PAINT_ROLLER.get());
                output.accept(INDUSTRIAL_PUMP_ITEM.get());
                output.accept(PUMP_CASING_ITEM.get());
                output.accept(PUMP_NOZZLE_ITEM.get());
                output.accept(PUMP_MOTOR_CASING_ITEM.get());
                output.accept(PUMP_MOTOR_DRIVE_ITEM.get());
                output.accept(INDUSTRIAL_VALVE_ITEM.get());
                output.accept(CHECK_VALVE_ITEM.get());
                output.accept(PRESSURIZER_ITEM.get());
                output.accept(PRESSURIZER_HEATER_ITEM.get());
                output.accept(STEAM_GENERATOR_ITEM.get());
                output.accept(PRESSURE_TANK_ITEM.get());
                output.accept(RELIEF_VALVE_ITEM.get());
                output.accept(NITROGEN_GENERATOR_ITEM.get());
                output.accept(STEAM_VENT_ITEM.get());
                output.accept(STEAM_DUMP_ITEM.get());
                output.accept(REACTOR_INTERNAL_PUMP_ITEM.get());
                output.accept(PLANT_ANCHOR_ITEM.get());
                output.accept(RADIO_BASE_ITEM.get());
                output.accept(RADIO_MAST_ITEM.get());
                output.accept(RADIO_ANTENNA_ITEM.get());
                output.accept(RADIO_DETECTOR.get());
                output.accept(SIGNAL_CABLE.get());
                output.accept(CABLE_HUB_ITEM.get());
                output.accept(LEVEL_TRANSMITTER_ITEM.get());
                output.accept(SCRAM_BUTTON_ITEM.get());
                output.accept(TRIP_BREAKER_ITEM.get());
                output.accept(SOURCE_RANGE_ITEM.get());
                output.accept(ANNUNCIATOR_PANEL_ITEM.get());
                output.accept(CUSTOM_ANNUNCIATOR_ITEM.get());
                output.accept(ANNUNCIATOR_CONTROLS_ITEM.get());
                output.accept(ROD_SELECT_PANEL_ITEM.get());
                output.accept(ROD_MOTION_CONTROLS_ITEM.get());
                output.accept(MODE_PANEL_ITEM.get());
                output.accept(SWITCH_PANEL_ITEM.get());
                output.accept(COMPUTER_TERMINAL_ITEM.get());
                output.accept(PLOTTER_ITEM.get());
                output.accept(CHART_RECORDER_ITEM.get());
                output.accept(LOG_RECORDER_ITEM.get());
                output.accept(DRUM_GAUGE_ITEM.get());
                output.accept(REACTOR_COMPUTER_ITEM.get());
                output.accept(REACTOR_DATA_PORT_ITEM.get());
                output.accept(TURBINE_CASING_ITEM.get());
                output.accept(TURBINE_SHAFT_ITEM.get());
                output.accept(TURBINE_ROTOR_BLADE_ITEM.get());
                output.accept(MACHINED_ROTOR_BLADE_ITEM.get());
                output.accept(PRECISION_ROTOR_BLADE_ITEM.get());
                output.accept(TURBINE_ALLOY_INGOT.get());
                output.accept(TURBINE_ALLOY_SHEET.get());
                output.accept(TURBINE_STATOR_BLADE_ITEM.get());
                output.accept(TURBINE_STEAM_INLET_ITEM.get());
                output.accept(TURBINE_EXHAUST_ITEM.get());
                output.accept(TURBINE_BEARING_ITEM.get());
                output.accept(STEAM_TURBINE_ITEM.get());
                output.accept(CONDENSER_ITEM.get());
                output.accept(COOLING_TOWER_SPRAYER_ITEM.get());
                output.accept(COOLING_TOWER_FILL_ITEM.get());
                output.accept(COOLING_TOWER_BASIN_ITEM.get());
                output.accept(CONDENSER_PORT_ITEM.get());
                output.accept(REACTOR_GAUGE_ITEM.get());
                output.accept(REACTOR_ALARM_ITEM.get());
                output.accept(BLACK_BOX_ITEM.get());
                output.accept(BLACK_BOX_LOCATOR.get());
                output.accept(ROD_GAUGE_ITEM.get());
                output.accept(MACHINE_GAUGE_ITEM.get());
                output.accept(SETPOINT_KEYPAD_ITEM.get());
                output.accept(SPEED_LEVER_ITEM.get());
                output.accept(SWITCH_LEVER_ITEM.get());
                output.accept(CONTROL_KNOB_ITEM.get());
                output.accept(PUSH_BUTTON_ITEM.get());
                output.accept(BREAKER_CONTROL_ITEM.get());
                output.accept(PANEL_RELAY_ITEM.get());
                output.accept(HEAT_DISPLAY_ITEM.get());
                output.accept(MIMIC_BOARD_ITEM.get());
                output.accept(CONTROL_DESK_ITEM.get());
                output.accept(TRACE_PEN.get());
                output.accept(WARM_WATER_BUCKET.get());
                output.accept(CONTAMINATED_WATER_BUCKET.get());
                output.accept(LIGHT_WATER_BUCKET.get());
                output.accept(GEIGER_COUNTER.get());
                output.accept(DOSIMETER.get());
                output.accept(CONTAMINATION_MONITOR_ITEM.get());
                output.accept(DECONTAMINATION_SHOWER_ITEM.get());
                output.accept(DUST_FILTER.get());
                output.accept(POTASH.get());
                output.accept(KELP_ASH.get());
                output.accept(IODIDE_TABLETS.get());
                output.accept(PRUSSIAN_BLUE.get());
                output.accept(HAZMAT_HELMET.get());
                output.accept(HAZMAT_CHESTPLATE.get());
                output.accept(HAZMAT_LEGGINGS.get());
                output.accept(HAZMAT_BOOTS.get());
                output.accept(STEAM_BUCKET.get());
                output.accept(EXHAUST_STEAM_BUCKET.get());
                output.accept(CORIUM_BUCKET.get());
                output.accept(SOLID_CORIUM_ITEM.get());
                output.accept(DEAD_LEAVES_ITEM.get());
            }).build());

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public Criticality(IEventBus modEventBus, ModContainer modContainer) {
        Enrichment.init();
        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener((net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent event) ->
        {
            event.register(PlantAnchor.TICKETS);
            event.register(PlantKeepAlive.TICKETS);
        });

        // Register the Deferred Register to the mod event bus so blocks get registered
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);
        ARMOR_MATERIALS.register(modEventBus);
        DATA_COMPONENTS.register(modEventBus);
        ATTACHMENTS.register(modEventBus);
        SOUNDS.register(modEventBus);
        DISPLAY_SOURCES.register(modEventBus);
        ARM_POINTS.register(modEventBus);
        MENUS.register(modEventBus);
        TRIGGERS.register(modEventBus);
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

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
    }
}
