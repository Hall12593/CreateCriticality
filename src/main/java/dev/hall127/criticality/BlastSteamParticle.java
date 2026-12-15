package dev.hall127.criticality;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * Steam forced out of a reactor vessel, moving at the speed it was given and slowing in the air,
 * then drifting up as it cools.
 *
 * <p>Its kinds: a jet, a short hissing spurt from the seams of a vessel under too much pressure;
 * a burst, the cloud thrown out when the vessel goes, big, thick and slow to clear, so a hall
 * fills with it; and the plume, steam and smoke going straight up from the open core for minutes
 * afterwards, lit pale blue by the glowing air over it. And the dark smoke of a burning wreck: few
 * and big, and passing through blocks, where the vanilla campfire smoke, thousands of small puffs
 * each feeling for blocks every tick, took most of a frame.
 */
public class BlastSteamParticle extends TextureSheetParticle {

    private final SpriteSet sprites;
    static final int BURST = 0, JET = 1, PLUME = 2, TOWER = 3, SMOKE = 4;
    /** Ticks between looks at the light round a particle. */
    private static final int LIGHT_TICKS = 10;
    private int light, lightAge = -LIGHT_TICKS;
    private final int kind;
    private final boolean burst;
    private final float startSize, endSize, maxAlpha;
    private final int growTicks;

