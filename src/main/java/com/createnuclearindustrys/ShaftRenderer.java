package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/** Draws the turning half shaft of a directional kinetic block, on the side it faces. */
public class ShaftRenderer<T extends KineticBlockEntity> implements BlockEntityRenderer<T> {

    public ShaftRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(T be, float partialTick, PoseStack ms,
                       MultiBufferSource buffer, int light, int overlay) {

        // Only the half on the facing side: a whole shaft would end flush with the far face
        // and flicker against it
        SuperByteBuffer buf = CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, be.getBlockState());
        KineticBlockEntityRenderer.standardKineticRotationTransform(buf, be, light)
                .renderInto(ms, buffer.getBuffer(RenderType.solid()));
    }
}
