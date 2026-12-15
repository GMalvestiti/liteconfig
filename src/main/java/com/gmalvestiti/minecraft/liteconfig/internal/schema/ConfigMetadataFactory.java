package com.gmalvestiti.minecraft.liteconfig.internal.schema;

import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigProperty;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigMetadata;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigObjectFactory;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.PropertyPath;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class ConfigMetadataFactory {

    private ConfigMetadataFactory() {}

    public static ConfigMetadata create(
        Class<?> rootType,
        ConfigScope scope,
        ConfigFieldPlan fields
    ) {
        fields.requireAccessible(scope);
        DeclaredConfig declaredConfig = DeclaredConfig.of(rootType);
        Object defaults = ConfigObjectFactory.newInstance(rootType, scope);

        return new ConfigMetadata(
            rootType,
            declaredConfig.comment(),
            declaredConfig.version(),
            describeProperties(rootType, defaults, "", SyncMode.INHERIT, false,
                new LinkedHashSet<>(), scope, fields)
        );
    }

    private static List<ConfigProperty> describeProperties(
        Class<?> owner,
        Object defaultOwner,
        String prefix,
        SyncMode parentMode,
        boolean parentRestart,
        Set<Class<?>> ancestors,
        ConfigScope scope,
        ConfigFieldPlan fieldPlan
    ) {

        if (!ancestors.add(owner)) {
            return List.of();
        }

        DeclaredConfig declaredConfig = DeclaredConfig.of(owner);
        rejectInvalidKeys(owner, declaredConfig, scope);

        SyncMode ownerMode = parentMode == SyncMode.INHERIT && declaredConfig.sync()
            ? SyncMode.ENABLED : parentMode;

        List<ConfigProperty> properties = new ArrayList<>();
        for (DeclaredProperty property : fieldPlan.properties(owner)) {
            properties.add(describeProperty(
                property, defaultOwner, prefix, ownerMode, parentRestart, ancestors, scope, fieldPlan));
        }

        ancestors.remove(owner);
        return List.copyOf(properties);
    }

    private static ConfigProperty describeProperty(
        DeclaredProperty described,
        Object defaultOwner,
        String prefix,
        SyncMode parentMode,
        boolean parentRestart,
        Set<Class<?>> ancestors,
        ConfigScope scope,
        ConfigFieldPlan fieldPlan
    ) {

        rejectProblems(described, scope);

        String path = PropertyPath.child(prefix, described.key());
        SyncMode mode = parentMode == SyncMode.DISABLED || described.sync() == SyncMode.INHERIT
            ? parentMode : described.sync();
        boolean restart = parentRestart || described.restart();

        Object defaultValue = readDefaultValue(described, defaultOwner, scope);
        if (defaultValue instanceof String text && !described.constraints().allowedValues().isEmpty()) {
            defaultValue = described.constraints().normalization().apply(text, described.constraints().trim());
        }

        boolean descendable = fieldPlan.descendable(described);
        List<ConfigProperty> children = descendable
            ? describeProperties(
                described.type(), defaultValue, path, mode, restart, ancestors, scope, fieldPlan)
            : List.of();

        return new ConfigProperty(
            path,
            described.key(),
            described.fieldName(),
            described.type(),
            described.declaredType(),
            descendable ? null : defaultValue,
            described.comment(),
            described.translationKey(),
            restart,
            mode == SyncMode.ENABLED,
            described.constraints(),
            children
        );
    }

    private static Object readDefaultValue(
        DeclaredProperty described,
        Object defaultOwner,
        ConfigScope scope
    ) {
        if (defaultOwner == null) {
            return null;
        }

        return new ConfigFieldAccess(scope).read(described.field(), defaultOwner);
    }

    private static void rejectProblems(DeclaredProperty described, ConfigScope scope) {
        if (described.problems().isEmpty()) {
            return;
        }

        throw scope.exception(
            ConfigError.INVALID_CONSTRAINT,
            described.fieldName(),
            described.field().getDeclaringClass().getName(),
            String.join("; ", described.problems()));
    }

    private static void rejectInvalidKeys(
        Class<?> owner,
        DeclaredConfig descriptor,
        ConfigScope scope
    ) {
        if (descriptor.keyProblems().isEmpty()) {
            return;
        }

        switch (descriptor.keyProblems().getFirst()) {
            case DeclaredConfig.InvalidKey invalid -> throw scope.exception(
                ConfigError.INVALID_PROPERTY_NAME,
                invalid.field().getName(),
                invalid.field().getDeclaringClass().getName(),
                invalid.key());
            case DeclaredConfig.DuplicateKey duplicate -> throw scope.exception(
                ConfigError.DUPLICATE_PROPERTY_NAME,
                duplicate.first().getName(),
                duplicate.second().getName(),
                owner.getName(),
                duplicate.key());
        }
    }
}
