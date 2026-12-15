package com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.JournalFormat.PendingWrite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.CACHE_EXTENSION;
import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.CACHE_JOURNAL_SUFFIX;
import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.COMMIT_MARKER_SUFFIX;
import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.FILE_JOURNAL_SUFFIX;
import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.cache;
import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.servers;
import static com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths.transactions;

/** Startup cleanup: settles unfinished journals, drops orphan commit markers and prunes old caches. */
public final class JournalRecovery {

    private static final long CACHE_RETENTION_DAYS = 30;

    private JournalRecovery() {}

    /** Recovers every journal under the given {@code liteconfig} directory. */
    public static void recoverAll(Path liteconfig) {
        recoverAll(liteconfig, new ConfigScope("persistence"));
    }

    public static void recoverAll(Path liteconfig, ConfigScope scope) {
        Path transactionsDirectory = transactions(liteconfig);
        Set<Path> liveMarkers = new HashSet<>();

        recoverJournals(servers(liteconfig), FILE_JOURNAL_SUFFIX, liveMarkers, scope);
        recoverJournals(transactionsDirectory, CACHE_JOURNAL_SUFFIX, liveMarkers, scope);

        removeOrphanMarkers(transactionsDirectory, liveMarkers, scope);
        pruneCaches(cache(liteconfig), transactionsDirectory, scope);
    }

    private static void recoverJournals(Path directory, String suffix, Set<Path> liveMarkers, ConfigScope scope) {
        for (Path journal : listFiles(directory, scope)) {
            if (journal.getFileName().toString().endsWith(suffix)) {
                recoverJournal(journal, liveMarkers, scope);
            }
        }
    }

    private static void recoverJournal(Path journal, Set<Path> liveMarkers, ConfigScope scope) {
        try {
            PendingWrite envelope = JournalFormat.readPendingWrite(journal, JournalFormat.maximumFor(journal));
            if (envelope == null) {
                return;
            }

            if (JournalFormat.committed(envelope.marker())) {
                liveMarkers.add(envelope.marker().toAbsolutePath().normalize());
            } else {
                Files.deleteIfExists(journal);
            }
        } catch (IOException | RuntimeException failure) {
            scope.logError("Failed to recover journal " + journal, failure);
        }
    }

    private static void removeOrphanMarkers(Path directory, Set<Path> liveMarkers, ConfigScope scope) {
        for (Path marker : listFiles(directory, scope)) {
            if (marker.getFileName().toString().endsWith(COMMIT_MARKER_SUFFIX)
                && !liveMarkers.contains(marker.toAbsolutePath().normalize())) {
                try {
                    Files.deleteIfExists(marker);
                } catch (IOException failure) {
                    scope.logError("Failed to remove orphan commit marker " + marker, failure);
                }
            }
        }
    }

    private static void pruneCaches(Path cacheDirectory, Path transactionsDirectory, ConfigScope scope) {
        Instant cutoff = Instant.now().minus(Duration.ofDays(CACHE_RETENTION_DAYS));
        for (Path entry : listFiles(cacheDirectory, scope)) {
            String name = entry.getFileName().toString();
            if (!name.endsWith(CACHE_EXTENSION)
                || Files.exists(JournalFile.restartCacheJournal(transactionsDirectory, name))) {
                continue;
            }

            try {
                if (Files.getLastModifiedTime(entry).toInstant().isBefore(cutoff)) {
                    Files.delete(entry);
                }
            } catch (IOException failure) {
                scope.logError("Failed to prune restart cache " + entry, failure);
            }
        }
    }

    private static List<Path> listFiles(Path directory, ConfigScope scope) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }

        try (Stream<Path> stream = Files.list(directory)) {
            return stream.filter(Files::isRegularFile).toList();
        } catch (IOException failure) {
            scope.logError("Failed to scan " + directory, failure);
            return List.of();
        }
    }
}
