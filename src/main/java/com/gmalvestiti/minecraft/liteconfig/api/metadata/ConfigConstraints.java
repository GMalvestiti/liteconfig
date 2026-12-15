package com.gmalvestiti.minecraft.liteconfig.api.metadata;

import com.gmalvestiti.minecraft.liteconfig.api.PropertyNormalization;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Length;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.NotBlank;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.NotNull;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Range;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/**
 * The rules a single config value has to satisfy.
 *
 * <p>Every component is optional. Read them to build an editor control that cannot produce an
 * invalid value in the first place:
 *
 * <pre>{@code
 * ConfigConstraints constraints = property.constraints();
 * if (constraints.min().isPresent() && constraints.max().isPresent()) {
 *     addSlider(property, constraints.min().getAsDouble(), constraints.max().getAsDouble());
 * } else {
 *     addTextField(property);
 * }
 * }</pre>
 *
 * <p>The same rules are enforced by the handle, so an editor that ignores them still cannot
 * publish a value the library would reject.
 *
 * @param min inclusive lower bound from {@link Range#min()}, empty when unbounded
 * @param max inclusive upper bound from {@link Range#max()}, empty when unbounded
 * @param pattern compiled expression from {@code @Pattern}, empty when the value is free text
 * @param minLength inclusive lower element count from {@link Length#min()}, empty when unbounded
 * @param maxLength inclusive upper element count from {@link Length#max()}, empty when unbounded
 * @param allowedValues the only accepted values, in declaration order; filled for enum fields and
 *                      string fields annotated with {@code @AllowedValues}, and empty otherwise
 * @param hasRange whether the field has a {@link Range} constraint, including an unbounded one
 * @param hasPattern whether the field has a {@code @Pattern} constraint
 * @param hasLength whether the field has a {@link Length} constraint, including an unbounded one
 * @param hasNotNull whether the field has a {@link NotNull} constraint
 * @param hasNotBlank whether the field has a {@link NotBlank} constraint
 * @param normalization case policy for allowed string values; {@link PropertyNormalization#NONE}
 *                      for fields without {@code @AllowedValues}, including enums
 * @param trim whether allowed choices and string values are trimmed before case normalization;
 *             {@code false} for fields without {@code @AllowedValues}, including enums
 */
public record ConfigConstraints(
    OptionalDouble min,
    OptionalDouble max,
    Optional<Pattern> pattern,
    OptionalInt minLength,
    OptionalInt maxLength,
    List<String> allowedValues,
    boolean hasRange,
    boolean hasPattern,
    boolean hasLength,
    boolean hasNotNull,
    boolean hasNotBlank,
    PropertyNormalization normalization,
    boolean trim
) {

    /**
     * Normalizes allowed values and derives the constraint-presence flags.
     *
     * @param allowedValues accepted values; copied and normalized in declaration order
     * @param normalization case and trim policy applied to each allowed value
     * @throws NullPointerException if an optional, {@code allowedValues}, its elements, or
     *                              {@code normalization} is {@code null}
     */
    public ConfigConstraints {
        Objects.requireNonNull(normalization, "normalization");
        allowedValues = List.copyOf(allowedValues).stream()
            .map(value -> normalization.apply(value, trim)).toList();
        hasRange = hasRange || min.isPresent() || max.isPresent();
        hasPattern = hasPattern || pattern.isPresent();
        hasLength = hasLength || minLength.isPresent() || maxLength.isPresent();
    }

    /**
     * Reports whether this value accepts anything its type can represent.
     *
     * @return {@code true} when no rule is declared
     */
    public boolean isEmpty() {
        return !hasRange
            && !hasPattern
            && !hasLength
            && !hasNotNull
            && !hasNotBlank
            && allowedValues.isEmpty();
    }
}
