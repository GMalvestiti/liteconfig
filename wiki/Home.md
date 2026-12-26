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

Test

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
