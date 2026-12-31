package me.ryanhamshire.GPFlags.util;

import org.bukkit.Server;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static me.ryanhamshire.GPFlags.util.BiomeBackupsTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BiomeQueueTest {
    @TempDir Path folder;
    final Plugin plugin = mock(Plugin.class);
    final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    final BukkitTask task = mock(BukkitTask.class);
    final BiomeArea pair = new BiomeArea(-3, 2, -7, 4, 0, 3);
    final FakeGrid a = new FakeGrid();
    final FakeGrid b = new FakeGrid();
    final List<String> progress = new ArrayList<>();
    final List<Exception> failures = new ArrayList<>();
    final BiomeQueue queue = new BiomeQueue(plugin);
    BiomeBackups backups;
    Runnable tick;

    @BeforeEach void setup() {
        Server server = mock(Server.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L))).thenAnswer(call -> {
            tick = call.getArgument(1);
            return task;
        });
        backups = new BiomeBackups(plugin);
    }

    void submit(long id, FakeGrid grid) throws Exception {
        queue.submit(id, backups.start(id, grid, pair, TARGET),
                completed -> progress.add(id + "-" + completed), failures::add);
    }

    @Test void oneTimerAndOneChunkForAllClaimsPerTick() throws Exception {
        submit(42, a);
        submit(99, b);
        verify(scheduler).runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L));
        for (int i = 1; i <= 4; i++) {
            tick.run();
            assertEquals(i, a.loads + b.loads);
        }
        assertEquals(List.of("42-1", "99-1", "42-2", "99-2"), progress);
        assertTrue(failures.isEmpty());
        verify(task).cancel();
        assertTrue(backups.pending().isEmpty());
    }

    @Test void cancellingOneWorldLeavesTheOtherRunningAndRestartable() throws Exception {
        submit(42, a);
        submit(99, b);
        tick.run();
        queue.cancelWorld(a.id);
        assertFalse(queue.contains(42));
        assertTrue(queue.contains(99));
        tick.run();
        tick.run();
        assertEquals(List.of("42-1", "99-1", "99-2"), progress);
        assertEquals(1, backups.pending().size());
        assertEquals(42, backups.pending().get(0).id);
        verify(task).cancel();
        submit(42, a);
        queue.stop();
        assertFalse(queue.contains(42));
        verify(task, times(2)).cancel();
        verify(scheduler, times(2)).runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L));
        assertEquals(1, backups.pending().size());
    }

    @Test void aFailedJobCannotCancelAnotherClaim() throws Exception {
        submit(42, a);
        a.rejectWrite = 1;
        submit(99, b);
        tick.run();
        tick.run();
        tick.run();
        assertEquals(List.of("99-1", "99-2"), progress);
        assertEquals(1, failures.size());
        verify(task).cancel();
        assertEquals(1, backups.pending().size());
    }

    @Test void aReentrantReplacementKeepsItsPlaceAndItsOwnMarker() throws Exception {
        submit(42, a);
        a.onLoad = () -> {
            a.onLoad = () -> {};
            var replacement = assertDoesNotThrow(() -> backups.start(42, a, pair, SECOND));
            queue.submit(42, replacement, n -> progress.add("second-" + n), failures::add);
        };
        tick.run();
        assertTrue(queue.contains(42));
        assertEquals(SECOND, backups.pending().get(0).target);
        assertEquals(0, a.writes);
        tick.run();
        tick.run();
        assertEquals(List.of("second-1", "second-2"), progress);
        assertEquals(8, a.writes);
        assertTrue(a.changed.values().stream().allMatch(SECOND::equals));
        assertTrue(failures.isEmpty());
        verify(task).cancel();
    }

    @Test void progressFailureDoesNotStrandTheSecondChunk() throws Exception {
        queue.submit(42, backups.start(42, a, pair, TARGET), n -> {
            throw new IllegalStateException("player disconnected");
        }, failures::add);
        tick.run();
        tick.run();
        assertEquals(8, a.writes);
        assertTrue(failures.isEmpty());
        verify(task).cancel();
    }
}
