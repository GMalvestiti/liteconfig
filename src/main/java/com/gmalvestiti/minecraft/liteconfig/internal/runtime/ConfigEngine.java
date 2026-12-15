package com.gmalvestiti.minecraft.liteconfig.internal.runtime;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigExtension;
import com.gmalvestiti.minecraft.liteconfig.api.spi.StateCloner;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigModel;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigExceptionHandler;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigOutcome;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.StateCopies;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.ConfigGuard;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.DeclaredConfig;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigObjectFactory;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigStorage;

import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ConfigEngine<T> {

    private static final String AFTER_LOAD = "afterLoad";
    private static final String BEFORE_SAVE = "beforeSave";

    private final ConfigModel<T> model;
    private final ConfigStorage<T> storage;
    private final StateCloner<T> cloner;
    private final ConfigGuard<T> guard;
    private final ConfigExceptionHandler exceptionHandler;

    public ConfigEngine(
        ConfigModel<T> model,
        ConfigStorage<T> storage,
        StateCloner<T> cloner,
        ConfigGuard<T> guard,
        ConfigExceptionHandler exceptionHandler
    ) {
        this.model = model;
        this.storage = storage;
        this.cloner = cloner;
        this.guard = guard;
        this.exceptionHandler = exceptionHandler;
    }

    public T initialize() {
        return ConfigObjectFactory.newInstance(model.type(), model.scope());
    }

    public T load() {
        return loadOr(this::initialize);
    }

    public T loadOr(Supplier<T> defaults) {
        T loaded = storage.read();

        if (loaded == null) {
            loaded = defaults.get();
        }

        invoke(AFTER_LOAD, loaded, ConfigExtension::afterLoad);

        return loaded;
    }

    public <R> ConfigOutcome<R> read(Supplier<R> load) {
        try {
            return exceptionHandler.onRead(model.type(), load);
        } catch (LiteConfigException failure) {
            if (!failure.defect()) {
                model.scope().logError(failure.rawMessage(), failure);
            }
            throw failure;
        }
    }

    public ConfigOutcome<T> readValidated(Supplier<T> defaults) {
        return read(() -> {
            T candidate = loadOr(defaults);
            guard.normalizeAndValidate(candidate);
            return candidate;
        });
    }

    public void persist(ConfigOutcome<?> read, T value) {
        if (!read.ioLoadFailed()) {
            exceptionHandler.onWrite(() -> saveLoaded(value));
        }
    }

    public void save(T data) {
        storage.write(prepareSave(data, false, null), false);
    }

    public void saveLoaded(T data) {
        storage.write(prepareSave(data, false, null), true);
    }

    public void save(T data, Consumer<T> finish) {
        storage.write(prepareSave(data, true, finish), false);
    }

    public ConfigStorage.PreparedWrite prepareRestartWrite(T data, Consumer<T> finish) {
        return storage.prepareRestartWrite(prepareSave(data, true, finish));
    }

    public T restartFileState(T defaults) {
        T persisted = storage.read();
        return persisted == null ? defaults : persisted;
    }

    private T prepareSave(T data, boolean isolate, Consumer<T> finish) {
        boolean hook = DeclaredConfig.of(model.type()).hasBeforeSave();
        T candidate = isolate || hook ? StateCopies.isolated(cloner, data, model.scope()) : data;

        if (hook) {
            invoke(BEFORE_SAVE, candidate, ConfigExtension::beforeSave);
            guard.normalize(candidate);
        }

        if (finish != null) {
            finish.accept(candidate);
        }

        return candidate;
    }

    private void invoke(String hook, T root, Consumer<ConfigExtension> call) {
        if (!(root instanceof ConfigExtension extension)) {
            return;
        }

        try {
            call.accept(extension);
        } catch (LiteConfigException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw model.scope().exception(ConfigError.EXTENSION_HOOK_FAILED, ex,
                model.type().getSimpleName() + "." + hook,
                ex
            );
        }
    }
}
