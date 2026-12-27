package com.gmalvestiti.minecraft.liteconfig.internal.sync;

import com.google.common.hash.HashFunction;
import com.google.common.hash.Hashing;
import com.gmalvestiti.minecraft.liteconfig.api.RestartSyncPolicy;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigProperty;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.DeclaredConfig;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.internal.sync.codec.ConfigSyncSchema;
import com.gmalvestiti.minecraft.liteconfig.network.ClientConfigSync;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.registry.RegisteredConfig;
import io.netty.buffer.ByteBuf;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public final class SyncedConfig<T> {

    private static final HashFunction SHA_256 = Hashing.sha256();

    final RegisteredConfig<T> config;
    final RestartSyncPolicy restartSyncPolicy;
    final ConfigSyncSchema<T> syncSchema;
    final boolean carriesRestartValues;
    final boolean overridesOnSync;
    private final RemoteConfigUpdates<T> remoteUpdates;
    private final AtomicReference<Snapshot> cachedSnapshot = new AtomicReference<>();
    private T snapshotState;
    private ConfigBytes broadcastHash;
    private RestartSyncStore restartStore;
    private String restartConnectionId;

    private SyncedConfig(RegisteredConfig<T> config) {
        this.config = config;
        this.syncSchema = Objects.requireNonNull(config.syncSchema(), "syncSchema");
        this.carriesRestartValues = config.model().metadata().synced().stream()
            .anyMatch(ConfigProperty::restart);
        DeclaredConfig declared = DeclaredConfig.of(config.model().type());
        this.restartSyncPolicy = declared.restartSyncPolicy();
        this.overridesOnSync = declared.overrideOnSync() && declared.type() == ConfigType.SERVER;
        this.remoteUpdates = new RemoteConfigUpdates<>(this);
    }

    public static <T> SyncedConfig<T> of(RegisteredConfig<T> config) {
        return new SyncedConfig<>(config);
    }

    public String id() {
        return config.model().syncId();
    }

    public boolean wraps(RegisteredConfig<?> registration) {
        return config == registration;
    }

    public boolean ready() {
        return cachedSnapshot.get() != null;
    }

    public boolean locallyActive() {
        return config.isLocallyWritable() && !config.runtime().remoteActive();
    }

    public void activate() {
        config.runtime().writing(() -> {
            if (cachedSnapshot.get() == null) {
                syncSchema.validate(config.declaredDefaults());
            }
            config.runtime().pendingCandidate().ifPresent(syncSchema::validate);
            return cachedSnapshot();
        });
    }

    private void initialize() {
        if (cachedSnapshot.get() != null) {
            return;
        }

        snapshotState = config.runtime().publishedSnapshot();
        Snapshot initial = snapshot(snapshotState);
        cachedSnapshot.set(initial);
        broadcastHash = initial.hash();
    }

    private Snapshot snapshot(T state) {
        ConfigBytes data = ConfigBytes.of(syncSchema.encode(state));
        return new Snapshot(data, data.digest(SHA_256));
    }

    public Snapshot cachedSnapshot() {
        return config.runtime().locked(() -> {
            initialize();
            T state = config.runtime().publishedSnapshot();

            if (snapshotState != state) {
                cachedSnapshot.set(snapshot(state));
                snapshotState = state;
            }

            return cachedSnapshot.get();
        });
    }

    public Snapshot changedSnapshot() {
        return config.runtime().locked(() -> {
            Snapshot snapshot = cachedSnapshot();
            if (broadcastHash.equals(snapshot.hash())) {
                return null;
            }

            broadcastHash = snapshot.hash();
            return snapshot;
        });
    }

    public ConfigBytes payloadMatching(ConfigBytes expectedHash) {
        Snapshot local = cachedSnapshot();
        if (local.hash().equals(expectedHash)) {
            return local.data();
        }
        ConfigBytes persisted = restartStore().read();
        return compatibleRestartCache(persisted)
            && persisted.digest(SHA_256).equals(expectedHash) ? persisted : null;
    }

    public RemoteUpdate<T> prepare(ConfigBytes payload) {
        return remoteUpdates.prepare(payload);
    }

    RestartSyncStore restartStore() {
        String connectionId = ClientConfigSync.connectionIdentity();

        return config.runtime().locked(() -> {
            if (restartStore == null || !connectionId.equals(restartConnectionId)) {
                restartStore = new RestartSyncStore(
                    config.pathResolver().baseDirectory(), config.model().scope(), id(), connectionId);
                restartConnectionId = connectionId;
            }

            return restartStore;
        });
    }

    private boolean compatibleRestartCache(ConfigBytes bytes) {
        if (bytes == null) {
            return false;
        }

        ByteBuf buffer = bytes.readBuffer();
        try {
            if (buffer.readableBytes() >= Long.BYTES && buffer.readLong() == syncSchema.fingerprint()) {
                return true;
            }
            config.model().scope().logInfo("Ignoring restart-sync cache with an obsolete schema for " + id());
            return false;
        } finally {
            buffer.release();
        }
    }

    void updateBroadcastHash(ConfigBytes hash) {
        broadcastHash = hash;
    }

    public void registerLocalChangeBroadcast(Runnable broadcast) {
        config.localChangeNotifier().setListener(this, broadcast);
    }

    public void close() {
        config.localChangeNotifier().clearListener(this);
    }

    public void clearRemote() {
        remoteUpdates.clearRemote();
    }

    public record Snapshot(ConfigBytes data, ConfigBytes hash) {}
}
