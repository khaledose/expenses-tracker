# Sync Engine Design

## Configuration

- Base URL in `ParserSettings.syncBaseUrl`; blank disables sync.
- Bearer token in `SecretStore.syncToken`; never in Room/DataStore/logs.
- UI hint: `https://api.example.com/v1`; the three batch paths are derived from
  the same base.
- Accept a full `/v1/transactions:batch`, `/v1/profiles:batch`, or
  `/v1/categories:batch` URL and reduce it to the base.
- HTTPS only in release. Debug loopback (`http://127.0.0.1`) is allowed for the
  mock server via `adb reverse`.
- Disable redirects; separate OkHttp client from the LLM providers.

## Outbox v3 (schema version 3)

One durable row per entity, unique on `(entityType, entityId)`:

| Column | Meaning |
| --- | --- |
| `entityType` | `CATEGORY`, `PROFILE`, or `TRANSACTION` |
| `entityId` | stable client id (UUID for transactions, row id for parents) |
| `state` | `PENDING` / `SYNCED` / `BLOCKED` |
| `attemptCount` | per-row retry count |
| `lastError` | sanitized code only |
| `nextAttemptAt` | backoff deadline |
| `createdAt` | enqueue time, used for stable ordering |

`MIGRATION_2_3` copies every v2 row as `TRANSACTION` + its old `transactionId`,
drops the transaction-only foreign key/unique index, and creates the composite
unique index. It also replaces legacy backfilled profile ids
(`profile-auto-…-4017`) with opaque UUIDs so a card suffix cannot ride along in
`profileClientId`; the transaction's `profileId` is repointed in the same
migration. There is no destructive fallback; a mismatch fails the open.

There is intentionally no foreign key: one table cannot reference three entity
tables, and profiles/categories are soft-deleted rather than removed. The engine
defends against a missing entity by blocking that row.

On each run the engine inserts PENDING rows (insert-or-ignore) for live
categories and profiles that have no row yet. This bootstraps seeded rows and
rows created before v3 without re-queuing already-synced entities.

v6 keeps the wire contract unchanged: `profiles` are the wallet/card level, not
the new top-level profile groups. Global sender IDs, wallet sender overrides,
merchant rows, merchant aliases, and default categories stay local. Transactions
continue to send the raw `merchant` string, so an alias edit does not rewrite
already-synced rows or require a server change.

## Batch API

The chosen contract is **three additive endpoints**, not one combined envelope:
each endpoint has a homogeneous item type and the same response schema, so the
server can validate and upsert each collection independently.

```http
POST {base}/categories:batch
POST {base}/profiles:batch
POST {base}/transactions:batch
Authorization: Bearer <token>
Idempotency-Key: <batch UUID>
Content-Type: application/json
```

Response for every endpoint:

```json
{
  "accepted": [{"clientId": "id", "serverId": "..."}],
  "rejected": [
    {"clientId": "id", "code": "VALIDATION_ERROR", "retryable": false}
  ]
}
```

Server upserts by `(user, clientId)`. `409` means the whole batch was already
accepted. `serverId` is stored locally only for transactions.

### Transaction item

```json
{
  "clientId": "uuid",
  "occurredAt": "2026-11-25T11:02:00+02:00",
  "occurredOn": "2026-11-25",
  "timePrecision": "EXACT",
  "bankCode": "CIB",
  "profileClientId": "profile-uuid-or-null",
  "categoryClientId": "category-id-or-null",
  "merchant": "Flash Technolog",
  "amountMinor": 8721,
  "currency": "EGP",
  "direction": "DEBIT",
  "category": "SHOPPING",
  "channel": "CARD",
  "origin": "SMS",
  "notes": null,
  "reference": null,
  "parserVersion": "rules-1.0"
}
```

- `bankCode` is null for manual/Cash rows; `profileClientId` is null for
  Unassigned rows; `categoryClientId` is null only when the row predates the
  category table.
- `notes` are user-authored. They are never extracted from a raw SMS body.
- Never sent: raw SMS body, card/account last4, instrument/account suffix,
  bank sender id, API key, sync token, parse confidence, raw SMS id.

### Profile item

```json
{
  "clientId": "profile-uuid",
  "type": "CREDIT",
  "name": "CIB",
  "bankCode": "CIB",
  "deleted": false
}
```

`name` is a display name only. Auto-created names embed the local card suffix
(`"CIB 4017"`); the client removes the suffix before sending. New backfilled
profile ids are a SHA-256-derived opaque value, never the card suffix, and
`MIGRATION_2_3` rewrites legacy ids. `last4` and SMS sender ids are never sent.
`deleted: true` is the soft-delete tombstone.

### Category item

```json
{
  "clientId": "category-id",
  "name": "Shopping",
  "icon": "shopping",
  "color": "#7A5C00",
  "deleted": false
}
```

