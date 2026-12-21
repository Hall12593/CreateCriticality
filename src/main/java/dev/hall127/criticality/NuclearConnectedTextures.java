package dev.hall127.criticality;

import com.simibubi.create.foundation.block.connected.AllCTTypes;
import com.simibubi.create.foundation.block.connected.CTModel;
import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry;
import com.simibubi.create.foundation.block.connected.CTSpriteShifter;
import com.simibubi.create.foundation.block.connected.SimpleCTBehaviour;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockAndTintGetter;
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
    private static final CTSpriteShiftEntry PRESSURE_TANK = omni("pressure_tank");
    private static final CTSpriteShiftEntry MIMIC_BOARD = omni("mimic_board");

    private NuclearConnectedTextures() {}

    private static CTSpriteShiftEntry omni(String name) {
        return CTSpriteShifter.getCT(AllCTTypes.OMNIDIRECTIONAL,
                ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "block/" + name),
                ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "block/" + name + "_connected"));
    }

    static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        wrap(models, Criticality.REACTOR_CASING, REACTOR_CASING);
        wrap(models, Criticality.REACTOR_GLASS, REACTOR_GLASS);
        wrap(models, Criticality.TURBINE_CASING, TURBINE_CASING);
        wrap(models, Criticality.CONDENSER, CONDENSER);
        wrap(models, Criticality.PRESSURE_TANK, PRESSURE_TANK);
        // Boards join only those facing the same way, and the desks under them: a trace runs on from one to the next
        wrap(models, Criticality.MIMIC_BOARD, new SimpleCTBehaviour(MIMIC_BOARD) {
            // Mods that cull faces their own way (More Culling) may call a corner's faces hidden: join them anyway
            @Override
            public boolean buildContextForOccludedDirections() {
                return true;
            }

            @Override
            public boolean connectsTo(BlockState state, BlockState other, BlockAndTintGetter reader, BlockPos pos, BlockPos otherPos, Direction face) {
                BlockState own = MimicBoard.faceOf(state, face);
                if (own == null || MimicBoard.second(state) == null && MimicBoard.second(other) == null)
                    return state == other ? super.connectsTo(state, other, reader, pos, otherPos, face) : MimicBoard.joins(state, pos, other, otherPos);
                // Over the seam of an inside corner the frame runs on round it
                BlockPos step = otherPos.subtract(pos), across = seam(state, own);
                if (across != null && step.getX() * across.getX() + step.getY() * across.getY() + step.getZ() * across.getZ() == 1) {
                    // Corner to corner: only where the board above or below turns the same way
                    BlockPos up = step.subtract(across);
                    if (up.equals(BlockPos.ZERO)) return true;
                    BlockState next = reader.getBlockState(pos.offset(up)), nextOwn = MimicBoard.desk(next) ? MimicBoard.facing(next, own) : MimicBoard.faceOf(next, face);
                    return nextOwn != null && across.equals(seam(next, nextOwn)) && MimicBoard.joins(own, pos, nextOwn, pos.offset(up));
                }
                BlockState theirs = MimicBoard.desk(other) ? MimicBoard.facing(other, own) : MimicBoard.faceOf(other, face);
                return theirs != null && MimicBoard.joins(own, pos, theirs, otherPos);
            }

            /** The way from a face of a corner board to the wall its other face lines; null for a board with one face. */
            private static BlockPos seam(BlockState state, BlockState own) {
                BlockState second = MimicBoard.second(state);
                if (second == null) return null;
                BlockState other = own == second ? MimicBoard.plain(state) : second;
                // By the way it faces: a desk's sloping front would not match a wall's
                Direction back = other.getValue(MimicBoard.BoardBlock.FACING).getOpposite();
                return new BlockPos(back.getStepX(), back.getStepY(), back.getStepZ());
            }
        });
        // Only the top of a desk joins, to those beside it in its row and the boards over it; its picture turns with the desk
        wrap(models, Criticality.CONTROL_DESK, new SimpleCTBehaviour(MIMIC_BOARD) {
            @Override
            public boolean buildContextForOccludedDirections() {
                return true;
            }

            @Override
            public CTContext buildContext(BlockAndTintGetter reader, BlockPos pos, BlockState state, Direction face, ContextRequirement requirement) {
                CTContext context = new CTContext();
                BlockState second = MimicBoard.second(state);
                if (second != null) {
                    // A corner desk: both slopes take the one picture. The edges toward the slant are under
                    // the other face, so each slope shows only the end away from it, that of its own row
                    BlockState first = MimicBoard.plain(state);
                    boolean right = MimicBoard.cornerOf(state) == MimicBoard.Corner.RIGHT;
                    BlockPos a = HeatDisplay.step(first, false), b = HeatDisplay.step(second, false);
                    boolean firstOn = joins(reader, pos, first, right ? pos.subtract(a) : pos.offset(a)), secondOn = joins(reader, pos, second, right ? pos.offset(b) : pos.subtract(b));
                    context.left = right ? firstOn : secondOn;
                    context.right = right ? secondOn : firstOn;
                    context.up = joins(reader, pos, first, pos.above()) && joins(reader, pos, second, pos.above());
                    context.topLeft = context.up && context.left;
                    context.topRight = context.up && context.right;
                    return context;
                }
                BlockPos right = HeatDisplay.step(state, false);
                context.right = joins(reader, pos, state, pos.offset(right));
                context.left = joins(reader, pos, state, pos.subtract(right));
                context.up = joins(reader, pos, state, pos.above());
                context.topRight = joins(reader, pos, state, pos.offset(right).above());
                context.topLeft = joins(reader, pos, state, pos.subtract(right).above());
                return context;
            }

            private boolean joins(BlockAndTintGetter reader, BlockPos pos, BlockState state, BlockPos other) {
                BlockState there = MimicBoard.facing(reader.getBlockState(other), state);
                return there != null && MimicBoard.joins(state, pos, there, other);
            }
        });
    }

    private static void wrap(Map<ModelResourceLocation, BakedModel> models, Supplier<? extends Block> block,
                             CTSpriteShiftEntry shift) {
        wrap(models, block, new SimpleCTBehaviour(shift));
    }

    private static void wrap(Map<ModelResourceLocation, BakedModel> models, Supplier<? extends Block> block,
                             SimpleCTBehaviour behaviour) {
        for (BlockState state : block.get().getStateDefinition().getPossibleStates()) {
            ModelResourceLocation location = BlockModelShaper.stateToModelLocation(state);
            BakedModel model = models.get(location);
            if (model != null) models.put(location, new CTModel(model, behaviour));
        }
    }
}
