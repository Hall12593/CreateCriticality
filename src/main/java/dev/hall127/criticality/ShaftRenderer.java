package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Draws the turning half shaft of a directional kinetic block, on the side it faces. */
public class ShaftRenderer<T extends KineticBlockEntity> implements BlockEntityRenderer<T> {

    public ShaftRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(T be, float partialTick, PoseStack ms,
                       MultiBufferSource buffer, int light, int overlay) {

        // Only the half on the facing side: a whole shaft would end flush with the far face
        // and flicker against it
        SuperByteBuffer buf = CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, be.getBlockState());
        MotorSupply supply = be instanceof MotorSupply.Wired wired ? wired.supply() : null;
        // Lit from where the shaft comes out: a solid block is dark inside
        light = MotorTerminalRenderer.light(be, be.getBlockState().getValue(BlockStateProperties.FACING), light);
        MotorTerminalRenderer.shaft(be, supply, buf, partialTick, ms, buffer, light);
        MotorTerminalRenderer.terminals(be, supply, ms, buffer, light);
    }
}
