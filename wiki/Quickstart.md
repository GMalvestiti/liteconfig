Start with one plain config class. Give each persisted field a default value.

```java
@Config(name = "mymod", type = ConfigType.CLIENT) // JSON5, config/mymod.json5
public final class MyModConfig {
    public boolean showHints = true;
    public int hudScale = 2;
}
```

To use TOML instead, add `format = ConfigFormat.TOML` to `@Config`.

Create one handle during mod initialization and keep it for the life of the mod:

```java
public final class MyMod implements ModInitializer {

    public static final ConfigHandle<MyModConfig> CONFIG = LiteConfig.handle(MyModConfig.class)
        .label("mymod")
        .create();
}
```

or in the config class itself:

```java
@Config(name = "mymod", type = ConfigType.CLIENT)
public final class MyModConfig {
    public boolean showHints = true;
    public int hudScale = 2;

    public static final ConfigHandle<MyModConfig> CONFIG;

    static {
        CONFIG = LiteConfig.handle(MyModConfig.class)
            .label("mymod")
            .create();
    }
}
```

`create()` validates the config model and loads active local settings, or writes defaults if the
file does not exist yet.

Handles can be created before the game starts. Keep constructors, migrations and custom state
cloners independent of Minecraft's runtime state.

Read the current published state with `data()`:

```java
if (MyMod.CONFIG.data().showHints) {
    // ...
}
```

Apply runtime changes with `update(...)` or `updateAndSave(...)`:

```java
MyMod.CONFIG.update(config -> config.hudScale = 3);        // memory only
MyMod.CONFIG.updateAndSave(config -> config.hudScale = 4); // memory + disk
```

Treat `data()` and its nested values as read-only. Use `copy()` when you need to edit a separate copy.

If a change is invalid, Lite Config rejects it and keeps the current state:

```java
OperationResult result = MyMod.CONFIG.update(config -> config.hudScale = 99);
if (!result.accepted()) {
    result.violations().forEach(v -> LOGGER.warn("{}: {}", v.id(), v.message()));
}
```

The saved JSON5 file looks like this:

```json5
{
  "showHints": true,
  "hudScale": 4
}
```
