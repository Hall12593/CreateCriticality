package dev.hall127.criticality;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltHelper;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.simibubi.create.content.logistics.box.PackageItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Radioactive things near a player that are not reactor blocks: items lying about, riding belts,
 * falling down chutes, held by Mechanical Arms and deployers, waiting on depots, stored in chests
 * and vaults, packed in packages and shulker boxes, carried by other players, and fuel rods moved
 * as blocks or in storage on contraptions. Each counts as a point source, falling off with the
 * square of the distance, and weakened by every block in the way.
 */
final class RadiationSources {
    private RadiationSources() {}

    static final int RANGE = 8;
    /** One stack is a point source no stronger than this at a block's distance, in mSv/h. */
    private static final float STACK_CAP = 600f;

    /** A block that knows how much of its contents gets out, instead of counting them in full. */
    interface Shielded {
        void emit(Sink sink);
    }

    interface Sink {
        void add(Vec3 at, float beta, float gamma);

        /** Something radioactive in the open, with its rate at a block's distance in mSv/h. */
        default void open(Vec3 at, float rate) {
            add(at, rate * RadiationDose.BETA_SHARE, rate * (1f - RadiationDose.BETA_SHARE));
        }

        /** The same shut in a chest, tank or pipe: its walls stop the beta. */
        default void enclosed(Vec3 at, float rate) {
            add(at, 0f, rate * (1f - RadiationDose.BETA_SHARE));
        }

        /** What gets out through thick shielding: gamma and nothing else. */
        default void leak(Vec3 at, float rate) {
            add(at, 0f, rate);
        }
    }

    private static Field armHeld;

