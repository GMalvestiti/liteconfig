package com.gmalvestiti.minecraft.liteconfig.internal.persistence;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/**
 * Persists the server identity used to select restart-sync caches across sessions. The id lives in
 * the world's own directory, so integrated servers get one id per world.
 */
public final class ServerIdStore {

    private static final String SERVER_ID_FILE = "server-id";

    private ServerIdStore() {}

    /**
     * Reads or creates the world's identity, repairing malformed content.
     *
     * @param worldRoot the world directory, or {@code null} for a session-only identity
     * @return the persisted identity, or a random session identity when persistence fails after logging
     */
    public static UUID load(Path worldRoot) {
        if (worldRoot == null) {
            return UUID.randomUUID();
        }

        Path file = worldRoot.resolve(LiteConfigCommon.MOD_ID).resolve(SERVER_ID_FILE);
        try {
            Files.createDirectories(file.getParent());
            return createOrRead(file);
        } catch (IOException | IllegalArgumentException failure) {
            LiteConfigCommon.error("Failed to load the server id; restart-sync caching is limited to this session", failure);
            return UUID.randomUUID();
        }
    }

    private static UUID createOrRead(Path file) throws IOException {
        UUID id = UUID.randomUUID();
        try {
            Files.writeString(file, id.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            return id;
        } catch (FileAlreadyExistsException _) {
            return readOrRepair(file);
        }
    }

    private static UUID readOrRepair(Path file) throws IOException {
        try {
            return UUID.fromString(Files.readString(file, StandardCharsets.UTF_8).strip());
        } catch (IllegalArgumentException malformed) {
            LiteConfigCommon.error("Failed to parse the server id; replacing the malformed value", malformed);
            UUID repaired = UUID.randomUUID();
            writeAtomically(file, repaired);
            return repaired;
        }
    }

    @SuppressWarnings("java:S1181")
    private static void writeAtomically(Path file, UUID id) throws IOException {
        Path temporary = file.resolveSibling(file.getFileName() + "." + UUID.randomUUID() + ".tmp");

        try {
            writeDurably(temporary, file, id);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private static void writeDurably(Path temporary, Path target, UUID id) throws IOException {
        try (FileChannel channel = FileChannel.open(
            temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {

            ByteBuffer buffer = StandardCharsets.UTF_8.encode(id.toString());
            while (buffer.hasRemaining()) {
                if (channel.write(buffer) <= 0) {
                    throw new IOException("No progress writing server id file: " + target);
                }
            }

            channel.force(true);
        }
    }
}
