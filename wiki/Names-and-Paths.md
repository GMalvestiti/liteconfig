`@Config` declares ownership as well as a file name:

- `type` is `ConfigType.CLIENT`, `WORLD`, or `SERVER`; the default is `SERVER`.
- `name` is the file name.
- `path` is a relative directory within the owner's root; the default is empty.
- `baseDir` is the CLIENT/SERVER root folder; blank (the default) means the game's config directory.

## Ownership

| Type | Owner | File root and availability |
|---|---|---|
| `CLIENT` | Preferences saved by each player | `baseDir`; unavailable on dedicated servers |
| `SERVER` | Settings saved by the server | `baseDir`; clients also load their local copy |
| `WORLD` | Settings for the current world | `<world>\liteconfig`; defaults before a world opens |

```java
@Config(name = "preferences", type = ConfigType.CLIENT)
public final class PreferencesConfig {
    public boolean showHints = true;
}

@Config(name = "rules", type = ConfigType.WORLD)
public final class WorldRulesConfig {
    public int maxTeamSize = 4;
}
```

Handles can be created before Minecraft starts. WORLD settings load automatically when a world
loads and return to defaults when it closes. Before a world loads, a WORLD handle has no file and
cannot save local changes. CLIENT settings are available only in the physical client game, not on
a dedicated server.

Ownership does **NOT** enable sync. SERVER/WORLD values synchronize only when marked with
`@Config.sync` or `@Property.sync`; CLIENT never synchronizes, and sync settings on a CLIENT config are ignored with a warning in the log.

## Layout

For CLIENT and SERVER, files go under `baseDir`, which defaults to the game's config directory:

```text
<baseDir>\<path>\<name>.<format extension>
```

WORLD authoritative files use:

```text
<world>\liteconfig\<path>\<name>.<format extension>
```

`<world>` is the **world save root** (`LevelResource.ROOT`), shared by the overworld, Nether,
End, and custom dimensions.

| Declaration | Resolved path |
|---|---|
| `@Config(name = "settings")` | `config\settings.json5` |
| `@Config(name = "hud", path = "mymod/gui")` | `config\mymod\gui\hud.json5` |
| `@Config(name = "settings", format = ConfigFormat.TOML)` | `config\settings.toml` |
| `@Config(name = "rules", type = ConfigType.WORLD)` | `<world>\liteconfig\rules.json5` |

Config files share the config directory with every other mod, so give generic names a `path`
such as your mod id, or a `baseDir`. Missing directories are created only for active local
persistence. Backups, caches, and other files Lite Config keeps next to them are listed in
[[Files on Disk|Files-on-Disk]].

`handle.type()` reports ownership. `handle.isActive()` is true when local settings are available or
server settings are active. `handle.path()` returns the active local file when there is one; an
unbound WORLD handle has no path.

## Rules for `name`

`name`:

- Must not be blank.
- Must not contain `/` or `\`.
- Must not be just the format extension.

If the format extension is missing, Lite Config appends it. If it is already present, it is left as
is, case-insensitively.

## Rules for `path`

`path`:

- Must be relative.
- Uses `/` as separator inside the annotation value.
- Must stay inside the resolved owner root after normalization.

Absolute paths and `..` escapes are rejected with `ConfigError.INVALID_CONFIG_PATH`.

Two declarations that resolve to the same absolute path fail with
`ConfigError.CONFLICTING_CONFIG_PATH`.

## Custom base directories

Set `baseDir` on `@Config` to store a config outside the default config directory. A relative
value resolves against the game's config directory; an absolute value is used as-is:

```java
@Config(name = "settings", baseDir = "mymod")               // config\mymod\settings.json5
@Config(name = "settings", baseDir = "mymod", path = "gui") // config\mymod\gui\settings.json5
```

WORLD files always go under `<world>\liteconfig`; `baseDir` does not redirect them. Invalid
values fail with `ConfigError.INVALID_CONFIG_PATH`.

The builder's `identifier(...)` is optional (default `liteconfig`) and only labels log and
error messages; it never affects where a file is stored.
