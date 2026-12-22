package dev.hall127.criticality;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public class RadiationParticle {
    public final UUID id;
    public Vec3 pos;
    public Vec3 vel;
    public final float r, g, b;
    public final float energy; // 0.0–1.0; used by radiation damage, chain reactions, etc.
    public int ticksLeft;
    public final BlockPos source;
    final RadiationType type;

    RadiationParticle(RadiationType type, UUID id, Vec3 pos, Vec3 vel, float r, float g, float b, float energy, int ticksLeft, BlockPos source) {
        this.type = type;
        this.id = id;
        this.pos = pos;
        this.vel = vel;
        this.r = r;
        this.g = g;
        this.b = b;
        this.energy = energy;
        this.ticksLeft = ticksLeft;
        this.source = source;
    }
}
