package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigSubscription;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.OperationResult;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigMetadata;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.event.ConfigEventNotifier;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

final class RegistrationAccess<T> implements ConfigHandle<T> {

    private final AtomicReference<RegisteredConfig<T>> registration;
    private final ConfigState<T> state;
    private final OperationRunner<T> operationRunner;
    private LocalConfigOperations<T> localOperations;

    RegistrationAccess(RegisteredConfig<T> registration) {
        this.registration = new AtomicReference<>(registration);
        this.state = registration.state();
        ConfigScope scope = registration.model().scope();
        this.operationRunner = new OperationRunner<>(state, scope, registration.model().typeName());
        this.localOperations = new LocalConfigOperations<>(registration);
    }

    @Override
    public T data() {
        return state.published();
    }

    @Override
    public ConfigMetadata metadata() {
        return openRegistration().model().metadata();
    }

    @Override
    public T copy() {
        return openState().copyOfCanonical();
    }

    @Override
    public Optional<T> pending() {
        return openState().pending();
    }

    @Override
    public ConfigType type() {
        return openRegistration().pathResolver().type();
    }

    @Override
    public boolean isActive() {
        return openRegistration().isActive();
    }

    @Override
    public boolean isWritable() {
        return operate(() -> localOperations.isWritable());
    }

    @Override
    public Optional<Path> path() {
        return openRegistration().pathResolver().activePath();
    }

    @Override
    public OperationResult load() {
        return operateWithCallbacks(callbacks -> localOperations.load(callbacks));
    }

    @Override
    public OperationResult update(Consumer<T> mutator) {
        return applyUpdate(mutator, false);
    }

    @Override
    public OperationResult updateAndSave(Consumer<T> mutator) {
        return applyUpdate(mutator, true);
    }

    @Override
    public OperationResult validate(Consumer<T> mutator) {
        return operate(() -> localOperations.validate(mutator));
    }

    private OperationResult applyUpdate(Consumer<T> mutator, boolean save) {
        return operateWithCallbacks(callbacks -> localOperations.update(mutator, save, callbacks));
    }

    @Override
    public OperationResult save() {
        return operateWithCallbacks(callbacks -> localOperations.save(callbacks));
    }

    <V> V operate(Supplier<V> operation) {
        return operationRunner.operate(operation);
    }

    <V> V operateWithCallbacks(Function<RegisteredConfig.CallbackQueue, V> operation) {
        return operationRunner.operateWithCallbacks(operation);
    }

    void operateWithCallbacksIfOpen(Consumer<RegisteredConfig.CallbackQueue> operation) {
        operationRunner.operateWithCallbacksIfOpen(operation);
    }

    <V> V locked(Supplier<V> operation) {
        return operationRunner.locked(operation);
    }

    @Override
    public ConfigSubscription onUpdate(Consumer<T> listener) {
        return subscribe(listener, notifier -> notifier.addUpdateEvent(listener));
    }

    @Override
    public ConfigSubscription onLoad(Consumer<T> listener) {
        return subscribe(listener, notifier -> notifier.addLoadEvent(listener));
    }

    @Override
    public ConfigSubscription onSave(Consumer<T> listener) {
        return subscribe(listener, notifier -> notifier.addSaveEvent(listener));
    }

    private ConfigSubscription subscribe(
        Consumer<T> listener,
        Function<ConfigEventNotifier<T>, ConfigSubscription> eventRegistration
    ) {
        return operationRunner.locked(() -> operationRunner.isClosed() || listener == null ? ConfigSubscription.NONE :
            eventRegistration.apply(registration.get().handleEvents()));
    }

    @Override
    public void close() {
        operationRunner.close(() -> registration.get().handleEvents().close(), this::release);
    }

    private void release() {
        try {
            registration.get().releaseResources();
        } finally {
            localOperations = null;
            state.release();
            registration.set(null);
        }
    }

    boolean isClosed() {
        return operationRunner.isClosed();
    }

    private RegisteredConfig<T> openRegistration() {
        RegisteredConfig<T> current = registration.get();
        ensureOpen();
        return current;
    }

    private ConfigState<T> openState() {
        ensureOpen();
        return state;
    }

    void ensureOpen() {
        operationRunner.ensureOpen();
    }
}
