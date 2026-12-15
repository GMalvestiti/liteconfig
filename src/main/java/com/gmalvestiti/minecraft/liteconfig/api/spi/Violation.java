package com.gmalvestiti.minecraft.liteconfig.api.spi;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;

import java.util.Objects;
import java.util.Optional;

/**
 * One failed validation rule, as a value object.
 *
 * <p>Use {@link #of(String, String)} for a rule without a known property path, or
 * {@link #atPath(String, String, String)} when the invalid config property is known:
 *
 * <pre>{@code
 * @Override
 * public void validate(List<Violation> violations) {
 *     if (maxItems < 1 || maxItems > 64) {
 *         violations.add(Violation.atPath(
 *             "max-items.range", "maxItems", "maxItems must be 1..64, was " + maxItems));
 *     }
 * }
 * }</pre>
 *
 * <p>Implement the interface yourself when a rule carries extra data callers should branch on;
 * a record with the two accessors plus your own components is usually all it takes:
 *
 * <pre>{@code
 * record OutOfRange(String id, String message, int actual) implements Violation { }
 * }</pre>
 *
 * <p>The runner gathers every violation under the root and folds the messages into a single
 * {@link ConfigError#VALIDATION_FAILED} failure, which the read or update policy may throw or
 * degrade. The objects survive either way: on {@code LiteConfigException.violations()} when it
 * throws, and in the {@code OperationResult} returned when a fallback policy discards the candidate.
 */
public interface Violation {

    /**
     * A violation that carries nothing but an id and a message.
     *
     * @param id stable identifier for the rule; must not be {@code null} or blank
     * @param message what went wrong and how to fix it; must not be {@code null}
     * @return an immutable violation; never {@code null}
     * @throws NullPointerException if {@code id} or {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank
     */
    static Violation of(String id, String message) {
        return new Default(id, message);
    }

    /**
     * Creates a validation failure associated with a config property.
     *
     * @param id stable identifier for the rule; must not be {@code null} or blank
     * @param path dotted config property path; must not be {@code null} or blank
     * @param message what went wrong and how to fix it; must not be {@code null}
     * @return an immutable violation with a property path
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code id} or {@code path} is blank
     */
    static Violation atPath(String id, String path, String message) {
        return new AtPath(id, path, message);
    }

    /**
     * Identifies the violated rule.
     *
     * <p>Keep it stable across releases; callers branch on it rather than parsing messages.
     *
     * @return non-null, non-blank id
     */
    String id();

    /**
     * Describes what went wrong, for logs and exception messages.
     *
     * @return non-null message with enough context to fix the offending value
     */
    String message();

    /**
     * Returns the config property targeted by this violation, when known.
     *
     * <p>The default preserves compatibility with custom violations that do not identify a
     * property. Built-in property constraints report the persisted dotted path.
     *
     * @return the property path, or empty when the rule is not tied to one property
     */
    default Optional<String> path() {
        return Optional.empty();
    }

    /**
     * What {@link #of(String, String)} hands back.
     *
     * <p>Public so callers can pattern-match on it; go through the factory to create one.
     *
     * @param id stable identifier for the rule; never {@code null} or blank
     * @param message the rendered message; never {@code null}
     */
    record Default(String id, String message) implements Violation {

        /**
         * @throws NullPointerException if {@code id} or {@code message} is {@code null}
         * @throws IllegalArgumentException if {@code id} is blank
         */
        public Default {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(message, "message");
            if (id.isBlank()) {
                throw new IllegalArgumentException("violation id must not be blank");
            }
        }
    }

    /**
     * A violation associated with one persisted property path.
     *
     * @param id stable rule identifier; never {@code null} or blank
     * @param propertyPath dotted config property path; never {@code null} or blank
     * @param message rendered failure message; never {@code null}
     */
    record AtPath(String id, String propertyPath, String message) implements Violation {

        /**
         * Validates the identifier, target path, and message.
         *
         * @throws NullPointerException if any argument is {@code null}
         * @throws IllegalArgumentException if {@code id} or {@code propertyPath} is blank
         */
        public AtPath {
            new Default(id, message);
            Objects.requireNonNull(propertyPath, "propertyPath");
            if (propertyPath.isBlank()) {
                throw new IllegalArgumentException("property path must not be blank");
            }
        }

        @Override
        public Optional<String> path() {
            return Optional.of(propertyPath);
        }
    }
}
