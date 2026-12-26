Implement `ConfigExtension` when the config class itself needs to participate in load, save, or
validation.

```java
@Config(name = "mymod")
public final class MyModConfig implements ConfigExtension {

    public int hudScale = 2;
    public String worldPreset = "default";

    @Override
    public void afterLoad() {
        hudScale = Math.max(1, Math.min(8, hudScale));
    }

    @Override
    public void beforeSave() {
        // optional normalization before writing
    }

    @Override
    public void validate(List<Violation> violations) {
        if (hudScale < 1 || hudScale > 8) {
            violations.add(Violation.of("hud-scale.range", "hudScale must be between 1 and 8, was " + hudScale));
        }
    }
}
```

## Hook order

- `afterLoad()` runs after deserialization and before validation.
- `validate(...)` runs during handle creation, after each load, and before each update is published,
  but only after all declared constraints pass.
- `beforeSave()` runs on a private copy immediately before the file is written.

`@AllowedValues` normalization runs after `afterLoad()` and before declared constraints and
`validate(...)`. Updates normalize before restart comparisons as well. A `beforeSave()` copy is
normalized after that hook, before the file is written; saving never changes the current config.

These are model lifecycle hooks, not operation events; their names remain `afterLoad`, `beforeSave`,
and `validate`. They run synchronously on the initiating thread. They can run before Minecraft,
worlds, connections, or executors exist, so normalization and validation must remain
game-state-independent.

## When to use hooks

Use hooks for rules that depend on more than one field or need model-specific normalization.

Examples:

- Clamp or normalize older on-disk values in `afterLoad()`.
- Check that `minimum <= maximum` in `validate(...)`.
- Sort a list before saving in `beforeSave()`.

For simple bounds and fixed sets, prefer annotations such as `@Range`, `@Pattern`, `@Length`, and
`@AllowedValues`; see [[Constraints and Metadata|Constraints-and-Metadata]] for their behavior and metadata.

## Validation failures

With `updateFailurePolicy = FALLBACK`, rejected updates come back on `OperationResult`:

```java
OperationResult result = handle.updateAndSave(config -> config.hudScale = 99);
if (!result.accepted()) {
    result.violations().forEach(v -> LOGGER.warn("{}: {}", v.id(), v.message()));
}
```

With `STRICT`, the same violations are available from `LiteConfigException.violations()`.
[[Violation IDs|Violation-IDs]] lists the ids Lite Config reports.

Load-time validation failures follow `@Config.readFailurePolicy`; see [[Failure Policies|Failure-Policies]].
These hooks belong to the config model itself. To react after a handle finishes loading, updating,
or saving, use [[Lifecycle Events|Lifecycle-Events]] instead.
