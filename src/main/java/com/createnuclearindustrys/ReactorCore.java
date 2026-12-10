package com.createnuclearindustrys;

/**
 * One-group neutron diffusion over the inside of a reactor, solved by power iteration.
 * Fuel only fissions well with moderator (water) next to it, boron absorbs strongly and the
 * vessel walls reflect part of what reaches them. Gives k, the multiplication factor, and
 * how the flux is spread over the cells.
 */
final class ReactorCore {

    static final byte EMPTY = 0, WATER = 1, FUEL = 2, BORON = 3;

    private static final float NU_SIGMA_F = 2.2f;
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
     * is the share of each water cell taken by a rod part way in, 0 to 1.
     */
    static Solution solve(byte[] cells, float[] boron, int nx, int ny, int nz, float density) {
        int n = cells.length;
        float[] fission = new float[n], absorb = new float[n], flux = new float[n], source = new float[n];
        int[][] near = new int[n][];
        for (int i = 0; i < n; i++) {
            int x = i / (ny * nz), y = i / nz % ny, z = i % nz;
            int[] list = new int[6];
            int count = 0;
            int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            for (int[] d : dirs) {
                int ax = x + d[0], ay = y + d[1], az = z + d[2];
                list[count++] = ax < 0 || ay < 0 || az < 0 || ax >= nx || ay >= ny || az >= nz
                        ? -1 : (ax * ny + ay) * nz + az;
            }
            near[i] = list;
            flux[i] = 1f;
        }
        for (int i = 0; i < n; i++) {
            switch (cells[i]) {
                case WATER -> absorb[i] = ABSORB_WATER * density * (1f - boron[i]) + ABSORB_BORON * boron[i];
                case BORON -> absorb[i] = ABSORB_BORON;
                case FUEL -> {
                    float moderation = 0;
                    for (int j : near[i]) if (j >= 0 && cells[j] == WATER) moderation += density * (1f - boron[j]);
                    fission[i] = NU_SIGMA_F * Math.min(1f, moderation / FULL_MODERATION);
                    absorb[i] = ABSORB_FUEL;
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
                    float sum = 0;
                    for (int j : near[i]) sum += j >= 0 ? flux[j] : ALBEDO * flux[i];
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
