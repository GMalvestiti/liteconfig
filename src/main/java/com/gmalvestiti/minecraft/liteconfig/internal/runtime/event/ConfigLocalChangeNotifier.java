package com.gmalvestiti.minecraft.liteconfig.internal.runtime.event;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Delivers a registration's optional local-change notification. */
public final class ConfigLocalChangeNotifier {

    private final ConfigScope scope;
    private final AtomicReference<LocalChangeListener> listener = new AtomicReference<>();

    /** Creates a notifier scoped to the config's error reporting and logging. */
    public ConfigLocalChangeNotifier(ConfigScope scope) {
        this.scope = Objects.requireNonNull(scope, "scope");
    }

    /** Notifies the current listener, logging listener failures without interrupting the operation. */
    public void notifyLocalChange() {
        LocalChangeListener current = listener.get();
        if (current == null) {
            return;
        }

        try {
            current.action().run();
        } catch (RuntimeException failure) {
            LiteConfigException reported = scope.exception(
                ConfigError.CHANGE_LISTENER_FAILED, failure, String.valueOf(failure));
            scope.logError(reported.rawMessage(), failure);
        }
    }

    /** Registers or replaces the listener owned by {@code owner}. */
    public void setListener(Object owner, Runnable action) {
        LocalChangeListener next = new LocalChangeListener(
            Objects.requireNonNull(owner, "owner"),
            Objects.requireNonNull(action, "action"));

        listener.updateAndGet(current -> {
            if (current != null && current.owner() != owner) {
                throw new IllegalStateException("A config sync listener is already registered");
            }
            return next;
        });
    }

    /** Removes the listener only when {@code owner} still owns it. */
    public void clearListener(Object owner) {
        listener.updateAndGet(current ->
            current != null && current.owner() == owner ? null : current);
    }

    private record LocalChangeListener(Object owner, Runnable action) {}
}
