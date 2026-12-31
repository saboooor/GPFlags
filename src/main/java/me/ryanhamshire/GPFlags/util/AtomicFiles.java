package me.ryanhamshire.GPFlags.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Replace settings and biome snapshots only after writing the complete new document. */
public final class AtomicFiles {
    private AtomicFiles() {}

    public static String read(Path file) throws IOException {
        if (Files.notExists(file)) return "";
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(file))).toString();
    }

    public static YamlConfiguration yaml(Path file) {
        YamlConfiguration data = new YamlConfiguration();
        try {
            data.loadFromString(read(file));
            return data;
        } catch (IOException | InvalidConfigurationException error) {
            throw new IllegalStateException("Could not read " + file + ". The file was left unchanged.", error);
        }
    }

    public static void write(Path file, String content) throws IOException {
        Path target = file.toAbsolutePath();
        Path parent = Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(parent, target.getFileName().toString() + ".", ".tmp");
        try {
            Files.write(temporary, content.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
