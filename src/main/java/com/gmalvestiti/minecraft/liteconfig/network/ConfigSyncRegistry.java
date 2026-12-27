package com.gmalvestiti.minecraft.liteconfig.network;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.internal.sync.SyncedConfig;
import com.gmalvestiti.minecraft.liteconfig.registry.RegisteredConfig;

import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ConfigSyncRegistry {

    private static final Map<String, SyncedConfig<?>> SYNCED = new ConcurrentHashMap<>();
    private static final Map<String, SyncedConfig<?>> LOCAL = new HashMap<>();
    private static final AtomicReference<ClientRuntime> CLIENT_RUNTIME = new AtomicReference<>();

    private ConfigSyncRegistry() {}

    public static boolean runtimeAvailable() {
        return ServerConfigSync.serverMainThreadExecutor() != null
            || CLIENT_RUNTIME.get() != null;
    }

    static void bindClientRuntime(Executor executor, Consumer<SyncedConfig<?>> onActivation) {
        CLIENT_RUNTIME.set(new ClientRuntime(executor, onActivation));
        activate();
    }

    @SuppressWarnings("java:S1452")
    static SyncedConfig<?> get(String id) {
        return SYNCED.get(id);
    }

    static Collection<SyncedConfig<?>> values() {
        return SYNCED.values();
    }

    static List<SyncedConfig<?>> localValues() {
        synchronized (SYNCED) {
            return List.copyOf(LOCAL.values());
        }
    }

    public static void refreshLocalContext(RegisteredConfig<?> config) {
        synchronized (SYNCED) {
            SyncedConfig<?> root = SYNCED.get(config.model().syncId());
            if (root != null && root.wraps(config)) {
                updateLocalAdmission(config, root);
            }
        }
    }

    @SuppressWarnings("java:S1181")
    public static void register(RegisteredConfig<?> config) {
        SyncedConfig<?> synced = admit(config);
        if (synced == null) {
            return;
        }

        try {
            WeakReference<SyncedConfig<?>> reference = new WeakReference<>(synced);
            runOnMainThread(() -> {
                SyncedConfig<?> current = reference.get();
                if (current != null && activateQuietly(current)) {
                    ServerConfigSync.announce(current);
                }
            });
        } catch (RuntimeException | Error failure) {
            removeAndClose(synced);
            throw failure;
        }
    }

    public static void unregister(RegisteredConfig<?> config) {
        SyncedConfig<?> root = SYNCED.get(config.model().syncId());
        if (root != null && root.wraps(config) && remove(root)) {
            root.close();
            ServerConfigSync.refreshManifest();
        }
    }

    public static void activate() {
        if (SYNCED.isEmpty()) {
            return;
        }

        runOnMainThread(() -> {
            for (SyncedConfig<?> synced : List.copyOf(SYNCED.values())) {
                activateQuietly(synced);
            }
            ServerConfigSync.refreshManifest();
        });
    }

    @SuppressWarnings("java:S1181")
    private static boolean activateQuietly(SyncedConfig<?> synced) {
        try {
            activateRoot(synced);
            return true;
        } catch (RuntimeException | Error failure) {
            LiteConfigCommon.error("Config sync disabled for " + synced.id(), failure);
            return false;
        }
    }

    @SuppressWarnings("java:S1181")
    private static void activateRoot(SyncedConfig<?> synced) {
        if (SYNCED.get(synced.id()) != synced) {
            return;
        }

        try {
            synced.activate();
            ClientRuntime clientRuntime = CLIENT_RUNTIME.get();
            if (clientRuntime != null) {
                clientRuntime.onActivation().accept(synced);
            }
        } catch (RuntimeException | Error failure) {
            removeAndClose(synced);
            throw failure;
        }
    }

    private static SyncedConfig<?> admit(RegisteredConfig<?> config) {
        if (config.model().metadata().synced().isEmpty()) {
            return null;
        }

        if (config.pathResolver().type() == ConfigType.CLIENT) {
            config.model().scope().logWarning(
                "Config %s is CLIENT-owned, so its sync settings are ignored; use ConfigType.SERVER or WORLD to sync"
                    .formatted(config.model().typeName())
            );
            return null;
        }

        return config.writing(() -> track(config));
    }

    @SuppressWarnings("java:S1181")
    private static SyncedConfig<?> track(RegisteredConfig<?> config) {
        SyncedConfig<?> candidate = SyncedConfig.of(config);

        synchronized (SYNCED) {
            SyncedConfig<?> existing = SYNCED.get(candidate.id());
            if (existing != null) {
                if (!existing.wraps(config)) {
                    throw config.model().scope().exception(ConfigError.CONFLICTING_SYNC_ROOT, candidate.id());
                }
                return existing;
            }
            updateLocalAdmission(config, candidate);
            SYNCED.put(candidate.id(), candidate);
        }

        try {
            candidate.registerLocalChangeBroadcast(() -> ServerConfigSync.scheduleBroadcast(candidate));
        } catch (RuntimeException | Error failure) {
            remove(candidate);
            throw failure;
        }
        return candidate;
    }

    private static void updateLocalAdmission(RegisteredConfig<?> config, SyncedConfig<?> root) {
        if (!config.isLocallyWritable()) {
            LOCAL.remove(root.id(), root);
        } else if (!LOCAL.containsKey(root.id())) {
            if (LOCAL.size() >= ConfigSyncProtocol.MAX_MANIFEST_ENTRIES) {
                throw config.model().scope().exception(ConfigError.SYNC_MANIFEST_FULL,
                    root.id(), LOCAL.size() + 1, ConfigSyncProtocol.MAX_MANIFEST_ENTRIES);
            }
            LOCAL.put(root.id(), root);
        }
    }

    private static boolean remove(SyncedConfig<?> root) {
        synchronized (SYNCED) {
            if (!SYNCED.remove(root.id(), root)) {
                return false;
            }
            LOCAL.remove(root.id(), root);
            return true;
        }
    }

    private static void removeAndClose(SyncedConfig<?> root) {
        if (remove(root)) {
            root.close();
        }
    }

    private static void runOnMainThread(Runnable task) {
        if (!executeWhileCurrent(ServerConfigSync::serverMainThreadExecutor, task)) {
            executeOnClient(CLIENT_RUNTIME.get(), task);
        }
    }

    private static void executeOnClient(ClientRuntime clientRuntime, Runnable task) {
        if (clientRuntime == null) {
            return;
        }

        clientRuntime.executor().execute(() -> {
            if (CLIENT_RUNTIME.get() == clientRuntime) {
                task.run();
            }
        });
    }

    private static boolean executeWhileCurrent(Supplier<Executor> current, Runnable task) {
        Executor executor = current.get();
        if (executor == null) {
            return false;
        }

        executor.execute(() -> {
            if (current.get() == executor) {
                task.run();
            }
        });
        return true;
    }

    private record ClientRuntime(Executor executor, Consumer<SyncedConfig<?>> onActivation) {}
}
