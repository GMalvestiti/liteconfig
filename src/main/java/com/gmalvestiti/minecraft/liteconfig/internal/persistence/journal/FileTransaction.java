package com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.JournalFormat.PendingWrite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.COMMIT_MARKER_SUFFIX;

/**
 * Crash-safe write of one or more {@link JournalFile}s that either all take effect or none do.
 */
public final class FileTransaction {

    public static final int MAX_PARTICIPANTS = JournalFormat.MAX_PARTICIPANTS;

    private final Map<Path, JournalFile> participants = new LinkedHashMap<>();
    private Path marker;
    private ConfigScope scope;
    private boolean committed;

    /**
     * Journals {@code candidate} for {@code store}; a {@code null} candidate stages a deletion.
     * Nothing takes effect until {@link #commit()}.
     */
    public void stage(JournalFile store, byte[] candidate) {
        try {
            PendingWrite old = JournalFormat.readPendingWrite(store.stagedPath(), store.maximumBytes());
            byte[] previous = old == null ? readPlain(store) : resolve(store, old);
            stage(store, candidate, previous, old);
        } catch (IOException failure) {
            throw store.scope().exception(ConfigError.IO_SAVE_FAILURE, failure, store.stagedPath());
        }
    }

    private void stage(
        JournalFile store,
        byte[] candidate,
        byte[] previous,
        PendingWrite old
    ) throws IOException {
        if (committed) {
            throw new IllegalStateException("File transaction already committed");
        }

        requireSize(candidate, store);

        if (Arrays.equals(previous, candidate)) {
            return;
        }

        if (marker == null) {
            marker = store.transactionsDirectory()
                .resolve(UUID.randomUUID() + COMMIT_MARKER_SUFFIX).toAbsolutePath().normalize();
            scope = store.scope();
        }

        if (store.materializeOnRead()) {
            requireWritableTarget(store.path());
        }

        JournalFormat.atomicWrite(
            store.stagedPath(), JournalFormat.encodePendingWrite(marker, previous, candidate));
        participants.put(store.stagedPath().toAbsolutePath().normalize(), store);

        if (old != null && !old.marker().equals(marker)) {
            cleanMarker(store, old.marker());
        }
    }

    private static void requireWritableTarget(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        boolean writable = Files.exists(file) ? Files.isWritable(file) : Files.isWritable(file.getParent());
        if (Files.isDirectory(file) || !writable) {
            throw new IOException("Target is not writable: " + file);
        }
    }

    /** Drops the journals of an uncommitted transaction whose target files were not touched. */
    public void abort() {
        if (committed) {
            return;
        }

        for (JournalFile store : participants.values()) {
            try {
                PendingWrite envelope = ownEnvelope(store);
                if (envelope != null) {
                    byte[] actual = Files.exists(store.path()) ? Files.readAllBytes(store.path()) : null;
                    if (Arrays.equals(actual, envelope.previous())) {
                        Files.deleteIfExists(store.stagedPath());
                    }
                }
            } catch (IOException failure) {
                store.scope().logError(
                    "Failed to clean aborted journal " + store.stagedPath(), failure);
            }
        }
    }

    /**
     * Writes the commit marker, then applies every staged journal.
     *
     * @throws LiteConfigException if the marker cannot be written or
     *         a config file cannot be materialized
     */
    public void commit() {
        if (committed || participants.isEmpty()) {
            return;
        }

        writeMarker();
        materializeParticipants();
    }

    private void writeMarker() {
        try {
            JournalFormat.atomicWrite(marker, JournalFormat.encodeMarker(participants.keySet()));
            committed = true;
        } catch (IOException failure) {
            throw scope.exception(ConfigError.IO_SAVE_FAILURE, failure, marker);
        }
    }

