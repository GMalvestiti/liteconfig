Synchronization sends selected SERVER or WORLD config values from server to client. It is opt-in
and independent of ownership. CLIENT configs are local preferences and never synchronize.

Ownership is not the side that reads a value. A setting used by rendering or other client code can
still be server-owned: declare it as SERVER (or WORLD for per-world rules) in common code and mark
it for sync. The same handle then exposes the server's value on clients. Reserve CLIENT for
preferences that servers must not override.

```java
@Config(name = "rules", sync = SyncMode.ENABLED)
public final class RulesConfig {
    public int maxTeamSize = 4;
    public boolean friendlyFire = false;
}
```

With `sync = SyncMode.ENABLED` on the config, every persisted value is synchronized unless explicitly excluded.
The ownership type still defaults to SERVER; use `type = ConfigType.WORLD` for per-world rules.

## Choosing what to sync

Use config-level sync when every persisted value needs a server override. For mixed configs, sync only the
fields clients need:

```java
@Config(name = "rules")
public final class RulesConfig {
    @Property(sync = SyncMode.ENABLED)
    public int maxTeamSize = 4;

    public String localLogPath = "logs/audit";
}
```

Nested objects follow the same rule: enable sync on a config or object to include its fields,
or enable it on one field to sync only that value.

`@Property.sync` takes a `SyncMode`: `INHERIT` (the default), `ENABLED`, or `DISABLED`.
Config-level `@Config.sync` defaults to `DISABLED` and accepts `ENABLED` or `DISABLED`. A disabled
config can still sync individual fields. Fields inherit their parent setting unless you choose
`ENABLED` or `DISABLED`; comments and listeners do not affect sync.

Use `@Property(sync = SyncMode.DISABLED)` to opt out of inherited synchronization:

```java
@Config(name = "rules", sync = SyncMode.ENABLED)
public final class RulesConfig {
    public int maxTeamSize = 4;

    @Property(sync = SyncMode.DISABLED)
    public String localLogPath = "logs/audit";
}
```

Disabling sync on an object excludes all its nested fields, even if one of them says `ENABLED`.
Excluded values still save and validate normally; each client keeps its own value. Use
`SyncMode.INHERIT` to follow the parent setting.

You can inspect synced properties through `handle.metadata().synced()`.

## Join flow and updates

Sync is one-way: the server chooses the values clients use for enabled settings.

At world startup, LiteConfig creates or reads `liteconfig/server-id` in the world directory. This
identity keeps sync caches associated with the same world, even if its address changes. The file
is prepared even when no configs currently use sync, so later registrations do not require disk
I/O when a player joins. Integrated servers get one id per world, so the cache stays in the world-based
location. Cached entries unused for 30 days are pruned.

When a client joins, it receives the selected settings for each enabled config. LiteConfig checks
them before applying them. While connected, server-controlled settings cannot be changed locally.

Other values keep their local settings. Synced SERVER values are written to the client's config file
by default; see [[Disconnect and restart persistence|Synchronization#disconnect-and-restart-persistence]]
for how to change this behavior.

Listeners and handle events run after synced values are applied.

When the server changes an enabled setting, it sends the updated synced settings for that config.
Fields you excluded from sync remain local to each client.

## Restart-only synced values

For SERVER, if a synced field marked `restart = true` changes, its previous value stays active
until the game restarts. Other synced changes take effect immediately.

WORLD uses the settings sent when the player joins. Later restart-only changes wait until the player
joins that world again. A local world loads its own saved settings whenever it opens. No WORLD
settings are shared between worlds.

When synced restart settings are waiting to take effect, `handle.pending()` exposes the requested
values. See [[Reading and Writing|Reading-and-Writing]] for how the pending snapshot relates to `data()` and `copy()`.

`@Config.restartSyncPolicy` only chooses what happens during join sync:

| Policy | Behavior |
|---|---|
| `RestartSyncPolicy.DEFER` (default) | Allow joining with the current restart values; expose the requested values through `pending()` |
| `RestartSyncPolicy.DISCONNECT` | Save differing SERVER restart-only values, then disconnect with a message to restart the game and apply them |

```java
@Config(name = "rules", sync = SyncMode.ENABLED, restartSyncPolicy = RestartSyncPolicy.DISCONNECT)
public final class Rules {
    @Property(restart = true)
    public boolean customMovement = true;
}
```

Join policy also applies when settings come from a local sync cache. Local edits and explicit loads,
plus live updates or manifest refreshes, leave restart-only differences pending without disconnecting
 players. An actual sync failure can still disconnect with `SYNC_FAILED`.

Only active server values are synchronized; pending restart-only edits are not broadcast.

## Disconnect and restart persistence

Disconnect restores the local settings that were active in memory before connecting. It does not
undo changes already written to the config file.

For SERVER configs, `overrideOnSync` defaults to `true`: synced values overwrite the corresponding
values in the client's normal config file and remain there after disconnect. Joining another server
can overwrite those values again. Fields excluded from sync are not overwritten.

Set `@Config(overrideOnSync = false)` to keep ordinary synced values in memory only while connected.
Synced SERVER restart-only values are still saved to the file for the next game startup. They remain
pending after disconnect and do not become active until the game restarts.

WORLD configs do not use `overrideOnSync` or save remote restart selections to a shared startup file.
A local world loads its own file; a remote world sends its settings when you join. Pending remote WORLD
selections are cleared on disconnect. Received settings are validated before use.

### Integrated servers and LAN

An integrated host uses its own settings locally. Other players joining over LAN receive the same
settings and restart behavior as players joining a dedicated server.

## Custom synced types

Primitive values, strings, enums, typed arrays, and common collections can be synced directly.
Common date/time and numeric classes such as `UUID`, `BigDecimal`, and `Duration` are supported too.

Use Minecraft codecs when you already have them:

```java
public record IntRange(int minimum, int maximum) {

    public static final Codec<IntRange> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.INT.fieldOf("minimum").forGetter(IntRange::minimum),
        Codec.INT.fieldOf("maximum").forGetter(IntRange::maximum)
    ).apply(instance, IntRange::new));

    public static final StreamCodec<ByteBuf, IntRange> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, IntRange::minimum,
        ByteBufCodecs.VAR_INT, IntRange::maximum,
        IntRange::new
    );
}

LiteConfig.codecs()
    .registerCodec(IntRange.class, IntRange.CODEC)
    .registerStreamCodec(IntRange.class, IntRange.STREAM_CODEC);
```

Register a `Codec<T>` to save a custom type to a file and a `StreamCodec<ByteBuf, T>` to sync it.

## Compatibility

The client and server must use compatible config definitions. Incompatible settings are rejected instead of applied.

Clients that do not support the optional payload are simply not sent it and can still connect.
