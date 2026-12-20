package dev.hall127.criticality;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Draws a motor's shaft, turned by whatever turns the motor, and its two terminals with Power Grid installed. */
final class MotorTerminalRenderer {

    private static final PartialModel RED = model("motor_terminal_red"), BLUE = model("motor_terminal_blue");

    private MotorTerminalRenderer() {}

    private static PartialModel model(String name) {
        return PartialModel.of(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "block/" + name));
    }

    /** Partial models must be known before models are baked. */
    static void init() {}

    /** The brighter of the light at a block and the light before one of its faces. */
    static int light(KineticBlockEntity be, Direction face, int light) {
        if (be.getLevel() == null) return light;
        int before = LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos().relative(face));
        return LightTexture.pack(Math.max(LightTexture.block(light), LightTexture.block(before)),
                Math.max(LightTexture.sky(light), LightTexture.sky(before)));
    }

    static void shaft(KineticBlockEntity be, MotorSupply supply, SuperByteBuffer shaft, float partialTick, PoseStack ms, MultiBufferSource buffer, int light) {
        if (supply != null && supply.share > 0f && be.getSpeed() == 0f)
            KineticBlockEntityRenderer.kineticRotationTransform(shaft, be, KineticBlockEntityRenderer.getRotationAxisOf(be), supply.angle(partialTick), light);
        else KineticBlockEntityRenderer.standardKineticRotationTransform(shaft, be, light);
        shaft.renderInto(ms, buffer.getBuffer(RenderType.solid()));
    }

    static void terminals(KineticBlockEntity be, MotorSupply supply, PoseStack ms, MultiBufferSource buffer, int light) {
        if (supply == null) return;
        BlockState state = be.getBlockState();
        Direction face = MotorSupply.terminalFace(state);
        light = light(be, face, light);
        Vec3 sunk = Vec3.atLowerCornerOf(face.getNormal()).scale(-MotorSupply.terminalDepth(state) / 16.0);
        for (int i = 0; i < 2; i++) {
            Vec3 at = MotorSupply.terminalOffset(state, i).add(sunk);
            ms.pushPose();
            ms.translate(at.x, at.y, at.z);
            CachedBuffers.partialFacing(i == 0 ? RED : BLUE, state, face).light(light).renderInto(ms, buffer.getBuffer(RenderType.solid()));
            ms.popPose();
        }
    }
}
