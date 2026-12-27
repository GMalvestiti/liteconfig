package com.gmalvestiti.minecraft.liteconfig.internal.runtime.event;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigFieldPlan;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.DeclaredProperty;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class ConfigFieldListeners<T> {

    private static final MethodType LISTENER_TYPE =
        MethodType.methodType(void.class, Object.class, Object.class, Object.class, boolean.class);
    private static final Runnable NOOP = () -> { };

    private final ConfigScope scope;
    private final ConfigFieldAccess fieldAccess;
    private final List<ConfigFieldListener> listeners;
    private volatile boolean closed;

    private ConfigFieldListeners(
        ConfigScope scope,
        ConfigFieldAccess fieldAccess,
        List<ConfigFieldListener> listeners
    ) {
        this.scope = scope;
        this.fieldAccess = fieldAccess;
        this.listeners = List.copyOf(listeners);
    }

    public static <T> ConfigFieldListeners<T> resolve(
        Class<T> rootType,
        ConfigFieldPlan fields,
        ConfigScope scope,
        ConfigFieldAccess fieldAccess
    ) {
        List<ConfigFieldListener> listeners = new ArrayList<>();
        collect(rootType, fields, new Field[0], new LinkedHashSet<>(), listeners, scope);
        return new ConfigFieldListeners<>(scope, fieldAccess, listeners);
    }

    public Runnable enqueueChanged(T oldState, T newState, boolean fromSync) {
        if (listeners.isEmpty()) {
            return NOOP;
        }

        return () -> {
            if (!closed) {
                invoke(oldState, newState, fromSync);
            }
        };
    }

    public void close() {
        closed = true;
    }

    public Runnable enqueueSynced(
        T oldState,
        T newState,
        Runnable after
    ) {
        return () -> {
            if (!closed) {
                invoke(oldState, newState, true);
                after.run();
            }
        };
    }

    private void invoke(T oldState, T newState, boolean fromSync) {
        for (ConfigFieldListener listener : listeners) {
            try {
                listener.invokeIfChanged(
                    fieldAccess,
                    oldState,
                    newState,
                    fromSync);
            } catch (Throwable failure) {
                report(failure);
            }
        }
    }

    private static void collect(
        Class<?> ownerType,
        ConfigFieldPlan fields,
        Field[] prefix,
        Set<Class<?>> ancestors,
        List<ConfigFieldListener> listeners,
        ConfigScope scope
    ) {
        if (!ancestors.add(ownerType)) {
            return;
        }

        for (DeclaredProperty property : fields.properties(ownerType)) {

            Field field = property.field();
            Field[] chain = Arrays.copyOf(prefix, prefix.length + 1);
            chain[chain.length - 1] = field;

            Optional<String> problem = property.listenerProblem();
            if (problem.isPresent()) {
                throw invalid(field, scope, problem.get());
            }

            Optional<Method> listener = property.listener();
            listener.ifPresent(method -> listeners.add(new ConfigFieldListener(List.of(chain), bind(method, field, scope))));

            if (fields.descendable(property)) {
                collect(property.type(), fields, chain, ancestors, listeners, scope);
            }
        }

        ancestors.remove(ownerType);
    }

    private static MethodHandle bind(Method method, Field field, ConfigScope scope) {
        try {
            return MethodHandles.lookup().unreflect(method).asType(LISTENER_TYPE);
        } catch (IllegalAccessException | RuntimeException _) {
            throw invalid(field, scope, "the method is not accessible");
        }
    }

    private static LiteConfigException invalid(Field field, ConfigScope scope, String reason) {
        return scope.exception(
            ConfigError.INVALID_PROPERTY_LISTENER,
            field.getName(),
            field.getDeclaringClass().getName(),
            reason
        );
    }

    private void report(Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }

        LiteConfigException reported = scope.exception(
            ConfigError.CHANGE_LISTENER_FAILED, failure, String.valueOf(failure.getMessage()));

        scope.logError(reported.rawMessage(), failure);
    }
}
