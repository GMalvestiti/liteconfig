package com.gmalvestiti.minecraft.liteconfig.exception;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;

/**
 * Carries a diagnostic label through LiteConfig and reports diagnostics under it.
 *
 * <p>The scope is the single source of identity, the factory for every {@link LiteConfigException}
 * whose message must start with {@code [label]}, and the sink for every message LiteConfig logs.
 * Template filling lives here: this is the only type that holds the arguments a
 * {@link ConfigError#template()} needs. {@link LiteConfigException} stores the raw message body;
 * the scope assembles the final prefixed text for both exceptions and log messages.
 *
 * <p>Messages go under the logger name {@code liteconfig/<label>} and are formatted as
 * {@code [label] message}, matching exception message prefixes. Routing and filtering are
 * controlled by the host's logging configuration.
 *
 * @param label the diagnostic label; must not be {@code null}
 * @param logger the SLF4J sink for this label; resolved from {@code label} when omitted
 */
public record ConfigScope(String label, Logger logger) {

    private static final String LOGGER_FORMAT = "[{}] {}";

    public ConfigScope {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(logger, "logger");
    }

    /**
     * Creates a scope, resolving its logger once.
     *
     * @param label the label for the scope; must not be {@code null}
     * @throws NullPointerException if {@code label} is {@code null}
     */
    public ConfigScope(String label) {
        this(label, createLogger(Objects.requireNonNull(label, "label")));
    }

    /**
     * Creates a scoped failure with no cause.
     *
     * @param error the error code; must not be {@code null}
     * @param args values consumed by {@code error}'s message template
     * @return a new exception whose message starts with {@code [label]}
     * @throws NullPointerException if {@code error} is {@code null}
     */
    public LiteConfigException exception(ConfigError error, Object... args) {
        return failure(error, List.of(), null, args);
    }

    /**
     * Creates a scoped failure that also carries the violations behind it.
     *
     * @param error the error code; must not be {@code null}
     * @param violations the violations that produced the failure; must not be {@code null}
     * @param args values consumed by {@code error}'s message template
     * @return a new exception whose message starts with {@code [label]}
     * @throws NullPointerException if {@code error} or {@code violations} is {@code null}
     */
    public LiteConfigException exception(ConfigError error, List<Violation> violations, Object... args) {
        return failure(error, violations, null, args);
    }

    /**
     * Creates a scoped failure and preserves the cause.
     *
     * @param error the error code; must not be {@code null}
     * @param cause the originating exception; may be {@code null}
     * @param args values consumed by {@code error}'s message template
     * @return a new exception whose message starts with {@code [label]}
     * @throws NullPointerException if {@code error} is {@code null}
     */
    public LiteConfigException exception(ConfigError error, Throwable cause, Object... args) {
        return failure(error, List.of(), cause, args);
    }

    /**
     * Fills {@code error}'s template and applies this scope's identity to the result.
     *
     * <p>Delegates to {@link LiteConfigException#of(ConfigError, String, String, java.util.List,
     * Throwable)}, which owns the {@code [label]} prefix. All other {@code exception} overloads
     * delegate here.
     *
     * @param error the error code supplying the template; must not be {@code null}
     * @param violations the violations that produced the failure; must not be {@code null}
     * @param cause the originating exception; may be {@code null}
     * @param args values consumed by the template's placeholders
     * @return a new exception whose message starts with {@code [label]}
     * @throws NullPointerException if {@code error} or {@code violations} is {@code null}
     */
    private LiteConfigException failure(
        ConfigError error, List<Violation> violations, Throwable cause, Object... args) {
        String message = error.template().formatted(args);
        return LiteConfigException.of(error, label, message, violations, cause);
    }

    /**
     * Logs an informational message under this scope.
     *
     * @param message message to record; must not be {@code null}
     */
    public void logInfo(String message) {
        logger.info(LOGGER_FORMAT, label, message);
    }

    /**
     * Logs a routine message at debug level; the template is only formatted when debug is enabled.
     *
     * @param template {@link String#format} template; must not be {@code null}
     * @param argument value for the template's placeholder
     */
    public void logDebug(String template, Object argument) {
        if (logger.isDebugEnabled()) {
            logger.debug(LOGGER_FORMAT, label, template.formatted(argument));
        }
    }

    /**
     * Logs a warning for a failure that did not abort the active operation.
     *
     * @param message message to record; must not be {@code null}
     */
    public void logWarning(String message) {
        logger.warn(LOGGER_FORMAT, label, message);
    }

    /**
     * Logs a failure and the cause behind it.
     *
     * @param message human-readable failure context; must not be {@code null}
     * @param throwable originating failure; may be {@code null}
     */
    public void logError(String message, Throwable throwable) {
        logger.error(LOGGER_FORMAT, label, message, throwable);
    }

    /**
     * Returns the SLF4J logger for a diagnostic label.
     */
    private static Logger createLogger(String label) {
        return LoggerFactory.getLogger(LiteConfigCommon.MOD_ID + "/" + label);
    }
}
