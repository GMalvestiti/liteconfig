package com.gmalvestiti.minecraft.liteconfig.api.annotations;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigFormat;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.FailurePolicy;
import com.gmalvestiti.minecraft.liteconfig.api.RestartSyncPolicy;
import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.api.spi.StateCloner;
import com.gmalvestiti.minecraft.liteconfig.internal.value.copy.DefaultStateCloner;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks one class as a config file root.
 *
 * <p>The class must declare a no-argument constructor that LiteConfig can access reflectively;
 * its field values are the defaults. Static, transient, synthetic, and {@link Ignore @Ignore}
 * fields are skipped; every other instance field is persisted. Such a field must be non-final
 * and reflectively accessible, or handle creation fails. It may use a built-in supported type or
 * an exact type registered with a custom codec, but it must not be typed with another
 * {@code @Config} class. Each locally active registration owns one file at a time:
 *
 * <pre>{@code
 * @Config(name = "mymod")
 * public final class MyModConfig {
 *     public boolean showHints = true;
 *     public int hudScale = 2;
 * }
 * }</pre>
 *
 * <p>The file is {@code <baseDir>/<path>/<name><extension>}: {@link #baseDir()} picks the root,
 * {@link #path()} contributes only directories, {@link #name()} contributes only the file, and
 * {@link #format()} contributes the extension. The example above resolves to
 * {@code config/mymod.json5}. Mods sharing the platform config directory should keep their files
 * under their own {@link #path()} folder.
 *
 * <p>{@link ConfigType#WORLD} uses {@code <world>/liteconfig} instead of the instance
 * config directory. Before a world loads, its handle exposes defaults without accessing a file.
 * Two config classes resolving to one file are rejected with
 * {@code ConfigError.CONFLICTING_CONFIG_PATH}.
 *
 * <pre>{@code
 * @Config(name = "settings")                          // config/settings.json5
 * @Config(name = "client", path = "mymod")            // config/mymod/client.json5
 * @Config(name = "client", path = "mymod/gui")        // config/mymod/gui/client.json5
 * }</pre>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Config {

    /**
     * Chooses instance or world ownership; it does not enable synchronization.
     *
     * @return the ownership type
     */
    ConfigType type() default ConfigType.SERVER;

    /**
     * Chooses the directory that {@link #path()} and {@link #name()} resolve inside.
     *
     * <p>Blank by default, which is the platform config directory ({@code config/} in a normal
     * install). A relative value is resolved against that directory; an absolute value is used
     * as-is. Ignored by {@link ConfigType#WORLD}, which always lives in the world directory:
     *
     * <pre>{@code
     * @Config(name = "mymod")                            // config/mymod.json5
     * @Config(name = "mymod", baseDir = "shared")        // config/shared/mymod.json5
     * @Config(name = "mymod", baseDir = "/srv/mymod")    // /srv/mymod/mymod.json5
     * }</pre>
     *
     * <p>Values that cannot be parsed as a path are rejected with
     * {@code ConfigError.INVALID_CONFIG_PATH}.
     *
     * @return the base directory, or {@code ""} for the platform config directory
     */
    String baseDir() default "";

    /**
     * Names the config file, and nothing else.
     *
     * <p>Exactly one file-name component — never a directory, and the only place the file name
     * comes from. Short names share the directory with other mods, so pick a distinctive name
     * or put the file under your own {@link #path()}.
     * The extension of the declared {@link #format()} is appended when missing, ignoring case:
     *
     * <pre>{@code
     * name = "mymod"         -> mymod.json5        // recommended for a single file
     * name = "mymod.json5"   -> mymod.json5
     * name = "client"        -> client.json5       // distinctive only inside your own path, see path()
     * }</pre>
     *
     * <p>Blank values, the bare extension {@code .json5}, and values containing {@code /} or
     * {@code \} are rejected with {@code ConfigError.INVALID_CONFIG_NAME}; put directories in
     * {@link #path()} instead.
     *
     * @return the config file name, with or without the format's extension
     */
    String name();

    /**
     * Names the directories that contain the file, and nothing else.
     *
     * <p>A relative directory path resolved under {@link #baseDir()} —
     * never a file name and never a file extension. Empty by default, which puts the file
     * straight in the base directory. Missing directories are created on the first save:
     *
     * <pre>{@code
     * path = "",        name = "settings" -> config/settings.json5
     * path = "mymod",   name = "client"   -> config/mymod/client.json5
     * path = "mymod/gui", name = "hud"    -> config/mymod/gui/hud.json5
     *
     * // Wrong: the file name belongs in name(), so this creates a directory called client.json5
     * path = "client.json5" -> config/client.json5/client.json5
     * }</pre>
     *
     * <p>Absolute paths, and relative ones that escape the base directory, are
     * rejected with {@code ConfigError.INVALID_CONFIG_PATH}.
     *
     * @return a relative directory path, or {@code ""} for the base directory
     */
    String path() default "";

    /**
     * Chooses the file format, and with it the file extension.
     *
     * <p>{@link ConfigFormat#JSON} by default, which writes JSON5 so comments stay in the file.
     * {@link ConfigFormat#TOML} writes TOML instead. The config class itself does not change:
     *
     * <pre>{@code
     * @Config(name = "settings")                              // config/settings.json5
     * @Config(name = "settings", format = ConfigFormat.TOML)   // config/settings.toml
     * }</pre>
     *
     * <p>Decide before shipping. Changing the format later changes the file name, so the old
     * file stays on disk untouched and the new one starts from defaults.
     *
     * @return the format this config is stored in; never {@code null}
     */
    ConfigFormat format() default ConfigFormat.JSON;

    /**
     * Chooses how live config state is copied.
     *
     * <p>The default copies fields directly, sharing immutable values and rebuilding mutable ones;
     * codec-backed and unusual types are copied through JSON. A custom implementation must expose
     * a no-argument constructor and return fully independent copies:
     *
     * <pre>{@code
     * @Config(name = "mymod", stateCloner = MyModConfigCloner.class)
     * public final class MyModConfig { }
     * }</pre>
     *
     * @return the cloner implementation shared by every handle of this config
     */
    Class<? extends StateCloner<?>> stateCloner() default DefaultStateCloner.class;

    /**
     * Chooses how load, parse, migration, and load-time validation failures behave.
     *
     * <p>{@link FailurePolicy#FALLBACK} backs up malformed files and restores defaults.
     * {@link FailurePolicy#STRICT} throws the failure instead.
     *
     * @return the read failure policy
     */
    FailurePolicy readFailurePolicy() default FailurePolicy.FALLBACK;

    /**
     * Chooses how file write failures behave.
     *
     * <p>{@link FailurePolicy#FALLBACK} logs the failure and keeps the current in-memory state.
     * {@link FailurePolicy#STRICT} throws the failure instead.
     *
     * @return the write failure policy
     */
    FailurePolicy writeFailurePolicy() default FailurePolicy.FALLBACK;

    /**
     * Chooses how validation failures from updates behave.
     *
     * <p>{@link FailurePolicy#FALLBACK} rejects the candidate and keeps the current state.
     * {@link FailurePolicy#STRICT} throws the failure instead.
     *
     * @return the update failure policy
     */
    FailurePolicy updateFailurePolicy() default FailurePolicy.FALLBACK;

    /**
     * Heads the config file with an explanation of what it is for.
     *
     * <p>The class-level counterpart of {@link Property#comment()}: that one documents a
     * single field, this one documents the file as a whole. Use it for what the file is, how to
     * get the defaults back, or where the real documentation lives — the things a player wants
     * to read before the first setting:
     *
     * <pre>{@code
     * @Config(name = "mymod", comment = "MyMod settings. Delete this file to restore the defaults.")
     * public final class MyModConfig { }
     *
     * @Config(name = "mymod", comment = {
     *     "MyMod settings.",
     *     "",
     *     "Delete this file to restore the defaults."
     * })
     * public final class MyModConfig { }
     * }</pre>
     *
     * <p>One entry per line of the file; a blank entry is a blank comment line. An entry
     * containing newlines is split, so a text block works as well as an array. Write the text,
     * not the comment markers — each format renders them its own way.
     *
     * <p>Purely cosmetic: a comment never affects parsing, validation, or defaults.
     *
     * @return the header lines, or an empty array for no header
     */
    String[] comment() default {};

    /**
     * Sends this config's values from the server to connected clients.
     *
     * <p>Off by default: a config stays where it is written unless it is asked to travel. Turn it
     * on when its values describe rules clients have to render or enforce:
     *
     * <pre>{@code
     * @Config(name = "rules", sync = SyncMode.ENABLED)
     * public final class RulesConfig {
     *     public int maxTeamSize = 4;
     *     public boolean friendlyFire = false;
     * }
     * }</pre>
     *
     * <p>For a config that shares only a value or two, leave this alone and mark those fields
     * with {@link Property#sync()} instead. With config-wide sync, use
     * {@code @Property(sync = SyncMode.DISABLED)} for local exceptions, including entire nested sections.
     * {@link ConfigType#CLIENT} is always local; {@link ConfigType#WORLD} can synchronize only
     * while a server owns an active world.
     *
     * <p>Only {@link SyncMode#ENABLED} and {@link SyncMode#DISABLED} are valid here.
     * {@link SyncMode#INHERIT} is a field-only mode: a root has no parent to inherit from.
     * Using it here fails model creation before any storage file is written.
     *
     * <p>Values travel one way, from the server to its clients: a client's own config never
     * reaches a server, which would want a command or a screen for that anyway. The file itself
     * lives where every other config file lives, under the name and path declared here.
     *
     * @return the root selection, {@link SyncMode#DISABLED} by default
     */
    SyncMode sync() default SyncMode.DISABLED;

    /**
     * Chooses how clients may join when synced SERVER restart-only values differ.
     *
     * <p>Choose {@link RestartSyncPolicy#DISCONNECT} when those values must be active before joining:
     *
     * <pre>{@code
     * @Config(name = "rules", sync = SyncMode.ENABLED, restartSyncPolicy = RestartSyncPolicy.DISCONNECT)
     * public final class Rules {
     *     @Property(restart = true)
     *     public boolean customMovement = true;
     * }
     * }</pre>
     *
     * <p>See {@link RestartSyncPolicy} for the policy behavior.
     *
     * @return how to handle join configs whose SERVER restart-only values differ
     */
    RestartSyncPolicy restartSyncPolicy() default RestartSyncPolicy.DEFER;

    /**
     * Chooses whether values synced from a server overwrite the local config file.
     *
     * <p>On by default: every synced value received on join is written to this config's file, so
     * the file matches the server's settings and keeps them after disconnecting. Set it to
     * {@code false} to protect the player's own values. Only {@link Property#restart() restart-only}
     * values are then saved, and other synced values replace the local ones in memory while
     * connected; disconnecting restores what the file holds:
     *
     * <pre>{@code
     * @Config(name = "rules", sync = SyncMode.ENABLED, overrideOnSync = false)
     * public final class Rules {
     *     public int maxTeamSize = 4;
     * }
     * }</pre>
     *
     * <p>Values excluded from sync are never touched. Only {@link ConfigType#SERVER} configs
     * support this; other types ignore it.
     *
     * @return {@code true} to write synced server values to the local file (default),
     *         {@code false} to keep them in memory only
     */
    boolean overrideOnSync() default true;

    /**
     * Declares which revision of this config the class expects, enabling migrations.
     *
     * <p>Zero, the default, means the config is unversioned: nothing is written to the file and
     * no migration ever runs. Set it to {@code 2} or higher the first time a change to the class
     * would otherwise strand existing files, and declare the step that bridges the gap:
     *
     * <pre>{@code
     * @Config(name = "mymod", version = 2)
     * public final class MyModConfig {
     *     public Hud hud = new Hud();   // hudScale used to live at the root
     *
     *     @Migration(from = 1)
     *     static void toVersion2(ConfigData data) {
     *         data.rename("hudScale", "hud.scale");
     *     }
     * }
     * }</pre>
     *
     * <p>Once enabled, the version is stored in the file under the reserved key
     * {@code configVersion}, which no field of the class may claim. A file without that key is
     * read as version {@code 1}, so files written before you started versioning migrate
     * correctly. When present, the key must be a positive whole number in the {@code int} range;
     * {@code null}, text, booleans, containers, fractions, zero, negatives, and out-of-range
     * numbers are malformed config data.
     *
     * <p>Loading walks every step from the file's version up to this one, so each boundary needs
     * a {@link Migration @Migration} method — a gap is reported as
     * {@code ConfigError.MISSING_CONFIG_MIGRATION}. A file claiming a <em>higher</em> version
     * than this was written by a newer build of the mod and cannot be understood, so it is
     * refused as {@code ConfigError.CONFIG_VERSION_TOO_NEW} and handled by the read failure
     * policy — under {@code FALLBACK} it is backed up and replaced with defaults.
     *
     * @return the current config revision, or {@code 0} to leave versioning off
     */
    int version() default 0;
}
