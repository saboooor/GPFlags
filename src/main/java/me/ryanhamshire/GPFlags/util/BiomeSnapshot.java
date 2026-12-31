package me.ryanhamshire.GPFlags.util;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** One chunk, compatible with existing biome-backups/<claim>/<world>_<x>_<z>.yml files. */
final class BiomeSnapshot {
    private final BiomeGrid grid;
    private final Path file;
    private final YamlConfiguration data;
    private final int chunkX, chunkZ;
    private final List<Cell> cells = new ArrayList<>();

    private BiomeSnapshot(BiomeGrid grid, Path file, YamlConfiguration data, int chunkX, int chunkZ) {
        this.grid = grid;
        this.file = file;
        this.data = data;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
    }

    private static String filename(BiomeGrid grid, int chunkX, int chunkZ) {
        return grid.worldId() + "_" + chunkX + "_" + chunkZ + ".yml";
    }

    static BiomeSnapshot read(BiomeGrid grid, Path file) throws IOException {
        YamlConfiguration data;
        try {
            data = AtomicFiles.yaml(file);
        } catch (IllegalStateException error) {
            throw new IOException("Invalid biome backup " + file, error);
        }
        int chunkX = data.getInt("chunk-x");
        int chunkZ = data.getInt("chunk-z");
        ConfigurationSection section = data.getConfigurationSection("cells");
        if (!grid.worldId().toString().equals(data.getString("world"))
                || !data.isInt("chunk-x") || !data.isInt("chunk-z")
                || !filename(grid, chunkX, chunkZ).equals(file.getFileName().toString())
                || section == null || section.getKeys(false).isEmpty()) {
            throw new IOException("Invalid biome backup header or missing cells in " + file);
        }

        BiomeSnapshot snapshot = new BiomeSnapshot(grid, file, data, chunkX, chunkZ);
        for (String key : section.getKeys(false)) {
            String name = section.getString(key);
            if (!section.isString(key) || !grid.registered(name)) {
                throw new IOException("Unregistered biome at " + key + " in " + file);
            }
            snapshot.cells.add(snapshot.parseCell(key, name));
        }
        return snapshot;
    }

    private Cell parseCell(String key, String name) throws IOException {
        String[] parts = key.split(",", -1);
        try {
            if (parts.length == 3) {
                int x = Integer.parseInt(parts[0]);
                int y = Integer.parseInt(parts[1]);
                int z = Integer.parseInt(parts[2]);
                if (key.equals(x + "," + y + "," + z)
                        && x >> 2 == chunkX && z >> 2 == chunkZ
                        && (x << 2) >> 2 == x && (z << 2) >> 2 == z
                        && y >= grid.minHeight() >> 2 && y <= (grid.maxHeight() - 1) >> 2) {
                    return new Cell(key, x, y, z, name);
                }
            }
        } catch (NumberFormatException error) {
            throw new IOException("Invalid cell " + key + " in " + file, error);
        }
        throw new IOException("Cell outside its chunk or world: " + key + " in " + file);
    }

    static void capture(BiomeGrid grid, Path folder, int chunkX, int chunkZ, BiomeArea area) throws IOException {
        Path file = folder.resolve(filename(grid, chunkX, chunkZ));
        YamlConfiguration data;
        if (Files.notExists(file)) {
            data = new YamlConfiguration();
            data.set("world", grid.worldId().toString());
            data.set("chunk-x", chunkX);
            data.set("chunk-z", chunkZ);
            data.createSection("cells");
        } else {
            data = read(grid, file).data;
        }
        ConfigurationSection cells = data.getConfigurationSection("cells");
        int before = cells.getKeys(false).size();
        area.visit(chunkX, chunkZ, (x, y, z) -> {
            String key = x + "," + y + "," + z;
            if (!cells.contains(key)) {
                String name = grid.read(x << 2, Math.max(grid.minHeight(), y << 2), z << 2);
                if (name == null || !grid.registered(name)) throw new IllegalStateException("Unknown biome at " + key);
                cells.set(key, name);
            }
        });
        if (cells.getKeys(false).size() != before) AtomicFiles.write(file, data.saveToString());
    }

    boolean needsRestore(BiomeArea keep) {
        return keep == null || cells.stream().anyMatch(cell -> !keep.contains(cell.x, cell.y, cell.z));
    }

    void restoreOutside(BiomeArea keep, BooleanSupplier cancelled) throws IOException {
        if (!needsRestore(keep)) return;
        grid.load(chunkX, chunkZ);
        if (cancelled.getAsBoolean()) return;
        int remaining = 0;
        for (Cell cell : cells) {
            if (keep != null && keep.contains(cell.x, cell.y, cell.z)) {
                remaining++;
                continue;
            }
            grid.write(cell.x << 2, Math.max(grid.minHeight(), cell.y << 2), cell.z << 2, cell.name);
            data.set("cells." + cell.key, null);
        }
        grid.refresh(chunkX, chunkZ);
        if (cancelled.getAsBoolean()) return;
        if (remaining == 0) Files.delete(file);
        else AtomicFiles.write(file, data.saveToString());
    }

    private static final class Cell {
        final String key, name;
        final int x, y, z;

        Cell(String key, int x, int y, int z, String name) {
            this.key = key;
            this.x = x;
            this.y = y;
            this.z = z;
            this.name = name;
        }
    }
}
