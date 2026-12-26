Payloads Lite Config registers for [[Synchronization]]. Mods never send them directly.

| Id | Direction | Purpose |
|---|---|---|
| `liteconfig:config_sync_handshake` | Server → client | Lists synced configs and their hashes |
| `liteconfig:config_sync_request` | Client → server | Asks for the configs whose cached hash does not match |
| `liteconfig:config_sync` | Server → client | Carries config values, in batches |

## Limits

Payloads over these limits are rejected, and the client disconnects instead of using partial values.

| Limit | Value |
|---|---|
| Entries per payload | 64 |
| Configs in the handshake | 8,192 |
| Config id length | 512 bytes (UTF-8) |
| Encoded config size | 995,904 bytes |
| Collection entries per value | 16,384 |
| Hash | SHA-256, 32 bytes |

A config that does not fit is not sent; see the `sync.*` ids in [[Violation IDs|Violation-IDs]].
