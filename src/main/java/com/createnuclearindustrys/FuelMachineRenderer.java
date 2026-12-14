package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Fuel Handling Machine's shaft, and while it works the grapple inside the vessel: a trolley
 * running just under the lid, a chain mast hanging from it, the grapple head, and the rod it holds.
 */
public class FuelMachineRenderer extends ShaftRenderer<FuelHandling.MachineBlockEntity> {

    public FuelMachineRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(FuelHandling.MachineBlockEntity be, float partialTick, PoseStack ms, MultiBufferSource buffer,
                       int light, int overlay) {
        super.render(be, partialTick, ms, buffer, light, overlay);
        float[] at = be.grapple(partialTick);
        if (at == null || be.getLevel() == null) return;
        BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
        BlockPos origin = be.getBlockPos();
        float gx = at[0], gy = at[1], gz = at[2];
        // Under the lid: the hatch is the block below the machine, the trolley runs under it
        float lidUnder = -1f;
        int lightAt = LevelRenderer.getLightColor(be.getLevel(), BlockPos.containing(Vec3.atLowerCornerOf(origin).add(gx + 0.5, gy + 0.5, gz + 0.5)));

        // Trolley
        ms.pushPose();
        ms.translate(gx + 0.15f, lidUnder - 0.25f, gz + 0.15f);
        ms.scale(0.7f, 0.25f, 0.7f);
        blocks.renderSingleBlock(CreateNuclearIndustrys.FUEL_HANDLING_MACHINE.get().defaultBlockState()
                .setValue(com.simibubi.create.content.kinetics.base.DirectionalKineticBlock.FACING, net.minecraft.core.Direction.UP), ms, buffer, lightAt, overlay);
        ms.popPose();

        // Mast: chain from the trolley down to the grapple head, which grips the rod's top
        float head = gy + 0.95f;
        float top = lidUnder - 0.25f, bottom = head + 0.2f;
        BlockState chain = Blocks.CHAIN.defaultBlockState();
        for (float y = top; y > bottom; y -= 1f) {
            float len = Math.min(1f, y - bottom);
            ms.pushPose();
            ms.translate(gx, y - len, gz);
            ms.translate(0.5f, 0, 0.5f);
            ms.scale(1.4f, len, 1.4f);
            ms.translate(-0.5f, 0, -0.5f);
            blocks.renderSingleBlock(chain, ms, buffer, lightAt, overlay);
            ms.popPose();
        }

        // Grapple head
        ms.pushPose();
        ms.translate(gx + 0.3f, head, gz + 0.3f);
        ms.scale(0.4f, 0.2f, 0.4f);
        blocks.renderSingleBlock(Blocks.IRON_BLOCK.defaultBlockState(), ms, buffer, lightAt, overlay);
        ms.popPose();

        // The rod it holds, hanging under the head
        if (at[3] > 0 && !be.carried.isEmpty()) {
            boolean spent = be.carried.is(CreateNuclearIndustrys.SPENT_FUEL_ROD.get());
            BlockState rod = CreateNuclearIndustrys.URANIUM_FUEL_ROD.get().defaultBlockState().setValue(UraniumFuelRod.SPENT, spent);
            ms.pushPose();
            ms.translate(gx, gy, gz);
            blocks.renderSingleBlock(rod, ms, buffer, lightAt, overlay);
            ms.popPose();
        }
    }

    @Override
    public boolean shouldRenderOffScreen(FuelHandling.MachineBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
