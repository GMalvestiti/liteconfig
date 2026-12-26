The format is declared on `@Config`. It changes the file extension and serialization format, not
the Java model:

```java
@Config(name = "settings")
public final class JsonSettings {
    public int hudScale = 3;
}
```

Set `format = ConfigFormat.TOML` to write the same model to `config/settings.toml`. These paths use
the default config directory. Set `path` or `baseDir` on `@Config` to choose another location; the
builder's `identifier(...)` labels log and error messages but does not affect paths. WORLD configs
use the current world's `liteconfig` root instead. See [[Names and Paths|Names-and-Paths]].

The Java model, annotations, and handle API stay the same. Only the file representation changes.

## JSON5

JSON5 is the default.

```json5
// Settings for MyMod.
{
  // Scale of the HUD overlay.
  "hudScale": 3,
  "showHints": true,
}
```

JSON5 stays close to JSON while allowing comments, trailing commas, and unquoted keys where
permitted by the format.

When LiteConfig saves the file, it regenerates comments declared by `@Config` and `@Property`.
It does not preserve extra comments added by hand.

## TOML

```toml
# Settings for MyMod.

# Scale of the HUD overlay.
hudScale = 3
showHints = true
```

TOML is useful when users already expect a TOML-style config file.

## Null handling

TOML has no `null` literal. Saving a config that contains a `null` field or array element fails
with a save error instead of silently dropping the value, so the existing file is left unchanged.

JSON5 can persist `null` directly.

If `null` is a meaningful value in your config model, use JSON5.

## Built-in Java values

Primitives, wrappers, enums, typed arrays (including primitive and multidimensional arrays), lists,
sets, and maps can be persisted and deep-copied. `UUID`, `BigInteger`, `BigDecimal`, `Duration`,
`Instant`, `LocalDate`, `LocalTime`, and `LocalDateTime` use lossless, locale-independent strings
in both formats. Big integer and decimal fields also accept numeric input for compatibility, but
saves use strings to avoid TOML and JSON number-precision limits. TOML integers must fit in a
64-bit `long`; larger values fail to save rather than being truncated.

Nested user-defined objects remain ordinary sections. Arbitrary Java-library objects and
`Optional` are not automatically serialized through their internal fields; register a codec for
custom value types.

## Changing formats later

Changing `format` changes the file extension. LiteConfig does not automatically migrate data from
the old file:

1. The previous file is no longer read.
2. A new file is created in the new format when the owner is active and local.
3. Defaults are written unless the data is migrated separately.

Choose the format early when possible.
