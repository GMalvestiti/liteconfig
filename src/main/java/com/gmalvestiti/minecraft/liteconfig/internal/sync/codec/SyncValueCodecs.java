package com.gmalvestiti.minecraft.liteconfig.internal.sync.codec;

import com.gmalvestiti.minecraft.liteconfig.api.LiteConfig;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigProperty;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class SyncValueCodecs {

    private static final Set<Class<?>> NATURAL_ORDER_TYPES = Set.of(
        String.class, Boolean.class, Character.class, Byte.class, Short.class,
        Integer.class, Long.class, Float.class, Double.class);

    private SyncValueCodecs() {}

    public static Resolved resolve(
        Type declaredType,
        ConfigProperty property,
        ConfigScope scope
    ) {
        return strategy(declaredType)
            .orElseThrow(() -> scope.exception(
                ConfigError.UNSUPPORTED_SYNC_TYPE, property.fieldName(), declaredType.getTypeName()));
    }

    private static Optional<Resolved> strategy(Type declaredType) {
        Class<?> rawType = rawType(declaredType);
        return registered(declaredType, rawType)
            .or(() -> builtIn(rawType))
            .or(() -> array(declaredType, rawType))
            .or(() -> collection(declaredType, rawType));
    }

    private static Optional<Resolved> registered(Type declaredType, Class<?> rawType) {
        StreamCodec<ByteBuf, ?> registered = LiteConfig.codecs()
            .findStream(declaredType)
            .orElse(null);

        if (registered == null) {
            return Optional.empty();
        }

        String version = LiteConfig.codecs()
            .findStreamSchema(declaredType)
            .orElse("1");
        return Optional.of(new Resolved(
            NullableValueCodec.wrap(rawType, registered, false),
            "registered:" + declaredType.getTypeName() + '@' + version));
    }

    private static Optional<Resolved> builtIn(Class<?> rawType) {
        StreamCodec<ByteBuf, ?> builtIn = BuiltInValueCodecs.find(rawType);
        if (builtIn != null) {
            return Optional.of(new Resolved(
                NullableValueCodec.wrap(rawType, builtIn, true),
                "builtin:" + rawType.getTypeName()));
        }
        return Optional.empty();
    }

    private static Optional<Resolved> array(Type declaredType, Class<?> rawType) {
        Type component = declaredType instanceof GenericArrayType array
            ? array.getGenericComponentType()
            : rawType.isArray() ? rawType.getComponentType() : null;
        if (component == null) {
            return Optional.empty();
        }

        return strategy(component).map(element -> new Resolved(
            NullableValueCodec.wrap(rawType,
                ArrayValueCodecs.array(rawType(component), element.codec(),
                    element.schema().startsWith("registered:")), false),
            "array<" + element.schema() + '>'));
    }

    private static Optional<Resolved> collection(Type declaredType, Class<?> rawType) {
        if (!(declaredType instanceof ParameterizedType parameterized)) {
            return Optional.empty();
        }

        Type[] arguments = parameterized.getActualTypeArguments();
        return list(rawType, arguments)
            .or(() -> set(rawType, arguments))
            .or(() -> map(rawType, arguments));
    }

    private static Optional<Resolved> list(Class<?> rawType, Type[] arguments) {
        if (arguments.length != 1
            || !List.class.isAssignableFrom(rawType)
            || !rawType.isAssignableFrom(ArrayList.class)) {
            return Optional.empty();
        }

        return strategy(arguments[0]).map(element -> new Resolved(
            NullableValueCodec.wrap(
                rawType, CollectionValueCodecs.list(element.codec()), false),
            "list<" + element.schema() + '>'));
    }

    private static Optional<Resolved> set(Class<?> rawType, Type[] arguments) {
        if (arguments.length != 1
            || !Set.class.isAssignableFrom(rawType)
            || !rawType.isAssignableFrom(LinkedHashSet.class)) {
            return Optional.empty();
        }

        return strategy(arguments[0]).map(element -> new Resolved(
            NullableValueCodec.wrap(
                rawType, CollectionValueCodecs.set(element.codec(),
                    hasNaturalOrder(rawType(arguments[0]), element.schema())), false),
            "set<" + element.schema() + '>'));
    }

    private static Optional<Resolved> map(Class<?> rawType, Type[] arguments) {
        if (arguments.length != 2
            || !Map.class.isAssignableFrom(rawType)
            || !rawType.isAssignableFrom(LinkedHashMap.class)) {
            return Optional.empty();
        }

        Optional<Resolved> key = strategy(arguments[0]);
        Optional<Resolved> value = strategy(arguments[1]);
        if (key.isEmpty() || value.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new Resolved(
            NullableValueCodec.wrap(
                rawType,
                CollectionValueCodecs.map(key.get().codec(), value.get().codec()), false),
            "map<" + key.get().schema() + ',' + value.get().schema() + '>'));
    }

    private static boolean hasNaturalOrder(Class<?> type, String schema) {
        return schema.startsWith("builtin:")
            && (type.isEnum() || NATURAL_ORDER_TYPES.contains(type));
    }

    private static Class<?> rawType(Type type) {
        if (type instanceof GenericArrayType array) {
            return Array.newInstance(rawType(array.getGenericComponentType()), 0).getClass();
        }

        if (type instanceof Class<?> rawType) {
            return rawType;
        }

        if (type instanceof ParameterizedType parameterized
            && parameterized.getRawType() instanceof Class<?> rawType) {
            return rawType;
        }

        return Object.class;
    }

    public record Resolved(StreamCodec<ByteBuf, Object> codec, String schema) {}
}
