package com.gmalvestiti.minecraft.liteconfig.api;

import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;

import java.util.List;
import java.util.Objects;

/**
 * Reports what happened to a handle operation: {@code load}, {@code update},
 * {@code updateAndSave}, {@code validate}, or {@code save}.
 *
 * <p>Every operation has exactly two outcomes, so the result names them instead of encoding
 * "accepted" as an empty violation list. {@link #accepted()} gives the yes/no answer and
 * {@link #violations()} the failed rules, empty on {@link Accepted}:
 *
 * <pre>{@code
 * OperationResult result = handle.updateAndSave(config -> config.hudScale = 99);
 * if (!result.accepted()) {
 *     result.violations().forEach(v -> LOGGER.warn("{}: {}", v.id(), v.message()));
 * }
 * }</pre>
 *
 * <p>A config screen can check a staged edit first with {@code validate}, which uses the same
 * result but never publishes or saves anything:
 *
 * <pre>{@code
 * boolean canApply = handle.validate(config -> config.hudScale = staged.hudScale).accepted();
 * }</pre>
 *
 * <p>Ignore the result entirely when a strict policy already throws on rejection:
 *
 * <pre>{@code
 * handle.updateAndSave(config -> config.hudScale = 3);
 * }</pre>
 *
 * <p>{@link Rejected} appears when a fallback policy discards the operation, when the handle
 * refuses it, or when {@code validate} finds failed rules. A rejection contains one or more
 * violations: validation failures expose failed rules, while refusals and swallowed failures use
 * a {@code handle.*} violation.
 */
public sealed interface OperationResult {

    /**
     * Reports whether the operation succeeded.
     *
     * @return {@code true} for {@link Accepted}, {@code false} for {@link Rejected}
     */
    default boolean accepted() {
        return this instanceof Accepted;
    }

    /**
     * Returns why the operation was rejected.
     *
     * @return immutable violation list; never {@code null}, empty for {@link Accepted} and never
     *         empty for {@link Rejected}
     */
    List<Violation> violations();

    /**
     * Signals that the operation succeeded: the file was loaded, the candidate was published, the
     * state was saved, or
     * for {@code validate} the candidate would be accepted. Restart-only changes remain available
     * through {@link ConfigHandle#pending()} until their ownership scope restarts; acceptance does
     * not mean those fields are active.
     */
    record Accepted() implements OperationResult {

        @Override
        public List<Violation> violations() {
            return List.of();
        }
    }

    /**
     * Signals that the operation was discarded or refused. The previous state still stands, except
     * after a fallback {@code load}, where defaults replace the unreadable or invalid file. That
     * load reports the file's failed rules when it was invalid, or a {@code handle.load} violation
     * with the failure message when it was missing, unreadable, or malformed.
     *
     * @param violations why the operation was rejected; immutable and never empty
     */
    record Rejected(List<Violation> violations) implements OperationResult {

        /**
         * Stores an immutable snapshot of the violations.
         *
         * @param violations why the operation was rejected; must contain at least one violation
         * @throws NullPointerException if {@code violations} or any element is {@code null}
         * @throws IllegalArgumentException if {@code violations} is empty
         */
        public Rejected {
            violations = List.copyOf(Objects.requireNonNull(violations, "violations"));
            if (violations.isEmpty()) {
                throw new IllegalArgumentException("A rejected result needs at least one violation");
            }
        }
    }
}
