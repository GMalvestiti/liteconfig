package com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal;

import com.google.common.hash.Hashing;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** A file whose reads and writes go through the crash-safe journal. */
public final class JournalFile {

    public static final int MAX_FILE_BYTES = 64 * 1024 * 1024;
    public static final int MAX_RESTART_CACHE_BYTES = 1_000_000 - 4_096;

    private final Path path;
    private final Path stagedPath;
    private final ConfigScope scope;
    private final int maximumBytes;
    private final String label;
    private final boolean materializeOnRead;

    private JournalFile(
        Path path,
        Path stagedPath,
        ConfigScope scope,
        int maximumBytes,
        String label,
        boolean materializeOnRead
    ) {
        this.path = Objects.requireNonNull(path, "path");
        this.stagedPath = Objects.requireNonNull(stagedPath, "stagedPath");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.maximumBytes = maximumBytes;
        this.label = label;
        this.materializeOnRead = materializeOnRead;
    }

    /** Creates a store for a config file; its journal lives under {@code servers/}, keyed by path hash. */
    public static JournalFile forConfigFile(Path baseDirectory, Path file, ConfigScope scope) {
        Path path = file.toAbsolutePath().normalize();
        Path journalDirectory = LiteConfigPaths.servers(LiteConfigPaths.root(baseDirectory));

        String key = Hashing.sha256().hashString(path.toString(), StandardCharsets.UTF_8).toString();
        Path stagedPath = journalDirectory.resolve(key + LiteConfigPaths.FILE_JOURNAL_SUFFIX);

        return new JournalFile(path, stagedPath, scope, MAX_FILE_BYTES, "config file", true);
    }

    /** Creates a store for a {@code cache/} file; its journal lives under {@code transactions/}. */
    public static JournalFile forRestartCache(Path file, ConfigScope scope) {
        Path absolute = file.toAbsolutePath().normalize();
        Path liteconfig = absolute.getParent().getParent();
        String name = absolute.getFileName().toString();

        Path stagedPath = restartCacheJournal(LiteConfigPaths.transactions(liteconfig), name);
        return new JournalFile(
            absolute, stagedPath, scope, MAX_RESTART_CACHE_BYTES, "restart cache", false);
    }

    /** Returns the journal path for the restart cache named {@code cacheFileName}. */
    static Path restartCacheJournal(Path transactionsDirectory, String cacheFileName) {
        return transactionsDirectory.resolve(cacheFileName + LiteConfigPaths.CACHE_JOURNAL_SUFFIX);
    }

    /** Returns the current content, honoring any journal; {@code null} when the file does not exist. */
    public byte[] read() {
        return FileTransaction.read(this);
    }

    /** Atomically replaces the content; {@code null} deletes the file. */
    public void write(byte[] bytes) {
        FileTransaction.write(this, bytes);
    }

    /** Returns whether a journal file is currently pending for this store. */
    public boolean journaled() {
        return Files.exists(stagedPath);
    }

    Path path() {
        return path;
    }

    Path stagedPath() {
        return stagedPath;
    }

    Path transactionsDirectory() {
        return LiteConfigPaths.transactions(stagedPath.getParent().getParent());
    }

    ConfigScope scope() {
        return scope;
    }

    int maximumBytes() {
        return maximumBytes;
    }

    String label() {
        return label;
    }

    boolean materializeOnRead() {
        return materializeOnRead;
    }
}
