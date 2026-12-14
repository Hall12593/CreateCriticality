package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Draws the rods standing in a Spent Fuel Rack's nine tubes, slimmed to fit. */
public class SpentFuelRackRenderer implements BlockEntityRenderer<SpentFuelRack.RackBlockEntity> {

    public SpentFuelRackRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(SpentFuelRack.RackBlockEntity be, float partialTicks, PoseStack ms, MultiBufferSource buffer,
                       int light, int overlay) {
        BlockState fresh = CreateNuclearIndustrys.URANIUM_FUEL_ROD.get().defaultBlockState();
        for (int i = 0; i < SpentFuelRack.SLOTS; i++) {
            ItemStack stack = be.inventory.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            boolean spent = !stack.is(CreateNuclearIndustrys.URANIUM_FUEL_ROD_ITEM.get());
            FuelRodBlockEntity.Fuel fuel = stack.get(CreateNuclearIndustrys.FUEL.get());
            if (fuel != null && fuel.burnup() < 1f) spent = false;
            BlockState rod = fresh.setValue(UraniumFuelRod.SPENT, spent);
            // Tube centres at 3, 8 and 13 pixels; the rod model is 8 pixels wide, drawn at half that
            float cx = (3 + 5 * (i % 3)) / 16f, cz = (3 + 5 * (i / 3)) / 16f;
            ms.pushPose();
            ms.translate(cx - 0.25f, 2 / 16f, cz - 0.25f);
            ms.scale(0.5f, 13 / 16f, 0.5f);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(rod, ms, buffer, light, overlay);
            ms.popPose();
        }
    }
}
