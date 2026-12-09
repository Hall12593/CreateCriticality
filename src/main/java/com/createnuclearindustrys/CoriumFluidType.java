package com.createnuclearindustrys;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidType;

import java.util.function.Consumer;

/** Molten reactor core: green so it is never mistaken for lava. */
public class CoriumFluidType extends FluidType {

    public CoriumFluidType(Properties properties) {
        super(properties);
    }

    @Override
    public void initializeClient(Consumer<IClientFluidTypeExtensions> consumer) {
        consumer.accept(new IClientFluidTypeExtensions() {
            private static final ResourceLocation STILL =
                    ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "block/corium_still");
            private static final ResourceLocation FLOW =
                    ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "block/corium_flow");

            @Override public ResourceLocation getStillTexture()   { return STILL; }
            @Override public ResourceLocation getFlowingTexture() { return FLOW;  }
        });
    }
}
