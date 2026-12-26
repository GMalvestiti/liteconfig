Everything Lite Config reads or writes, besides the config files described in
[[Names and Paths|Names-and-Paths]]. `<config>` below is a config file's full path, and
`<configDir>` is the game's config directory.

| Path | Purpose | Safe to delete |
|---|---|---|
| `<config>` | The config file | Yes; defaults are written back on next start |
| `<config>.corrupt-<yyyyMMdd-HHmmss>-<n>` | Backup of a file that failed to load under `FALLBACK`. Only the newest 3 are kept | Yes |
| `<config>.tmp-*`, `<file>.<uuid>.tmp` | Partial write in progress. Stale ones older than a minute are cleaned up | Yes, while the game is closed |
| `<world>\liteconfig\server-id` | Random id for this world, used to tell servers apart in client caches | Yes; cached restart values for the world are discarded |
| `<configDir>\liteconfig\cache\<hash>.cache` | Client cache of synced restart-only values for one server; unused entries are pruned after 30 days | Yes; the server resends them on next join |
| `<configDir>\liteconfig\servers\world\<path>` | Pending restart-only values for a WORLD config before a world is open | Yes; the pending values are lost |
| `<configDir>\liteconfig\servers\*.file.pending`, `transactions\*.pending`, `transactions\*.commit` | Journals and commit markers for writes that must land together. | No, unless the game is closed. Recovery runs at startup; pending config writes are retried on the next read |

Timestamps in backup names are UTC.

To restore a backup, close the game, rename it back to the config file name, fix the content, and
start the game again.
