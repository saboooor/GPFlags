package me.ryanhamshire.GPFlags.util;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Biome;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-thread access to one world's biome grid. Positions here are block coordinates. */
public interface BiomeGrid {
    UUID worldId();
    int minHeight();
    int maxHeight();
    boolean registered(String name);
    void load(int chunkX, int chunkZ) throws IOException;
    String read(int x, int y, int z);
    void write(int x, int y, int z, String biome);
    void refresh(int chunkX, int chunkZ);

    static BiomeGrid of(World world, BiomeUpdates updates) {
        return new BiomeGrid() {
            private final Map<String, Biome> resolved = new HashMap<>();

            private Biome lookup(String name) {
                return resolved.computeIfAbsent(name, value -> {
                    NamespacedKey key = NamespacedKey.fromString(value);
                    return key == null ? null : Registry.BIOME.get(key);
                });
            }

            @Override public UUID worldId() { return world.getUID(); }
            @Override public int minHeight() { return Util.getMinHeight(world); }
            @Override public int maxHeight() { return Util.getMaxHeight(world); }
            @Override public boolean registered(String name) { return lookup(name) != null; }

            @Override public void load(int x, int z) throws IOException {
                // Access the chunk for this tick without holding a persistent load ticket.
                if (!world.isChunkLoaded(x, z) && !world.getChunkAt(x, z, true).isLoaded()) {
                    throw new IOException("Could not load chunk " + x + "," + z);
                }
            }

            @Override public String read(int x, int y, int z) {
                return world.getBiome(x, y, z).getKey().toString();
            }

            @Override public void write(int x, int y, int z, String name) {
                world.setBiome(x, y, z, lookup(name));
            }

            @Override public void refresh(int x, int z) {
                updates.send(world, x, z);
            }
        };
    }
}
