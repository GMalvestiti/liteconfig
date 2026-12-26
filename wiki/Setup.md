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
