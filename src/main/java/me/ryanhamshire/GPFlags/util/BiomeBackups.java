package me.ryanhamshire.GPFlags.util;

import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Durable, per-claim snapshots of the biome cells actually overwritten. */
public final class BiomeBackups {
    private static final String MARKER = "pending";
    private final Path directory;
    private final Logger logger;
    private final BiomeUpdates updates;

    public BiomeBackups(Plugin plugin) {
        this.directory = plugin.getDataFolder().toPath().resolve("biome-backups");
        this.logger = plugin.getLogger();
        this.updates = new BiomeUpdates(plugin);
    }

    public BiomeGrid grid(World world) {
        return BiomeGrid.of(world, updates);
    }

    private Path folder(long id) {
        if (id < 0) throw new IllegalArgumentException("Missing claim ID");
        return directory.resolve(Long.toString(id));
    }

    public void capture(long claimId, World world, int chunkX, int chunkZ,
                        int minX, int maxX, int minY, int maxY, int minZ, int maxZ) throws IOException {
        BiomeSnapshot.capture(grid(world), folder(claimId), chunkX, chunkZ,
                new BiomeArea(minX, maxX, minY, maxY, minZ, maxZ));
    }

    /** Compatibility entry point for callers that explicitly request a synchronous restore. */
    public void restore(long claimId, World world) throws IOException {
        if (Files.notExists(folder(claimId))) return;
        if (world == null) throw new IOException("Claim world is unavailable");
        Job job = start(claimId, grid(world), null, null);
        while (!job.step()) {
            // The plugin itself runs these steps from one shared scheduler.
        }
    }

    public boolean hasBackup(long claimId) {
        return !Files.notExists(folder(claimId));
    }

    /** A null target means restore the complete claim. Otherwise restore only
     * released cells, then apply the new biome within the current bounds. */
    public Job start(long claimId, BiomeGrid grid, BiomeArea area, String target) throws IOException {
        if ((area == null) != (target == null) || (target != null && (!grid.registered(target) || !area.fits(grid)))) {
            throw new IOException("Invalid biome change for claim " + claimId);
        }
        Path dir = folder(claimId);
        if (Files.isSymbolicLink(dir) || Files.isSymbolicLink(dir.resolve(MARKER))) {
            throw new IOException("Unexpected link in " + dir);
        }
        if (!Files.notExists(dir.resolve(MARKER))) {
            try {
                if (!new Pending(dir).world.equals(grid.worldId())) {
                    throw new IOException("Different world in pending biome change for claim " + claimId);
                }
            } catch (RuntimeException error) {
                throw new IOException("Invalid pending biome change for claim " + claimId, error);
            }
        }
        Job job = new Job(dir, grid, area, target);
        YamlConfiguration marker = new YamlConfiguration();
        marker.set("world", grid.worldId().toString());
        marker.set("action", target == null ? "restore" : "change");
        if (target != null) marker.set("biome", target);
        AtomicFiles.write(dir.resolve(MARKER), marker.saveToString());
        return job;
    }

    public static final class Pending {
        public final long id;
        public final UUID world;
        public final String target;

        private Pending(Path dir) {
            id = Long.parseLong(dir.getFileName().toString());
            YamlConfiguration data = AtomicFiles.yaml(dir.resolve(MARKER));
            world = UUID.fromString(data.getString("world"));
            target = data.getString("biome");
            String action = data.getString("action");
            if (!world.toString().equals(data.getString("world"))
                    || (target != null && (!data.isString("biome") || target.isEmpty()))
                    || id < 0 || !Long.toString(id).equals(dir.getFileName().toString())
                    || !(target == null ? "restore" : "change").equals(action)) {
                throw new IllegalArgumentException("Invalid pending action");
            }
        }
    }

    public List<Pending> pending() throws IOException {
        List<Pending> result = new ArrayList<>();
        if (Files.notExists(directory)) return result;
        try (Stream<Path> dirs = Files.list(directory)) {
            dirs.filter(path -> !Files.isSymbolicLink(path) && Files.isRegularFile(path.resolve(MARKER))).forEach(dir -> {
                try {
                    result.add(new Pending(dir));
                } catch (RuntimeException error) {
                    logger.log(Level.SEVERE, "Cannot read pending biome change in " + dir, error);
                }
            });
        }
        return result;
    }

    /** Retain file names, never the complete set of cells or a task per chunk.
     * Check every old snapshot before the first write. Re-read on restore so
     * a damaged replacement file also fails safely. */
    public static final class Job {
        private final Path dir;
        private final BiomeGrid grid;
        private final BiomeArea area;
        private final String target;
        private final Deque<Path> validate = new ArrayDeque<>();
        private final Deque<Path> restore = new ArrayDeque<>();
        private long completed;
        private boolean cancelled;
        private boolean finished;

        private Job(Path dir, BiomeGrid grid, BiomeArea area, String target) throws IOException {
            this.dir = dir;
            this.grid = grid;
            this.area = area;
            this.target = target;
            if (!Files.notExists(dir)) {
                try (Stream<Path> files = Files.list(dir)) {
                    files.filter(file -> file.getFileName().toString().endsWith(".yml"))
                            .sorted().forEach(validate::add);
                }
                String prefix = grid.worldId() + "_";
                for (Path file : validate) {
                    if (Files.isSymbolicLink(file) || !file.getFileName().toString().startsWith(prefix)) {
                        throw new IOException("Unexpected snapshot for claim " + dir + ": " + file);
                    }
                }
            }
        }

        public long completed() { return completed; }
        public long total() { return area == null ? 0 : area.chunks(); }
        public UUID world() { return grid.worldId(); }
        public void cancel() { cancelled = true; }

        public boolean step() throws IOException {
            if (cancelled || finished) return true;
            if (!validate.isEmpty()) {
                Path file = validate.getFirst();
                if (BiomeSnapshot.read(grid, file).needsRestore(area)) restore.add(file);
                validate.removeFirst();
            } else if (!restore.isEmpty()) {
                BiomeSnapshot.read(grid, restore.getFirst()).restoreOutside(area, () -> cancelled);
                restore.removeFirst();
            } else if (completed < total()) {
                int chunkX = area.chunkX(completed);
                int chunkZ = area.chunkZ(completed);
                grid.load(chunkX, chunkZ);
                if (cancelled) return true;
                BiomeSnapshot.capture(grid, dir, chunkX, chunkZ, area);
                area.visit(chunkX, chunkZ, (x, y, z) ->
                        grid.write(x << 2, Math.max(grid.minHeight(), y << 2), z << 2, target));
                grid.refresh(chunkX, chunkZ);
                completed++;
            }
            if (cancelled) return true;
            if (!validate.isEmpty() || !restore.isEmpty() || completed < total()) return false;
            Files.deleteIfExists(dir.resolve(MARKER));
            boolean empty;
            try (Stream<Path> files = Files.list(dir)) {
                empty = !files.findAny().isPresent();
            }
            if (empty) Files.delete(dir);
            finished = true;
            return true;
        }
    }
}
