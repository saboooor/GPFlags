package me.ryanhamshire.GPFlags.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BiomeBackupsTest {
    @TempDir Path folder;
    final Plugin plugin = mock(Plugin.class);
    final FakeGrid grid = new FakeGrid();
    BiomeBackups backups;
    final BiomeArea full = new BiomeArea(0, 15, -64, 319, 0, 15);
    final BiomeArea pair = new BiomeArea(-3, 2, -7, 4, 0, 3);
    static final String TARGET = "custom:gold";
    static final String SECOND = "minecraft:forest";

    @BeforeEach void setup() {
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        backups = new BiomeBackups(plugin);
    }

    Path dir() { return folder.resolve("biome-backups/42"); }
    Path file(int x, int z) { return dir().resolve(grid.id + "_" + x + "_" + z + ".yml"); }
    BiomeBackups.Job start(BiomeArea area) throws IOException {
        return backups.start(42, grid, area, area == null ? null : TARGET);
    }

    void finish(BiomeBackups.Job job) throws IOException {
        for (int step = 0; step < 200; step++) {
            int before = grid.loads;
            boolean done = job.step();
            assertTrue(grid.loads - before <= 1, "more than one chunk in a step");
            if (done) return;
        }
        fail("Job did not finish");
    }

    @Test void fullHeightChunkUsesOneWritePerQuartAndPreservesFirstSnapshot() throws Exception {
        finish(start(full));
        assertEquals(1536, grid.reads);
        assertEquals(1536, grid.writes);
        assertEquals(1536, grid.changed.size());
        assertEquals(List.of("0,0"), grid.refreshed);
        String original = Files.readString(file(0, 0));
        finish(backups.start(42, grid, full, SECOND));
        assertEquals(1536, grid.reads, "never sample the replacement");
        assertEquals(original, Files.readString(file(0, 0)));
        assertTrue(grid.changed.values().stream().allMatch(SECOND::equals));
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
        assertFalse(Files.exists(dir()));
        assertEquals(List.of("0,0", "0,0", "0,0"), grid.refreshed);
    }

    @Test void resizeRestoresReleasedCellsEvenWithinOneChunk() throws Exception {
        var before = new BiomeArea(-6, 5, -7, 4, -2, 3);
        finish(start(before));
        assertEquals(32, grid.changed.size());
        finish(start(pair));
        assertEquals(8, grid.changed.size());
        assertTrue(grid.changed.keySet().stream().allMatch(p -> p.z() == 0 && (p.x() == -4 || p.x() == 0)));
        assertFalse(Files.exists(file(-1, -1)));
        assertFalse(Files.exists(file(0, -1)));
        var expanded = new BiomeArea(-5, 20, -8, 8, 0, 3);
        finish(backups.start(42, grid, expanded, SECOND));
        assertEquals(40, grid.changed.size());
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
    }

    @Test void anyInvalidChunkStopsBeforeModifyingOrDeletingTheFirstOne() throws Exception {
        finish(start(pair));
        var before = Map.copyOf(grid.changed);
        int loads = grid.loads;
        Path later = file(0, 0);
        String original = Files.readString(later);
        for (String corruption : List.of("wrong-world", "wrong-chunk", "missing", "bad-coordinates",
                "overflow", "other-chunk", "below", "above", "missing-biome", "wrong-type", "invalid-yaml")) {
            var data = new YamlConfiguration();
            data.loadFromString(original);
            switch (corruption) {
                case "wrong-world" -> data.set("world", UUID.randomUUID().toString());
                case "wrong-chunk" -> data.set("chunk-x", 4);
                case "missing" -> data.set("cells", null);
                case "bad-coordinates" -> data.set("cells.0,1", SECOND);
                case "overflow" -> data.set("cells.4294967296,1,0", SECOND);
                case "other-chunk" -> data.set("cells.4,0,0", SECOND);
                case "below" -> data.set("cells.0,-17,0", SECOND);
                case "above" -> data.set("cells.0,80,0", SECOND);
                case "missing-biome" -> data.set("cells.0,1,0", "missing:removed");
                case "wrong-type" -> data.set("cells.0,1,0", 7);
            }
            String damaged = corruption.equals("invalid-yaml") ? "cells: [\n" : data.saveToString();
            Files.writeString(later, damaged);
            assertThrows(IOException.class, () -> finish(start(null)), corruption);
            assertEquals(before, grid.changed, corruption);
            assertEquals(loads, grid.loads);
            assertTrue(Files.exists(file(-1, 0)));
            assertEquals(damaged, Files.readString(later));
        }
        Files.writeString(later, original);
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
    }

    @Test void pendingChangeRecoversAfterInterruptedWriteAndRestoresTheTrueOriginal() throws Exception {
        grid.rejectWrite = 2;
        var job = start(pair);
        assertThrows(IllegalStateException.class, () -> finish(job));
        assertEquals(2, grid.changed.size());
        assertTrue(Files.exists(file(-1, 0)));
        backups = new BiomeBackups(plugin);
        var pending = backups.pending();
        assertEquals(1, pending.size());
        assertEquals(42, pending.get(0).id);
        assertEquals(grid.id, pending.get(0).world);
        assertEquals(TARGET, pending.get(0).target);
        grid.rejectWrite = -1;
        finish(start(pair));
        assertEquals(8, grid.changed.size());
        assertEquals(8, grid.reads);
        assertTrue(backups.pending().isEmpty());

        grid.rejectWrite = grid.writes + 6;
        assertThrows(IllegalStateException.class, () -> finish(start(null)));
        assertFalse(Files.exists(file(-1, 0)));
        assertTrue(Files.exists(file(0, 0)));
        assertEquals(2, grid.changed.size());
        backups = new BiomeBackups(plugin);
        assertNull(backups.pending().get(0).target);
        grid.rejectWrite = -1;
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
        assertFalse(Files.exists(dir()));
    }

    @Test void interruptedResizeNeverReplacesRetainedOriginals() throws Exception {
        finish(start(pair));
        String original = Files.readString(file(-1, 0));
        var smaller = new BiomeArea(-1, 0, 0, 0, 0, 0);
        grid.rejectWrite = grid.writes + 2;
        assertThrows(IllegalStateException.class, () -> finish(backups.start(42, grid, smaller, SECOND)));
        assertEquals(original, Files.readString(file(-1, 0)));
        grid.rejectWrite = -1;
        finish(backups.start(42, grid, smaller, SECOND));
        assertEquals(2, grid.changed.size());
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
    }

    @Test void failedChunkLoadRetainsOriginalAndJobForRetry() throws Exception {
        grid.refuseChunk = true;
        assertThrows(IOException.class, () -> finish(start(pair)));
        assertEquals(0, grid.reads);
        assertEquals(0, grid.writes);
        assertEquals(TARGET, backups.pending().get(0).target);
        grid.refuseChunk = false;
        finish(start(pair));
        grid.refuseChunk = true;
        String original = Files.readString(file(-1, 0));
        assertThrows(IOException.class, () -> finish(start(null)));
        assertEquals(8, grid.changed.size());
        assertEquals(original, Files.readString(file(-1, 0)));
        grid.refuseChunk = false;
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
    }

    @Test void refusesBrokenInputOrMissingStorageBeforeChangingWorld() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> backups.start(-1, grid, pair, TARGET));
        assertThrows(IOException.class, () -> backups.start(42, grid, pair, "invalid:removed"));
        assertThrows(IOException.class, () -> backups.start(42, grid, null, TARGET));
        assertThrows(IOException.class, () -> backups.start(42, grid, pair, null));
        assertThrows(IOException.class, () -> start(new BiomeArea(0, 0, -65, 50, 0, 0)));
        assertThrows(IOException.class, () -> start(new BiomeArea(0, 0, 0, 320, 0, 0)));
        Files.createDirectories(dir().getParent());
        Files.writeString(dir(), "read me");
        assertThrows(IOException.class, () -> start(pair));
        assertEquals("read me", Files.readString(dir()));
        Files.delete(dir());
        var job = start(pair);
        Files.createDirectories(file(-1, 0));
        assertThrows(IOException.class, job::step);
        assertEquals(0, grid.writes);
    }

    @Test void wrongWorldNeverStealsAnUnfinishedJob() throws Exception {
        var original = start(pair);
        var other = new FakeGrid();
        assertThrows(IOException.class, () -> backups.start(42, other, pair, SECOND));
        assertEquals(grid.id, backups.pending().get(0).world);
        finish(original);
        assertThrows(IOException.class, () -> finish(backups.start(42, other, null, null)));
        assertTrue(backups.pending().stream().noneMatch(p -> p.world.equals(other.id)));
        assertEquals(0, other.loads);
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
    }

    @Test void cancellingWhileAChunkLoadsCannotConsumeNewJobOrSnapshot() throws Exception {
        var change = start(pair);
        grid.onLoad = change::cancel;
        assertTrue(change.step());
        assertEquals(0, grid.writes);
        grid.onLoad = () -> {};
        finish(start(pair));
        var restore = start(null);
        grid.onLoad = restore::cancel;
        finish(restore);
        assertEquals(8, grid.changed.size());
        assertTrue(Files.exists(file(-1, 0)));
        assertEquals(1, backups.pending().size());
        grid.onLoad = () -> {};
        finish(start(null));
        assertTrue(grid.changed.isEmpty());
    }

    @Test void tamperingBetweenValidationAndRestoreKeepsDamagedFile() throws Exception {
        finish(start(pair));
        var restore = start(null);
        assertFalse(restore.step());
        assertFalse(restore.step());
        Files.writeString(file(-1, 0), "corrupt: true");
        assertThrows(IOException.class, restore::step);
        assertEquals("corrupt: true", Files.readString(file(-1, 0)));
        assertEquals(8, grid.changed.size());
        assertTrue(Files.exists(file(0, 0)));
    }

    record Point(int x, int y, int z) {
        String original() { return ((x + y + z) & 4) == 0 ? "minecraft:plains" : "custom:sand"; }
    }

    static final class FakeGrid implements BiomeGrid {
        final UUID id = UUID.randomUUID();
        final Map<Point, String> changed = new HashMap<>();
        final List<String> refreshed = new ArrayList<>();
        int reads, writes, loads;
        int rejectWrite = -1;
        boolean refuseChunk;
        Runnable onLoad = () -> {};

        @Override public UUID worldId() { return id; }
        @Override public int minHeight() { return -64; }
        @Override public int maxHeight() { return 320; }
        @Override public boolean registered(String biome) {
            return List.of(TARGET, SECOND, "minecraft:plains", "custom:sand").contains(biome);
        }
        @Override public void load(int x, int z) throws IOException {
            if (refuseChunk) throw new IOException("unavailable chunk");
            loads++;
            onLoad.run();
        }
        @Override public String read(int x, int y, int z) {
            reads++;
            var point = new Point(x, y, z);
            return changed.getOrDefault(point, point.original());
        }
        @Override public void write(int x, int y, int z, String name) {
            if (writes == rejectWrite) throw new IllegalStateException("interrupted");
            assertTrue(y >= minHeight() && y < maxHeight());
            assertEquals(0, (x | y | z) & 3);
            assertTrue(registered(name));
            writes++;
            var point = new Point(x, y, z);
            if (point.original().equals(name)) changed.remove(point);
            else changed.put(point, name);
        }
        @Override public void refresh(int x, int z) { refreshed.add(x + "," + z); }
    }
}
