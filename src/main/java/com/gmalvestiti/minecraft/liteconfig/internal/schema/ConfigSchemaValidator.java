package com.gmalvestiti.minecraft.liteconfig.internal.schema;

import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

public final class ConfigSchemaValidator {

    private ConfigSchemaValidator() {}

    public static void validate(Class<?> rootType, ConfigScope scope) {
        if (!rootType.isAnnotationPresent(Config.class)) {
            throw scope.exception(ConfigError.MISSING_CONFIG_MARKER, rootType.getName());
        }

        rejectConfigReferences(rootType, ConfigFieldPlan.of(rootType), scope, new HashSet<>());
        rejectReservedVersionKey(DeclaredConfig.of(rootType), rootType, scope);
    }

    private static void rejectConfigReferences(
        Class<?> type,
        ConfigFieldPlan fields,
        ConfigScope scope,
        Set<Class<?>> visited
    ) {
        if (!visited.add(type)) {
            return;
        }

        for (Field field : type.getDeclaredFields()) {
            if (field.getType().isAnnotationPresent(Config.class)) {
                throw scope.exception(ConfigError.CONFIG_REFERENCE_FORBIDDEN, field.getName(), type.getName());
            }
        }

        for (DeclaredProperty property : fields.properties(type)) {
            if (fields.descendable(property)) {
                rejectConfigReferences(property.type(), fields, scope, visited);
            }
        }
    }

    private static void rejectReservedVersionKey(DeclaredConfig declared, Class<?> configType, ConfigScope scope) {
        if (declared.version() <= 0) {
            return;
        }

        DeclaredProperty claimed = declared.property(DeclaredConfig.VERSION_KEY);
        if (claimed != null) {
            throw scope.exception(
                ConfigError.RESERVED_VERSION_KEY,
                claimed.field().getName(),
                configType.getName(),
                DeclaredConfig.VERSION_KEY);
        }
    }
}
