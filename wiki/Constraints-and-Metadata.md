Constraint annotations define which values a field accepts. Lite Config checks them on load and on
every update. The same rules are also available through `ConfigHandle#metadata()`.

```java
@Config(name = "mymod")
public final class MyModConfig {

    @Property(comment = "Scale of the HUD overlay.")
    @Range(min = 1, max = 8)
    public int hudScale = 2;

    @Pattern("[a-z0-9_]+")
    @Length(max = 16)
    public String profileName = "default";

    @AllowedValues({"mysql", "sqlite"})
    public String database = "sqlite";

    @Length(min = 1, max = 4)
    public List<String> enabledFeatures = new ArrayList<>(List.of("hud"));

    @NotNull
    public Path exportPath = Path.of("exports");

    @NotBlank
    public String displayName = "Player";

    public RenderMode mode = RenderMode.BALANCED;
}
```

## Supported constraints

**`@Range(min, max)`** limits a numeric field. Both ends are optional, and the bounds are
inclusive.

**`@Pattern(regex)`** requires a string field to match the expression in full.

**`@Length(min, max)`** limits the size of a string, collection, map, or array.

**`@AllowedValues({...})`** limits a string field to a fixed set of accepted values. Matching is
case-insensitive, so `"MySQL"` still matches `{"mysql", "sqlite"}`. Its `normalize` option controls
the accepted value's stored case:

| `PropertyNormalization` | Result |
|---|---|
| `LOWER_CASE` (default) | `"MySQL"` becomes `"mysql"` |
| `UPPER_CASE` | `"safe"` becomes `"SAFE"` |
| `NONE` | Input case is preserved; membership stays case-insensitive |

```java
import com.gmalvestiti.minecraft.liteconfig.api.PropertyNormalization;

@AllowedValues(value = {"fast", "safe"}, normalize = PropertyNormalization.UPPER_CASE)
public String mode = "safe"; // published as "SAFE"
```

The `trim` option defaults to `true`: declared choices and accepted values are trimmed with
`String.trim()` before case normalization. Set `trim = false` when surrounding whitespace is
meaningful. `NONE` preserves case but still trims unless explicitly disabled.

```java
@AllowedValues({"mysql", "sqlite"})
public String database = " MySQL "; // published as "mysql"

@AllowedValues(value = {"Custom", "Default"}, normalize = PropertyNormalization.NONE, trim = false)
public String label = "Custom"; // case and surrounding whitespace are kept exactly
```

**`@NotNull`** requires any reference field to have a value.

**`@NotBlank`** requires a `String` field to be non-null and contain at least one non-whitespace
character.

Enum fields already have a fixed set of values, so they do not need an extra annotation. Their
constants still appear in metadata as allowed values.

## What gets rejected

A constraint must fit the field type:

- `@Range` for numeric fields.
- `@Pattern` for `String`.
- `@Length` for strings, collections, maps, and arrays.
- `@AllowedValues` for `String`.
- `@NotNull` for reference fields.
- `@NotBlank` for `String`.

Invalid declarations are config-model errors, not runtime data errors. Lite Config reports them as
`INVALID_CONSTRAINT` when the handle is built. That includes:

- A constraint on the wrong type.
- A `@Range` bound using `NaN`.
- `min` greater than `max`.
- A blank or invalid regular expression.
- `@AllowedValues({})`.
- Duplicate `@AllowedValues` entries after trimming and normalization, compared ignoring case.

## What enforcement looks like

When a value breaks a declared rule, the update is rejected and the current state stays in
place:

```java
OperationResult result = handle.update(config -> config.hudScale = 12);
result.accepted();                       // false
result.violations().getFirst().id();    // "range.hudScale"
```

For a fixed set of values:

```java
OperationResult result = handle.update(config -> config.database = "postgres");
result.accepted();                       // false
result.violations().getFirst().id();    // "value.database"
```

Violation ids follow the rule name and the persisted field path:

- `range.hudScale`
- `pattern.profileName`
- `length.enabledFeatures`
- `value.database`
- `value.mode`
- `notnull.exportPath`
- `notblank.displayName`

Nested fields use their full persisted path, such as `range.section.max_depth`. See
[[Violation IDs|Violation-IDs]] for every id Lite Config reports.

Each built-in property violation also exposes that persisted path through `Violation.path()`.
Custom validators can attach their own path with `Violation.atPath(...)`; use `Violation.of(...)`
when a rule does not target one property.

All declared constraints run before `validate(...)`. If any fail, Lite Config reports those
violations and skips the custom validator. Otherwise, `validate(...)` runs on the candidate
with those constraints satisfied, so it can focus on cross-field and domain-specific rules.
For example, an `@NotNull` field is non-null when the validator runs. Unannotated nullable fields
still need null checks. Custom violations are reported only after all declared constraints pass.

Validation checks the complete proposed config, so custom rules can cover relationships between
fields, such as `minimum <= maximum`.

## File comments

Declared comments come only from `@Config(comment = ...)` and `@Property(comment = ...)`. Defaults,
constraints, restart rules, and migration versions stay in metadata and validation results, but are
not turned into file comments automatically.

## Reading constraints from metadata

```java
ConfigMetadata metadata = handle.metadata();

ConfigProperty database = metadata.property("database").orElseThrow();
database.constraints().allowedValues();  // ["mysql", "sqlite"]
database.declaredType();                 // full Java type, including generic arguments

ConfigProperty hudScale = metadata.property("hudScale").orElseThrow();
hudScale.defaultValue();                 // 2
hudScale.constraints().max();            // OptionalDouble[8.0]
hudScale.restart();                      // includes restart inherited from a parent section

metadata.flatten().forEach(property ->
    System.out.println(property.path() + " -> " + property.type().getSimpleName()));
```

`property(path)` uses the same dotted path as the file. `flatten()` walks the full tree, including
nested objects. `properties()` stays at the current level so a tool can descend through `children()`
manually.

This metadata is descriptive only. It does not change live config state.
