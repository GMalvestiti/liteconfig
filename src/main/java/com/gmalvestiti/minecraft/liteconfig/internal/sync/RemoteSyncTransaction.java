package com.gmalvestiti.minecraft.liteconfig.internal.sync;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.FileTransaction;
import com.gmalvestiti.minecraft.liteconfig.network.ClientSyncResult;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.shared.TranslationKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

final class RemoteSyncTransaction {

    private RemoteSyncTransaction() {}

    static ClientSyncResult apply(
        Function<String, SyncedConfig<?>> lookup,
        Map<String, ConfigBytes> configs,
        boolean joining
    ) {
        List<RemoteConfigUpdates.Prepared<?>> prepared = prepare(lookup, configs);
        if (prepared == null) {
            return ClientSyncResult.failed();
        }

        ApplyOutcome outcome = commit(prepared, joining);
        if (outcome == null || !dispatch(prepared)) {
            return ClientSyncResult.failed();
        }

        return ClientSyncResult.completed(outcome.restartRequired(), outcome.disconnectReason());
    }

    private static List<RemoteConfigUpdates.Prepared<?>> prepare(
        Function<String, SyncedConfig<?>> lookup,
        Map<String, ConfigBytes> configs
    ) {
        List<RemoteConfigUpdates.Prepared<?>> prepared = new ArrayList<>(configs.size());
        try {
            for (Map.Entry<String, ConfigBytes> config : configs.entrySet()) {
                SyncedConfig<?> registration = lookup.apply(config.getKey());
                if (registration != null) {
                    prepared.add(registration.prepare(config.getValue()));
                }
            }
        } catch (LiteConfigException failure) {
            LiteConfigCommon.info("Rejected config sync transaction: " + failure.rawMessage());
            return null;
        } catch (RuntimeException failure) {
            LiteConfigCommon.error("Failed to prepare config sync transaction", failure);
            return null;
        }

        return prepared;
    }

    private static ApplyOutcome commit(List<RemoteConfigUpdates.Prepared<?>> prepared, boolean joining) {
        boolean restartRequired = false;
        TranslationKey disconnectReason = null;
        int committed = 0;
        FileTransaction caches = new FileTransaction();

        try {
            for (RemoteConfigUpdates.Prepared<?> change : prepared) {
                if (!change.commitDeferred(caches)) {
                    rollback(prepared, committed);
                    caches.abort();
                    return null;
                }

                committed++;
                restartRequired |= change.restartRequired();
                TranslationKey reason = change.disconnectReason(joining);
                if (reason == TranslationKey.RESTART_REQUIRED_SERVER || disconnectReason == null) {
                    disconnectReason = reason;
                }
            }
            caches.commit();
            return new ApplyOutcome(restartRequired, disconnectReason);
        } catch (RuntimeException failure) {
            rollback(prepared, committed);
            caches.abort();
            LiteConfigCommon.error("Failed to apply config sync transaction", failure);
            return null;
        }
    }

    private static boolean dispatch(List<RemoteConfigUpdates.Prepared<?>> prepared) {
        try {
            prepared.forEach(RemoteConfigUpdates.Prepared::dispatch);
            return true;
        } catch (RuntimeException failure) {
            LiteConfigCommon.error("Failed to dispatch committed config sync transaction", failure);
            return false;
        }
    }

    private static void rollback(List<RemoteConfigUpdates.Prepared<?>> prepared, int committed) {
        for (int index = committed - 1; index >= 0; index--) {
            try {
                if (!prepared.get(index).rollback()) {
                    LiteConfigCommon.error(
                        "Failed to roll back a partially applied config sync transaction",
                        new IllegalStateException("Config changed after its sync transition"));
                }
            } catch (RuntimeException failure) {
                LiteConfigCommon.error("Failed to restore config state during sync rollback", failure);
            }
        }
    }

    private record ApplyOutcome(boolean restartRequired, TranslationKey disconnectReason) {}
}
