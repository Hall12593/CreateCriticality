package dev.hall127.criticality;

import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;

/** What only a client needs of the enrichment. */
final class EnrichmentClient {
    private EnrichmentClient() {}

    /** The painted rings that tell a 4 or 5 percent rod in the inventory. */
    static void itemProperties() {
        ItemProperties.register(Criticality.URANIUM_FUEL_ROD_ITEM.get(), ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "grade"),
                (stack, level, entity, seed) -> FuelRodBlockEntity.Fuel.of(stack).grade() - Enrichment.LOWEST);
    }
}
