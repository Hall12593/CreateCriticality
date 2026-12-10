package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** The shaft runs right through the pump, sideways to the flow. */
public class IndustrialPumpRenderer implements BlockEntityRenderer<IndustrialPumpBlockEntity> {

    public IndustrialPumpRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(IndustrialPumpBlockEntity be, float partialTick, PoseStack ms,
                       MultiBufferSource buffer, int light, int overlay) {
        KineticBlockEntityRenderer.renderRotatingKineticBlock(be,
                KineticBlockEntityRenderer.shaft(KineticBlockEntityRenderer.getRotationAxisOf(be)),
                ms, buffer.getBuffer(RenderType.solid()), light);
    }
}
