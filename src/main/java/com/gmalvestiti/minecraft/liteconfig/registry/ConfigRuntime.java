package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ConfigRuntime<T> {

    private final ConfigState<T> state;
    private final RegistrationAccess<T> access;

    ConfigRuntime(ConfigState<T> state, RegistrationAccess<T> access) {
        this.state = Objects.requireNonNull(state, "state");
        this.access = Objects.requireNonNull(access, "access");
    }

    public T publishedSnapshot() {
        return state.published();
    }

    public T canonicalSnapshot() {
        return state.canonical();
    }

    public T isolatedLocalCandidate() {
        return state.copyOfLocal();
    }

    public T isolatedCandidate(T source) {
        return state.copy(source);
    }

    public Optional<T> pendingCandidate() {
        return state.pending();
    }

    public boolean hasPendingCandidate() {
        return state.hasPending();
    }

    public boolean remoteActive() {
        return state.remoteActive();
    }

    public boolean isStale(T canonical) {
        return state.canonical() != canonical;
    }

    public Checkpoint<T> checkpoint() {
        return new Checkpoint<>(state.checkpoint());
    }

    public boolean restoreIfCurrent(T expectedCanonical, Checkpoint<T> checkpoint) {
        Objects.requireNonNull(checkpoint, "checkpoint");
        synchronized (state.operationLock()) {
            if (isStale(expectedCanonical)) {
                return false;
            }
            state.restore(checkpoint.saved);
            return true;
        }
    }

    public Transition<T> publishValidatedRemote(T active, T pending, Path pendingPath) {
        return transition(state.replaceRemote(active, pending, pendingPath));
    }

    public Transition<T> publishValidatedLocal(T active, T pending, Path pendingPath) {
        return transition(state.replaceLocal(active, pending, pendingPath));
    }

    public Transition<T> clearRemote() {
        return transition(state.clearRemote());
    }

    public <R> R locked(Supplier<R> work) {
        return access.locked(work);
    }

    public <R> R writing(Supplier<R> work) {
        return access.operate(work);
    }

    public void writingWithCallbacks(Consumer<RegisteredConfig.CallbackQueue> work) {
        access.operateWithCallbacks(callbacks -> {
            work.accept(callbacks);
            return null;
        });
    }

    private Transition<T> transition(ConfigState.Transition<T> transition) {
        return new Transition<>(transition.before(), transition.after(), transition.published());
    }

    public record Transition<T>(T before, T after, T published) {}

    public static final class Checkpoint<T> {
        private final ConfigState.Saved<T> saved;

        private Checkpoint(ConfigState.Saved<T> saved) {
            this.saved = saved;
        }
    }
}
