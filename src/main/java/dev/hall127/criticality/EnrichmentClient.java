package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/** What only a client needs of the enrichment. */
final class EnrichmentClient {
    private EnrichmentClient() {}

    /** The painted rings that tell a 4 or 5 percent rod in the inventory. */
    static void itemProperties() {
        ItemProperties.register(Criticality.URANIUM_FUEL_ROD_ITEM.get(), ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "grade"),
                (stack, level, entity, seed) -> FuelRodBlockEntity.Fuel.of(stack).grade() - Enrichment.LOWEST);
    }

    /** The shaft that runs up through a Gas Centrifuge, of which its foot and its cap show the ends. */
    static class CentrifugeRenderer implements BlockEntityRenderer<GasCentrifuge.CentrifugeBlockEntity> {
        CentrifugeRenderer(BlockEntityRendererProvider.Context context) {}

        @Override
        public void render(GasCentrifuge.CentrifugeBlockEntity be, float partialTick, PoseStack ms, MultiBufferSource buffer, int light, int overlay) {
            MotorTerminalRenderer.shaft(be, null, CachedBuffers.block(KineticBlockEntityRenderer.KINETIC_BLOCK,
                    KineticBlockEntityRenderer.shaft(Direction.Axis.Y)), partialTick, ms, buffer, light);
        }
    }
}
