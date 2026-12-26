Every `LiteConfigException` carries a `ConfigError` from `ex.error()`. Branch on the code, not on
the message text:

```java
try {
    handle.load();
} catch (LiteConfigException ex) {
    switch (ex.error()) {
        case MALFORMED_CONFIG_DATA -> LOGGER.warn("Config file is damaged: {}", ex.getMessage());
        case VALIDATION_FAILED -> ex.violations().forEach(v -> LOGGER.warn("{}: {}", v.id(), v.message()));
        default -> throw ex;
    }
}
```

New codes may be added in any minor release, so always keep a `default` branch.

**Defect** codes mark bugs in a mod or in Lite Config itself. They are always logged and always
thrown, whatever the [[failure policy|Failure-Policies]]. `ConfigError.defect()` returns the flag
at runtime.

Declaration errors always propagate too. Failures of `load`, `save`, and `update` under a
`FALLBACK` policy are logged and returned as a rejected `OperationResult` instead of thrown; see
[[Violation IDs|Violation-IDs]] for what that result contains.

## Declaration

Reported while a config class is inspected, usually from `create()`.

| Code | Defect | Meaning |
|---|:---:|---|
| `MISSING_CONFIG_MARKER` | | The root class has no `@Config` |
| `MISSING_DEFAULT_CONSTRUCTOR` | | The config class has no no-arg constructor |
| `CONFIG_REFERENCE_FORBIDDEN` | | A field references another `@Config` type |
| `INVALID_CONFIG_NAME` | | `@Config.name` cannot be used as a file name |
| `INVALID_CONFIG_PATH` | | `@Config.path` or `baseDir` is absolute, escapes its root, or is not a valid path |
| `CONFLICTING_CONFIG_PATH` | | Two configs resolve to the same file |
| `INVALID_CONFIG_SYNC` | ✓ | `@Config(sync = INHERIT)`; a root must be `ENABLED` or `DISABLED` |
| `INVALID_PROPERTY_NAME` | ✓ | A persisted name contains `.` |
| `DUPLICATE_PROPERTY_NAME` | ✓ | Two fields resolve to the same persisted name |
| `FINAL_CONFIG_FIELD` | ✓ | A persisted field is `final` |
| `INVALID_CONSTRAINT` | ✓ | A constraint no value could satisfy, such as `min > max` or an empty `@AllowedValues` |
| `INVALID_PROPERTY_LISTENER` | ✓ | An `@Property(listener = ...)` method is missing or has the wrong signature |
| `RESERVED_VERSION_KEY` | ✓ | A versioned config has a field named like the reserved version key |
| `INVALID_MIGRATION` | ✓ | A `@Migration` method cannot be run as declared |
| `UNSUPPORTED_SYNC_TYPE` | ✓ | A synced field's type has no network codec |
| `CONFLICTING_SYNC_ROOT` | ✓ | One synced config type is registered from more than one root |

## Handle and builder

| Code | Defect | Meaning |
|---|:---:|---|
| `BUILD_REQUIRED_ARGUMENT` | | A required builder argument is `null` or blank |
| `INITIALIZATION_FAILED` | | The handle could not be created |
| `REENTRANT_CONFIG_REGISTRATION` | ✓ | A config was created while waiting on another config that is still initializing |
| `HANDLE_CLOSED` | | The handle was closed |
| `HANDLE_OPERATION_UNSUPPORTED` | | The operation is refused, for example saving a server-controlled or inactive config |
| `NESTED_CONFIG_OPERATION` | ✓ | A listener or event changed the config whose operation is still running |
| `REFLECTION_ACCESS` | | A config field cannot be read or written |
| `INVALID_STATE_COPY` | ✓ | A custom `StateCloner` returned shared or invalid state; see [[Custom Cloning|Custom-Cloning]] |

## Files and migrations

| Code | Defect | Meaning |
|---|:---:|---|
| `IO_LOAD_FAILURE` | | The file could not be read |
| `MALFORMED_CONFIG_DATA` | | The file could not be parsed |
| `IO_SAVE_FAILURE` | | The file could not be written |
| `CONFIG_VERSION_TOO_NEW` | | The file was written by a newer version of the mod |
| `MISSING_CONFIG_MIGRATION` | ✓ | No migration bridges two consecutive versions |
| `MIGRATION_FAILED` | ✓ | A migration threw an exception |

## Validation and hooks

| Code | Defect | Meaning |
|---|:---:|---|
| `VALIDATION_FAILED` | | The state breaks one or more rules; see `ex.violations()` |
| `RESTART_FIELD_CHANGED` | | An update changed a restart-only field |
| `VALIDATOR_PRODUCED_BLANK_ID` | ✓ | `validate(...)` added a violation with a blank id |
| `VALIDATOR_PRODUCED_NULL_VIOLATION` | ✓ | `validate(...)` added `null` |
| `VALIDATOR_FAILED` | ✓ | `validate(...)` threw instead of adding violations |
| `EXTENSION_HOOK_FAILED` | ✓ | `afterLoad()` or `beforeSave()` threw |
| `CHANGE_LISTENER_FAILED` | | A property listener threw after the change was published |

## Synchronization

| Code | Defect | Meaning |
|---|:---:|---|
| `SYNC_MANIFEST_FULL` | | Too many synced configs to advertise to clients |
| `SYNC_APPLY_FAILED` | | A payload from the server could not be applied to its config |

## Other

| Code | Defect | Meaning |
|---|:---:|---|
| `UNEXPECTED_FAILURE` | ✓ | An unexpected exception escaped Lite Config; please report it |
