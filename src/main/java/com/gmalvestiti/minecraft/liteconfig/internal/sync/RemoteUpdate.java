package com.gmalvestiti.minecraft.liteconfig.internal.sync;

import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.FileTransaction;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigRuntime;
import com.gmalvestiti.minecraft.liteconfig.shared.TranslationKey;

/** One decoded and validated server payload, waiting to be committed. */
public final class RemoteUpdate<T> {

    record UpdateStates<T>(T before, T candidate, T active) {}

    private final RemoteConfigUpdates<T> owner;
    final UpdateStates<T> states;
    final boolean restartRequired;
    final boolean stagesRestartFile;
    final ConfigRuntime.Checkpoint<T> beforeSnapshot;
    final RestartSyncStore store;
    final ConfigBytes payload;
    ConfigRuntime.Transition<T> applied;
    boolean publishedChanged;

    RemoteUpdate(
        RemoteConfigUpdates<T> owner,
        UpdateStates<T> states,
        boolean restartRequired,
        boolean stagesRestartFile,
        ConfigRuntime.Checkpoint<T> beforeSnapshot,
        RestartSyncStore store,
        ConfigBytes payload
    ) {
        this.owner = owner;
        this.states = states;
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
        return joining && restartRequired ? owner.restartDisconnectReason() : null;
    }
}
