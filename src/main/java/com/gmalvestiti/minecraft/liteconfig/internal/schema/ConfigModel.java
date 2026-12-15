package com.gmalvestiti.minecraft.liteconfig.internal.schema;

import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigMetadata;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;

import java.util.Objects;

/**
 * Registration-scoped metadata paired with cached class-only facts.
 *
 * @param <T> the root config type
 * @param type the root class
 * @param fields its shared immutable field plan
 * @param scope this registration's diagnostic context
 * @param fieldAccess field access that reports failures through this scope
 * @param metadata metadata built from fresh defaults for this registration
 */
public record ConfigModel<T>(
    Class<T> type,
    ConfigFieldPlan fields,
    ConfigScope scope,
    ConfigFieldAccess fieldAccess,
    ConfigMetadata metadata
) {

    public ConfigModel {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(fields, "fields");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(fieldAccess, "fieldAccess");
        Objects.requireNonNull(metadata, "metadata");
    }

    /**
     * Reuses class declarations and field plans while evaluating defaults for new metadata.
     *
     * @param type the config class
     * @param scope the registration's diagnostic context
     * @return a model owned by the registration
     * @throws com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException for invalid declarations
     */
    public static <T> ConfigModel<T> of(Class<T> type, ConfigScope scope) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(scope, "scope");

        DeclaredConfig declared = DeclaredConfig.of(type);
        ConfigFieldPlan fields = ConfigFieldPlan.of(type);
        if (declared.syncMode() == SyncMode.INHERIT) {
            throw scope.exception(ConfigError.INVALID_CONFIG_SYNC, type.getName());
        }

        ConfigFieldAccess fieldAccess = new ConfigFieldAccess(scope);
        ConfigMetadata metadata = ConfigMetadataFactory.create(type, scope, fields);
        return new ConfigModel<>(
            type,
            fields,
            scope,
            fieldAccess,
            metadata
        );
    }

    public String typeName() {
        return type().getName();
    }

    public String syncId() {
        return scope.label() + ":" + typeName();
    }
}
