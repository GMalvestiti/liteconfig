package com.gmalvestiti.minecraft.liteconfig.internal.sync;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.RestartSyncPolicy;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.FileTransaction;
import com.gmalvestiti.minecraft.liteconfig.internal.sync.codec.SyncedValue;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncProtocol;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigRuntime;
import com.gmalvestiti.minecraft.liteconfig.registry.RegisteredConfig;
import com.gmalvestiti.minecraft.liteconfig.shared.TranslationKey;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigStorage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;

import java.util.Objects;

public final class RemoteConfigUpdates<T> {

    private final SyncedConfig<T> owner;
    private final RegisteredConfig<T> config;

    RemoteConfigUpdates(SyncedConfig<T> owner) {
        this.owner = owner;
        this.config = owner.config;
    }

    public Prepared<T> prepare(ConfigBytes payload) {
        owner.cachedSnapshot();
        var fieldAccess = config.model().fieldAccess();

        return config.runtime().writing(() -> {
            T current = config.runtime().canonicalSnapshot();
            T candidate = config.runtime().isolatedLocalCandidate();

            decodeInto(payload, fieldAccess, candidate);

            config.guard().normalizeAndValidate(candidate);

            T active = config.runtime().isolatedCandidate(candidate);

            if (config.pathResolver().type() != ConfigType.WORLD || config.runtime().remoteActive()) {
                config.guard().keepRestartValues(current, active);
            }

            config.guard().validate(active);
            boolean restartRequired = changesRestartValues(fieldAccess, active, candidate);
            boolean stagesRestartFile = config.pathResolver().type() == ConfigType.SERVER
                && (owner.overridesOnSync
                    || owner.carriesRestartValues && (restartRequired || config.runtime().hasPendingCandidate()));

            return new Prepared<>(this, current, candidate, active, restartRequired, stagesRestartFile,
                config.runtime().checkpoint(), owner.restartStore(), payload);
        });
    }

    private boolean commit(Prepared<T> prepared, FileTransaction caches) {
        if (config.runtime().isStale(prepared.before)) {
            return false;
        }

        if (!config.exceptionHandler().onWrite(() -> stage(prepared, caches)).completed()) {
            return false;
        }

        return config.runtime().writing(() -> {
            if (config.runtime().isStale(prepared.before)) {
                return false;
            }

            try {
                prepared.applied = publish(prepared);
                return true;
            } catch (RuntimeException | Error failure) {
                restoreIfPublished(prepared);
                throw failure;
            }
        });
    }

    private void stage(Prepared<T> prepared, FileTransaction caches) {
        prepared.store.stage(caches, prepared.payload);

        if (!prepared.stagesRestartFile) {
            return;
        }

        var fieldAccess = config.model().fieldAccess();
        T local = config.engine().restartFileState(config.declaredDefaults());
        config.guard().normalize(local);

        if (!changesPersistedValues(fieldAccess, local, prepared.candidate)) {
            return;
        }

        copyPersisted(prepared.candidate, local);

        ConfigStorage.PreparedWrite file = config.engine().prepareRestartWrite(local, saved -> {
            copyPersisted(prepared.candidate, saved);

            config.guard().normalizeAndValidate(saved);

            if (changesPersistedValues(fieldAccess, saved, prepared.candidate)) {
                throw config.model().scope().exception(
                    ConfigError.SYNC_APPLY_FAILED, owner.id(), "normalization changed persisted synced values");
            }
        });
        file.stage(caches);
    }

    private void copyPersisted(T source, T target) {
        T isolated = config.runtime().isolatedCandidate(source);
        var access = config.model().fieldAccess();

        for (SyncedValue value : owner.syncSchema.values()) {
            if (value.restart() || owner.overridesOnSync) {
                value.write(access, target, value.read(access, isolated));
            }
        }
    }

    private ConfigRuntime.Transition<T> publish(Prepared<T> prepared) {
        ConfigBytes beforeHash = owner.cachedSnapshot().hash();
        ConfigRuntime.Transition<T> transition = config.runtime().publishValidatedRemote(
            prepared.active, prepared.restartRequired ? prepared.candidate : null,
            config.pathResolver().restartPath());

        SyncedConfig.Snapshot updated = owner.cachedSnapshot();
        prepared.publishedChanged = !beforeHash.equals(updated.hash());
        owner.updateBroadcastHash(updated.hash());

        return transition;
    }

    private boolean restoreIfPublished(Prepared<T> prepared) {
        if (!config.runtime().restoreIfCurrent(prepared.active, prepared.beforeSnapshot)) {
            return false;
        }
        owner.updateBroadcastHash(owner.cachedSnapshot().hash());
        return true;
    }

    private boolean rollbackCommitted(Prepared<T> prepared) {
        return config.runtime().writing(() -> {
            if (!restoreIfPublished(prepared)) {
                return false;
            }

            prepared.applied = null;
            return true;
        });
    }

    private void dispatch(ConfigRuntime.Transition<T> applied) {
        config.runtime().writingWithCallbacks(callbacks -> callbacks.enqueue(
            config.fieldListeners().enqueueSynced(
                applied.before(),
                applied.after(),
                () -> config.handleEvents().notifyUpdated(applied.published()))));
    }

