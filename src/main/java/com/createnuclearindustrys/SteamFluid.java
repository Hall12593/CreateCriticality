package com.createnuclearindustrys;

import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;

/**
 * Steam fluid — source and flowing variants.
 * The fluid block (SteamFluidBlock) immediately dissipates on placement,
 * so this fluid is really only visible inside buckets and piping.
 */
public abstract class SteamFluid extends BaseFlowingFluid {

    /** Steam made from one mB of water, and water given back by condensing that much steam. */
    public static final int STEAM_PER_WATER = 10;

    /**
     * Circular-dependency-safe properties: all suppliers are lambdas that
     * capture static fields lazily, evaluated only when the fluid is
     * first instantiated during registration — never at class-load time.
     */
    static final BaseFlowingFluid.Properties PROPERTIES = new BaseFlowingFluid.Properties(
            () -> CreateNuclearIndustrys.STEAM_FLUID_TYPE.get(),
            () -> CreateNuclearIndustrys.STEAM_STILL.get(),
            () -> CreateNuclearIndustrys.STEAM_FLOWING.get())
            .block(() -> CreateNuclearIndustrys.STEAM_BLOCK.get())
            .bucket(() -> CreateNuclearIndustrys.STEAM_BUCKET.get())
            .levelDecreasePerBlock(2)   // doesn't flow far — it's steam
            .slopeFindDistance(2)
            .tickRate(4);               // dissipates quickly

    /** Spent turbine steam: behaves like steam, but no turbine accepts it. */
    static final BaseFlowingFluid.Properties EXHAUST_PROPERTIES = new BaseFlowingFluid.Properties(
            () -> CreateNuclearIndustrys.EXHAUST_STEAM_FLUID_TYPE.get(),
            () -> CreateNuclearIndustrys.EXHAUST_STEAM_STILL.get(),
            () -> CreateNuclearIndustrys.EXHAUST_STEAM_FLOWING.get())
            .block(() -> CreateNuclearIndustrys.EXHAUST_STEAM_BLOCK.get())
            .bucket(() -> CreateNuclearIndustrys.EXHAUST_STEAM_BUCKET.get())
            .levelDecreasePerBlock(2)
            .slopeFindDistance(2)
            .tickRate(4);

    protected SteamFluid(BaseFlowingFluid.Properties properties) {
        super(properties);
    }

    // ── Still (source) ────────────────────────────────────────────────────────

    public static class Still extends SteamFluid {
        public Still(BaseFlowingFluid.Properties properties) { super(properties); }
        @Override public boolean isSource(FluidState state) { return true; }
        @Override public int getAmount(FluidState state)    { return 8;    }
    }

    // ── Flowing ───────────────────────────────────────────────────────────────

    public static class Flowing extends SteamFluid {
        public Flowing(BaseFlowingFluid.Properties properties) { super(properties); }
        @Override
        protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
            super.createFluidStateDefinition(builder);
            builder.add(LEVEL);
        }
        @Override public boolean isSource(FluidState state) { return false;                    }
        @Override public int getAmount(FluidState state)    { return state.getValue(LEVEL);    }
    }
}
