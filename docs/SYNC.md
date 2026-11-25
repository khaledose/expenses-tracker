# Sync Engine Design

## Configuration

- Base URL in `ParserSettings.syncBaseUrl`; blank disables sync.
- Bearer token in `SecretStore.syncToken`; never in Room/DataStore/logs.
- UI hint: `https://api.example.com/v1`; append `/transactions:batch`.
- Accept a full `/v1/transactions:batch` URL as well.
- HTTPS only in release. Debug loopback (`http://127.0.0.1`) is allowed for the
  mock server via `adb reverse`.
- Disable redirects; separate OkHttp client from the LLM providers.

## Batch API

```http
POST {base}/transactions:batch
Authorization: Bearer <token>
Idempotency-Key: <batch UUID>
Content-Type: application/json
```

```json
{
  "transactions": [
    {
      "clientId": "uuid",
      "occurredAt": "2026-11-25T11:02:00+02:00",
      "occurredOn": "2026-11-25",
      "timePrecision": "EXACT",
      "bankCode": "CIB",
      "merchant": "Flash Technolog",
      "amountMinor": 8721,
      "currency": "EGP",
      "direction": "DEBIT",
      "category": "SHOPPING",
      "channel": "CARD",
      "reference": null,
      "parserVersion": "rules-1.0"
    }
  ]
}
```

No raw SMS, card/account suffix, API key, or sync token in a transaction object.

Response:

```json
{
  "accepted": [{"clientId": "uuid", "serverId": "..."}],
  "rejected": [
    {"clientId": "uuid", "code": "VALIDATION_ERROR", "retryable": false}
  ]
}
```

Server upserts by `(user, clientId)`.

## Outbox / worker

- Batch max 50 due `PENDING` rows.
- Single-flight mutex.
- 2xx accepted -> mark SYNCED, store serverId.
- 409 -> treat as already synced.
- Rejected retryable -> PENDING with backoff; non-retryable -> BLOCKED.
- 400/422 whole batch -> split and retry individually once, so one bad item does
  not block the queue.
- 401/403 -> auth failure; do not mark items.
- 429 -> respect Retry-After, retry.
- 408/409/425/5xx/timeouts/IO -> retry with exponential backoff.
- Malformed response -> do not mark rows; retry.
- Missing per-item results -> retry those items.
- Worker returns `Result.retry()` for transient batch failures.
- Periodic worker every 15 minutes with `NetworkType.CONNECTED` as safety net.
- One-time sync enqueued after each transaction and by the connectivity callback.
- WorkManager persists across reboot. Force-stop/OEM battery limits remain a
  best-effort caveat.

## Scheduling

- `SyncScheduler.scheduleNow()` unique one-time work using `APPEND_OR_REPLACE`:
  a transaction inserted while a sync is already running gets a follow-up run
  instead of waiting for the periodic worker.
- `ensurePeriodic()` unique periodic work, 15-minute minimum.
- `ConnectivityMonitor` uses `registerDefaultNetworkCallback` with validated
  internet; triggers immediate sync while the process is alive.
- Application startup calls `ensurePeriodic()` and schedules pending rows.
- No persistent foreground service.

## Tests

- MockWebServer: accepted, rejected retryable/non-retryable, 409, 401, 429,
  500, malformed response.
- Auth header and Idempotency-Key present; no token/raw body in payload.
- Outbox transitions; serverId stored.
- Split batch on whole-batch 400.
- Batch max and backoff.
- Config blank -> no request.
- Offline/online scheduling through WorkManager test helpers where practical.
