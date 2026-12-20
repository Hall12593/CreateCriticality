package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** The shaft runs right through the machine, sideways to the flow: an Industrial Pump, or a Nitrogen Generator. */
public class IndustrialPumpRenderer<T extends KineticBlockEntity & MotorSupply.Wired> implements BlockEntityRenderer<T> {

    public IndustrialPumpRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(T be, float partialTick, PoseStack ms,
                       MultiBufferSource buffer, int light, int overlay) {
        var shaft = CachedBuffers.block(KineticBlockEntityRenderer.KINETIC_BLOCK,
                KineticBlockEntityRenderer.shaft(KineticBlockEntityRenderer.getRotationAxisOf(be)));
        MotorTerminalRenderer.shaft(be, be.supply(), shaft, partialTick, ms, buffer, light);
        MotorTerminalRenderer.terminals(be, be.supply(), ms, buffer, light);
    }
}