    private BlastSteamParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                               SpriteSet sprites, int kind) {
        super(level, x, y, z);
        this.sprites = sprites;
        this.kind = kind;
        this.burst = kind == BURST;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        float grey = 0.9f + random.nextFloat() * 0.08f;
        this.rCol = grey;
        this.gCol = grey;
        this.bCol = Math.min(1f, grey + 0.03f);
        if (kind == TOWER) {
            // Vapour condensing as the warm, wet air leaves a cooling tower: thick and white
            float white = 0.93f + random.nextFloat() * 0.06f;
            rCol = white;
            gCol = white;
            bCol = Math.min(1f, white + 0.02f);
            // The spawn's x speed carries how much the air lets the plume show: 1 is ordinary
            float air = vx > 0 ? (float) vx : 1f;
            startSize = 1.6f + random.nextFloat() * 1.2f;
            endSize = startSize * (5f + random.nextFloat() * 3f) * (float) Math.sqrt(air);
            lifetime = Math.round((500 + random.nextInt(400)) * air);
            growTicks = lifetime;
            maxAlpha = Math.min(0.75f, (0.45f + random.nextFloat() * 0.2f) * (0.7f + 0.3f * air));
            hasPhysics = false;
            this.xd = (random.nextDouble() - 0.5) * 0.04;
            this.zd = (random.nextDouble() - 0.5) * 0.04;
            this.yd = 0.3 + random.nextDouble() * 0.15;
        } else if (kind == SMOKE) {
            float dark = 0.08f + random.nextFloat() * 0.14f;
            rCol = gCol = bCol = dark;
            // The spawn's x speed carries its size: 1 from a fire, more from the core
            float size = vx > 0 ? (float) vx : 1f;
            startSize = (0.7f + random.nextFloat() * 0.6f) * size;
            endSize = startSize * (4f + random.nextFloat() * 3f);
            lifetime = 250 + random.nextInt(200);
            growTicks = lifetime;
            maxAlpha = 0.45f + random.nextFloat() * 0.25f;
            hasPhysics = false;
            this.xd = (random.nextDouble() - 0.5) * 0.03;
            this.zd = (random.nextDouble() - 0.5) * 0.03;
            this.yd = 0.14 + random.nextDouble() * 0.14;
        } else if (kind == PLUME) {
            rCol = 0.72f + random.nextFloat() * 0.1f;
            gCol = rCol + 0.07f;
            bCol = 0.95f;
            startSize = 1.5f + random.nextFloat() * 1.5f;
            endSize = startSize * (4f + random.nextFloat() * 3f);
            lifetime = 400 + random.nextInt(300);
            growTicks = lifetime;
            maxAlpha = 0.3f + random.nextFloat() * 0.2f;
            hasPhysics = false;
            this.xd = (random.nextDouble() - 0.5) * 0.03;
            this.zd = (random.nextDouble() - 0.5) * 0.03;
            this.yd = 0.25 + random.nextDouble() * 0.2;
        } else if (burst) {
            startSize = 1.2f + random.nextFloat() * 2.0f;
            endSize = startSize * (2.5f + random.nextFloat() * 1.5f);
            lifetime = 300 + random.nextInt(400);
            growTicks = 80;
            maxAlpha = 0.6f + random.nextFloat() * 0.25f;
            hasPhysics = true;
        } else {
            startSize = 0.25f + random.nextFloat() * 0.35f;
            endSize = startSize * (3f + random.nextFloat() * 2f);
            lifetime = 20 + random.nextInt(25);
            growTicks = lifetime;
            maxAlpha = 0.45f + random.nextFloat() * 0.2f;
            hasPhysics = false;
        }
        this.quadSize = startSize;
        this.alpha = 0f;
        this.friction = kind == PLUME || kind == SMOKE ? 1f : burst ? 0.86f : 0.88f;
        this.gravity = 0f;
        if (kind == SMOKE) pickSprite(sprites);
        else setSpriteFromAge(sprites);
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        if (kind != SMOKE) setSpriteFromAge(sprites);
        if (kind == TOWER) {
            // Buoyant: leaves the throat fast, slows as it mixes with the air, and the higher it
            // gets the more the wind carries it, all the plumes of one world leaning the same way
            move(xd, yd, zd);
            if (yd > 0.1) yd *= 0.993;
            double wind = level.getGameTime() / 6000.0 + 1.7;
            double lean = Math.min(1.0, age / 300.0) * 0.06;
            xd = xd * 0.98 + Math.cos(wind) * lean * 0.02 + (random.nextDouble() - 0.5) * 0.004;
            zd = zd * 0.98 + Math.sin(wind) * lean * 0.02 + (random.nextDouble() - 0.5) * 0.004;
            float g = age / (float) lifetime;
            quadSize = startSize + (endSize - startSize) * (float) Math.sqrt(g);
            alpha = age < 15 ? maxAlpha * age / 15f : maxAlpha * Math.min(1f, (lifetime - age) / Math.min(250f, lifetime / 2f));
            return;
        }
        if (kind == PLUME || kind == SMOKE) {
            // Straight up, slowly spreading as it climbs and the wind takes the top
            move(xd, yd, zd);
            xd += (random.nextDouble() - 0.5) * 0.004;
            zd += (random.nextDouble() - 0.5) * 0.004;
            quadSize = startSize + (endSize - startSize) * age / (float) lifetime;
            alpha = age < 20 ? maxAlpha * age / 20f : maxAlpha * Math.min(1f, (lifetime - age) / 150f);
            return;
        }
        // Cooling steam rises, gently, once it has lost the speed it came out with
        if (yd < (burst ? 0.05 : 0.08)) yd += burst ? 0.0025 : 0.006;
        move(xd, yd, zd);
        xd *= friction;
        zd *= friction;
        yd *= friction < 0.9f ? 0.92 : friction;
        float g = Math.min(1f, age / (float) growTicks);
        quadSize = startSize + (endSize - startSize) * (1f - (1f - g) * (1f - g));
        int fadeIn = burst ? 3 : 2, fadeOut = burst ? 120 : lifetime / 2;
        if (age < fadeIn) alpha = maxAlpha * age / fadeIn;
        else if (age > lifetime - fadeOut) alpha = maxAlpha * (lifetime - age) / (float) fadeOut;
        else alpha = maxAlpha;
    }

    /** The plume glows in the dark, lit by the air over the core. */
    @Override
    protected int getLightColor(float partialTick) {
        if (kind == PLUME) return 0xF000F0;
        if (age - lightAge >= LIGHT_TICKS) {
            lightAge = age;
            light = super.getLightColor(partialTick);
        }
        return light;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static class BurstProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public BurstProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new BlastSteamParticle(level, x, y, z, vx, vy, vz, sprites, BURST);
        }
    }

    public static class JetProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public JetProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new BlastSteamParticle(level, x, y, z, vx, vy, vz, sprites, JET);
        }
    }

    public static class PlumeProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public PlumeProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new BlastSteamParticle(level, x, y, z, vx, vy, vz, sprites, PLUME);
        }
    }

    public static class SmokeProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public SmokeProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return plumesShown() ? new BlastSteamParticle(level, x, y, z, vx, vy, vz, sprites, SMOKE) : null;
        }
    }

    /** Whether the particle setting allows the big plumes: not on Minimal. */
    static boolean plumesShown() {
        return net.minecraft.client.Minecraft.getInstance().options.particles().get() != net.minecraft.client.ParticleStatus.MINIMAL;
    }

    public static class TowerProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public TowerProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new BlastSteamParticle(level, x, y, z, vx, vy, vz, sprites, TOWER);
        }
    }
}
