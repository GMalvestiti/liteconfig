<div align="center">

<h1><img src="https://raw.githubusercontent.com/GMalvestiti/liteconfig/refs/heads/main/src/main/resources/assets/liteconfig/icon.png" alt="Lite Config logo" width="128"><br>Lite Config</h1>

[![Maven Central](https://img.shields.io/maven-central/v/com.gmalvestiti.minecraft/liteconfig-fabric?label=Maven%20Central&color=4c5469)](https://central.sonatype.com/namespace/com.gmalvestiti.minecraft)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21%20%E2%80%93%20latest-62b47a)
![Fabric](https://img.shields.io/badge/Fabric-supported-dbd0b4)
![NeoForge](https://img.shields.io/badge/NeoForge-supported-d7742f)
[![License: MIT](https://img.shields.io/badge/License-MIT-2f3542)](LICENSE.md)

[Wiki](https://github.com/GMalvestiti/liteconfig/wiki) · [Setup](https://github.com/GMalvestiti/liteconfig/wiki/Setup) · [Quickstart](https://github.com/GMalvestiti/liteconfig/wiki/Quickstart) · [Full Example](https://github.com/GMalvestiti/liteconfig/wiki/Full-Configuration-Example)

</div>

Lite Config turns a plain Java class into a JSON5 or TOML config file. It handles loading,
validation, saving, migrations, and server sync, so your mod only reads the values.

```java
@Config(name = "mymod", type = ConfigType.CLIENT, format = ConfigFormat.JSON)
public final class MyModConfig {
    @Property(comment = "Scale of the HUD overlay.")
    @Range(min = 1, max = 4)
    public int hudScale = 2;

    public boolean showHints = true;
}

ConfigHandle<MyModConfig> CONFIG = LiteConfig.handle(MyModConfig.class).label("mymod").create();
int scale = CONFIG.data().hudScale;
```

```json5
// config/mymod.json5
{
  // Scale of the HUD overlay.
  "hudScale": 2,
  "showHints": true,
}
```

## Features

| | |
|---|---|
| **JSON5 or TOML** | Defaults, generated comments, custom paths and names, and recovery from damaged files. |
| **Validation** | `@Range`, `@Pattern`, `@Length`, `@AllowedValues`, and more, plus normalization and validation hooks. Rejected operations list every violation. |
| **Fast reads** | `data()` is lock-free from any thread. Use `copy()` when you need an isolated instance. |
| **Opt-in sync** | The server sends marked configs, or single properties, to clients. |
| **Client, server, or world** | Choose who owns each config, including settings that apply only after a restart. |
| **Migrations** | Versioned files upgrade step by step without losing player data. |
| **Failure policies** | Fall back or fail fast, separately for reads, writes, and updates. |
| **Events and metadata** | Load, save, and update events, plus each field's path, type, default, comment, listener, and translation key at runtime. |

Lite Config is the data layer only. It doesn't draw a config screen (yet), so you can pair it with any
UI library or your own screens.

## Setup

Lite Config is published to Maven Central under `com.gmalvestiti.minecraft`, with one artifact per
loader:

| Loader | Artifact |
|---|---|
| Fabric | `liteconfig-fabric` |
| NeoForge | `liteconfig-neoforge` |

Version numbers include both the Lite Config version and the Minecraft target:

| Minecraft | Lite Config |
|---|---|
| `1.21`-`1.21.10` | `1.4.0-1.21` |
| `1.21.11` | `1.4.0-1.21.11` |
| `26.1`-`latest` | `1.4.0-26.1` |

The examples below use the `1.21` build.

<details>
<summary><b>Fabric</b></summary>

```groovy
repositories {
    mavenCentral()
}

dependencies {
    modImplementation 'com.gmalvestiti.minecraft:liteconfig-fabric:1.4.0-1.21'
}
```

Declare the dependency in `fabric.mod.json` so Fabric refuses to load the mod without Lite Config:

```json
{
    "depends": {
        "liteconfig": ">=1.4.0-1.21"
    }
}
```
</details>

<details>
<summary><b>NeoForge</b></summary>

```groovy
repositories {
    mavenCentral()
}

dependencies {
    implementation 'com.gmalvestiti.minecraft:liteconfig-neoforge:1.4.0-1.21'
}
```

Declare the dependency in `META-INF/neoforge.mods.toml`:

```toml
[[dependencies.yourmodid]]
modId = "liteconfig"
type = "required"
versionRange = "[1.4.0,)"
ordering = "NONE"
side = "BOTH"
```
</details>

## Quickstart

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

## Full Configuration Example

```java
@Config(
    name = "mymodfile",
    path = "mymod/mymoddir1/mymoddir2",
    type = ConfigType.SERVER,
    format = ConfigFormat.JSON,
    comment = "MyMod settings.",
    version = 3,
    stateCloner = MyModConfigCloner.class,
    readFailurePolicy = FailurePolicy.FALLBACK,
    writeFailurePolicy = FailurePolicy.STRICT,
    updateFailurePolicy = FailurePolicy.FALLBACK,
    restartSyncPolicy = RestartSyncPolicy.DISCONNECT
)
public final class MyModConfig implements ConfigExtension {

    @Property(
        name = "hud_scale",
        comment = "Scale of the HUD, from 1 to 4.",
        translationKey = "mymod.config.hud_scale",
        sync = SyncMode.ENABLED,
        listener = "onHudScaleChanged"
    )
    @Range(min = 1, max = 4)
    public int hudScale = 2;

    @Property(
        comment = "Rendering backend. Applied after the next restart.",
        restart = true,
        sync = SyncMode.ENABLED
    )
    public Renderer renderer = Renderer.DEFAULT;

    @AllowedValues(
        value = {"mysql", "sqlite"},
        normalize = PropertyNormalization.NONE,
        trim = true
    )
    public String database = "sqlite";

    @AllowedValues(value = {"fast", "safe"}, normalize = PropertyNormalization.UPPER_CASE)
    public String mode = "SAFE";

    @AllowedValues(value = {"Custom", "Default"}, normalize = PropertyNormalization.NONE, trim = false)
    public String label = "Custom";

    @NotBlank
    @Length(max = 16)
    @Pattern("[a-z0-9_]+")
    @Property(comment = {"Profile used by server rules.", "Must be lowercase, alphanumeric, or underscore."})
    public String profileName = "default";

    @NotNull
    @Property(comment = "Server-owned spawn range.", sync = SyncMode.ENABLED)
    public IntRange spawnRange = new IntRange(1, 12);

    public Display display = new Display();

    @Ignore
    public Map<String, String> runtimeCache = new HashMap<>();

    @Override
    public void afterLoad() {
        if (profileName != null) {
            profileName = profileName.strip().toLowerCase(Locale.ROOT);
        }
    }

    @Override
    public void beforeSave() {
        if (display != null && display.hiddenHints != null) {
            display.hiddenHints.sort(String::compareTo);
        }
    }

    @Override
    public void validate(List<Violation> violations) {
        if (spawnRange == null || spawnRange.minimum() > spawnRange.maximum()) {
            violations.add(Violation.of(
                "spawn-range.order",
                "spawnRange minimum must not exceed its maximum"
            ));
        }
    }

    private void onHudScaleChanged(Integer oldValue, Integer newValue, boolean fromSync) {
        System.out.printf("HUD scale: %d -> %d (from server: %s)%n",
            oldValue, newValue, fromSync);
    }

    @Migration(from = 1)
    static void toVersion2(ConfigData data) {
        data.rename("hudScale", "hud_scale");
    }

    @Migration(from = 2)
    static void toVersion3(ConfigData data) {
        if (!data.has("spawnRange")) {
            data.set("spawnRange.minimum", 1)
                .set("spawnRange.maximum", 12);
        }
    }

    public static final class Display {
        @Property(comment = "Show contextual hints.")
        public boolean showHints = true;

        @Length(max = 32)
        public List<String> hiddenHints = new ArrayList<>();
    }

    public enum Renderer {
        DEFAULT,
        COMPATIBILITY
    }
}

// Custom type
public record IntRange(int minimum, int maximum) {
    public static final Codec<IntRange> CODEC = RecordCodecBuilder.create(instance ->
        instance.group(
            Codec.INT.fieldOf("minimum").forGetter(IntRange::minimum),
            Codec.INT.fieldOf("maximum").forGetter(IntRange::maximum)
        ).apply(instance, IntRange::new)
    );

    public static final StreamCodec<ByteBuf, IntRange> STREAM_CODEC =
        StreamCodec.composite(
            ByteBufCodecs.VAR_INT, IntRange::minimum,
            ByteBufCodecs.VAR_INT, IntRange::maximum,
            IntRange::new
        );
}

// Custom config state cloner
public final class MyModConfigCloner implements StateCloner<MyModConfig> {
    @Override
    public MyModConfig copy(MyModConfig source) {
        MyModConfig copy = new MyModConfig();
        copy.hudScale = source.hudScale;
        copy.renderer = source.renderer;
        copy.database = source.database;
        copy.profileName = source.profileName;
        copy.spawnRange = source.spawnRange;
        copy.display = copyDisplay(source.display);
        copy.runtimeCache = source.runtimeCache == null
            ? new HashMap<>()
            : new HashMap<>(source.runtimeCache);
        return copy;
    }

    private static MyModConfig.Display copyDisplay(MyModConfig.Display source) {
        if (source == null) {
            return null;
        }
        MyModConfig.Display copy = new MyModConfig.Display();
        copy.showHints = source.showHints;
        copy.hiddenHints = source.hiddenHints == null
            ? null
            : new ArrayList<>(source.hiddenHints);
        return copy;
    }
}
```

Register a custom `Codec` for file persistence and state copying, and a `StreamCodec` for
synchronization.

```java
public final class MyMod implements ModInitializer {

    public static ConfigHandle<MyModConfig> config = LiteConfig.handle(MyModConfig.class, codecs -> codecs
            .registerCodec(IntRange.class, IntRange.CODEC)
            .registerStreamCodec(IntRange.class, IntRange.STREAM_CODEC))
        .label("mymod")
        .onUpdate(state -> System.out.println("HUD scale is now " + state.hudScale))
        .onSave(state -> System.out.println("Saved MyMod config"))
        .create();

    @Override
    public void onInitialize() {
        // Fast shared read. Treat the returned object as read-only.
        int currentScale = config.data().hudScale;

        // Stable deep copy owned by this caller.
        MyModConfig snapshot = config.copy();
        snapshot.display.hiddenHints.add("crafting");

        // Validated in-memory update.
        OperationResult result = config.update(state -> {
            state.hudScale = 3;
            state.display.hiddenHints = new ArrayList<>(
                snapshot.display.hiddenHints
            );
        });
        if (!result.accepted()) {
            result.violations().forEach(violation ->
                System.err.println(violation.id() + ": " + violation.message()));
        }

        // Update and save.
        OperationResult saved = config.updateAndSave(state ->
            state.spawnRange = new IntRange(2, 24)
        );
        System.out.println("Saved: " + saved.accepted());

        // Structural metadata for screens, commands, generated help, etc.
        config.metadata().flatten().forEach(property ->
            System.out.println(property.path() + " -> " + property.type().getSimpleName()));
    }
}
```

The first `create()` loads `config/mymod/mymoddir1/mymoddir2/mymodfile.json5`, applies migrations,
validates the result, and saves it. Files without `configVersion` start at version 1.

Only `hud_scale`, `renderer`, and `spawnRange` sync because they opt in with `SyncMode.ENABLED`.

Built-in values include primitives and wrappers, enums, arrays, typed `List`/`Set`/`Map` collections,
`UUID`, `BigInteger`, `BigDecimal`, `Duration`, `Instant`, `LocalDate`, `LocalTime`, and `LocalDateTime`.
