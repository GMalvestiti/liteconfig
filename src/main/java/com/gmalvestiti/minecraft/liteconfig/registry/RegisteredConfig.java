package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.spi.StateCloner;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigModel;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigSchemaValidator;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.ConfigEngine;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.event.ConfigEventNotifier;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.event.ConfigLocalChangeNotifier;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.StateCopies;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncRegistry;
import com.gmalvestiti.minecraft.liteconfig.internal.sync.codec.ConfigSyncSchema;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigExceptionHandler;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigOutcome;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigFileOwnership;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigPathResolver;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigStorage;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigObjectFactory;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.event.ConfigFieldListeners;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.ConfigGuard;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.migration.ConfigMigrations;

import java.util.Objects;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class RegisteredConfig<T> {

    @FunctionalInterface
    public interface CallbackQueue {
        void enqueue(Runnable callback);
    }

    private final ConfigModel<T> model;
    private final ConfigEngine<T> engine;
    private final ConfigGuard<T> guard;
    private final ConfigSyncSchema<T> syncSchema;
    private final ConfigEventNotifier<T> handleEvents;
    private final ConfigFieldListeners<T> fieldListeners;
    private final ConfigLocalChangeNotifier localChangeNotifier;
    private final ConfigExceptionHandler exceptionHandler;
    private final ConfigState<T> state;
    private final ConfigPathResolver pathResolver;
    private final T declaredDefaults;
    private final RegistrationAccess<T> access;
    private final ConfigRuntime<T> runtime;
    private final Consumer<? super RegisteredConfig<T>> onRegistryRelease;
    private final Consumer<? super RegisteredConfig<T>> onSyncRelease;
    private boolean released;
    private boolean ownedResourcesReleased;

    private record ConfigCollaborators<T>(
        ConfigModel<T> model,
        ConfigEngine<T> engine,
        ConfigGuard<T> guard,
        ConfigSyncSchema<T> syncSchema,
        ConfigState<T> state,
        ConfigPathResolver pathResolver
    ) {}

    private RegisteredConfig(
        ConfigCollaborators<T> collaborators,
        ConfigEventNotifier<T> handleEvents,
        ConfigExceptionHandler exceptionHandler,
        T declaredDefaults,
        ConfigFieldListeners<T> fieldListeners,
        Consumer<? super RegisteredConfig<T>> onRegistryRelease,
        Consumer<? super RegisteredConfig<T>> onSyncRelease
    ) {
        this.model = collaborators.model();
        this.engine = collaborators.engine();
        this.guard = collaborators.guard();
        this.syncSchema = collaborators.syncSchema();
        this.handleEvents = handleEvents;
        this.fieldListeners = fieldListeners;
        this.localChangeNotifier = new ConfigLocalChangeNotifier(model.scope());
        this.exceptionHandler = exceptionHandler;
        this.state = collaborators.state();
        this.pathResolver = collaborators.pathResolver();
        this.declaredDefaults = declaredDefaults;
        this.onRegistryRelease = Objects.requireNonNull(onRegistryRelease, "onRegistryRelease");
        this.onSyncRelease = Objects.requireNonNull(onSyncRelease, "onSyncRelease");
        this.access = new RegistrationAccess<>(this);
        this.runtime = new ConfigRuntime<>(state, access);
    }

    public ConfigModel<T> model() {
        return model;
    }

    public ConfigEngine<T> engine() {
        return engine;
    }

    public ConfigGuard<T> guard() {
        return guard;
    }

    public ConfigSyncSchema<T> syncSchema() {
        return syncSchema;
    }

    public ConfigEventNotifier<T> handleEvents() {
        return handleEvents;
    }

    public ConfigFieldListeners<T> fieldListeners() {
        return fieldListeners;
    }

    public ConfigLocalChangeNotifier localChangeNotifier() {
        return localChangeNotifier;
    }

    public ConfigExceptionHandler exceptionHandler() {
        return exceptionHandler;
    }

    public ConfigState<T> state() {
        return state;
    }

    public ConfigRuntime<T> runtime() {
        return runtime;
    }

    public ConfigPathResolver pathResolver() {
        return pathResolver;
    }

    public ConfigHandle<T> access() {
        return access;
    }

    public <R> R writing(Supplier<R> work) {
        return runtime.writing(work);
    }

    public boolean isClosed() {
        return access.isClosed();
    }

    void ensureOpen() {
        access.ensureOpen();
    }

    public boolean isActive() {
        return isLocallyWritable() || state.remoteActive();
    }

    public boolean isLocallyWritable() {
        return pathResolver.isLocallyWritable();
    }

    public T declaredDefaults() {
        return state.copy(declaredDefaults);
    }

    public void saveLocal(T data) {
        T pending = hasPendingRestartFile() ? state.pending().orElse(null) : null;
        saveLocal(data, pending);
    }

    void saveLocal(T data, T pending) {
        if (pending == null) {
            engine.save(data);
        } else {
            engine.save(data, candidate -> {
                guard.keepRestartValues(pending, candidate);
                guard.normalize(candidate);
                guard.validate(candidate);
            });
        }
    }

    public boolean hasPendingRestartFile() {
        return state.pendingAt(pathResolver.restartPath());
    }

    @SuppressWarnings("java:S1181")
    void worldContext(Path worldRoot, boolean notify) {
        if (pathResolver.type() != ConfigType.WORLD) {
            return;
        }

        access.operateWithCallbacksIfOpen(callbacks -> {
            T next;
            boolean loadedSuccessfully = false;

            try {
                if (!pathResolver.bindWorld(worldRoot)) {
                    return;
                }

                ConfigSyncRegistry.refreshLocalContext(this);

                if (isLocallyWritable()) {
                    ConfigOutcome<T> read = engine.readValidated(this::declaredDefaults);

                    next = read.valueOr(this::declaredDefaults);
                    loadedSuccessfully = read.completed();
                    engine.persist(read, next);
                } else {
                    next = declaredDefaults();
                }
            } catch (RuntimeException | Error failure) {
                pathResolver.bindWorld(null);
                ConfigSyncRegistry.refreshLocalContext(this);
                state.replaceLocal(declaredDefaults(), null, null);
                throw failure;
            }

            ConfigState.Transition<T> transition = state.replaceLocal(next, null, null);
            if (notify) {
                callbacks.enqueue(fieldListeners.enqueueChanged(
                    transition.before(), transition.after(), false));

                if (loadedSuccessfully) {
                    callbacks.enqueue(() -> handleEvents.notifyLoaded(transition.published()));
                } else if (!isLocallyWritable()) {
                    callbacks.enqueue(() -> handleEvents.notifyUpdated(transition.published()));
                }

                callbacks.enqueue(localChangeNotifier::notifyLocalChange);
            }
        });
    }

    public static <T> RegisteredConfig<T> create(
        Class<T> type,
        ConfigScope scope,
        Path baseDirectory,
        ConfigFileOwnership ownership,
        Consumer<? super RegisteredConfig<T>> afterCreation
    ) {
        return create(type, scope, baseDirectory, ownership, afterCreation,
            RegisteredConfig::releaseOwnedResources);
    }

    @SuppressWarnings("java:S1181")
    static <T> RegisteredConfig<T> create(
        Class<T> type,
        ConfigScope scope,
        Path baseDirectory,
        ConfigFileOwnership ownership,
        Consumer<? super RegisteredConfig<T>> afterCreation,
        Consumer<? super RegisteredConfig<T>> onRegistryRelease
    ) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(scope, "scope");
        Path normalizedBaseDirectory = Objects.requireNonNull(baseDirectory, "baseDirectory")
            .toAbsolutePath()
            .normalize();
        Objects.requireNonNull(afterCreation, "afterCreation");

        Config declaration = type.getAnnotation(Config.class);
        if (declaration == null) {
            throw scope.exception(ConfigError.MISSING_CONFIG_MARKER, type.getName());
        }

        ConfigModel<T> model = ConfigModel.of(type, scope);
        ConfigFieldListeners<T> fieldListeners = ConfigFieldListeners.resolve(
            model.type(), model.fields(), model.scope(), model.fieldAccess());
        StateCloner<T> stateCloner = createStateCloner(declaration, model.scope());

        ConfigPathResolver pathResolver = new ConfigPathResolver(
            model.type(),
            normalizedBaseDirectory,
            model.scope(),
            ownership);

        RegisteredConfig<T> created = null;
        try {
            ConfigStorage<T> storage = new ConfigStorage<>(model.type(), pathResolver, model.scope());

            ConfigExceptionHandler exceptionHandler = new ConfigExceptionHandler(
                model.scope(),
                declaration.readFailurePolicy(),
                declaration.writeFailurePolicy(),
                declaration.updateFailurePolicy(),
                ignored -> storage.backupCorrupted());

            ConfigSchemaValidator.validate(model.type(), model.scope());
            ConfigMigrations.of(model.type()).validate(model.scope());

            ConfigSyncSchema<T> syncSchema = ConfigSyncSchema.create(model);
            ConfigGuard<T> guard = new ConfigGuard<>(model, syncSchema == null ? null : syncSchema::validate);

            ConfigEngine<T> engine = new ConfigEngine<>(model, storage, stateCloner, guard, exceptionHandler);
            T defaults = engine.initialize();
            guard.normalizeAndValidate(defaults);

            T declaredDefaults = StateCopies.isolated(stateCloner, defaults, model.scope());

            ConfigState<T> state = new ConfigState<>(stateCloner, model.scope(),
                initialState(engine,
                    () -> StateCopies.isolated(stateCloner, declaredDefaults, model.scope()),
                    pathResolver.isLocallyWritable()));

            ConfigEventNotifier<T> handleEvents = new ConfigEventNotifier<>(model.scope(), state.operationLock());

            created = new RegisteredConfig<>(
                new ConfigCollaborators<>(model, engine, guard, syncSchema, state, pathResolver),
                handleEvents,
                exceptionHandler,
                declaredDefaults,
                fieldListeners,
                onRegistryRelease,
                ConfigSyncRegistry::unregister);

            afterCreation.accept(created);
            created.access.ensureOpen();

            return created;
        } catch (RuntimeException | Error failure) {
            try {
                if (created == null) {
                    pathResolver.close();
                } else {
                    created.access.close();
                }
            } catch (RuntimeException | Error cleanupFailure) {
                if (failure != cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
    }

    void releaseResources() {
        if (released) {
            return;
        }

        released = true;

        Throwable failure = null;
        failure = runCleanup(() -> onRegistryRelease.accept(this), failure);
        failure = runCleanup(() -> onSyncRelease.accept(this), failure);
        throwCleanupFailure(failure);
    }

    void releaseOwnedResources() {
        if (ownedResourcesReleased) {
            return;
        }
        ownedResourcesReleased = true;

        Throwable failure = null;
        failure = runCleanup(fieldListeners::close, failure);
        failure = runCleanup(pathResolver::close, failure);
        throwCleanupFailure(failure);
    }

    private static void throwCleanupFailure(Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }

        if (failure instanceof Error error) {
            throw error;
        }
    }

    @SuppressWarnings("java:S1181")
    private static Throwable runCleanup(Runnable cleanup, Throwable failure) {
        try {
            cleanup.run();
        } catch (RuntimeException | Error cleanupFailure) {
            if (failure == null) {
                return cleanupFailure;
            }

            if (failure != cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
        }
        return failure;
    }

    @SuppressWarnings("unchecked")
    private static <T> StateCloner<T> createStateCloner(Config declaration, ConfigScope scope) {
        return (StateCloner<T>) ConfigObjectFactory.newInstance(declaration.stateCloner(), scope);
    }

    private static <T> T initialState(
        ConfigEngine<T> engine,
        Supplier<T> defaults,
        boolean locallyWritable
    ) {
        if (!locallyWritable) {
            return defaults.get();
        }

        ConfigOutcome<T> read = engine.readValidated(defaults);
        T initial = read.valueOr(defaults);
        engine.persist(read, initial);
        return initial;
    }
}
