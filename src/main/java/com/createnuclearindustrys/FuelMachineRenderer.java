package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Fuel Handling Machine's shaft, and while it works the grapple inside the vessel: a trolley
 * running just under the lid, a chain hanging from it, the grapple, and the rod it holds.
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

        // Hoist trolley running just under the lid, then the chain and the grapple gripping the rod's top
        Vec3 corner = new Vec3(gx, 0, gz);
        PoolCraneRenderer.part(ms, blocks, CreateNuclearIndustrys.CRANE_TROLLEY.get().defaultBlockState(), corner,
                lidUnder - 7 / 16f, false, buffer, lightAt, overlay);
        float head = gy + 0.95f;
        PoolCraneRenderer.drop(ms, blocks, corner, lidUnder - 7 / 16f, head, buffer, lightAt, overlay);
        PoolCraneRenderer.grapple(ms, blocks, corner, head, buffer, lightAt, overlay);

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
