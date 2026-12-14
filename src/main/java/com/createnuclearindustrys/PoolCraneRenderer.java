package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The pool crane: its shaft, an end truck on each rail, the lattice girder spanning them, the
 * hoist trolley on the girder, the chain down to the grapple, and the rod it carries.
 */
public class PoolCraneRenderer extends ShaftRenderer<PoolCrane.CraneBlockEntity> {

    /** Heights above the rail block's floor: rail top, girder bottom, girder top. */
    static final float RAIL_TOP = 6 / 16f, GIRDER = RAIL_TOP + 6 / 16f, GIRDER_TOP = GIRDER + 8 / 16f;

    public PoolCraneRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(PoolCrane.CraneBlockEntity be, float partialTick, PoseStack ms, MultiBufferSource buffer,
                       int light, int overlay) {
        super.render(be, partialTick, ms, buffer, light, overlay);
        if (be.along == null || be.getLevel() == null) return;
        BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
        Direction along = be.along, across = be.across;
        float[] g = be.grapple(partialTick);
        float s = g[0], t = g[1], depth = g[2];
        BlockPos origin = be.getBlockPos();
        int lightAt = LevelRenderer.getLightColor(be.getLevel(), origin.relative(along, Math.round(s)).above());
        // The girder model runs along x; turn it to run across the pool
        boolean turn = across.getAxis() == Direction.Axis.Z;

        // End trucks on the two rails: their model runs along z, the rail's way when the girder runs along x
        for (int end : new int[]{0, be.span})
            part(ms, blocks, CreateNuclearIndustrys.CRANE_TRUCK.get().defaultBlockState(), at(along, across, s, end), RAIL_TOP, turn, buffer, lightAt, overlay);
        // The girder, one whole segment a block, so it reads as one beam
        for (int i = 0; i <= be.span; i++)
            part(ms, blocks, CreateNuclearIndustrys.CRANE_GIRDER.get().defaultBlockState(), at(along, across, s, i), GIRDER, turn, buffer, lightAt, overlay);
        // Hoist trolley on top
        Vec3 trolley = at(along, across, s, t);
        part(ms, blocks, CreateNuclearIndustrys.CRANE_TROLLEY.get().defaultBlockState(), trolley, GIRDER_TOP, turn, buffer, lightAt, overlay);

        // Chain from the trolley's drum down through the girder to the grapple, which grips the rod's top
        float head = -depth + 0.8f;
        drop(ms, blocks, trolley, GIRDER_TOP + 0.3f, head, buffer, lightAt, overlay);
        grapple(ms, blocks, trolley, head, buffer, lightAt, overlay);

        // The rod it holds, slimmed as in the racks
        if (g[3] > 0 && !be.carried.isEmpty()) {
            boolean spent = !be.carried.is(CreateNuclearIndustrys.URANIUM_FUEL_ROD_ITEM.get());
            BlockState rod = CreateNuclearIndustrys.URANIUM_FUEL_ROD.get().defaultBlockState().setValue(UraniumFuelRod.SPENT, spent);
            ms.pushPose();
            ms.translate(trolley.x + 0.25, head - 13 / 16f, trolley.z + 0.25);
            ms.scale(0.5f, 13 / 16f, 0.5f);
            blocks.renderSingleBlock(rod, ms, buffer, lightAt, overlay);
            ms.popPose();
        }
    }

    /** A whole-block part with its corner at {@code corner}, raised by {@code y}, turned a quarter if asked. */
    static void part(PoseStack ms, BlockRenderDispatcher blocks, BlockState state, Vec3 corner, float y, boolean turn,
                     MultiBufferSource buffer, int light, int overlay) {
        ms.pushPose();
        ms.translate(corner.x + 0.5, y, corner.z + 0.5);
        if (turn) ms.mulPose(Axis.YP.rotationDegrees(90));
        ms.translate(-0.5, 0, -0.5);
        blocks.renderSingleBlock(state, ms, buffer, light, overlay);
        ms.popPose();
    }

    /** Chain hanging from {@code top} down to {@code bottom}, in the middle of the block at {@code corner}. */
    static void drop(PoseStack ms, BlockRenderDispatcher blocks, Vec3 corner, float top, float bottom,
                     MultiBufferSource buffer, int light, int overlay) {
        BlockState chain = Blocks.CHAIN.defaultBlockState();
        for (float y = top; y > bottom + 0.3f; y -= 1f) {
            float len = Math.min(1f, y - (bottom + 0.3f));
            ms.pushPose();
            ms.translate(corner.x + 0.5, y - len, corner.z + 0.5);
            ms.scale(1.4f, len, 1.4f);
            ms.translate(-0.5f, 0, -0.5f);
            blocks.renderSingleBlock(chain, ms, buffer, light, overlay);
            ms.popPose();
        }
    }

    /** The grapple, its fingers reaching down to {@code head}. */
    static void grapple(PoseStack ms, BlockRenderDispatcher blocks, Vec3 corner, float head,
                        MultiBufferSource buffer, int light, int overlay) {
        ms.pushPose();
        ms.translate(corner.x + 0.5, head - 0.05f, corner.z + 0.5);
        ms.scale(0.8f, 0.8f, 0.8f);
        ms.translate(-0.5f, 0, -0.5f);
        blocks.renderSingleBlock(CreateNuclearIndustrys.GRAPPLE.get().defaultBlockState(), ms, buffer, light, overlay);
        ms.popPose();
    }

    /** The corner of the block s along the rails and t across, from the crane. */
    private static Vec3 at(Direction along, Direction across, float s, float t) {
        return new Vec3(along.getStepX() * s + across.getStepX() * t, 0, along.getStepZ() * s + across.getStepZ() * t);
    }

    @Override
    public boolean shouldRenderOffScreen(PoolCrane.CraneBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}
