package com.createnuclearindustrys;

import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.source.SingleLineDisplaySource;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import com.simibubi.create.foundation.gui.ModularGuiLineBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A Display Link on any wall block of a reactor reads one of its numbers: heat, steam, k, fuel and
 * water temperatures, water level, pressure, xenon, rods, or its state.
 */
public class ReactorDisplaySource extends SingleLineDisplaySource {

    enum Reading { HEAT, BOILING, K, FUEL_TEMP, WATER, WATER_TEMP, PRESSURE, XENON, RODS, STATUS }

    @Override
    protected MutableComponent provideLine(DisplayLinkContext context, DisplayTargetStats stats) {
        ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(context.level(), context.getSourcePos());
        if (reactor == null) return Component.translatable("createnuclearindustrys.display_source.reactor.none");
        Reading reading = Reading.values()[Math.floorMod(context.sourceConfig().getInt("Reading"), Reading.values().length)];
        return switch (reading) {
            case HEAT -> Component.literal(String.format(Locale.ROOT, "%.0f HU/t", reactor.power + reactor.decay));
            case BOILING -> Component.literal(Math.round(reactor.steamRate) + " mB/t");
            case K -> Component.literal(String.format(Locale.ROOT, "%.4f", reactor.k));
            case FUEL_TEMP -> Component.literal(Math.round(reactor.fuelTemp) + "°C");
            case WATER -> Component.literal(reactor.waterCapacity() <= 0 ? "0%"
                    : Math.round(100f * reactor.water / reactor.waterCapacity()) + "%");
            case WATER_TEMP -> Component.literal(Math.round(reactor.waterTemp) + "°C");
            case PRESSURE -> Component.literal(Math.round(reactor.pressure() * 100f) + "%");
            case XENON -> Component.literal(String.format(Locale.ROOT, "-%.2f%% k", reactor.xenonWorth() * 100f));
            case RODS -> Component.literal(reactor.averageRod() + "% in");
            case STATUS -> reactor.computers > 0 && !reactor.scram.isEmpty()
                    ? Component.translatable("createnuclearindustrys.display_source.reactor.scram",
                            Component.translatable("createnuclearindustrys.scram." + reactor.scram))
                    : Component.translatable("createnuclearindustrys.display_source.reactor.mode." + reactor.mode);
        };
    }

    @Override
    protected boolean allowsLabeling(DisplayLinkContext context) {
        return true;
    }

    @Override
    public int getPassiveRefreshTicks() {
        return 20;
    }

    @Override
    public Component getName() {
        return Component.translatable("createnuclearindustrys.display_source.reactor");
    }

    @Override
    public void initConfigurationWidgets(DisplayLinkContext context, ModularGuiLineBuilder builder, boolean isFirstLine) {
        super.initConfigurationWidgets(context, builder, isFirstLine);
        if (isFirstLine) return;
        builder.addSelectionScrollInput(0, 120, (input, label) -> {
            List<Component> options = new ArrayList<>();
            for (Reading r : Reading.values())
                options.add(Component.translatable("createnuclearindustrys.display_source.reactor." + r.name().toLowerCase(Locale.ROOT)));
            input.forOptions(options).titled(Component.translatable("createnuclearindustrys.display_source.reactor.reading"));
        }, "Reading");
    }

    static boolean isWall(BlockPos pos, BlockPos min, BlockPos max) {
        return pos.getX() >= min.getX() - 1 && pos.getX() <= max.getX() + 1
                && pos.getY() >= min.getY() - 1 && pos.getY() <= max.getY() + 1
                && pos.getZ() >= min.getZ() - 1 && pos.getZ() <= max.getZ() + 1
                && (pos.getX() < min.getX() || pos.getX() > max.getX()
                    || pos.getY() < min.getY() || pos.getY() > max.getY()
                    || pos.getZ() < min.getZ() || pos.getZ() > max.getZ());
    }
}
