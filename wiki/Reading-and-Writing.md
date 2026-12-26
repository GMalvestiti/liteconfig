Use `data()` when you want the current published state, and `copy()` when you need a private deep
copy that you can keep or modify safely.

```java
MyModConfig shared = handle.data();   // shared published state, read only
MyModConfig mine = handle.copy();     // private deep copy
```

`data()` returns the current shared config. It is safe to read from any thread, but do not change
the returned object or anything inside it, otherwise such changes can be lost. Use the update methods to make changes.
After `close()`, `data()` keeps returning the last published snapshot, frozen. Other guarded
operations report that the handle is closed; call `create()` again to load a fresh handle.
See [[Handle Lifecycle|Handle-Lifecycle]] for details.

Use `copy()` when:

- You need a separate copy to edit.
- You want to compare old and new values.
- You want to prepare a candidate locally before applying part of it.

## Updating values

```java
handle.update(config -> config.showHints = false);   // publish in memory only
handle.updateAndSave(config -> config.hudScale = 3); // publish and save
```

The mutator receives a private candidate copy, not the live state. Lite Config validates that copy
before publishing it. If validation fails, the published state is unchanged.

```java
OperationResult result = handle.updateAndSave(config -> config.hudScale = 99);
if (!result.accepted()) {
    result.violations().forEach(v -> LOGGER.warn("{}: {}", v.id(), v.message()));
}
```

A mutator that throws is treated as a programming error and propagates.

`validate(...)`, `update(...)`, `updateAndSave(...)`, and `save()` all return `OperationResult`,
which is either `Accepted` or `Rejected`. A `Rejected` result always carries at least one violation.
`save()` is rejected when the handle cannot write locally (`handle.inactive` for an inactive WORLD
handle, `handle.remote` for a server-controlled config) and when a fallback write policy swallows a
failed write (`handle.write`, with the failure message). The in-memory state is kept either way:

```java
OperationResult result = handle.save();
if (!result.accepted()) {
    showToast("Settings could not be saved: " + result.violations().getFirst().message());
}
```

## Ownership and availability

```java
ConfigType owner = handle.type();
boolean active = handle.isActive();
boolean writable = handle.isWritable();
Optional<Path> file = handle.path();
Optional<MyModConfig> desired = handle.pending();
```

`type()` reports CLIENT, WORLD, or SERVER ownership. 

`isActive()` reports whether settings are
available locally or from a server; it does not mean the handle accepts local changes. `path()`
returns the active local config file, if there is one.

`isWritable()` is a snapshot indicating whether local updates and saves are currently permitted.
Always inspect the actual update result because ownership can change between the check and update.

An unbound WORLD handle is inactive and has no local file. See [[Names and Paths|Names-and-Paths]] for ownership
availability and [[Synchronization]] for server-controlled values.

## Pending restart values

`pending()` returns an isolated copy of the full desired config while restart-only changes are
waiting to take effect. It is empty otherwise. The snapshot includes ordinary fields too; those
values are already active and reflect their latest updates. Use `data()` to read the active config.

```java
handle.pending().ifPresent(desired ->
    LOGGER.info("Renderer requested for next restart: {}", desired.renderer));
```

Changing the returned copy does not change the handle. Local restart-only changes for all three
config types appear in `pending()`. See [[Field Properties|Field-Properties]] for when they take effect and how to save
them; [[Synchronization]] covers remotely received settings.

## Synchronous operations

`load()`, `save()`, `update(...)`, and `updateAndSave(...)` run synchronously on the caller, including
validation, hooks, field listeners, lifecycle events, and persistence. Failures are handled by the
configured policies, and each of these operations returns an `OperationResult`.

If your mutator or event needs game-thread code, schedule explicitly:

```java
client.execute(() -> handle.updateAndSave(config -> config.hudScale = 3));
server.execute(() -> handle.load());
```

Repeated `create()` calls for the same config and owner share one handle. See [[Handle Lifecycle|Handle-Lifecycle]]
for closing handles and subscriptions.
