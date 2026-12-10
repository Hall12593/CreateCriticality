package com.createnuclearindustrys;

import com.simibubi.create.foundation.block.connected.AllCTTypes;
import com.simibubi.create.foundation.block.connected.CTModel;
import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry;
import com.simibubi.create.foundation.block.connected.CTSpriteShifter;
import com.simibubi.create.foundation.block.connected.SimpleCTBehaviour;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Reactor and turbine walls join up into one surface, the way Create's casings do: each face
 * picks the tile of its connected-texture sheet that matches which neighbours are the same block.
 */
final class NuclearConnectedTextures {

    private static final CTSpriteShiftEntry REACTOR_CASING = omni("reactor_casing");
    private static final CTSpriteShiftEntry REACTOR_GLASS = omni("reactor_glass");
    private static final CTSpriteShiftEntry TURBINE_CASING = omni("turbine_casing");
    private static final CTSpriteShiftEntry CONDENSER = omni("condenser");

    private NuclearConnectedTextures() {}

    private static CTSpriteShiftEntry omni(String name) {
        return CTSpriteShifter.getCT(AllCTTypes.OMNIDIRECTIONAL,
                ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "block/" + name),
                ResourceLocation.fromNamespaceAndPath(CreateNuclearIndustrys.MODID, "block/" + name + "_connected"));
    }

    static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        wrap(models, CreateNuclearIndustrys.REACTOR_CASING, REACTOR_CASING);
        wrap(models, CreateNuclearIndustrys.REACTOR_GLASS, REACTOR_GLASS);
        wrap(models, CreateNuclearIndustrys.TURBINE_CASING, TURBINE_CASING);
        wrap(models, CreateNuclearIndustrys.CONDENSER, CONDENSER);
    }

    private static void wrap(Map<ModelResourceLocation, BakedModel> models, Supplier<? extends Block> block,
                             CTSpriteShiftEntry shift) {
        for (BlockState state : block.get().getStateDefinition().getPossibleStates()) {
            ModelResourceLocation location = BlockModelShaper.stateToModelLocation(state);
            BakedModel model = models.get(location);
            if (model != null) models.put(location, new CTModel(model, new SimpleCTBehaviour(shift)));
        }
    }
}