`deleted: true` is the soft-delete tombstone.

## Ordering and blocked parents

Every run drains in this order, repeated until the per-run batch cap:

1. bootstrap missing parent rows;
2. `CATEGORY`;
3. `PROFILE`;
4. `TRANSACTION`.

A transaction whose `profileClientId` or `categoryClientId` has an outbox row
still `PENDING` (including one waiting on backoff) is **not sent**; the row
stays PENDING with no attempt recorded and the parent gets its chance first.
A missing parent row means it was already synced, so the transaction may send.

If the parent row is permanently `BLOCKED`, the dependent transaction is moved
to `BLOCKED` with `PARENT_BLOCKED` instead of sending a dangling reference or
retrying forever. This keeps the rest of the queue moving. A later parent edit
re-queues the parent and every affected transaction through
`SyncOutboxWriter`, so the pair can recover together.

Waiting rows at the head of the queue are skipped; the transaction scan looks
ahead (`50 * 4`) so a newer sendable row is not starved. If only waiting rows
remain, the run reports `Completed` (they are dormant until the next enqueue,
periodic run, or connectivity change).

## Outbox / worker semantics

- Batch max 50 due `PENDING` rows per entity type.
- Single-flight mutex.
- 2xx accepted -> mark SYNCED; transactions also store `serverId`.
- 409 -> treat as already synced.
- Rejected retryable -> PENDING with backoff; non-retryable -> BLOCKED.
- 400/422 whole batch -> split and retry individually once.
- 401/403 -> auth failure; do not mark items.
- 429 -> respect `Retry-After`, retry.
- 408/409/425/5xx/timeouts/IO -> retry with exponential backoff.
- Malformed response -> do not mark rows; retry.
- Missing per-item results -> retry those items.
- `lastError` is always a short sanitized identifier.
- Worker returns `Result.retry()` for transient batch failures.
- Periodic worker every 15 minutes with `NetworkType.CONNECTED` as safety net.
- One-time sync enqueued after each transaction and by the connectivity callback.
- WorkManager persists across reboot. Force-stop/OEM battery limits remain a
  best-effort caveat.

## Writer seam

`SyncOutboxWriter` is the mutation seam for T09/T10:

- `enqueueCategory` / `enqueueProfile` / `enqueueTransaction` insert-or-requeue;
- `enqueueCategories` / `enqueueProfiles` / `requeueTransactions` do it in bulk;
- `requeueTransactionsForProfile` / `requeueTransactionsForCategory` re-queue
  every transaction currently assigned to a parent.

`ProfileRepository.update`, `merge`, `deleteToUnassigned`, `setNeedsSetup`, and
`findOrCreate` call the writer so edits, merge/reassign, and delete tombstones
are never stranded locally. `CategoryRepository.insert/update` do the same;
T10's delete-reassign flow calls `enqueueCategory` + `requeueTransactions`.

## Scheduling

- `SyncScheduler.scheduleNow()` unique one-time work using `APPEND_OR_REPLACE`.
- `ensurePeriodic()` unique periodic work, 15-minute minimum.
- `ConnectivityMonitor` uses `registerDefaultNetworkCallback` with validated
  internet; triggers immediate sync while the process is alive.
- Application startup calls `ensurePeriodic()` and schedules pending rows.
- No persistent foreground service.

## Mock server

`tools/mock_sync_server.py` accepts all three batch endpoints, returns
per-item accepted/rejected results (transactions with `amountMinor <= 0` are
rejected as non-retryable), and exposes `GET /state`:

```json
{
  "order": ["categories", "profiles", "transactions"],
  "transactions": [],
  "profiles": [],
  "categories": [],
  "accepted": {"categories": [], "profiles": [], "transactions": []},
  "rejected": {"categories": [], "profiles": [], "transactions": []}
}
```

`order` records the endpoint call order so validation can prove categories sync
before profiles before transactions. The server does not persist data and never
prints request bodies.

## Tests

- MockWebServer: accepted, rejected retryable/non-retryable, 409, 401/403, 429,
  500, malformed response, timeout, IO failure.
- Auth header and Idempotency-Key present; payload field sets asserted; no
  token/raw SMS/last4/sender ids in any payload.
- Profile/category payloads and tombstones.
- Outbox transitions; transaction serverId stored; parent serverId not stored.
- Split batch on whole-batch 400/422.
- Batch max, backoff, per-entity pending queries, unique `(type, id)`.
- Ordering categories -> profiles -> transactions; waiting parent; blocked
  parent policy; missing entity blocking.
- Writer idempotency and merge/delete requeue.
- File-backed database reopen/retry with the same client id and no duplicate.
- Real SQLCipher v2 -> v3 migration with an existing PENDING outbox row.
- Real `tools/mock_sync_server.py` round trip including `/state` ordering.
