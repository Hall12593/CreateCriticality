package dev.hall127.criticality;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.ArrayList;
import java.util.List;

/**
 * Uranium enrichment: yellowcake and fluorite make uranium hexafluoride, a gas, which a row of Gas
 * Centrifuges enriches a step each. Pressed back into metal after three, five or seven of them it is
 * the fuel of a 3, 4 or 5 percent rod.
 *
 * <p>Each step is a fluid of its own. Gases of different enrichment then never mix in a tank or a
 * pipe, and recipes and filters tell them apart like any other fluids.
 */
public final class Enrichment {
    private Enrichment() {}

    /** The grades of fuel, in percent of uranium-235. A rod that says nothing is of the first. */
    static final int LOWEST = 3, HIGHEST = 5;
    /** U-235 after each number of centrifuges, in tenths of a percent. */
    private static final int[] ASSAY = {7, 11, 18, 30, 35, 40, 45, 50};
    /** Centrifuges in the longest row that still does something. */
    static final int STAGES = ASSAY.length - 1;
    /** From the pale yellow of the yellowcake to the blue of 5 percent fuel. */
    private static final int[] TINT = {0xAAE8DC8C, 0xAAD6DE84, 0xAABEE07E, 0xAA9CE07A, 0xAA86DE96, 0xAA70DAB2, 0xAA6CCCCE, 0xAA6CBCE6};

    private static final List<DeferredHolder<Fluid, SteamFluid.Still>> GAS = new ArrayList<>();

    static {
        for (int i = 0; i <= STAGES; i++) gas(i);
    }

    private static void gas(int stage) {
        String name = "uranium_hexafluoride" + (stage == 0 ? "" : "_" + stage);
        DeferredHolder<FluidType, SteamFluidType> type = Criticality.FLUID_TYPES.register(name, () -> new SteamFluidType(
                FluidType.Properties.create().density(-20).viscosity(200).temperature(340), TINT[stage]));
        DeferredHolder<Fluid, SteamFluid.Still> still = DeferredHolder.create(net.minecraft.core.registries.Registries.FLUID,
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Criticality.MODID, name));
        DeferredHolder<Fluid, SteamFluid.Flowing> flowing = DeferredHolder.create(net.minecraft.core.registries.Registries.FLUID,
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "flowing_" + name));
        // Like nitrogen only ever in tanks and pipes, so without a block or a bucket
        BaseFlowingFluid.Properties properties = new BaseFlowingFluid.Properties(type, still, flowing);
        GAS.add(Criticality.FLUIDS.register(name, () -> new SteamFluid.Still(properties)));
        Criticality.FLUIDS.register("flowing_" + name, () -> new SteamFluid.Flowing(properties));
    }

    /** The gas after this many centrifuges. */
    static Fluid gasAfter(int stage) {
        return GAS.get(stage).get();
    }

    /** How many centrifuges this gas has been through; -1 if it is no uranium hexafluoride. */
    static int stage(Fluid fluid) {
        for (int i = 0; i < GAS.size(); i++) if (GAS.get(i).get() == fluid) return i;
        return -1;
    }

    /** Uranium-235 in the gas after this many centrifuges, as it reads in percent. */
    static String assay(int stage) {
        return ASSAY[stage] % 10 == 0 ? String.valueOf(ASSAY[stage] / 10) : ASSAY[stage] / 10 + "." + ASSAY[stage] % 10;
    }

    /**
     * How much of the gas leaves a centrifuge enriched, in percent; the rest is depleted uranium. The
     * steps up to 3 percent take the most out, as they go up by far more than the half percents after.
     * In all, a rod of a higher grade takes about as much more uranium as it lasts longer.
     */
    static int passes(int stage) {
        return stage < 3 ? 60 : 85;
    }

    // ── What the grade does in a rod ─────────────────────────────────────────

    /** How much more strongly a fresh rod fissions than a 3 percent one, as a share of it. */
    static float extra(int grade) {
        return 0.03f * (grade - LOWEST);
    }

    /** A rod's rated life, in lives of a 3 percent one. */
    static float life(int grade) {
        return grade <= LOWEST ? 1f : grade == 4 ? 1.35f : 1.7f;
    }

    // ── Blocks and items ─────────────────────────────────────────────────────

    public static final DeferredBlock<GasCentrifuge.CentrifugeBlock> GAS_CENTRIFUGE = Criticality.BLOCKS.registerBlock("gas_centrifuge",
            GasCentrifuge.CentrifugeBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion().sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> GAS_CENTRIFUGE_ITEM = Criticality.ITEMS.registerSimpleBlockItem("gas_centrifuge", GAS_CENTRIFUGE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GasCentrifuge.CentrifugeBlockEntity>> GAS_CENTRIFUGE_BE =
            Criticality.BLOCK_ENTITY_TYPES.register("gas_centrifuge", () -> BlockEntityType.Builder.of(
                    GasCentrifuge.CentrifugeBlockEntity::new, GAS_CENTRIFUGE.get()).build(null));

    public static final DeferredItem<Item> FLUORITE = Criticality.ITEMS.registerSimpleItem("fluorite", new Item.Properties());
    /** Fuel for the higher grades. The enriched uranium there always was is the 3 percent one. */
    public static final DeferredItem<Item> ENRICHED_URANIUM_4 = Criticality.ITEMS.registerSimpleItem("enriched_uranium_4", new Item.Properties());
    public static final DeferredItem<Item> ENRICHED_URANIUM_5 = Criticality.ITEMS.registerSimpleItem("enriched_uranium_5", new Item.Properties());

    /** Loads this class, so that all of it is registered before the registries are. */
    static void init() {}

    /** A fresh rod of a grade. The lowest carries none, and so stacks with those from before there were grades. */
    static net.minecraft.world.item.ItemStack rod(int grade) {
        var stack = new net.minecraft.world.item.ItemStack(Criticality.URANIUM_FUEL_ROD_ITEM.get());
        if (grade > LOWEST) stack.set(Criticality.FUEL.get(), FuelRodBlockEntity.Fuel.fresh(grade));
        return stack;
    }
}
