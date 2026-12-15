package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.OperationResult;
import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigOutcome;
import com.gmalvestiti.minecraft.liteconfig.shared.ConfigOperation;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

final class LocalConfigOperations<T> {

    private static final OperationResult ACCEPTED = new OperationResult.Accepted();

    private final RegisteredConfig<T> registration;
    private final ConfigState<T> state;

    LocalConfigOperations(RegisteredConfig<T> registration) {
        this.registration = registration;
        this.state = registration.state();
    }

    OperationResult load(RegisteredConfig.CallbackQueue callbacks) {
        return refusal()
            .map(reason -> refuse(ConfigOperation.LOAD, reason))
            .orElseGet(() -> loadState(callbacks));
    }

    OperationResult update(Consumer<T> mutator, boolean save, RegisteredConfig.CallbackQueue callbacks) {
        return refusal()
            .map(reason -> refuse(ConfigOperation.UPDATE, reason))
            .orElseGet(() -> updateState(mutator, save, callbacks));
    }

    OperationResult validate(Consumer<T> mutator) {
        ConfigOutcome<LocalChange<T>> candidate = registration.exceptionHandler().onValidate(
            () -> localChange(candidate(mutator)));
        return candidate.completed() ? ACCEPTED : rejected(ConfigOperation.UPDATE, candidate);
    }

    boolean isWritable() {
        return refusal().isEmpty();
    }

    OperationResult save(RegisteredConfig.CallbackQueue callbacks) {
        return refusal()
            .map(reason -> refuse(ConfigOperation.SAVE, reason))
            .orElseGet(() -> saveState(callbacks));
    }

    private OperationResult loadState(RegisteredConfig.CallbackQueue callbacks) {
        ConfigOutcome<LocalChange<T>> read = registration.engine().read(
            () -> localLoad(registration.engine().load()));

        LocalChange<T> loaded = read.valueOr(() -> localLoad(registration.declaredDefaults()));

        if (read.completed()) {
            publishLocalChange(loaded, ConfigOperation.LOAD, callbacks);
            logCompleted(ConfigOperation.LOAD);
            return ACCEPTED;
        }

        state.replaceLocal(loaded.active(), loaded.pending(),
            registration.pathResolver().restartPath());
        return rejected(ConfigOperation.LOAD, read);
    }

    private OperationResult updateState(
        Consumer<T> mutator,
        boolean save,
        RegisteredConfig.CallbackQueue callbacks
    ) {
        ConfigOutcome<LocalChange<T>> candidate =
            registration.exceptionHandler().onUpdate(() -> localChange(candidate(mutator)));

        if (candidate.degraded()) {
            return rejected(ConfigOperation.UPDATE, candidate);
        }

        LocalChange<T> next = candidate.value().orElseThrow();
        if (save) {
            ConfigOutcome<Void> write = registration.exceptionHandler().onWrite(
                () -> registration.saveLocal(next.active(), next.pending()));
            if (write.degraded()) {
                return rejected(ConfigOperation.WRITE, write);
            }
        }

        T published = publishLocalChange(next, ConfigOperation.UPDATE, callbacks);
        if (save) {
            notifySaved(published, callbacks);
        }

        return ACCEPTED;
    }

    private T candidate(Consumer<T> mutator) {
        Objects.requireNonNull(mutator, "mutator");

        ConfigType ownership = registration.pathResolver().type();
        T next = ownership == ConfigType.SERVER ? state.copyOfCanonical()
            : state.pending().orElseGet(state::copyOfCanonical);

        if (ownership == ConfigType.SERVER) {
            state.pending().ifPresent(pending -> registration.guard().keepRestartValues(pending, next));
        }

        mutator.accept(next);
        return next;
    }

    private LocalChange<T> localChange(T desired) {
        registration.guard().normalizeAndValidate(desired);

        if (!registration.guard().hasRestartChanges(state.canonical(), desired)) {
            return new LocalChange<>(desired, null);
        }

        T active = state.copy(desired);
        registration.guard().keepRestartValues(state.canonical(), active);
        registration.guard().validate(active);

        return new LocalChange<>(active, desired);
    }

    private LocalChange<T> localLoad(T desired) {
        if (registration.hasPendingRestartFile()) {
            state.pending().ifPresent(pending -> registration.guard().keepRestartValues(pending, desired));
        }
        return localChange(desired);
    }

    private T publishLocalChange(
        LocalChange<T> next,
        ConfigOperation operation,
        RegisteredConfig.CallbackQueue callbacks
    ) {
        ConfigState.Transition<T> transition = state.replaceLocal(next.active(), next.pending(),
            registration.pathResolver().restartPath());
        queueChangeCallbacks(transition, operation, callbacks);
        return transition.published();
    }

    private OperationResult saveState(RegisteredConfig.CallbackQueue callbacks) {
        T canonical = state.canonical();
        T published = state.published();

        ConfigOutcome<Void> write = registration.exceptionHandler().onWrite(
            () -> registration.saveLocal(canonical));
        if (write.degraded()) {
            return rejected(ConfigOperation.WRITE, write);
        }

        notifySaved(published, callbacks);
        return ACCEPTED;
    }

    private void queueChangeCallbacks(
        ConfigState.Transition<T> transition,
        ConfigOperation operation,
        RegisteredConfig.CallbackQueue callbacks
    ) {
        callbacks.enqueue(registration.fieldListeners().enqueueChanged(
            transition.before(), transition.after(), false));

        if (operation == ConfigOperation.LOAD) {
            callbacks.enqueue(() -> registration.handleEvents().notifyLoaded(transition.published()));
        } else {
            callbacks.enqueue(() -> registration.handleEvents().notifyUpdated(transition.published()));
        }

        callbacks.enqueue(registration.localChangeNotifier()::notifyLocalChange);
    }

    private void notifySaved(T published, RegisteredConfig.CallbackQueue callbacks) {
        logCompleted(ConfigOperation.SAVE);
        callbacks.enqueue(() -> registration.handleEvents().notifySaved(published));
    }

    private Optional<String> refusal() {
        if (state.remoteActive()) {
            return Optional.of("remote");
        }
        return registration.isLocallyWritable() ? Optional.empty() : Optional.of("inactive");
    }

    private OperationResult refuse(ConfigOperation operation, String reason) {
        reject(operation, reason);
        return new OperationResult.Rejected(List.of(Violation.of("handle." + reason,
            "Cannot " + operation.displayName() + " a " + reason + " config locally")));
    }

    private static OperationResult rejected(ConfigOperation operation, ConfigOutcome<?> outcome) {
        List<Violation> violations = outcome.violations();
        if (!violations.isEmpty()) {
            return new OperationResult.Rejected(violations);
        }

        String message = Objects.requireNonNullElse(outcome.failure().orElseThrow().getMessage(),
            "Config " + operation.displayName() + " failed");
        return new OperationResult.Rejected(List.of(
            Violation.of("handle." + operation.displayName(), message)));
    }

    private void reject(ConfigOperation operation, String reason) {
        registration.exceptionHandler().reject(operation, registration.model().scope().exception(
            ConfigError.HANDLE_OPERATION_UNSUPPORTED, reason, operation.displayName()));
    }

    private void logCompleted(ConfigOperation operation) {
        registration.model().scope().logDebug(
            "Config %s operation completed successfully", operation.displayName());
    }

    private record LocalChange<T>(T active, T pending) {}
}