    public void clearRemote() {
        config.runtime().writingWithCallbacks(callbacks -> {
            if (config.runtime().remoteActive()) {
                ConfigBytes before = owner.cachedSnapshot().hash();

                ConfigRuntime.Transition<T> transition = config.pathResolver().type() == ConfigType.WORLD
                    ? config.runtime().publishValidatedLocal(
                        config.runtime().isolatedLocalCandidate(), null, null)
                    : config.runtime().clearRemote();

                SyncedConfig.Snapshot restored = owner.cachedSnapshot();
                owner.updateBroadcastHash(restored.hash());

                if (!before.equals(restored.hash())) {
                    callbacks.enqueue(config.fieldListeners().enqueueChanged(
                        transition.before(), transition.after(), true));
                    callbacks.enqueue(() -> config.handleEvents().notifyUpdated(transition.published()));
                }
            }
        });
    }

    private void decodeInto(ConfigBytes payload, ConfigFieldAccess fieldAccess, T candidate) {
        ByteBuf buffer = payload.readBuffer();

        try {
            ConfigSyncProtocol.requireReadable(buffer, Long.BYTES, "config schema");

            long receivedSchema = buffer.readLong();
            if (receivedSchema != owner.syncSchema.fingerprint()) {
                throw new DecoderException("schema mismatch: received " + receivedSchema
                    + ", expected " + owner.syncSchema.fingerprint());
            }

            for (SyncedValue value : owner.syncSchema.values()) {
                int length = ConfigSyncProtocol.readSize(buffer, ConfigSyncProtocol.MAX_VALUE_BYTES, "synced value");

                ConfigSyncProtocol.requireReadable(buffer, length, "synced value");
                ByteBuf valueBuffer = buffer.readSlice(length);
                Object decoded = value.codec().decode(valueBuffer);

                if (valueBuffer.isReadable()) {
                    throw new DecoderException("codec for " + value.path() + " left "
                        + valueBuffer.readableBytes() + " trailing bytes");
                }

                value.write(fieldAccess, candidate, decoded);
            }

            if (buffer.isReadable()) {
                throw new DecoderException("config payload has " + buffer.readableBytes() + " trailing bytes");
            }
        } catch (LiteConfigException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw config.model().scope().exception(
                ConfigError.SYNC_APPLY_FAILED,
                failure,
                owner.id(),
                failure.getMessage() == null
                    ? failure.getClass().getSimpleName()
                    : failure.getMessage());
        } finally {
            buffer.release();
        }
    }

    private static boolean encodedValueChanged(SyncedValue value, Object first, Object second, ByteBuf scratch) {
        scratch.clear();
        value.codec().encode(scratch, first);
        int firstLength = scratch.writerIndex();

        value.codec().encode(scratch, second);
        int secondLength = scratch.writerIndex() - firstLength;

        return firstLength != secondLength
            || !ByteBufUtil.equals(scratch, 0, scratch, firstLength, firstLength);
    }

    private boolean changesRestartValues(ConfigFieldAccess fieldAccess, T before, T after) {
        return owner.carriesRestartValues && changes(fieldAccess, before, after, true);
    }

    private boolean changesPersistedValues(ConfigFieldAccess fieldAccess, T before, T after) {
        return changes(fieldAccess, before, after, !owner.overridesOnSync);
    }

    private boolean changes(ConfigFieldAccess fieldAccess, T before, T after, boolean restartOnly) {
        ByteBuf scratch = null;

        try {
            for (SyncedValue value : owner.syncSchema.values()) {
                if (restartOnly && !value.restart()) {
                    continue;
                }

                Object first = value.read(fieldAccess, before);
                Object second = value.read(fieldAccess, after);

                if (Objects.deepEquals(first, second)) {
                    continue;
                }

                if (scratch == null) {
                    scratch = Unpooled.buffer();
                }

                if (encodedValueChanged(value, first, second, scratch)) {
                    return true;
                }
            }

            return false;
        } finally {
            if (scratch != null) {
                scratch.release();
            }
        }
    }

    public static final class Prepared<T> {

        private final RemoteConfigUpdates<T> owner;
        private final T before;
        private final T candidate;
        private final T active;
        private final boolean restartRequired;
        private final boolean stagesRestartFile;
        private final ConfigRuntime.Checkpoint<T> beforeSnapshot;
        private final RestartSyncStore store;
        private final ConfigBytes payload;
        private ConfigRuntime.Transition<T> applied;
        private boolean publishedChanged;

        private Prepared(
            RemoteConfigUpdates<T> owner,
            T before,
            T candidate,
            T active,
            boolean restartRequired,
            boolean stagesRestartFile,
            ConfigRuntime.Checkpoint<T> beforeSnapshot,
            RestartSyncStore store,
            ConfigBytes payload
        ) {
            this.owner = owner;
            this.before = before;
            this.candidate = candidate;
            this.active = active;
            this.restartRequired = restartRequired;
            this.stagesRestartFile = stagesRestartFile;
            this.beforeSnapshot = beforeSnapshot;
            this.store = store;
            this.payload = payload;
        }

        public boolean commitDeferred(FileTransaction caches) {
            return owner.commit(this, caches);
        }

        public void dispatch() {
            if (publishedChanged) {
                owner.dispatch(applied);
            }
        }

        public boolean rollback() {
            return owner.rollbackCommitted(this);
        }

        public boolean restartRequired() {
            return restartRequired;
        }

        public TranslationKey disconnectReason(boolean joining) {
            if (!joining || !restartRequired || owner.owner.restartSyncPolicy != RestartSyncPolicy.DISCONNECT) {
                return null;
            }
            return owner.config.pathResolver().type() == ConfigType.WORLD
                ? TranslationKey.RESTART_REQUIRED_WORLD : TranslationKey.RESTART_REQUIRED_SERVER;
        }
    }
}
