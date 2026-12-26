Lifecycle events run after handle operations. `onUpdate`, `onLoad`, and `onSave` each receive the
current config.

Register them on the builder:

```java
ConfigHandle<MyModConfig> handle = LiteConfig.handle(MyModConfig.class)
    .identifier("mymod")
    .onUpdate(config -> LOGGER.info("HUD scale is now {}", config.hudScale))
    .onLoad(config -> LOGGER.info("config loaded from disk"))
    .onSave(config -> LOGGER.debug("config saved"))
    .create();
```

Or add them later on the handle:

```java
ConfigSubscription subscription =
    handle.onUpdate(config -> myAddon.onConfigChanged(config));

subscription.close();
```

Events belong to the config handle. Handles created for the same config and owner share their
events; closing that handle removes them all. Closing one subscription removes only that event.

Events run in registration order before the operation returns, on the thread that started it. They
may run before the game starts.

## When each event runs

| Event | Runs after |
|---|---|
| `onUpdate` | an accepted `update`, `updateAndSave`, or changed sync transition |
| `onLoad` | a successful explicit `load` or local WORLD activation, including creation in an already active world |
| `onSave` | a successful `save` or `updateAndSave` |

Events do not run when:

- Rejected updates.
- Unchanged synced values.
- A load that fell back to defaults.
- `create()` loads the file.

Opening a WORLD config does notify `onLoad`.

## Event contract

The consumer receives the published state, which is the same object returned by `data()`. Treat
the root and all nested values as read-only. `copy()` returns a private deep copy of active state.

If mod code needs game-thread access, explicitly schedule through the native client or server:

```java
handle.onUpdate(config -> {
    int scale = config.hudScale;
    client.execute(() -> hudRenderer.setScale(scale));
});
```

Here the event itself is synchronous; only the mod's renderer work is scheduled. Alternatively,
schedule the handle operation itself with `client.execute(...)` or `server.execute(...)`.
Lite Config adds no futures, workers, or pools.

If an event consumer throws, Lite Config logs `ConfigError.CHANGE_LISTENER_FAILED`. The operation
still succeeds and later consumers still run.

`@Property(listener = "methodName")` is a separate, field-level change listener with old/new/from-sync
arguments; see [[Field Properties|Field-Properties]]. Use `ConfigExtension.afterLoad`, `beforeSave`, and `validate` for
model normalization and validation. Those remain lifecycle hooks, not events; see
[[Validation and Lifecycle Hooks|Validation-and-Lifecycle-Hooks]].
