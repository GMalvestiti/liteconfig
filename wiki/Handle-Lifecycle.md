Repeated calls to `create()` for the same config and owner return the same handle. Updates and
subscriptions made through one reference are visible through every other reference.

```java
ConfigHandle<MyModConfig> hud = LiteConfig.handle(MyModConfig.class).identifier("mymod").create();
ConfigHandle<MyModConfig> commands = LiteConfig.handle(MyModConfig.class).identifier("mymod").create();

assert hud == commands; // aliases of the same handle
hud.updateAndSave(config -> config.hudScale = 3);

assert commands.data().hudScale == 3;
```

## Keeping the handle on its config

The config class can own its handle, including through a `static` block:

```java
@Config(name = "mymod")
public final class MyModConfig {

    public static final ConfigHandle<MyModConfig> HOLDER;

    static {
        HOLDER = LiteConfig.handle(MyModConfig.class).identifier("mymod").create();
    }

    public boolean showHints = true;
}
```

Both `MyModConfig.HOLDER` and an external `create()` can be the first access; they return the same
handle for the same scope and directory.

## Closing a handle

Because references share one handle, calling `close()` through any reference closes it for all
callers. Close an individual `ConfigSubscription` when only that event should be removed. Files
are not deleted. After close, guarded operations such as `copy()`, `metadata()`, and updates report
that the handle is closed, and new subscriptions are no-ops.

`data()` stays a lock-free read and keeps returning the last published snapshot, frozen and
read-only. It never returns `null`.

Once accepted operations and their callbacks finish, close unregisters the config and releases
subscriptions, pending and synced snapshots, the cloner, sync registration and the file claim.
Only the final published value stays reachable, and only for as long as you keep the handle.
A copy already in progress can finish using its captured snapshot; it does not make close wait.

To load the config again, call `create()` on the builder. It reads the file into a new handle;
old references stay closed.

```java
handle.close();
MyModConfig last = handle.data();                       // frozen final values
ConfigHandle<MyModConfig> reopened = builder.create();  // fresh handle, loaded from disk
```