    private void materializeParticipants() {
        IOException saveFailure = null;
        JournalFile failedStore = null;

        for (JournalFile store : participants.values()) {
            try {
                PendingWrite envelope = ownEnvelope(store);
                if (envelope != null) {
                    materialize(store, envelope);
                }
            } catch (IOException failure) {
                store.scope().logError(
                    "Failed to materialize committed payload " + store.path(), failure);
                if (store.materializeOnRead() && saveFailure == null) {
                    saveFailure = failure;
                    failedStore = store;
                }
            }
        }

        if (saveFailure != null) {
            throw scope.exception(ConfigError.IO_SAVE_FAILURE, saveFailure, failedStore.path());
        }
    }
    
    private PendingWrite ownEnvelope(JournalFile store) throws IOException {
        PendingWrite envelope = JournalFormat.readPendingWrite(store.stagedPath(), store.maximumBytes());
        return envelope != null && envelope.marker().equals(marker) ? envelope : null;
    }

    static byte[] read(JournalFile store) {
        try {
            PendingWrite envelope = JournalFormat.readPendingWrite(store.stagedPath(), store.maximumBytes());
            return envelope == null ? readPlain(store) : resolve(store, envelope);
        } catch (NoSuchFileException | NotDirectoryException absent) {
            return null;
        } catch (IOException failure) {
            throw store.scope().exception(ConfigError.IO_LOAD_FAILURE, failure, store.path());
        }
    }

    static void write(JournalFile store, byte[] bytes) {
        try {
            if (Files.exists(store.stagedPath())) {
                FileTransaction transaction = new FileTransaction();
                transaction.stage(store, bytes);
                transaction.commit();
                return;
            }

            if (bytes == null) {
                Files.deleteIfExists(store.path());
                return;
            }

            requireSize(bytes, store);
            JournalFormat.atomicWrite(store.path(), bytes);
        } catch (IOException failure) {
            throw store.scope().exception(ConfigError.IO_SAVE_FAILURE, failure, store.path());
        }
    }

    private static byte[] readPlain(JournalFile store) throws IOException {
        Path path = store.path();
        try {
            if (Files.size(path) > store.maximumBytes()) {
                throw store.scope().exception(
                    ConfigError.SYNC_APPLY_FAILED,
                    path,
                    store.label() + " exceeds size limit");
            }
            return Files.readAllBytes(path);
        } catch (NoSuchFileException | NotDirectoryException absent) {
            return null;
        }
    }

    private static byte[] resolve(JournalFile store, PendingWrite envelope) throws IOException {
        boolean selected = JournalFormat.committed(envelope.marker());
        if (store.materializeOnRead() && selected) {
            try {
                materialize(store, envelope);
            } catch (IOException failure) {
                store.scope().logError(
                    "Failed to materialize committed payload " + store.path(), failure);
            }
        }
        return selected ? envelope.candidate() : envelope.previous();
    }

    private static void requireSize(byte[] bytes, JournalFile store) throws IOException {
        if (bytes != null && bytes.length > store.maximumBytes()) {
            throw new IOException(store.label() + " exceeds size limit");
        }
    }

    private static void cleanMarker(JournalFile store, Path marker) {
        try {
            List<Path> markerParticipants = JournalFormat.readParticipants(marker);
            if (markerParticipants == null) {
                return;
            }

            for (Path participant : markerParticipants) {
                PendingWrite envelope = JournalFormat.readPendingWrite(participant, JournalFormat.maximumFor(participant));
                if (envelope != null && envelope.marker().equals(marker)) {
                    return;
                }
            }

            Files.deleteIfExists(marker);
        } catch (IOException failure) {
            store.scope().logError("Failed to remove unused commit marker " + marker, failure);
        }
    }

    private static void materialize(JournalFile store, PendingWrite envelope) throws IOException {
        if (envelope.candidate() == null) {
            Files.deleteIfExists(store.path());
        } else {
            JournalFormat.atomicWrite(store.path(), envelope.candidate());
        }

        if (store.materializeOnRead()) {
            Files.deleteIfExists(store.stagedPath());
            cleanMarker(store, envelope.marker());
        }
    }
}
