package me.ryanhamshire.GPFlags.util;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BiomeAreaTest {
    record Cell(int x, int y, int z) {}

    @Test void chunkIterationExactlyMatchesBlockCoverageAcrossSignedBoundaries() {
        Random random = new Random(441);
        for (int trial = 0; trial < 1000; trial++) {
            int x0 = random.nextInt(-64, 64), x1 = x0 + random.nextInt(25);
            int z0 = random.nextInt(-64, 64), z1 = z0 + random.nextInt(25);
            int y0 = random.nextInt(-64, 300), y1 = y0 + random.nextInt(21);
            var area = new BiomeArea(x0, x1, y0, y1, z0, z1);
            Set<Cell> expected = new HashSet<>();
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    for (int y = y0; y <= y1; y++) {
                        expected.add(new Cell(Math.floorDiv(x, 4), Math.floorDiv(y, 4), Math.floorDiv(z, 4)));
                    }
                }
            }
            long chunks = (Math.floorDiv(x1, 16) - Math.floorDiv(x0, 16) + 1L)
                    * (Math.floorDiv(z1, 16) - Math.floorDiv(z0, 16) + 1L);
            assertEquals(chunks, area.chunks());
            Set<Cell> actual = new HashSet<>();
            for (long i = 0; i < chunks; i++) {
                int cx = area.chunkX(i), cz = area.chunkZ(i);
                area.visit(cx, cz, (x, y, z) -> {
                    assertTrue(area.contains(x, y, z));
                    assertEquals(cx, Math.floorDiv(x, 4));
                    assertEquals(cz, Math.floorDiv(z, 4));
                    assertTrue(actual.add(new Cell(x, y, z)), "duplicate cell");
                });
            }
            assertEquals(expected, actual);
        }
    }

    @Test void largeClaimsUseLongCountsWithoutAllocatingOneTaskPerChunk() {
        var area = new BiomeArea(-30_000_000, 29_999_999, -64, 319, -30_000_000, 29_999_999);
        assertEquals(14_062_500_000_000L, area.chunks());
        assertEquals(-1_875_000, area.chunkX(0));
        assertEquals(-1_875_000, area.chunkZ(0));
        assertEquals(1_874_999, area.chunkX(area.chunks() - 1));
        assertEquals(1_874_999, area.chunkZ(area.chunks() - 1));
        assertThrows(IllegalArgumentException.class, () -> new BiomeArea(0, 0, -64, -65, 0, 0));
    }
}
