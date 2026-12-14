package com.createnuclearindustrys;

/**
 * One-group neutron diffusion over the inside of a reactor, solved by power iteration.
 * Fuel only fissions well with moderator (water) next to it, boron absorbs strongly and the
 * vessel walls reflect part of what reaches them. Gives k, the multiplication factor, and
 * how the flux is spread over the cells.
 */
final class ReactorCore {

    static final byte EMPTY = 0, WATER = 1, FUEL = 2, BORON = 3;
    /** Outside a shaped vessel's floor plan: not part of the core, and a wall to the cells beside it. */
    static final byte OUTSIDE = 4;

    private static final float NU_SIGMA_F = 2.2f;
    /**
     * MOX: plutonium takes up far more thermal neutrons than uranium and fissions more of them,
     * so the neutrons are used up in the fuel before they reach the rods and the poison in the
     * water: the control rods are worth less. The two together leave a fresh core's k about where
     * uranium has it.
     */
    static final float MOX_FISSION = 1.43f, MOX_ABSORB = 2f;
    private static final float ABSORB_FUEL = 0.8f, ABSORB_BORON = 6f, ABSORB_WATER = 0.8f;
    /** Share of the flux reaching a wall that comes back. */
    private static final float ALBEDO = 0.5f;
    /** Moderating neighbours a fuel cell needs to fission at its best. */
    private static final float FULL_MODERATION = 3f;
    private static final int ITERATIONS = 60;

    record Solution(float k, float[] flux) {}

    private ReactorCore() {}

    /**
     * {@code density} is the water's, 0 to 1: hot or boiling water moderates less. {@code boron}
     * is the share of each water cell taken by a rod part way in, 0 to 1. {@code strength} is how
     * strongly each fuel cell still fissions as it burns up, 1 when fresh; null for all fresh.
     * {@code mox} marks MOX fuel cells; null for none.
     */
    static Solution solve(byte[] cells, float[] boron, float[] strength, int nx, int ny, int nz, float density) {
        return solve(cells, boron, strength, null, nx, ny, nz, density);
    }

    static Solution solve(byte[] cells, float[] boron, float[] strength, boolean[] mox, int nx, int ny, int nz, float density) {
        int n = cells.length;
        float[] fission = new float[n], absorb = new float[n], flux = new float[n], source = new float[n];
        // Six neighbours per cell, flat, in the order +x -x +y -y +z -z; -1 for a wall
        int[] near = new int[n * 6];
        for (int i = 0; i < n; i++) {
            int x = i / (ny * nz), y = i / nz % ny, z = i % nz;
            int b = i * 6;
            near[b] = x + 1 < nx ? i + ny * nz : -1;
            near[b + 1] = x > 0 ? i - ny * nz : -1;
            near[b + 2] = y + 1 < ny ? i + nz : -1;
            near[b + 3] = y > 0 ? i - nz : -1;
            near[b + 4] = z + 1 < nz ? i + 1 : -1;
            near[b + 5] = z > 0 ? i - 1 : -1;
            for (int d = 0; d < 6; d++) if (near[b + d] >= 0 && cells[near[b + d]] == OUTSIDE) near[b + d] = -1;
            flux[i] = cells[i] == OUTSIDE ? 0f : 1f;
        }
        for (int i = 0; i < n; i++) {
            switch (cells[i]) {
                case WATER -> absorb[i] = ABSORB_WATER * density * (1f - boron[i]) + ABSORB_BORON * boron[i];
                case BORON -> absorb[i] = ABSORB_BORON;
                case FUEL -> {
                    float moderation = 0;
                    for (int d = 0; d < 6; d++) {
                        int j = near[i * 6 + d];
                        if (j >= 0 && cells[j] == WATER) moderation += density * (1f - boron[j]);
                    }
                    boolean isMox = mox != null && mox[i];
                    fission[i] = NU_SIGMA_F * Math.min(1f, moderation / FULL_MODERATION) * (strength == null ? 1f : strength[i])
                            * (isMox ? MOX_FISSION : 1f);
                    absorb[i] = ABSORB_FUEL * (isMox ? MOX_ABSORB : 1f);
                }
                // A dry cell can still hold part of a rod
                default -> absorb[i] = ABSORB_BORON * boron[i];
            }
        }
        float k = 1f;
        for (int it = 0; it < ITERATIONS; it++) {
            float before = 0;
            for (int i = 0; i < n; i++) {
                source[i] = fission[i] * flux[i];
                before += source[i];
            }
            if (before <= 0) return new Solution(0f, new float[n]);
            for (int sweep = 0; sweep < 3; sweep++) {
                for (int i = 0; i < n; i++) {
                    if (cells[i] == OUTSIDE) continue;
                    float sum = 0;
                    for (int d = i * 6, end = d + 6; d < end; d++) {
                        int j = near[d];
                        sum += j >= 0 ? flux[j] : ALBEDO * flux[i];
                    }
                    flux[i] = (sum + source[i] / k) / (6f + absorb[i]);
                }
            }
            float after = 0;
            for (int i = 0; i < n; i++) after += fission[i] * flux[i];
            k *= after / before;
        }
        return new Solution(k, flux);
    }
}
