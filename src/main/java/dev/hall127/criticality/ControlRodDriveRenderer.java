package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.contraptions.pulley.AbstractPulleyRenderer;
import com.simibubi.create.content.contraptions.pulley.PulleyRenderer;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

/** Half shaft on top, rope and magnet hanging underneath. */
public class ControlRodDriveRenderer extends KineticBlockEntityRenderer<ControlRodDriveBlockEntity> {

    public ControlRodDriveRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected void renderSafe(ControlRodDriveBlockEntity be, float partialTicks, PoseStack ms,
                              MultiBufferSource buffer, int light, int overlay) {
        VertexConsumer solid = buffer.getBuffer(RenderType.solid());
        // Lit from above: the drive's own position is inside a wall
        int above = LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos().above());
        MotorTerminalRenderer.shaft(be, be.supply, CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, be.getBlockState(), Direction.UP),
                partialTicks, ms, buffer, above);
        MotorTerminalRenderer.terminals(be, be.supply, ms, buffer, above);

        float offset = PulleyRenderer.getBlockEntityOffset(partialTicks, be);
        if (offset <= 0.25f) return;
        SuperByteBuffer magnet = CachedBuffers.block(Criticality.ROD_GRIPPER.get().defaultBlockState());
        AbstractPulleyRenderer.renderAt(be.getLevel(), magnet, offset, be.getBlockPos(), ms, solid);
        SuperByteBuffer rope = CachedBuffers.block(Criticality.ROD_DRIVE_LINE.get().defaultBlockState());
        for (float at = offset - 1; at > 0.25f; at -= 1)
            AbstractPulleyRenderer.renderAt(be.getLevel(), rope, at, be.getBlockPos(), ms, solid);
    }

    @Override
    public boolean shouldRenderOffScreen(ControlRodDriveBlockEntity be) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(ControlRodDriveBlockEntity be) {
        return new AABB(be.getBlockPos()).expandTowards(0, -64, 0);
    }
}
