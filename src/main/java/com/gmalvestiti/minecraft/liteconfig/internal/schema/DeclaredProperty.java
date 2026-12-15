package com.gmalvestiti.minecraft.liteconfig.internal.schema;

import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigConstraints;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One persisted field's annotation facts, without registration defaults or listener instances.
 *
 * @param sync the declared selection, inherited when no {@link Property} is present
 * @param problems annotation mistakes found while reading the field, empty when it is sound
 */
public record DeclaredProperty(
    String key,
    Field field,
    String fieldName,
    Class<?> type,
    Type declaredType,
    List<String> comment,
    Optional<String> translationKey,
    boolean restart,
    SyncMode sync,
    Optional<Method> listener,
    Optional<String> listenerProblem,
    ConfigConstraints constraints,
    List<String> problems
) {
    static DeclaredProperty of(String key, Field field) {
        Property annotation = field.getAnnotation(Property.class);
        List<String> problems = new ArrayList<>();
        DeclaredListener.Resolution listener = annotation == null || annotation.listener().isBlank()
            ? new DeclaredListener.Resolution(null, null)
            : DeclaredListener.resolve(field, annotation.listener());

        return new DeclaredProperty(
            key,
            field,
            field.getName(),
            field.getType(),
            field.getGenericType(),
            annotation == null ? List.of() : DeclaredConfig.lines(annotation.comment()),
            annotation == null || annotation.translationKey().isBlank()
                ? Optional.empty()
                : Optional.of(annotation.translationKey()),
            annotation != null && annotation.restart(),
            annotation == null ? SyncMode.INHERIT : annotation.sync(),
            Optional.ofNullable(listener.method()),
            Optional.ofNullable(listener.problem()),
            DeclaredConstraints.of(field, problems),
            List.copyOf(problems)
        );
    }
}
