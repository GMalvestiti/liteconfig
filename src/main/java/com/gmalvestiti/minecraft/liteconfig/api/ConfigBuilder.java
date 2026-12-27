package com.gmalvestiti.minecraft.liteconfig.api;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigPathResolver;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigRegistry;
import com.gmalvestiti.minecraft.liteconfig.registry.RegisteredConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Collects the caller's choices and creates the handle.
 *
 * <p>Obtain one from {@link LiteConfig#handle(Class)} and finish with {@link #create()}. Where
 * the file lives is declared on {@link Config}, not on the builder.
 *
 * <pre>{@code
 * // Defaults: FALLBACK policies, label "liteconfig".
 * ConfigHandle<MyModConfig> config = LiteConfig.handle(MyModConfig.class).create();
 *
 * // Named for logs, reacting to changes.
 * ConfigHandle<MyModConfig> config = LiteConfig.handle(MyModConfig.class)
 *     .label("mymod")
 *     .onUpdate(state -> LOGGER.info("HUD scale: {}", state.hudScale))
 *     .create();
 * }</pre>
 *
 * <p>File format, location, failure policies, and state cloning belong to the config class.
 * Passing {@code null} to an event method registers nothing.
 *
 * <p>Creating a locally active config loads persisted state and writes it back on the first
 * build. Inactive configs expose declared defaults, without loading another world's settings.
 * A world-owned config becomes locally active when its world loads. Instance-owned configs are
 * registered once per resolved base directory and config type; world-owned configs share one
 * registration across world switches. Building another handle for that registration returns the
 * same handle instance, without re-reading the file. Subscriptions and closed state belong to
 * that shared registration: closing the handle closes it for every caller and removes all
 * events.
 *
 * @param <T> the root config type
 */
public final class ConfigBuilder<T> {

    private final Class<T> type;
    private final List<Consumer<ConfigHandle<T>>> eventRegistrations = new ArrayList<>();
    private String label = LiteConfigCommon.MOD_ID;

    ConfigBuilder(Class<T> type) {
        if (type == null) {
            throw new ConfigScope(LiteConfigCommon.MOD_ID)
                .exception(ConfigError.BUILD_REQUIRED_ARGUMENT, "type");
        }
        this.type = type;
    }

    /**
     * Sets the label used in log and failure messages.
     *
     * <p>Optional, defaults to {@code "liteconfig"}. It only labels messages as
     * {@code [label]}; it does not affect where the config file is stored.
     *
     * @param label the label; must not be {@code null} or blank when {@link #create()} is called
     * @return this builder
     */
    public ConfigBuilder<T> label(String label) {
        this.label = label;
        return this;
    }

    /**
     * Registers a synchronous event after an accepted
     * {@link ConfigHandle#update} or {@link ConfigHandle#updateAndSave}.
     *
     * <pre>{@code
     * LiteConfig.handle(MyModConfig.class)
     *     .label("mymod")
     *     .onUpdate(config -> LOGGER.info("HUD scale: {}", config.hudScale))
     *     .onUpdate(config -> LOGGER.info("config updated"))
     *     .create();
     * }</pre>
     *
     * <p>Events run on the initiating caller after the new state is already visible through
     * {@link ConfigHandle#data()}, in registration order. A rejected update fires nothing.
     * The same event contract applies to all events — see {@link #onLoad} for the full rules.
     *
     * @param listener event listener, or {@code null} to register nothing
     * @return this builder
     */
    public ConfigBuilder<T> onUpdate(Consumer<T> listener) {
        if (listener != null) {
            eventRegistrations.add(handle -> handle.onUpdate(listener));
        }
        return this;
    }

    /**
     * Registers a synchronous event on the initiating caller after a successful
     * {@link ConfigHandle#load} or local WORLD activation.
     *
     * <p>Does not fire on a load that fell back to defaults due to a read failure, or on the
     * build-time load that {@link #create()} performs during construction.
     *
     * <p><b>Event contract (applies to all events):</b>
     * <ul>
     *   <li>Receives the published state — the same instance {@code data()} returns at that
     *       moment. Read it; do not mutate it; do not keep the reference. Call
     *       {@link ConfigHandle#copy()} if you need to hold on to values.</li>
     *   <li>An event that throws is logged as {@link ConfigError#CHANGE_LISTENER_FAILED}
     *       and skipped. It cannot fail the triggering operation or stop later events.</li>
     * </ul>
     *
     * @param listener event listener, or {@code null} to register nothing
     * @return this builder
     */
    public ConfigBuilder<T> onLoad(Consumer<T> listener) {
        if (listener != null) {
            eventRegistrations.add(handle -> handle.onLoad(listener));
        }
        return this;
    }

    /**
     * Registers a synchronous event on the initiating caller after a successful
     * {@link ConfigHandle#save} or {@link ConfigHandle#updateAndSave}.
     *
     * <p>The same event contract described on {@link #onLoad} applies here.
     *
     * @param listener event listener, or {@code null} to register nothing
     * @return this builder
     */
    public ConfigBuilder<T> onSave(Consumer<T> listener) {
        if (listener != null) {
            eventRegistrations.add(handle -> handle.onSave(listener));
        }
        return this;
    }

    /**
     * Returns the single handle owned by this registration, creating it when needed.
     *
     * <p>Building a locally active config touches disk on its first build. It resolves file paths,
     * rejects invalid config models, registers extension validators, and validates defaults;
     * then it reads what is on disk and writes the accepted state back. The config file exists
     * once this returns, and the handle starts in sync with disk. A first run gets its
     * defaults written out; an existing valid file seeds the handle; an invalid one is moved
     * aside under a fallback read policy and replaced with defaults. Building the same config
     * again returns that same handle instance and state. Inactive configs
     * instead expose validated defaults without accessing a file.
     *
     * <p>Closing the handle retires its registration. A later build creates a new handle;
     * references to the old handle remain closed. Events configured on this builder are
     * registered on each call, even when the handle already exists.
     *
     * @return a ready-to-use handle for {@code T}; never {@code null}
     * @throws LiteConfigException if the label is missing, the model violates LiteConfig rules,
     *         two config types resolve to one file, defaults fail validation, or a strict read or
     *         write policy refuses the build-time load or write
     */
    @SuppressWarnings("java:S1181")
    public ConfigHandle<T> create() {
        if (label == null || label.isBlank()) {
            throw new ConfigScope(LiteConfigCommon.MOD_ID)
                .exception(ConfigError.BUILD_REQUIRED_ARGUMENT, "label");
        }

        ConfigScope scope = new ConfigScope(label);
        RegisteredConfig<T> registration = ConfigRegistry.register(
            type, scope, ConfigPathResolver.baseDirectory(type, scope));
        ConfigHandle<T> handle = registration.access();

        try {
            eventRegistrations.forEach(register -> register.accept(handle));
            return handle;
        } catch (RuntimeException | Error failure) {
            handle.close();
            throw failure;
        }
    }
}
