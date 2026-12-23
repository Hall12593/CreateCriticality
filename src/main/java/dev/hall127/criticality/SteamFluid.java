package dev.hall127.criticality;

import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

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

    /** Made in a Steam Generator out of clean water, so it carries nothing from the reactor. */
    static final BaseFlowingFluid.Properties CLEAN_PROPERTIES = new BaseFlowingFluid.Properties(
            () -> Criticality.CLEAN_STEAM_FLUID_TYPE.get(),
            () -> Criticality.CLEAN_STEAM_STILL.get(),
            () -> Criticality.CLEAN_STEAM_FLOWING.get());
    static final BaseFlowingFluid.Properties CLEAN_EXHAUST_PROPERTIES = new BaseFlowingFluid.Properties(
            () -> Criticality.CLEAN_EXHAUST_FLUID_TYPE.get(),
            () -> Criticality.CLEAN_EXHAUST_STILL.get(),
            () -> Criticality.CLEAN_EXHAUST_FLOWING.get());

    /** Steam that can still turn a turbine, clean or from the reactor. */
    static boolean live(Fluid fluid) {
        return fluid == Criticality.STEAM_STILL.get() || fluid == Criticality.CLEAN_STEAM_STILL.get();
    }

    static boolean clean(Fluid fluid) {
        return fluid == Criticality.CLEAN_STEAM_STILL.get() || fluid == Criticality.CLEAN_EXHAUST_STILL.get();
    }

    /** What a turbine makes of this steam. */
    static Fluid exhaustOf(Fluid steam) {
        return clean(steam) ? Criticality.CLEAN_EXHAUST_STILL.get() : Criticality.EXHAUST_STEAM_STILL.get();
    }

    /** What it condenses into: clean water, or water that has been through the reactor. */
    static Fluid waterOf(Fluid steam) {
        return clean(steam) ? Fluids.WATER : Criticality.CONTAMINATED_WATER_STILL.get();
    }

    /** What clean and contaminated make together, or null if the two are not one fluid in either state. */
    private static Fluid together(Fluid a, Fluid b) {
        for (Fluid[] pair : new Fluid[][]{
                {Criticality.CLEAN_STEAM_STILL.get(), Criticality.STEAM_STILL.get()},
                {Criticality.CLEAN_EXHAUST_STILL.get(), Criticality.EXHAUST_STEAM_STILL.get()},
                {Fluids.WATER, Criticality.CONTAMINATED_WATER_STILL.get()}})
            if (a == pair[0] && b == pair[1] || a == pair[1] && b == pair[0]) return pair[1];
        return null;
    }

    /**
     * A tank where clean and contaminated run together: a little from the reactor makes all of it
     * contaminated. Kept apart, a turbine full of one would turn the other away and stop for good
     * the moment a Steam Generator starts to leak.
     */
    static class MixTank extends FluidTank {
        MixTank(int capacity, java.util.function.Predicate<FluidStack> validator) {
            super(capacity, validator);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            Fluid both = fluid.isEmpty() || resource.isEmpty() ? null : together(fluid.getFluid(), resource.getFluid());
            if (both == null) return super.fill(resource, action);
            int in = Math.min(capacity - fluid.getAmount(), resource.getAmount());
            if (in > 0 && action.execute()) {
                fluid = new FluidStack(both, fluid.getAmount() + in);
                onContentsChanged();
            }
            return Math.max(0, in);
        }
    }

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
