package dev.hall127.criticality;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Criticality.MODID)
public class RadiationEvents {

    @SubscribeEvent
    public static void onLevelTickPost(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) return;
        // Nothing runs during /tick freeze
        if (!serverLevel.tickRateManager().runsNormally()) return;
        RadiationManager manager = RadiationManager.get(serverLevel);
        manager.tick(serverLevel);
        Contamination.tick(serverLevel);

        List<RadiationParticle> born = manager.drainPendingBroadcast();
        if (born.isEmpty()) return;
        double radius = Config.PARTICLE_SYNC_RADIUS.get();
        for (ServerPlayer player : serverLevel.players()) {
            List<RadiationBirth> near = new ArrayList<>();
            for (RadiationParticle p : born) {
                if (player.position().distanceToSqr(p.pos) > radius * radius) continue;
                near.add(new RadiationBirth(
                    p.id,
                    p.pos.x, p.pos.y, p.pos.z,
                    p.vel.x, p.vel.y, p.vel.z,
                    p.r, p.g, p.b,
                    p.energy,
                    p.ticksLeft,
                    p.source.asLong(),
                    p.type.ordinal()
                ));
            }
            if (!near.isEmpty()) PacketDistributor.sendToPlayer(player, new RadiationBirthsPacket(near));
        }
    }

    // Last, and so only when no other mod has called the placing or breaking off
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) return;
        // Into a hole left by a blast or a drill, whose dust went with the block
        if (event.getBlockSnapshot().getState().isAir()) Contamination.remove(serverLevel, event.getPos(), Contamination.MAX);
        Block placed = event.getPlacedBlock().getBlock();
        if (placed instanceof UraniumFuelRod) {
            RadiationManager.get(serverLevel).registerRod(event.getPos(), serverLevel);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBroken(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) return;
        Contamination.remove(serverLevel, event.getPos(), Contamination.MAX);
        Block broken = event.getState().getBlock();
        if (broken instanceof UraniumFuelRod) {
            RadiationManager.get(serverLevel).removeRod(event.getPos(), serverLevel);
        }
    }
}
