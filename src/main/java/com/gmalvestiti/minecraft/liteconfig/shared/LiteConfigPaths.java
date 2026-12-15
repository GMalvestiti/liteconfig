package com.gmalvestiti.minecraft.liteconfig.shared;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;

import java.nio.file.Path;

/** Names and layout of the {@code liteconfig} directory that holds sync and journal state. */
public final class LiteConfigPaths {

    public static final String SERVERS_DIRECTORY = "servers";
    public static final String TRANSACTIONS_DIRECTORY = "transactions";
    public static final String CACHE_DIRECTORY = "cache";
    public static final String PENDING_WORLD_DIRECTORY = "world";

    public static final String CACHE_EXTENSION = ".cache";
    public static final String FILE_JOURNAL_SUFFIX = ".file.pending";
    public static final String CACHE_JOURNAL_SUFFIX = ".pending";
    public static final String COMMIT_MARKER_SUFFIX = ".commit";
    public static final String TEMPORARY_SUFFIX = ".tmp";

    private LiteConfigPaths() {}

    /** Returns the {@code liteconfig} directory inside a config directory or world root. */
    public static Path root(Path parent) {
        return parent.resolve(LiteConfigCommon.MOD_ID);
    }

    public static Path servers(Path root) {
        return root.resolve(SERVERS_DIRECTORY);
    }

    public static Path transactions(Path root) {
        return root.resolve(TRANSACTIONS_DIRECTORY);
    }

    public static Path cache(Path root) {
        return root.resolve(CACHE_DIRECTORY);
    }
}
