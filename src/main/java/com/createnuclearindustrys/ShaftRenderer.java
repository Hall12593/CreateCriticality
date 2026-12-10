package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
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

/** Draws the turning shaft of a directional kinetic block, on the side it faces. */
public class ShaftRenderer<T extends KineticBlockEntity> implements BlockEntityRenderer<T> {

    public ShaftRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(T be, float partialTick, PoseStack ms,
                       MultiBufferSource buffer, int light, int overlay) {

        Direction facing = be.getBlockState().getValue(DirectionalKineticBlock.FACING);
        BlockState shaftState = KineticBlockEntityRenderer.shaft(facing.getAxis());

        SuperByteBuffer buf = CachedBuffers.block(shaftState);
        KineticBlockEntityRenderer.standardKineticRotationTransform(buf, be, light)
                .renderInto(ms, buffer.getBuffer(RenderType.solid()));
    }
}
