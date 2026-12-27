package com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.FILE_JOURNAL_SUFFIX;
import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.TEMPORARY_SUFFIX;

final class JournalFormat {

    static final int MAX_PARTICIPANTS = 16_384;

    private static final int VERSION = 1;
    private static final int MAX_PATH_BYTES = 32768;

    private JournalFormat() {}

    static int maximumFor(Path journal) {
        return journal.getFileName().toString().endsWith(FILE_JOURNAL_SUFFIX)
            ? JournalFile.MAX_FILE_BYTES
            : JournalFile.MAX_RESTART_CACHE_BYTES;
    }

    static byte[] encodePendingWrite(Path marker, byte[] previous, byte[] candidate) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(VERSION);
            output.writeUTF(marker.toString());
            writeBytes(output, previous);
            writeBytes(output, candidate);
        }
        return bytes.toByteArray();
    }

    static byte[] encodeMarker(Collection<Path> participants) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(VERSION);
            output.writeInt(participants.size());
            for (Path participant : participants) {
                output.writeUTF(participant.toString());
            }
        }
        return bytes.toByteArray();
    }

    static PendingWrite readPendingWrite(Path file, int maximum) throws IOException {
        byte[] bytes;
        try {
            if (Files.size(file) > 2L * maximum + MAX_PATH_BYTES + 32) {
                throw new IOException("Restart cache transaction exceeds size limit");
            }
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException | NotDirectoryException _) {
            return null;
        }

        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (input.readInt() != VERSION) {
                throw new IOException("Unsupported restart cache transaction version");
            }

            Path marker = Path.of(input.readUTF());
            byte[] previous = readBytes(input, maximum);
            byte[] candidate = readBytes(input, maximum);

            if (input.available() != 0) {
                throw new IOException("Trailing restart cache transaction data");
            }

            return new PendingWrite(marker, previous, candidate);
        }
    }

    /** Returns the participants of a commit marker, or {@code null} when the marker does not exist. */
    @SuppressWarnings("java:S1168")
    static List<Path> readParticipants(Path marker) throws IOException {
        byte[] bytes;
        try {
            if (Files.size(marker) > (long) MAX_PARTICIPANTS * MAX_PATH_BYTES + 8) {
                throw new IOException("Restart cache commit marker exceeds size limit");
            }
            bytes = Files.readAllBytes(marker);
        } catch (NoSuchFileException | NotDirectoryException _) {
            return null;
        }

        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = input.readInt();
            int count = input.readInt();
            if (version != VERSION || count < 1 || count > MAX_PARTICIPANTS) {
                throw new IOException("Invalid restart cache commit marker");
            }

            List<Path> participants = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                participants.add(Path.of(input.readUTF()));
            }

            if (input.available() != 0) {
                throw new IOException("Trailing restart cache commit marker data");
            }

            return participants;
        }
    }

    static boolean committed(Path marker) throws IOException {
        return readParticipants(marker) != null;
    }

    @SuppressWarnings("java:S1181")
    static void atomicWrite(Path target, byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + TEMPORARY_SUFFIX);

        try {
            try (FileChannel channel = FileChannel.open(
                temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    if (channel.write(buffer) <= 0) {
                        throw new IOException("No progress writing restart cache file: " + target);
                    }
                }
                channel.force(true);
            }

            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    @SuppressWarnings("java:S1168")
    private static byte[] readBytes(DataInputStream input, int maximum) throws IOException {
        int length = input.readInt();
        if (length == -1) {
            return null;
        }

        if (length < 0 || length > maximum || length > input.available()) {
            throw new IOException("Invalid restart cache payload length");
        }

        return input.readNBytes(length);
    }

    private static void writeBytes(DataOutputStream output, byte[] bytes) throws IOException {
        output.writeInt(bytes == null ? -1 : bytes.length);
        if (bytes != null) {
            output.write(bytes);
        }
    }
}
