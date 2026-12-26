Migrations let a config file keep older user values when the Java model changes.

Use them when you rename fields, move values into nested sections, split one field into several
fields, or add a versioned format you want to upgrade step by step.

## Declaring a version

```java
@Config(name = "mymod", version = 3)
public final class MyModConfig {
    public HudSettings hud = new HudSettings();
    public String profile = "default";
}
```

A versioned file stores its current revision in the reserved `configVersion` key:

```json5
{
  "configVersion": 3,
  "hud": { "scale": 2 },
  "profile": "default"
}
```

A file with no `configVersion` key is treated as version 1 for compatibility with older configs.

## Declaring migration steps

Write one static method per version step on the config class:

```java
@Config(name = "mymod", version = 3)
public final class MyModConfig {
    public HudSettings hud = new HudSettings();
    public String profile = "default";

    @Migration(from = 1)
    static void toVersion2(ConfigData data) {
        data.rename("hudScale", "hud.scale");
    }

    @Migration(from = 2)
    static void toVersion3(ConfigData data) {
        data.set("profile", "default");
    }
}
```

Lite Config runs only the steps needed to move the file to the declared version, in order.

Migrations run synchronously during local loading and must work before Minecraft instances,
worlds, connections, or executors exist. WORLD loading and migration occur automatically when a
world binds, using only that world's authoritative file; unbound creation exposes defaults.

## Writing a step

A migration receives `ConfigData`, which works with dotted paths and plain Java values:

```java
@Migration(from = 1)
static void toVersion2(ConfigData data) {
    data.rename("hudScale", "hud.scale")
        .set("volume", data.integer("volume", 1) * 10)
        .remove("legacyFlag");
}
```

A step must be:

- `static`.
- `void`.
- Declared with one `ConfigData` parameter.

Two methods cannot claim the same `from` version.

## Available `ConfigData` operations

| Method | Purpose |
|---|---|
| `has(path)` | Check whether a value exists |
| `string`, `number`, `bool` | Read an optional value |
| `string(path, fallback)`, `integer`, `decimal`, `bool` | Read with a fallback |
| `set(path, value)` | Write a value and create missing objects |
| `remove(path)` | Delete a value |
| `rename(from, to)` | Move a value |

Migration steps run on the parsed file before Lite Config binds it to the Java class, so they can
still work with keys that no longer exist in the current model.

## Failure cases

| Situation | Error |
|---|---|
| File version is newer than the declared version | `CONFIG_VERSION_TOO_NEW` |
| A required step is missing | `MISSING_CONFIG_MIGRATION` |
| A migration method throws | `MIGRATION_FAILED` |
| A migration declaration is malformed | `INVALID_MIGRATION` |

`CONFIG_VERSION_TOO_NEW` is a runtime situation, usually caused by downgrade, so it follows the read
failure policy. The other cases are declaration or implementation errors and always propagate.
