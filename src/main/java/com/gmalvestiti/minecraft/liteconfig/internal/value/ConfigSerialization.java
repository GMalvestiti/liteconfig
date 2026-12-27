package com.gmalvestiti.minecraft.liteconfig.internal.value;

import com.gmalvestiti.minecraft.liteconfig.api.annotations.Ignore;
import com.gmalvestiti.minecraft.liteconfig.api.LiteConfig;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.PersistedFields;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigCodecRegistry;
import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;

import java.lang.reflect.Type;
import java.util.concurrent.atomic.AtomicReference;

public final class ConfigSerialization {

    private static final ExclusionStrategy CONFIG_IGNORE = new ExclusionStrategy() {

        @Override
        public boolean shouldSkipField(FieldAttributes fieldAttributes) {
            return fieldAttributes.getAnnotation(Ignore.class) != null;
        }

        @Override
        public boolean shouldSkipClass(Class<?> clazz) {
            return false;
        }
    };


    private static final AtomicReference<Bound> BOUND = new AtomicReference<>();

    private ConfigSerialization() {}

    public static JsonElement toTree(Object data) {
        return gson().toJsonTree(data);
    }

    public static <V> V fromTree(JsonElement tree, Class<V> type) {
        return gson().fromJson(tree, type);
    }

    public static <V> V copy(Object source, Type type) {
        Gson gson = gson();
        return gson.fromJson(gson.toJsonTree(source, type), type);
    }

    private static Gson gson() {
        ConfigCodecRegistry codecs = LiteConfig.codecs();
        Bound currentBound = BOUND.get();

        if (currentBound != null && currentBound.generation() == codecs.generation()) {
            return currentBound.gson();
        }

        return bind(codecs);
    }

    private static synchronized Gson bind(ConfigCodecRegistry codecs) {
        int generation = codecs.generation();
        Bound currentBound = BOUND.get();

        if (currentBound != null && currentBound.generation() == generation) {
            return currentBound.gson();
        }

        Gson gson = codecs.configure(new GsonBuilder()
                .registerTypeAdapterFactory(new ConfigTypeAdapterFactory()))
            .setFieldNamingStrategy(PersistedFields::propertyName)
            .addSerializationExclusionStrategy(CONFIG_IGNORE)
            .addDeserializationExclusionStrategy(CONFIG_IGNORE)
            .disableHtmlEscaping()
            .serializeNulls()
            .create();

        BOUND.set(new Bound(generation, gson));

        return gson;
    }

    private record Bound(int generation, Gson gson) {}
}
