package dev.hall127.criticality;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * The only way pipes reach a condenser: placed against any block of a condenser group, it does one
 * job, set with a wrench. Exhaust steam in, cooling water in, warm water out, or condensed water out.
 */
public class CondenserPortBlock extends Block implements IWrenchable {

    public enum Mode implements StringRepresentable {
        STEAM_IN, COOLANT_IN, WARM_OUT, WATER_OUT;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public static final EnumProperty<Mode> MODE = EnumProperty.create("mode", Mode.class);

    public CondenserPortBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(MODE, Mode.STEAM_IN));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MODE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState();
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Mode next = state.getValue(MODE).next();
        if (!level.isClientSide()) {
            level.setBlockAndUpdate(pos, state.setValue(MODE, next));
            IndustrialPipes.changed();
            if (context.getPlayer() != null)
                context.getPlayer().displayClientMessage(Component.translatable(
                        "criticality.condenser_port.mode." + next.getSerializedName()), true);
        }
        IWrenchable.playRotateSound(level, pos);
        return InteractionResult.SUCCESS;
    }

    /** The group this port sits against, seen through its mode; null with no condenser beside it. */
    static IFluidHandler handler(Level level, BlockPos pos, BlockState state) {
        for (Direction d : Direction.values()) {
            if (level.isLoaded(pos.relative(d)) && level.getBlockEntity(pos.relative(d)) instanceof CondenserBlockEntity condenser)
                return new Filtered(condenser.getFluidHandler(), state.getValue(MODE));
        }
        return null;
    }

    /** Lets through only the one fluid, one way, that the mode allows. */
    private record Filtered(IFluidHandler group, Mode mode) implements IFluidHandler {
        /** The group's tank this mode deals with: steam, condensed water, cooling water, warm water. */
        private int tank() {
            return switch (mode) {
                case STEAM_IN -> 0;
                case WATER_OUT -> 1;
                case COOLANT_IN -> 2;
                case WARM_OUT -> 3;
            };
        }

        private boolean takes(Fluid fluid) {
            return switch (mode) {
                case STEAM_IN -> CondenserBlockEntity.isSteam(fluid);
                case COOLANT_IN -> fluid == Fluids.WATER;
                default -> false;
            };
        }

        private Fluid gives() {
            return switch (mode) {
                case WARM_OUT -> Criticality.WARM_WATER_STILL.get();
                // Clean or contaminated, as the steam was
                case WATER_OUT -> group.getFluidInTank(1).isEmpty() ? null : group.getFluidInTank(1).getFluid();
                default -> null;
            };
        }

        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int t) { return group.getFluidInTank(tank()); }
        @Override public int getTankCapacity(int t) { return group.getTankCapacity(tank()); }
        @Override public boolean isFluidValid(int t, FluidStack stack) { return takes(stack.getFluid()); }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return takes(resource.getFluid()) ? group.fill(resource, action) : 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            Fluid out = gives();
            return out != null && resource.getFluid() == out ? group.drain(resource, action) : FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            Fluid out = gives();
            return out == null ? FluidStack.EMPTY : group.drain(new FluidStack(out, maxDrain), action);
        }
    }
}
