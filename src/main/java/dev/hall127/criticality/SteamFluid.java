package dev.hall127.criticality;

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
            () -> Criticality.STEAM_FLUID_TYPE.get(),
            () -> Criticality.STEAM_STILL.get(),
            () -> Criticality.STEAM_FLOWING.get())
            .block(() -> Criticality.STEAM_BLOCK.get())
            .bucket(() -> Criticality.STEAM_BUCKET.get())
            .levelDecreasePerBlock(2)   // doesn't flow far — it's steam
            .slopeFindDistance(2)
            .tickRate(4);               // dissipates quickly

    /** Spent turbine steam: behaves like steam, but no turbine accepts it. */
    static final BaseFlowingFluid.Properties EXHAUST_PROPERTIES = new BaseFlowingFluid.Properties(
            () -> Criticality.EXHAUST_STEAM_FLUID_TYPE.get(),
            () -> Criticality.EXHAUST_STEAM_STILL.get(),
            () -> Criticality.EXHAUST_STEAM_FLOWING.get())
            .block(() -> Criticality.EXHAUST_STEAM_BLOCK.get())
            .bucket(() -> Criticality.EXHAUST_STEAM_BUCKET.get())
            .levelDecreasePerBlock(2)
            .slopeFindDistance(2)
            .tickRate(4);

    /** Not steam, but a gas like it: only in tanks and pipes. */
    static final BaseFlowingFluid.Properties NITROGEN_PROPERTIES = new BaseFlowingFluid.Properties(
            () -> Criticality.NITROGEN_FLUID_TYPE.get(),
            () -> Criticality.NITROGEN_STILL.get(),
            () -> Criticality.NITROGEN_FLOWING.get());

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
