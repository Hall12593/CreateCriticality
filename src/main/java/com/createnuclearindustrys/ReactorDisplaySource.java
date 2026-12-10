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

/**
 * A Display Link on any wall block of a reactor reads one of its numbers: heat, steam, k, fuel and
 * water temperatures, water level, pressure, xenon, rods, or its state.
 */
public class ReactorDisplaySource extends SingleLineDisplaySource {

    @Override
    protected MutableComponent provideLine(DisplayLinkContext context, DisplayTargetStats stats) {
        ReactorControllerBlockEntity reactor = ReactorControllerBlockEntity.around(context.level(), context.getSourcePos());
        if (reactor == null) return Component.translatable("createnuclearindustrys.display_source.reactor.none");
        return ReactorReadings.of(context.sourceConfig().getInt("Reading")).value(reactor);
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
            for (ReactorReadings r : ReactorReadings.values()) options.add(Component.translatable(r.key()));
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