    /** Beta and gamma at the body, in mSv/h. */
    static float[] measure(ServerPlayer player, Vec3 body) {
        Level level = player.level();
        float[] total = {0f, 0f};
        Sink sink = (at, beta, gamma) -> {
            float rate = beta + gamma;
            if (rate <= 0f) return;
            double d2 = at.distanceToSqr(body);
            if (d2 > RANGE * RANGE) return;
            double near = Math.min(1f, STACK_CAP / rate) / Math.max(1.0, d2);
            RadiationDose.Through through = RadiationDose.shielding(level, at, body);
            total[0] += (float) (beta * near * through.beta());
            total[1] += (float) (gamma * near * through.gamma());
        };
        AABB around = player.getBoundingBox().inflate(RANGE);

        // Entities: dropped items, other players' inventories, contraptions
        for (Entity entity : level.getEntities(player, around)) {
            if (entity instanceof ItemEntity item) {
                ItemStack stack = item.getItem();
                float rate = stack.is(Criticality.CORIUM_BUCKET.get()) ? 3000f : rate(stack);
                sink.open(item.position().add(0, 0.25, 0), rate);
            } else if (entity instanceof Player other && !other.isSpectator()) {
                float rate = 0f;
                for (int i = 0; i < other.getInventory().getContainerSize(); i++) rate += rate(other.getInventory().getItem(i));
                sink.enclosed(other.position().add(0, 1, 0), rate * (1f - Hazmat.gammaProtection(other)));
            } else if (entity instanceof AbstractContraptionEntity moving && moving.getContraption() != null) {
                contraption(moving, sink);
            } else {
                IItemHandler items = entity.getCapability(Capabilities.ItemHandler.ENTITY);
                if (items != null) sink.enclosed(entity.position().add(0, 0.5, 0), rate(items));
            }
        }

        // Block entities in the chunks around
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        int cx0 = ((int) Math.floor(around.minX)) >> 4, cx1 = ((int) Math.floor(around.maxX)) >> 4;
        int cz0 = ((int) Math.floor(around.minZ)) >> 4, cz1 = ((int) Math.floor(around.maxZ)) >> 4;
        for (int cx = cx0; cx <= cx1; cx++)
            for (int cz = cz0; cz <= cz1; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos pos = be.getBlockPos();
                    if (!around.contains(Vec3.atCenterOf(pos))) continue;
                    blockEntity(level, be, sink, seen);
                }
            }
        return total;
    }

    private static void blockEntity(Level level, BlockEntity be, Sink sink, Set<Object> seen) {
        Vec3 centre = Vec3.atCenterOf(be.getBlockPos());
        if (be instanceof Shielded shielded) {
            shielded.emit(sink);
            return;
        }
        if (be instanceof BeltBlockEntity belt) {
            // Only the controller holds the belt's items, each where it has got to
            if (!belt.isController() || belt.getInventory() == null) return;
            for (TransportedItemStack moving : belt.getInventory().getTransportedItems())
                sink.open(BeltHelper.getVectorForOffset(belt, moving.beltPosition), rate(moving.stack));
            return;
        }
        if (be instanceof ArmBlockEntity arm) {
            // The arm's hand reaches a block or so out from its base
            ItemStack held = armHeld(arm);
            if (!held.isEmpty()) sink.open(centre.add(0, 1, 0), rate(held));
            return;
        }
        if (be instanceof Container container) {
            float rate = 0f;
            for (int i = 0; i < container.getContainerSize() && i < 256; i++) rate += rate(container.getItem(i));
            sink.enclosed(centre, rate);
            return;
        }
        // Dissolved fuel in tanks, basins and pipes; a tank's blocks share one store: count it once
        var fluids = level.getCapability(Capabilities.FluidHandler.BLOCK, be.getBlockPos(), be.getBlockState(), be, null);
        if (fluids != null && seen.add(fluids)) {
            float rate = 0f;
            for (int i = 0; i < fluids.getTanks() && i < 64; i++) rate += Reprocessing.rate(fluids.getFluidInTank(i));
            sink.enclosed(centre, rate);
        }
        IItemHandler items = level.getCapability(Capabilities.ItemHandler.BLOCK, be.getBlockPos(), be.getBlockState(), be, null);
        // Blocks of one store (vaults, multiblocks) hand out the same inventory: count it once
        if (items == null || !seen.add(items)) return;
        sink.enclosed(centre, rate(items));
    }

    private static void contraption(AbstractContraptionEntity moving, Sink sink) {
        var contraption = moving.getContraption();
        // Fuel rods moved as blocks
        contraption.getBlocks().forEach((local, info) -> {
            if (!(info.state().getBlock() instanceof UraniumFuelRod)) return;
            CompoundTag tag = info.nbt();
            float burnup = tag == null ? 0f : tag.getFloat("Burnup");
            float decay = tag == null ? 0f : FuelRodBlockEntity.decayNow(tag.getFloat("Decay"), tag.getLong("DecayAt"),
                    moving.level().getGameTime(), tag.getBoolean("Mox"));
            sink.open(moving.toGlobalVector(Vec3.atCenterOf(local), 1f), RadiationDose.fuelRate(burnup, decay, tag != null && tag.getBoolean("Mox")));
        });
        // And whatever its chests and vaults hold
        try {
            IItemHandler stored = contraption.getStorage().getAllItems();
            if (stored != null) sink.enclosed(moving.position(), rate(stored));
        } catch (RuntimeException ignored) {
            // Storage not set up yet on a contraption still assembling
        }
    }

    private static ItemStack armHeld(ArmBlockEntity arm) {
        try {
            if (armHeld == null) {
                armHeld = ArmBlockEntity.class.getDeclaredField("heldItem");
                armHeld.setAccessible(true);
            }
            Object held = armHeld.get(arm);
            return held instanceof ItemStack stack ? stack : ItemStack.EMPTY;
        } catch (ReflectiveOperationException e) {
            return ItemStack.EMPTY;
        }
    }

    static float rate(IItemHandler items) {
        float rate = 0f;
        for (int i = 0; i < items.getSlots() && i < 256; i++) rate += rate(items.getStackInSlot(i));
        return rate;
    }

    /** A stack's rate at a block's distance, counting what packages and shulker boxes hold. */
    static float rate(ItemStack stack) {
        if (stack.isEmpty()) return 0f;
        float rate = RadiationDose.uraniumRate(stack);
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        if (contents != null) {
            float leak = stack.getItem() instanceof DryCask.CaskItem ? DryCask.LEAK : 1f;
            for (ItemStack inner : contents.nonEmptyItems()) rate += RadiationDose.uraniumRate(inner) * stack.getCount() * leak;
        }
        if (PackageItem.isPackage(stack)) {
            var inside = PackageItem.getContents(stack);
            for (int i = 0; i < inside.getSlots(); i++) rate += RadiationDose.uraniumRate(inside.getStackInSlot(i)) * stack.getCount();
        }
        return rate;
    }
}
