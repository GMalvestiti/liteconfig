package com.gmalvestiti.minecraft.liteconfig.internal.schema;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigExtension;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.RestartSyncPolicy;
import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.PersistedFields;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class DeclaredConfig {

    public static final String VERSION_KEY = "configVersion";

    private static final ClassValue<DeclaredConfig> CACHE = new ClassValue<>() {
        @Override
        protected DeclaredConfig computeValue(Class<?> type) {
            return new DeclaredConfig(type);
        }
    };

    private final List<String> comment;
    private final int version;
    private final SyncMode syncMode;
    private final ConfigType type;
    private final RestartSyncPolicy restartSyncPolicy;
    private final boolean overrideOnSync;
    private final boolean hasBeforeSave;
    private final List<DeclaredProperty> properties;
    private final Map<String, DeclaredProperty> byKey;
    private final List<KeyProblem> keyProblems;

    private DeclaredConfig(Class<?> type) {
        Config config = type.getAnnotation(Config.class);

        this.comment = config == null ? List.of() : lines(config.comment());
        this.version = config == null ? 0 : config.version();
        this.syncMode = config == null ? SyncMode.DISABLED : config.sync();
        this.type = config == null ? null : config.type();
        this.restartSyncPolicy = config == null ? RestartSyncPolicy.DEFER : config.restartSyncPolicy();
        this.overrideOnSync = config != null && config.overrideOnSync();
        this.hasBeforeSave = ConfigExtension.class.isAssignableFrom(type) && overridesBeforeSave(type);

        Map<String, DeclaredProperty> described = new LinkedHashMap<>();
        List<KeyProblem> foundKeyProblems = new ArrayList<>();

        for (Field field : PersistedFields.of(type)) {
            String key = PersistedFields.propertyName(field);
            DeclaredProperty property = DeclaredProperty.of(key, field);

            if (key.contains(".")) {
                foundKeyProblems.add(new InvalidKey(field, key));
            }

            DeclaredProperty previous = described.putIfAbsent(key, property);

            if (previous != null) {
                foundKeyProblems.add(new DuplicateKey(previous.field(), field, key));
            }
        }

        this.byKey = described;
        this.properties = List.copyOf(byKey.values());
        this.keyProblems = List.copyOf(foundKeyProblems);
    }

    public static DeclaredConfig of(Class<?> type) {
        return CACHE.get(Objects.requireNonNull(type, "type"));
    }

    public List<String> comment() {
        return comment;
    }

    public int version() {
        return version;
    }

    public boolean sync() {
        return syncMode == SyncMode.ENABLED;
    }

    public SyncMode syncMode() {
        return syncMode;
    }

    public ConfigType type() {
        return type;
    }

    public RestartSyncPolicy restartSyncPolicy() {
        return restartSyncPolicy;
    }

    public boolean overrideOnSync() {
        return overrideOnSync;
    }

    public boolean hasBeforeSave() {
        return hasBeforeSave;
    }

    public List<DeclaredProperty> properties() {
        return properties;
    }

    public DeclaredProperty property(String key) {
        return byKey.get(key);
    }

    public List<KeyProblem> keyProblems() {
        return keyProblems;
    }

    private static boolean overridesBeforeSave(Class<?> type) {
        try {
            Method method = type.getMethod("beforeSave");
            return method.getDeclaringClass() != ConfigExtension.class;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    static List<String> lines(String[] declared) {
        List<String> lines = new ArrayList<>();

        for (String block : declared) {
            lines.addAll(List.of(block.split("\\R", -1)));
        }

        return List.copyOf(lines);
    }

    public sealed interface KeyProblem permits InvalidKey, DuplicateKey {}

    public record InvalidKey(Field field, String key) implements KeyProblem {}

    public record DuplicateKey(Field first, Field second, String key) implements KeyProblem {}
}
