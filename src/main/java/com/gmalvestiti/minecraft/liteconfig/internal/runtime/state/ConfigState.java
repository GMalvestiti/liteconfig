package com.gmalvestiti.minecraft.liteconfig.internal.runtime.state;

import com.gmalvestiti.minecraft.liteconfig.api.spi.StateCloner;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;

import java.util.Objects;
import java.util.Optional;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Stores and isolates the canonical and published state of one registered config.
 *
 * <p>The canonical state is the authoritative value used by load, save, and update operations.
 * The published value is what {@code ConfigHandle#data()} returns; callers must treat it as
 * read-only.
 *
 * <p><strong>The active canonical and published slots are equal but never aliased.</strong> Because
 * {@link #published()} returns a reference rather than a copy, and config objects are mutable, a
 * caller can write through the reference it receives. Keeping a separate canonical slot ensures
 * such writes can never reach disk or seed the next update.
 *
 * <p>{@link #published()} is the read hot path and must not allocate or lock. Mutation paths go
 * through {@link #writing(Supplier)}, which holds a lock for the whole copy-validate-replace
 * sequence so two of them cannot interleave and lose each other's changes:
 *
 * <pre>{@code
 * state.writing(() -> {
 *     T candidate = state.copyOfCanonical();
 *     consumer.accept(candidate);   // caller mutates the private copy
 *     validate(candidate);
 *     state.replace(candidate);
 *     return candidate;
 * });
 * }</pre>
 *
 * <p>Every handle of a config shares this state. Nested mutation is rejected while mutation work
 * is running. The atomic snapshot reference safely publishes read-only values to readers on other threads.
 *
 * @param <T> config root type stored by this state
 */
public final class ConfigState<T> {

    private final ConfigScope scope;
    private final AtomicReference<Snapshot<T>> snapshot = new AtomicReference<>();
    private final Object operationLock = new Object();
    private boolean operationInProgress;

    public ConfigState(StateCloner<T> cloner, ConfigScope scope, T initial) {
        Objects.requireNonNull(cloner, "cloner");
        this.scope = Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(initial, "initial");
        this.snapshot.set(new Snapshot<>(initial, StateCopies.isolated(cloner, initial, scope),
            initial, null, null, false, cloner));
    }

    public T published() {
        return snapshot.get().published();
    }

    public T canonical() {
        return snapshot.get().canonical();
    }

    public T copyOfCanonical() {
        Snapshot<T> current = snapshot.get();
        return current.copy(current.canonical(), scope);
    }

    public boolean remoteActive() {
        return snapshot.get().remote();
    }

    public Optional<T> pending() {
        Snapshot<T> current = snapshot.get();
        T pending = current.pending();
        return pending == null ? Optional.empty() : Optional.of(current.copy(pending, scope));
    }

    public boolean hasPending() {
        return snapshot.get().pending() != null;
    }

    public boolean pendingAt(Path path) {
        Snapshot<T> current = snapshot.get();
        return current.pending() != null
            && (current.pendingPath() == null || current.pendingPath().equals(path));
    }

    public T copyOfLocal() {
        Snapshot<T> current = snapshot.get();
        return current.copy(current.local(), scope);
    }

    public T copy(T source) {
        return snapshot.get().copy(source, scope);
    }

    public Object operationLock() {
        return operationLock;
    }

    public void release() {
        synchronized (operationLock) {
            snapshot.set(new Snapshot<>(null, snapshot.get().published(), null, null, null, false, null));
        }
    }

    /**
     * Runs one read-modify-write sequence with no other one in progress.
     *
     * @param work reads the current state and replaces it; may throw to leave the state untouched
     * @return whatever {@code work} returned
     */
    public <R> R writing(Supplier<R> work) {
        synchronized (operationLock) {
            if (operationInProgress) {
                throw scope.exception(ConfigError.NESTED_CONFIG_OPERATION);
            }

            operationInProgress = true;
            try {
                return work.get();
            } finally {
                operationInProgress = false;
            }
        }
    }

    public Transition<T> replace(T nextState) {
        Objects.requireNonNull(nextState, "nextState");

        Snapshot<T> current = snapshot.get();
        Snapshot<T> next = new Snapshot<>(nextState, current.copy(nextState, scope), nextState,
            current.pending(), current.pendingPath(), false, current.cloner());
        snapshot.set(next);

        return new Transition<>(current.canonical(), next.canonical(), next.published());
    }

    public Transition<T> replaceRemote(T active, T pending, Path pendingPath) {
        Objects.requireNonNull(active, "active");

        Snapshot<T> current = snapshot.get();
        Snapshot<T> next = new Snapshot<>(active, current.copy(active, scope), current.local(),
            pending, pending == null ? null : pendingPath, true, current.cloner());
        snapshot.set(next);

        return new Transition<>(current.canonical(), next.canonical(), next.published());
    }

    public Transition<T> replaceLocal(T active, T pending, Path pendingPath) {
        Objects.requireNonNull(active, "active");

        Snapshot<T> current = snapshot.get();
        Snapshot<T> next = new Snapshot<>(active, current.copy(active, scope), active,
            pending, pending == null ? null : pendingPath, false, current.cloner());
        snapshot.set(next);

        return new Transition<>(current.canonical(), next.canonical(), next.published());
    }

    public Transition<T> clearRemote() {
        return replace(snapshot.get().local());
    }

    public Saved<T> checkpoint() {
        return new Saved<>(snapshot.get());
    }

    public void restore(Saved<T> saved) {
        snapshot.set(saved.snapshot);
    }

    public record Transition<T>(T before, T after, T published) {}

    private record Snapshot<T>(
        T canonical, T published, T local, T pending, Path pendingPath, boolean remote, StateCloner<T> cloner
    ) {
        private T copy(T source, ConfigScope scope) {
            if (cloner == null) {
                throw scope.exception(ConfigError.HANDLE_CLOSED, published.getClass().getName());
            }
            return StateCopies.isolated(cloner, Objects.requireNonNull(source, "source"), scope);
        }
    }

    public record Saved<T>(Snapshot<T> snapshot) {
        public Saved {
            Objects.requireNonNull(snapshot, "snapshot");
        }
    }
}
