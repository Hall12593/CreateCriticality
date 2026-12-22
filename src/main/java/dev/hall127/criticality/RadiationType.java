package dev.hall127.criticality;

import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/**
 * What flies out of a source. Alpha is missing on purpose: a hand's width of air stops it, so it
 * only counts once it is inside the body; see {@link InternalDose}.
 */
enum RadiationType {
    /** Fast electrons: gone within a few blocks of air, and in the first solid thing or water they meet. */
    BETA(1f, 0.85f, 0.3f),
    /** Goes through walls, less so the denser they are. Lead stops it best. */
    GAMMA(0.45f, 0.95f, 0.35f),
    /** Only from a core making power. Water and concrete stop them; lead hardly does. */
    NEUTRON(0.5f, 0.75f, 1f);

    /** Blocks full of light atoms, which slow neutrons down until something absorbs them. */
    static final TagKey<Block> NEUTRON_SHIELDING =
            BlockTags.create(ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "neutron_shielding"));

    private static final RadiationType[] VALUES = values();

    final float r, g, b;

    RadiationType(float r, float g, float b) {
        this.r = r;
        this.g = g;
        this.b = b;
    }

    static RadiationType byId(int id) {
        return VALUES[Math.floorMod(id, VALUES.length)];
    }

    /** Ticks a particle of this kind lasts. */
    int lifetime(RandomSource rng) {
        return this == BETA ? 15 + rng.nextInt(20) : 80 + rng.nextInt(120);
    }

    /** Chance each tick that water absorbs it. */
    float inWater() {
        return switch (this) {
            case BETA -> 1f;
            case GAMMA -> 0.04f;
            case NEUTRON -> 0.2f;
        };
    }

    /** Chance that a solid block absorbs it, rather than throwing it back. */
    float absorption(BlockState state) {
        Block b = state.getBlock();
        // The reactor shell stops everything; a gap in it lets radiation out
        if (ReactorStructure.isShell(b)) return 1f;
        return switch (this) {
            case BETA -> 1f;
            case GAMMA -> state.is(RadiationDose.LEAD_SHIELDING) ? 0.95f : general(b);
            case NEUTRON -> b instanceof BoronControlRod ? 0.95f
                    : state.is(NEUTRON_SHIELDING) ? 0.8f
                    : state.is(RadiationDose.LEAD_SHIELDING) ? 0.05f : general(b);
        };
    }

    private static float general(Block b) {
        if (b instanceof BoronControlRod) return 0.6f;
        if (b == Blocks.IRON_BLOCK || b instanceof UraniumFuelRod) return 0f;
        if (b == Blocks.GOLD_BLOCK || b == Blocks.DIAMOND_BLOCK || b == Blocks.NETHERITE_BLOCK) return 0.05f;
        if (b == Blocks.OBSIDIAN || b == Blocks.CRYING_OBSIDIAN) return 0.4f;
        if (b == Blocks.STONE || b == Blocks.COBBLESTONE || b == Blocks.DEEPSLATE
                || b == Blocks.STONE_BRICKS || b == Blocks.BRICKS || b == Blocks.SANDSTONE) return 0.15f;
        if (b == Blocks.SAND || b == Blocks.RED_SAND || b == Blocks.GRAVEL
                || b == Blocks.DIRT || b == Blocks.GRASS_BLOCK) return 0.25f;
        return 0.1f;
    }
}
