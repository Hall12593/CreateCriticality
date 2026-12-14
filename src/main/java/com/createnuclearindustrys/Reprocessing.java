package com.createnuclearindustrys;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Reprocessing: Cooled Spent Fuel is chopped by a saw, dissolved in hot nitric acid, and the
 * solution split by a mixer into reprocessed uranium, plutonium dioxide and high-level waste.
 * Plutonium mixed with depleted or reprocessed uranium makes MOX fuel, which goes into fuel rods
 * like enriched uranium; the waste is melted into glass for the Dry Cask. All of it is recipes;
 * this class holds the acid's block and the solution's radiation.
 */
public final class Reprocessing {
    private Reprocessing() {}

    /** Dissolved fuel at a block's distance, per mB, in mSv/h: a rod's worth (1000 mB) is a rod's worth of radiation. */
    static final float DISSOLVED_RATE_PER_MB = 0.12f;

    static boolean isDissolvedFuel(Fluid fluid) {
        return fluid.isSame(CreateNuclearIndustrys.DISSOLVED_FUEL_STILL.get());
    }

    /** A stored fluid's radiation, in mSv/h at a block's distance. */
    static float rate(FluidStack stack) {
        return stack.isEmpty() || !isDissolvedFuel(stack.getFluid()) ? 0f : stack.getAmount() * DISSOLVED_RATE_PER_MB;
    }

    /** Nitric acid and the fuel dissolved in it burn whoever wades in, less through a hazmat suit. */
    public static class AcidBlock extends LiquidBlock {
        private final boolean dissolvedFuel;

        public AcidBlock(FlowingFluid fluid, Properties properties, boolean dissolvedFuel) {
            super(fluid, properties);
            this.dissolvedFuel = dissolvedFuel;
        }

        @Override
        protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
            if (level.isClientSide || !(entity instanceof LivingEntity living) || living.tickCount % 20 != 0) return;
            float damage = dissolvedFuel ? 3f : 2f;
            if (living instanceof Player player) damage *= 1f - Hazmat.protection(player);
            if (damage > 0.25f) living.hurt(level.damageSources().generic(), damage);
        }
    }
}
