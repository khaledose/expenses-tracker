# Final Report

Status: **implementation complete and validated** (backend + minimal setup UI).

## Delivered

- CIB/HSBC SMS receiver with exact sender allowlist, OTP/marketing/balance
  filtering, multipart reassembly, duplicate fingerprinting, and raw-first
  encrypted persistence.
- Four deterministic templates plus InstaPay direction handling and date-only
  received-time fallback.
- On-device Qwen3-0.6B INT4 through LiteRT-LM, with checksum-verified download,
  resumable transfer, RAM/ABI gate, CPU inference, and rules fallback.
- OpenAI-compatible remote parser with URL normalization, model discovery,
  structured-output capability fallback, consent, API-key isolation, and HTTP
  error handling.
- SQLCipher-encrypted Room database, Keystore-wrapped secrets, no backups.
- Durable outbox with batch sync, idempotency, per-item blocking/retry,
  400/422 splitting, 409 handling, 401 pause, exponential backoff, 15-minute
  periodic work, connectivity trigger, and append-on-new-transaction scheduling.
- Minimal setup screen: SMS permission, parser mode, model download, remote
  URL/key/model/consent/test, sync URL/token, live aggregate status counts.
- Mock sync and OpenAI servers for local end-to-end testing.

## Final gates

| Gate | Result |
|---|---|
| `scripts/build.ps1` | PASS |
| `scripts/test.ps1` | 323 tests, 0 failures |
| `scripts/connected-test.ps1` | 7 tests, 0 failures (includes real-model inference) |
| `:app:lintDebug` | PASS, 0 errors (warnings only) |
| `:app:assembleRelease` | PASS (unsigned APK) |
| On-device E2E | Rules, remote, local model, sync, offline/reconnect, restart |
| Final debug install/launch | PASS |
| Final SMS smoke | 1 parsed, 1 raw, 1 pending (sync unconfigured) |

## Artifacts

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Release APK (unsigned): `app/build/outputs/apk/release/app-release-unsigned.apk`
- DB schema: `app/schemas/com.expensetracker.data.local.ExpensesDatabase/1.json`
- Four locked fixtures: `app/src/test/resources/fixtures/`
- Full E2E evidence: `docs/E2E_RESULTS.md`

The local model is intentionally not bundled and is not in the repository.
Download it from the setup screen.

## Known limitations

- Only CIB and HSBC templates are currently supported; additional banks/templates
  are configuration/template work.
- Remote parsing and sync depend on user-provided endpoints; no production
  backend or credentials are included.
- Local model download requires keeping the app open.
- Force-stop/OEM battery management can delay SMS/work delivery.
- Local 0.6B extraction is assistive: rules stay authoritative for amount,
  currency, date, direction, and bank.
- Android cannot read RCS or banking-app push notifications as SMS.
- No transaction-list/editing UI yet.
- Play distribution requires the SMS Permissions Declaration, privacy policy,
  prominent disclosure, and review; see `docs/PLAY_STORE.md`.
