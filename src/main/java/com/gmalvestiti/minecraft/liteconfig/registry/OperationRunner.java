package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

@SuppressWarnings("java:S1181")
final class OperationRunner<T> {

    private final ConfigState<T> state;
    private final ConfigScope scope;
    private final String typeName;
    private volatile boolean closed;
    private boolean operationInProgress;
    private int callbackBatchesInProgress;
    private boolean released;
    private Runnable releaseAction;

    OperationRunner(ConfigState<T> state, ConfigScope scope, String typeName) {
        this.state = state;
        this.scope = scope;
        this.typeName = typeName;
    }

    <V> V operate(Supplier<V> operation) {
        ensureOpen();
        return state.writing(() -> runOperation(operation));
    }

    <V> V operateWithCallbacks(Function<RegisteredConfig.CallbackQueue, V> operation) {
        ensureOpen();
        return writeWithCallbacks(operation, false);
    }

    void operateWithCallbacksIfOpen(Consumer<RegisteredConfig.CallbackQueue> operation) {
        writeWithCallbacks(callbacks -> {
            operation.accept(callbacks);
            return null;
        }, true);
    }

    <V> V locked(Supplier<V> work) {
        synchronized (state.operationLock()) {
            return work.get();
        }
    }

    void close(Runnable closeEvents, Runnable releaseResources) {
        locked(() -> {
            if (!closed) {
                closed = true;
                releaseAction = releaseResources;
                closeEvents.run();
                if (!operationInProgress && callbackBatchesInProgress == 0) {
                    release();
                }
            }
            return null;
        });
    }

    boolean isClosed() {
        return closed;
    }

    void ensureOpen() {
        if (closed) {
            throw scope.exception(ConfigError.HANDLE_CLOSED, typeName);
        }
    }

    private <V> V writeWithCallbacks(
        Function<RegisteredConfig.CallbackQueue, V> operation,
        boolean skipWhenClosed
    ) {
        List<Runnable> deferredCallbacks = new ArrayList<>();
        boolean[] callbackQueued = {false};
        RegisteredConfig.CallbackQueue callbackQueue = callback -> {
            if (!callbackQueued[0]) {
                callbackBatchesInProgress++;
                callbackQueued[0] = true;
            }
            deferredCallbacks.add(Objects.requireNonNull(callback, "callback"));
        };

        V result;
        try {
            result = state.writing(() -> {
                if (skipWhenClosed && closed) {
                    return null;
                }
                return runOperation(() -> operation.apply(callbackQueue));
            });
        } catch (RuntimeException | Error failure) {
            if (callbackQueued[0]) {
                finishCallbackBatch(failure);
            }
            throw failure;
        }

        Throwable callbackFailure = null;
        try {
            for (Runnable callback : deferredCallbacks) {
                callback.run();
            }
            return result;
        } catch (RuntimeException | Error failure) {
            callbackFailure = failure;
            throw failure;
        } finally {
            if (callbackQueued[0]) {
                finishCallbackBatch(callbackFailure);
            }
        }
    }

    private void finishCallbackBatch(Throwable failure) {
        try {
            synchronized (state.operationLock()) {
                callbackBatchesInProgress--;
                if (closed && !operationInProgress && callbackBatchesInProgress == 0) {
                    release();
                }
            }
        } catch (RuntimeException | Error cleanupFailure) {
            if (failure == null) {
                throw cleanupFailure;
            }
            if (cleanupFailure != failure) {
                failure.addSuppressed(cleanupFailure);
            }
        }
    }

    private <V> V runOperation(Supplier<V> operation) {
        ensureOpen();
        operationInProgress = true;
        Throwable failure = null;

        try {
            return operation.get();
        } catch (RuntimeException | Error raised) {
            failure = raised;
            throw raised;
        } finally {
            operationInProgress = false;
            releaseIfClosed(failure);
        }
    }

    private void releaseIfClosed(Throwable failure) {
        if (!closed || callbackBatchesInProgress != 0) {
            return;
        }

        try {
            release();
        } catch (RuntimeException | Error cleanupFailure) {
            if (failure == null) {
                throw cleanupFailure;
            }

            if (failure != cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
        }
    }

    private void release() {
        if (released) {
            return;
        }
        released = true;
        Runnable action = releaseAction;
        releaseAction = null;
        action.run();
    }
}
