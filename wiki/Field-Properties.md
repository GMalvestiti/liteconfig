`@Property` controls how one field appears in the file and how Lite Config treats it at runtime.
`@Config(comment = ...)` does the same for the file header comment.

```java
@Config(name = "mymod", comment = "Settings for MyMod.")
public final class MyModConfig {

    @Property(name = "hud_scale", comment = "Scale of the HUD overlay, 1 to 4.")
    public int hudScale = 2;

    @Property(restart = true, comment = "Takes effect on the next launch.")
    public String worldPreset = "default";

    @Property(comment = {"Enable the particle overlay.", "Disable on low-end hardware."})
    public boolean particleOverlay = true;
}
```

## Property options

**`name`** changes the persisted key without changing the Java field name. Use it when you want
`snake_case` on disk, need to keep an old key after a Java rename, or need a key that is not a
legal Java identifier.

**`comment`** writes text above the property. One array item becomes one line. An empty string becomes a
blank comment line. If a string contains newlines, Lite Config splits it into multiple comment
lines.

```java
@Property(comment = "Single line.")
@Property(comment = {"Line one.", "Line two."})
```

The file format decides how comments are rendered:

- JSON5 uses `//` for one line or `/* ... */` for multiple lines.
- TOML uses one `#` line per comment line.

**`restart`** marks a value that should wait for its owner to restart before taking effect.
For local CLIENT, WORLD, and SERVER settings, an accepted change appears in `pending()` while the
active value stays unchanged. This includes WORLD settings: the pending value belongs to that
world and takes effect when that world loads again. CLIENT and SERVER values take effect at the
next game startup. Save the change with `save()` or `updateAndSave()` to keep it; `update()` only
changes memory.

```java
OperationResult result = handle.update(config -> config.worldPreset = "flat");
result.accepted(); // true when the candidate passes validation
handle.pending();  // contains the requested restart value
```

For remote join behavior and `RestartSyncPolicy`, see [[Synchronization]].

Nested config fields are checked too; values inside collections and maps are not.

**`translationKey`** stores the label key for config screens and other integrations. Lite Config
exposes the key through metadata and leaves resolution to your translation system.

**`sync`** selects server-to-client synchronization for SERVER or WORLD fields:

| Mode | Behavior |
|---|---|
| `SyncMode.INHERIT` (default) | Follow the parent section or config-wide sync; adding a comment or listener does not change it |
| `SyncMode.ENABLED` | Sync the field or nested section, except disabled descendants |
| `SyncMode.DISABLED` | Keep the field and its entire subtree local, overriding even explicitly enabled descendants |

Config-level `@Config.sync` defaults to `SyncMode.DISABLED` and accepts `ENABLED` or `DISABLED`.
An enabled root lets fields opt out; a disabled root lets fields opt in. CLIENT configs never
synchronize.

**`listener`** names a method on the declaring object that runs after Lite Config publishes a real
change:

```java
@Property(listener = "applyHudScale")
public int hudScale = 2;

private void applyHudScale(Integer oldValue, Integer newValue, boolean fromSync) {
    LOGGER.info("HUD scale: {} -> {} (from sync: {})", oldValue, newValue, fromSync);
}
```

The signature must be:

```java
void method(BoxedFieldType oldValue, BoxedFieldType newValue, boolean fromSync)
```

Primitive fields use boxed types such as `Integer`. Inherited and private methods work. Lite Config
checks the listener while building the handle and reports
`INVALID_PROPERTY_LISTENER` for a bad declaration.

Field listeners run synchronously on the initiating thread, only after an accepted change that
actually changed the value. They do not run for a rejected update or a no-op update. The new state
is already published when the listener runs. If a listener needs game-thread code, explicitly use
native `client.execute(...)` or `server.execute(...)`.

For operation-level notifications taking `Consumer<T>`, see [[Lifecycle Events|Lifecycle-Events]].

## Ignoring a field

`@Ignore` removes a field from persistence completely.

```java
@Config(name = "mymod")
public final class MyModConfig {

    public int hudScale = 2;

    @Ignore
    public String sessionCache = "";
}
```

Ignored fields are not written, not loaded, not validated, not commented, and not checked by the
restart guard. Use `@Ignore` when a field must stay on the class but does not belong in the config
file.

## Nested sections

Lite Config persists every non-static, non-transient field unless it has `@Ignore`. Persisted fields
cannot be `final`, because loading replaces their values.

A plain object becomes a nested section:

```java
@Config(name = "mymod")
public final class MyModConfig {
    public Hud hud = new Hud();

    public static final class Hud {
        public int scale = 2;
        public boolean compact = false;
    }
}
```

Use a `static` nested class with a no-argument constructor. A class annotated with `@Config` is a
file root and cannot also be nested inside another `@Config` root. Arrays, enums, lists, sets,
maps, and values with registered codecs are stored directly instead of as nested sections.
