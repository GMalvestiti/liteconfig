package com.gmalvestiti.minecraft.liteconfig.api;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.storage.ConfigPathResolver;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigRegistry;
import com.gmalvestiti.minecraft.liteconfig.registry.RegisteredConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Collects the caller's choices and creates the holder.
 *
 * <p>Obtain one from {@link LiteConfig#holder(Class)} and finish with {@link #create()}. Declare
 * {@link Config#readOnly()} on the config class to refuse explicit loads and updates through
 * every holder. Where the file lives is declared on {@link Config}, not on the builder.
 *
 * <pre>{@code
 * // Defaults: FALLBACK policies, identifier "liteconfig".
 * ConfigHolder<MyModConfig> config = LiteConfig.holder(MyModConfig.class).create();
 *
 * // Named for logs, reacting to changes.
 * ConfigHolder<MyModConfig> config = LiteConfig.holder(MyModConfig.class)
 *     .identifier("mymod")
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
 * registration across world switches. Building another holder for that registration returns the
 * same holder instance, without re-reading the file. Read-only behavior, subscriptions, and
 * closed state belong to that shared registration: closing any holder invalidates all handles
 * and removes all events.
 *
 * @param <T> the root config type
 */
public final class ConfigBuilder<T> {

    private final Class<T> type;
    private final List<Consumer<ConfigHolder<T>>> eventRegistrations = new ArrayList<>();
    private String identifier = LiteConfigCommon.MOD_ID;

    ConfigBuilder(Class<T> type) {
        if (type == null) {
            throw ConfigScope.unknown().exception(ConfigError.BUILD_REQUIRED_ARGUMENT, "type");
        }
        this.type = type;
    }

    /**
     * Sets the name used in log and failure messages, normally the mod id.
     *
     * <p>Optional, defaults to {@code "liteconfig"}. It only labels messages as
     * {@code [identifier]}; it does not affect where the config file is stored.
     *
     * @param identifier the label; must not be {@code null} or blank when {@link #create()} is called
     * @return this builder
     */
    public ConfigBuilder<T> identifier(String identifier) {
        this.identifier = identifier;
        return this;
    }

    /**
     * Registers a synchronous event after an accepted
     * {@link ConfigHolder#update} or {@link ConfigHolder#updateAndSave}.
     *
     * <pre>{@code
     * LiteConfig.holder(MyModConfig.class)
     *     .identifier("mymod")
     *     .onUpdate(config -> LOGGER.info("HUD scale: {}", config.hudScale))
     *     .onUpdate(config -> LOGGER.info("config updated"))
     *     .create();
     * }</pre>
     *
     * <p>Events run on the initiating caller after the new state is already visible through
     * {@link ConfigHolder#data()}, in registration order. A rejected update fires nothing.
     * The same event contract applies to all events — see {@link #onLoad} for the full rules.
     *
     * @param listener event listener, or {@code null} to register nothing
     * @return this builder
     */
    public ConfigBuilder<T> onUpdate(Consumer<T> listener) {
        if (listener != null) {
            eventRegistrations.add(holder -> holder.onUpdate(listener));
        }
        return this;
    }

    /**
     * Registers a synchronous event on the initiating caller after a successful
     * {@link ConfigHolder#load} or local WORLD activation.
     *
     * <p>Does not fire on a load that fell back to defaults due to a read failure, or on the
     * build-time load that {@link #create()} performs during construction.
     *
     * <p><b>Event contract (applies to all events):</b>
     * <ul>
     *   <li>Receives the published state — the same instance {@code data()} returns at that
     *       moment. Read it; do not mutate it; do not keep the reference. Call
     *       {@link ConfigHolder#copy()} if you need to hold on to values.</li>
     *   <li>An event that throws is logged as {@link ConfigError#CHANGE_LISTENER_FAILED}
     *       and skipped. It cannot fail the triggering operation or stop later events.</li>
     * </ul>
     *
     * @param listener event listener, or {@code null} to register nothing
     * @return this builder
     */
    public ConfigBuilder<T> onLoad(Consumer<T> listener) {
        if (listener != null) {
            eventRegistrations.add(holder -> holder.onLoad(listener));
        }
        return this;
    }

    /**
     * Registers a synchronous event on the initiating caller after a successful
     * {@link ConfigHolder#save} or {@link ConfigHolder#updateAndSave}.
     *
     * <p>The same event contract described on {@link #onLoad} applies here.
     *
     * @param listener event listener, or {@code null} to register nothing
     * @return this builder
     */
    public ConfigBuilder<T> onSave(Consumer<T> listener) {
        if (listener != null) {
            eventRegistrations.add(holder -> holder.onSave(listener));
        }
        return this;
    }

    /**
     * Returns the single holder owned by this registration, creating it when needed.
     *
     * <p>Building a locally active config touches disk on its first build. It resolves file paths,
     * rejects invalid config models, registers extension validators, and validates defaults;
     * then it reads what is on disk and writes the accepted state back. The config file exists
     * once this returns, and the holder starts in sync with disk. A first run gets its
     * defaults written out; an existing valid file seeds the holder; an invalid one is moved
     * aside under a fallback read policy and replaced with defaults. Building the same config
     * again returns that same holder instance and state. Inactive configs
     * instead expose validated defaults without accessing a file.
     *
     * <p>Closing the holder retires its registration. A later build creates a new holder;
     * references to the old holder remain closed. Events configured on this builder are
     * registered on each call, even when the holder already exists.
     *
     * @return a ready-to-use holder for {@code T}; never {@code null}
     * @throws LiteConfigException if the identifier is missing, the model violates LiteConfig rules,
     *         two config types resolve to one file, defaults fail validation, or a strict read or
     *         write policy refuses the build-time load or write
     */
    public ConfigHolder<T> create() {
        if (identifier == null || identifier.isBlank()) {
            throw ConfigScope.unknown().exception(ConfigError.BUILD_REQUIRED_ARGUMENT, "identifier");
        }

        ConfigScope scope = new ConfigScope(identifier);
        RegisteredConfig<T> registration = ConfigRegistry.register(
            type, scope, ConfigPathResolver.baseDirectory(type, scope));
        ConfigHolder<T> holder = registration.access();

        try {
            eventRegistrations.forEach(register -> register.accept(holder));
            return holder;
        } catch (RuntimeException | Error failure) {
            holder.close();
            throw failure;
        }
    }

}
