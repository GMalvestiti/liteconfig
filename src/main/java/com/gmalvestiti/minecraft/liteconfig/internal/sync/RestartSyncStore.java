package com.gmalvestiti.minecraft.liteconfig.internal.sync;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.FileTransaction;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.JournalFile;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths;
import com.google.common.hash.Hashing;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

public final class RestartSyncStore {

    private final JournalFile store;

    public RestartSyncStore(Path baseDirectory, ConfigScope scope, String configId, String connectionId) {
        String key = Hashing.sha256().hashString(
            configId + "\n" + connectionId, StandardCharsets.UTF_8).toString();
        Path path = LiteConfigPaths.cache(LiteConfigPaths.root(baseDirectory))
            .resolve(key + LiteConfigPaths.CACHE_EXTENSION);
        this.store = JournalFile.forRestartCache(path, scope);
    }

    public ConfigBytes read() {
        byte[] bytes = store.read();
        return bytes == null ? null : ConfigBytes.of(bytes);
    }

    public void write(ConfigBytes bytes) {
        store.write(bytes == null ? null : bytes.copyBytes());
    }

    public void stage(FileTransaction transaction, ConfigBytes bytes) {
        transaction.stage(store, bytes == null ? null : bytes.copyBytes());
    }
}
