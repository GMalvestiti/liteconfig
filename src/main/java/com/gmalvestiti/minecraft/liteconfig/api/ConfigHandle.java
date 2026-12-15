package com.gmalvestiti.minecraft.liteconfig.api;

import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigMetadata;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Operates on one config root after {@link ConfigBuilder#create()} completes.
 *
 * <p>Read the published state safely from any thread through {@link #data()} and treat it as
 * read-only. Use {@link #copy()} for a private, editable snapshot. Change values through
 * {@link #update(Consumer)} or {@link #updateAndSave(Consumer)},
 * which mutate a private candidate, validate it, and publish the accepted result:
 *
 * <pre>{@code
 * MyModConfig shared = handle.data();   // cheap, shared, read-only
 * MyModConfig mine = handle.copy();     // deep copy the caller owns
 *
 * handle.update(config -> config.showHints = false);   // publish in memory
 * handle.updateAndSave(config -> config.hudScale = 3); // publish and write
 * }</pre>
 *
 * <p>Both update methods return an {@link OperationResult}. A strict update policy throws on
 * rejection, so the result is always {@link OperationResult.Accepted}; a fallback policy returns
 * quietly, making the result the only way to learn which rules failed:
 *
 * <pre>{@code
 * OperationResult result = handle.updateAndSave(config -> config.hudScale = 99);
 * if (!result.accepted()) {
 *     result.violations().forEach(v -> LOGGER.warn("{}: {}", v.id(), v.message()));
 * }
 * }</pre>
 *
 * <p>Loads, updates, and saves complete synchronously on the caller, with failures handled by
 * the configured policies.
 *
 * <p>Starting another operation on the same config from a mutator or lifecycle hook is rejected,
 * including through another reference to this handle.
 *
 * <p>Each live registration has one handle shared by repeated {@link ConfigBuilder#create()}
 * calls; builder events are appended on each call. Separate configs have separate handles.
 *
 * <p>Not intended for implementation outside LiteConfig: methods may be added in any minor
 * release. Build handles through {@code LiteConfig.handle(...)}, and wrap this type behind an
 * interface you own if you need a seam for testing.
 *
 * @param <T> the root config type
 */
public interface ConfigHandle<T> extends AutoCloseable {

    /**
     * Returns the currently published state.
     *
     * <p>This read is lock-free and safe from any thread. Treat the returned object and its nested
     * values as read-only.
     *
     * <p>After this handle is closed, this continues to return the last published state. This
     * hot-path read deliberately does not check whether the handle is closed.
     *
     * @return the shared state instance; never {@code null}; treat it as read-only
     */
    T data();

    /**
     * Returns the structural description of this config root.
     *
     * <p>Everything the annotations declare, as plain data: the properties of the root, their
     * defaults, documentation, translation keys, generic types, and declared constraints. A
     * screen can use it to choose controls; read or edit values through a private copy and the
     * update methods:
     *
     * <pre>{@code
     * handle.metadata().flatten()
     *     .filter(property -> property.restart())
     *     .forEach(property -> LOGGER.info("{} needs a restart", property.path()));
     * }</pre>
     *
     * <p>Computed once when the handle is built, so calling this is cheap and the result never
     * changes. This read is rejected after {@link #close()}.
     *
     * @return the immutable metadata of {@code T}; never {@code null}
     */
    ConfigMetadata metadata();

    /**
     * Returns a private deep copy of the current state.
     *
     * <p>Unlike {@link #data()}, the returned object belongs to the caller: mutating it affects
     * nothing the handle tracks, and it cannot change underneath you while another thread loads
     * or updates.
     *
     * <pre>{@code
     * MyModConfig staged = handle.copy();
     * staged.hudScale = 4;                                  // nothing published yet
     * handle.updateAndSave(config -> config.hudScale = staged.hudScale);
     * }</pre>
     *
     * <p>Each call runs the configured cloner, so read through {@link #data()} on hot paths and
     * copy only when isolation is actually needed.
     *
     * @return a fresh deep copy of the current state; never {@code null}
     */
    T copy();

    /**
     * Returns an isolated copy of the full desired state while restart settings are pending.
     * Local CLIENT and SERVER edits wait for game startup; WORLD edits wait for the next world load.
     * Use {@link #save()} or {@link #updateAndSave(Consumer)} to persist local selections;
     * {@link #update(Consumer)} alone changes only memory.
     * Synced SERVER restart selections are saved automatically and survive disconnect.
     * WORLD remote selections belong only to that world session and are cleared on disconnect;
     * its initial sync on the next join applies the current world settings.
     *
     * @return the desired snapshot, or empty when no restart fields differ from active values
     */
    Optional<T> pending();

    /**
     * Returns this config's declared ownership type.
     */
    ConfigType type();

    /**
     * Returns whether local ownership or an applied remote snapshot currently activates this config.
     */
    boolean isActive();

    /**
     * Returns whether a local update or save is currently permitted.
     *
     * <p>This is a snapshot: ownership can change before the next operation. Always inspect the
     * result of {@link #update(Consumer)} or {@link #updateAndSave(Consumer)} as the authoritative
     * outcome.
     *
     * @return {@code true} when locally active and not controlled by a remote snapshot
     */
    boolean isWritable();

    /**
     * Returns the active local config file, or empty when this config has no active local path.
     */
    Optional<Path> path();

    /**
     * Re-reads persisted state and publishes it when accepted.
     * Refused while locally inactive or remotely controlled.
     *
     * <p>{@link ConfigBuilder#create()} already performed the initial load, so this is for
     * picking up a file edited after startup. A failed read is handled by the read policy:
     * {@code FALLBACK} moves a malformed or invalid file aside and falls back to defaults subject
     * to the same restart-only rules, leaving the file to be rewritten by the next save;
     * {@code STRICT} throws.
     *
     * <p>A fallback read is reported as {@link OperationResult.Rejected} even though defaults now
     * replace the in-memory state. An invalid file reports its failed rules; a missing, unreadable,
     * or malformed file reports a {@code handle.load} violation with the failure message. A refused
     * load reports {@code handle.remote} or {@code handle.inactive} and leaves the state untouched.
     *
     * <pre>{@code
     * OperationResult result = handle.load();
     * if (!result.accepted()) {
     *     result.violations().forEach(v -> LOGGER.warn("Reload failed, {}: {}", v.id(), v.message()));
     * }
     * }</pre>
     *
     * <p>Restart-only changes remain pending for every config type.
     *
     * @return {@link OperationResult.Accepted} when the file was read and published,
     *         {@link OperationResult.Rejected} when the load was refused or fell back to defaults;
     *         never {@code null}
     * @throws LiteConfigException when the read policy is strict and loading, parsing, or load-time validation fails;
     *     also when a defect error occurs
     */
    OperationResult load();

    /**
     * Mutates a private candidate and publishes it if validation accepts the result.
     *
     * <p>Never writes to disk — use {@link #updateAndSave(Consumer)} for that. Under a fallback
     * update policy a rejected candidate is logged and discarded, the previous state stays
     * published, and the failed rules come back on the result.
     *
     * <p>Restart-only edits for every config type are accepted into {@link #pending()} while other
     * changes become active. Later updates start from the desired snapshot so they retain pending
     * selections. Pending SERVER settings take effect after a game restart.
     *
     * <pre>{@code
     * handle.update(config -> config.showHints = false);
     * }</pre>
     *
     * @param mutator edits a private candidate copy; must not be {@code null}
     * @return {@link OperationResult.Accepted} when the candidate became the new state,
     *         {@link OperationResult.Rejected} when a fallback policy discarded it;
     *         never {@code null}
     * @throws LiteConfigException when the update policy is strict and validation rejects the candidate;
     *     also when the mutator is {@code null} or another defect error occurs
     */
    OperationResult update(Consumer<T> mutator);

    /**
     * Validates an isolated candidate without publishing it or writing it to disk.
     *
     * <p>The candidate starts from the desired state, including pending restart selections.
     * Normalization, property constraints, extensions, sync validation, and restart-aware active
     * state validation follow the same path as an update. Validation failures are returned
     * regardless of the configured update failure policy; defects and non-validation failures
     * still throw. The supplied consumer must not retain the candidate.
     *
     * <pre>{@code
     * OperationResult result = handle.validate(config -> config.hudScale = stagedScale);
     * if (!result.accepted()) {
     *     result.violations().forEach(v ->
     *         v.path().ifPresent(path -> LOGGER.warn("{}: {}", path, v.message())));
     * }
     * }</pre>
     *
     * @param mutator edits a private candidate; must not be {@code null}
     * @return {@link OperationResult.Accepted} when the candidate would be accepted, otherwise
     *         {@link OperationResult.Rejected} with the failed rules; never {@code null}. Nothing is
     *         published either way.
     * @throws LiteConfigException when the mutator or validator fails outside ordinary validation
     */
    OperationResult validate(Consumer<T> mutator);

    /**
     * Mutates, validates, publishes, and saves one accepted candidate.
     *
     * <p>A candidate rejected under a fallback update or write policy is neither published nor
     * saved. Validation failures carry their failed rules; a failed write carries a
     * {@code handle.write} violation.
     *
     * <pre>{@code
     * handle.updateAndSave(config -> config.hudScale = 3); // memory and config/mymod/mymod.json5
     * }</pre>
     *
     * @param mutator edits a private candidate copy; must not be {@code null}
     * @return {@link OperationResult.Accepted} when the candidate was published and saved,
     *         {@link OperationResult.Rejected} when a fallback policy discarded it;
     *         never {@code null}
     * @throws LiteConfigException when the update or write policy is strict and the operation fails;
     *     also when the mutator is {@code null} or another defect error occurs
     */
    OperationResult updateAndSave(Consumer<T> mutator);

    /**
     * Saves the current state to storage.
     *
     * <p>Under a fallback write policy a failed write is logged and reported as
     * {@link OperationResult.Rejected} instead of being thrown; the result carries a
     * {@code handle.write} violation with the failure message. A refused save on a remotely
     * controlled or inactive config is reported the same way, with {@code handle.remote} or
     * {@code handle.inactive}.
     *
     * <pre>{@code
     * if (!handle.save().accepted()) {
     *     player.displayClientMessage(Component.literal("Settings could not be saved"), false);
     * }
     * }</pre>
     *
     * @return {@link OperationResult.Accepted} when the state was written, {@link OperationResult.Rejected}
     *         when a fallback policy discarded the save; never {@code null}
     * @throws LiteConfigException when the write policy is strict and persistence fails; also when a defect error occurs
     */
    OperationResult save();

    /**
     * Registers a synchronous update event on the initiating caller.
     *
     * <p>The event runs after every accepted local update, including one that leaves values
     * unchanged. Server sync notifies it only when the effective published values change.
     * Rejected operations do not notify it.
     *
     * @param listener the event listener, or {@code null} to register nothing
     * @return an idempotent subscription that removes only this listener when closed;
     *         a no-op subscription if the registration is closed
     */
    ConfigSubscription onUpdate(Consumer<T> listener);

    /**
     * Registers a synchronous load event on the initiating caller.
     *
     * <p>The event runs after a successful explicit {@link #load()} or local WORLD activation,
     * but not after the build-time load or a load that falls back to defaults.
     *
     * @param listener the event listener, or {@code null} to register nothing
     * @return an idempotent subscription that removes only this listener when closed;
     *         a no-op subscription if the registration is closed
     */
    ConfigSubscription onLoad(Consumer<T> listener);

    /**
     * Registers a synchronous save event on the initiating caller.
     *
     * <p>The event runs after {@link #save()} or {@link #updateAndSave(Consumer)} reaches
     * storage. A write failure handled by a fallback policy does not notify it.
     *
     * @param listener the event listener, or {@code null} to register nothing
     * @return an idempotent subscription that removes only this listener when closed;
     *         a no-op subscription if the registration is closed
     */
    ConfigSubscription onSave(Consumer<T> listener);

    /**
     * Closes the registration's canonical handle for every alias and removes every event.
     *
     * <p>Closing through any reference is idempotent across all aliases. The registration and file
     * ownership are released once; persisted files are not deleted. Metadata, copying, and lifecycle operations are
     * rejected after closing, and later event-registration attempts return a no-op subscription.
     *
     * <p>{@link #data()} keeps returning the last published state, frozen and read-only. Everything
     * else (pending and synced values, the cloner, listeners, sync and file claims) is released. To
     * load the config again, call {@code create()} on the builder; it reads the file into a new
     * handle, while old references stay closed:
     *
     * <pre>{@code
     * handle.close();
     * MyModConfig last = handle.data();                     // frozen final values
     * ConfigHandle<MyModConfig> reopened = builder.create(); // fresh handle, loaded from disk
     * }</pre>
     *
     * <p>When closing during a state write, closed state and event removal take effect immediately,
     * but accepted work finishes before resources are released. If both fail, the operation's failure is thrown with the cleanup failure
     * suppressed. References previously returned to callers remain the callers' responsibility.
     */
    @Override
    void close();
}
