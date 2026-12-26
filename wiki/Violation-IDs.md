Every rejected operation carries one or more `Violation`s. Each violation has:

- `id()`: a stable rule id. Match on this, not on the message.
- `path()`: the dotted persisted property path, such as `hud.scale`, when the rule targets one
  property. It is empty for config-wide rules.
- `message()`: a human-readable explanation. Its wording may change between releases.

In the tables below, `<path>` is the full persisted path. It uses `@Property(name = ...)` when set,
and nested fields include their parents, as in `range.section.max_depth`.

## Declared constraints

These come from field annotations; see [[Constraints and Metadata|Constraints-and-Metadata]]. They
run on handle creation, every load, every update, and `validate(...)`.

| Id | Annotation | Reported when | `path()` |
|---|---|---|---|
| `notnull.<path>` | `@NotNull` | The value is `null` | `<path>` |
| `notblank.<path>` | `@NotBlank` | The string is `null`, empty, or only whitespace | `<path>` |
| `range.<path>` | `@Range` | The number is below `min`, above `max`, or `NaN` | `<path>` |
| `pattern.<path>` | `@Pattern` | The whole string does not match the expression | `<path>` |
| `length.<path>` | `@Length` | A string, collection, map, or array has too few or too many elements | `<path>` |
| `value.<path>` | `@AllowedValues` | The value is not in the set, or is `null` while the default is not | `<path>` |
| `required.<path>` | none | A nested object that contains synced fields is `null` | `<path>` |

## Restart-only fields

| Id | Source | Reported when | `path()` |
|---|---|---|---|
| `restart.<field>` | `@Property(restart = true)` | An update changes a restart-only field | `<path>` |

Unlike the others, this id uses the **Java field name**, without parents, while `path()` still
holds the persisted path. For example, `@Property(name = "world_preset", restart = true) public
String worldPreset` inside `world` reports id `restart.worldPreset` with path `world.world_preset`.
Use `path()` when you need to locate the property.

## Sync size limits

Checked when Lite Config encodes a synced config for the network, such as when sync starts on the
server. They are not returned by handle operations. They arrive in
`LiteConfigException.violations()` with `ConfigError.VALIDATION_FAILED`; if this happens when the
server starts, the failure is logged and sync is disabled for that config. See [[Synchronization]].

| Id | Reported when | `path()` |
|---|---|---|
| `sync.string-size` | A synced string is too long for the wire | The synced property |
| `sync.collection-size` | A synced collection, map, or array has more than 16,384 entries | The synced property |
| `sync.value-size` | One encoded value exceeds `ConfigSyncProtocol.MAX_VALUE_BYTES` | The synced property |
| `sync.config-size` | The whole encoded config exceeds `ConfigSyncProtocol.MAX_CONFIG_BYTES` | Empty |

These ids are fixed and do not include the path; read it from `path()`.

## Handle results

With a `FALLBACK` policy, the handle reports failures that have no rule of their own using these
ids. They never have a path.

| Id | Returned by | Reported when |
|---|---|---|
| `handle.remote` | `load`, `save`, `update`, `updateAndSave` | The config is controlled by a server, so it cannot be changed locally |
| `handle.inactive` | `load`, `save`, `update`, `updateAndSave` | The config has no local file, such as a WORLD config before a world opens or a CLIENT config on a dedicated server |
| `handle.load` | `load` | The file is missing, unreadable, or malformed, and defaults were loaded instead |
| `handle.write` | `save`, `updateAndSave` | Writing the file failed; the new state stays in memory |
| `handle.update` | `update`, `updateAndSave`, `validate` | The candidate failed without any violations of its own |

When a failure does carry violations, those are returned instead. For example, a `load` that
falls back because the file breaks a `@Range` reports `range.<path>`, not `handle.load`.

With `STRICT`, these failures throw `LiteConfigException` instead. See
[[Error Codes|Error-Codes]] and [[Failure Policies|Failure-Policies]].

## Custom ids

`ConfigExtension.validate(List<Violation>)` reports its own ids; see
[[Validation and Lifecycle Hooks|Validation-and-Lifecycle-Hooks]]. Pick ids that cannot collide
with the prefixes above, for example by starting them with your mod id:

```java
violations.add(Violation.atPath("mymod.spawn-order", "spawnRange",
    "spawnRange minimum must not exceed its maximum"));
```

A blank id is a bug and fails with `VALIDATOR_PRODUCED_BLANK_ID`.

## Matching violations

Group by `path()` to show errors next to the matching field, and keep config-wide ones separate:

```java
OperationResult result = handle.validate(config -> config.hudScale = 12);

Map<String, List<Violation>> byField = result.violations().stream()
    .filter(violation -> violation.path().isPresent())
    .collect(Collectors.groupingBy(violation -> violation.path().get()));

List<Violation> general = result.violations().stream()
    .filter(violation -> violation.path().isEmpty())
    .toList();
```

To check one rule, compare the prefix of `id()`:

```java
boolean outOfRange = result.violations().stream()
    .anyMatch(violation -> violation.id().startsWith("range."));
```
