package me.ryanhamshire.GPFlags.util;

import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.logging.Level;

/** Server-thread round robin. All claims share one chunk budget per tick. */
public final class BiomeQueue {
    private final Plugin plugin;
    private final Map<Long, Work> pending = new LinkedHashMap<>();
    private BukkitTask timer;

    public BiomeQueue(Plugin plugin) {
        this.plugin = plugin;
    }

    public boolean contains(long id) {
        return pending.containsKey(id);
    }

    public void submit(long id, BiomeBackups.Job job, LongConsumer progress, Consumer<Exception> failure) {
        if (timer == null) {
            timer = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
        Work previous = pending.put(id, new Work(job, progress, failure));
        if (previous != null) previous.job.cancel();
    }

    public void cancel(long id) {
        Work old = pending.remove(id);
        if (old != null) old.job.cancel();
        stopIfIdle();
    }

    public void cancelWorld(UUID world) {
        pending.values().removeIf(work -> {
            if (!world.equals(work.job.world())) return false;
            work.job.cancel();
            return true;
        });
        stopIfIdle();
    }

    public void stop() {
        pending.values().forEach(work -> work.job.cancel());
        pending.clear();
        stopIfIdle();
    }

    private void stopIfIdle() {
        if (timer != null && pending.isEmpty()) {
            timer.cancel();
            timer = null;
        }
    }

    private void tick() {
        if (pending.isEmpty()) return;
        Map.Entry<Long, Work> entry = pending.entrySet().iterator().next();
        long id = entry.getKey();
        Work work = entry.getValue();
        long before = work.job.completed();
        try {
            boolean finished = work.job.step();
            // Loading a chunk can synchronously invoke other plugin listeners
            // that unset the flag, replace the job, or unload this world.
            if (!pending.remove(id, work)) return;
            if (!finished) pending.put(id, work);
            if (work.job.completed() != before) {
                try {
                    work.progress.accept(work.job.completed());
                } catch (RuntimeException error) {
                    plugin.getLogger().log(Level.WARNING, "Biome progress message failed for claim " + id, error);
                }
            }
        } catch (IOException | RuntimeException error) {
            if (pending.remove(id, work)) {
                plugin.getLogger().log(Level.SEVERE, "Biome job stopped for claim " + id + ". Backups retained.", error);
                try {
                    work.failure.accept(error);
                } catch (RuntimeException messageError) {
                    plugin.getLogger().log(Level.WARNING, "Biome failure message failed for claim " + id, messageError);
                }
            } else {
                plugin.getLogger().log(Level.WARNING, "Biome job callback failed for claim " + id, error);
            }
        } finally {
            stopIfIdle();
        }
    }

    private static final class Work {
        final BiomeBackups.Job job;
        final LongConsumer progress;
        final Consumer<Exception> failure;

        Work(BiomeBackups.Job job, LongConsumer progress, Consumer<Exception> failure) {
            this.job = job;
            this.progress = progress;
            this.failure = failure;
        }
    }
}
