package me.ryanhamshire.GPFlags.util;

/** Inclusive claim bounds in the 4x4x4 cells used by the biome container.
 * Arithmetic shifts give floor division even on the negative side of the world. */
public final class BiomeArea {
    private final int minX, maxX, minY, maxY, minZ, maxZ;
    private final long rows;

    public BiomeArea(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        if (minX > maxX || minY > maxY || minZ > maxZ) throw new IllegalArgumentException("Empty biome area");
        this.minX = minX >> 2;
        this.maxX = maxX >> 2;
        this.minY = minY >> 2;
        this.maxY = maxY >> 2;
        this.minZ = minZ >> 2;
        this.maxZ = maxZ >> 2;
        rows = (long) (maxZ >> 4) - (minZ >> 4) + 1;
    }

    public long chunks() {
        return ((long) (maxX >> 2) - (minX >> 2) + 1) * rows;
    }

    public int chunkX(long index) { return (int) ((minX >> 2) + index / rows); }
    public int chunkZ(long index) { return (int) ((minZ >> 2) + index % rows); }

    boolean fits(BiomeGrid grid) {
        return minY >= grid.minHeight() >> 2 && maxY <= (grid.maxHeight() - 1) >> 2;
    }

    boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    interface Visitor {
        void accept(int x, int y, int z);
    }

    void visit(int chunkX, int chunkZ, Visitor visitor) {
        int startX = chunkX << 2;
        int startZ = chunkZ << 2;
        for (int x = Math.max(minX, startX); x <= Math.min(maxX, startX + 3); x++) {
            for (int z = Math.max(minZ, startZ); z <= Math.min(maxZ, startZ + 3); z++) {
                for (int y = minY; y <= maxY; y++) visitor.accept(x, y, z);
            }
        }
    }
}
