package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidType;

import java.util.function.Consumer;

/**
 * Cooling water a condenser has warmed up. It cools back into water by itself, but only out in the
 * open: a pool of it on the ground in a while, a bucket of it sooner, at once where it meets water.
 * Tanks and pipes keep it warm, so it can't be cooled for free by piping it around.
 */
public final class WarmWater {

    /** Chance for a placed source to cool on each random tick: about ten minutes on average. */
    private static final int POOL_COOL_CHANCE = 8;
    /** Chance per tick for a bucket of it to cool: about five minutes on average. */
    private static final int BUCKET_COOL_CHANCE = 6000;

    private WarmWater() {}

    /** Water's look with its own tint; also used for contaminated water. */
    public static class Type extends FluidType {
        private final int tint;

        public Type(Properties properties, int tint) {
            super(properties);
            this.tint = tint;
        }

        @Override
        public void initializeClient(Consumer<IClientFluidTypeExtensions> consumer) {
            consumer.accept(new IClientFluidTypeExtensions() {
                private static final ResourceLocation STILL = ResourceLocation.withDefaultNamespace("block/water_still");
                private static final ResourceLocation FLOW = ResourceLocation.withDefaultNamespace("block/water_flow");
                private static final ResourceLocation OVERLAY = ResourceLocation.withDefaultNamespace("misc/underwater");

                @Override public ResourceLocation getStillTexture() { return STILL; }
                @Override public ResourceLocation getFlowingTexture() { return FLOW; }
                @Override public ResourceLocation getOverlayTexture() { return OVERLAY; }

                @Override public int getTintColor() { return tint; }
            });
        }
    }

    /** Contaminated water leaves some of what it carries on the ground it runs over. */
    public static class ContaminatedBlock extends LiquidBlock {
        private final float leaves, most;

        public ContaminatedBlock(net.minecraft.world.level.material.FlowingFluid fluid, Properties properties) {
            this(fluid, properties, 10f, 30f);
        }

        /** Leaves this much on each block of ground, in mSv/h, up to a limit. */
        ContaminatedBlock(FlowingFluid fluid, Properties properties, float leaves, float most) {
            super(fluid, properties);
            this.leaves = leaves;
            this.most = most;
        }

        @Override
        public void onPlace(net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos,
                            net.minecraft.world.level.block.state.BlockState oldState, boolean moving) {
            super.onPlace(state, level, pos, oldState, moving);
            if (level instanceof net.minecraft.server.level.ServerLevel server && !oldState.is(this)
                    && !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty())
                Contamination.add(server, pos.below(), leaves, most);
        }
    }

    /** Water a shower has used. Where it meets clean water it thins out to nothing, but the ground under it stays a little dirty. */
    public static class LightBlock extends ContaminatedBlock {
        public LightBlock(FlowingFluid fluid, Properties properties) {
            super(fluid, properties, 1f, 3f);
        }

        @Override
        protected boolean isRandomlyTicking(BlockState state) {
            return state.getFluidState().isSource();
        }

        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            if (state.getFluidState().isSource() && Block.touchesWater(level, pos)) level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
        }
    }

    public static class Block extends LiquidBlock {
        public Block(FlowingFluid fluid, Properties properties) {
            super(fluid, properties);
        }

        @Override
        protected boolean isRandomlyTicking(BlockState state) {
            return state.getFluidState().isSource();
        }

        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            if (!state.getFluidState().isSource()) return;
            if (touchesWater(level, pos) || random.nextInt(POOL_COOL_CHANCE) == 0)
                level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
        }

        /** Poured into a river or the sea, it mixes in and is gone at once. */
        private static boolean touchesWater(Level level, BlockPos pos) {
            for (Direction d : Direction.values()) {
                FluidState fluid = level.getFluidState(pos.relative(d));
                if (fluid.is(Fluids.WATER) && fluid.isSource()) return true;
            }
            return false;
        }
    }

    public static class Bucket extends BucketItem {
        public Bucket(Fluid fluid, Properties properties) {
            super(fluid, properties);
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            if (level.isClientSide() || !(entity instanceof Player player)) return;
            if (level.getRandom().nextInt(BUCKET_COOL_CHANCE) == 0 && player.getInventory().getItem(slot) == stack)
                player.getInventory().setItem(slot, new ItemStack(Items.WATER_BUCKET));
        }
    }
}
