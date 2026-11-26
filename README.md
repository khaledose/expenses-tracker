# Expenses Tracker — Android Bank-SMS Ingestion

An Android app that reads allowlisted bank SMS messages, extracts transactions,
stores them in an encrypted local database, and uploads them to a configurable
sync API. Transactions, Dashboard, Budgets, and Settings live under a bottom
navigation dock; the Dashboard answers spend/trend/budget questions, the feed
supports filtering and correction, and Settings contains the setup and profile
surfaces.

## What it does

- Listens for SMS only from `CIB` and `HSBC`.
- Ignores unknown senders, OTPs, balance-only alerts, and obvious marketing.
- Parses the four locked CIB/HSBC templates with deterministic rules.
- Optionally enriches with:
  - **On-device Qwen3-0.6B INT4** through LiteRT-LM, or
  - an **OpenAI-compatible Chat Completions API** configured in the app.
- Stores raw messages and parsed transactions in SQLCipher-encrypted Room.
- Queues parsed transactions in an outbox and uploads them with WorkManager:
  - immediate one-time sync after each transaction,
  - 15-minute periodic safety sync,
  - connectivity-change trigger,
  - exponential backoff and per-item blocked/retry handling.
- Provides a setup/settings screen for permissions, parser choice, model
  download, API credentials/consent, sync credentials, and status counts.
- Shows a date-grouped transactions feed with one actionable outbox status per
  row, a filter sheet for bank/date/invoice window, automatic paging through the
  full local history, and full-screen create/edit forms with Material pickers.
  Older CIB/HSBC inbox messages can be imported from Settings on demand.
- Settings → Profiles is a list → detail → editor flow: one sender ID per
  profile, wallets with an optional sender override, live transaction counts,
  and full-date credit-card billing anchors. Cash starts with no wallets and
  any wallet can be deleted to Unassigned.
- Settings → Merchants manages the merchant mappings created from transactions:
  a display alias and a default category used by future automatic rows.
- Dashboard shows D8 spending for one currency, income separately, a trend
  chart, category breakdown/top categories, and budget status, filtered by
  period, profile, and currency.
- Ships a complete light/dark Material 3 theme; the design contract is
  `DESIGN.md`.

## Requirements

- Android 8.0+ (`minSdk 26`), 64-bit.
- Local inference: nominal 4 GB RAM or more (6 GB preferred).
- For the local model: ~328 MB download plus runtime storage.
- A sync API implementing the contract in `docs/SYNC.md` if upload is desired.
- An OpenAI-compatible endpoint if remote parsing is desired.

## Build

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
```

Toolchain: AGP 8.13.2, Gradle 8.14.3, Kotlin 2.4.21, compile/target SDK 36,
JDK 17. See `AGENTS.md` and `docs/DECISIONS.md`.

Installable debug APK: `app/build/outputs/apk/debug/app-debug.apk`.
An unsigned release APK is built at `app/build/outputs/apk/release/app-release-unsigned.apk`
by `scripts/gradle.ps1 :app:assembleRelease`; add a signing config before distribution.

## First run

1. Grant SMS access on the setup screen. Optionally grant inbox access from the
   Settings screen to import older CIB/HSBC messages.
2. Choose **On-device** or **API**:
   - On-device: download the model and wait for READY.
   - API: enter base URL, API key, model ID, fetch/select a model, review and
     accept the host consent, then test.
3. Optionally configure the sync API base URL and token.
4. Send or receive a CIB/HSBC SMS. The Transactions page and status counts update after processing.

### Local mocks for development

```powershell
python tools/mock_sync_server.py --port 8080 --token dev-token
python tools/mock_openai_server.py --port 11434 --token dev-key
adb reverse tcp:8080 tcp:8080
adb reverse tcp:11434 tcp:11434
```

Then use:

- Remote LLM: `http://127.0.0.1:11434/v1`, key `dev-key`, model `mock-parser`
- Sync: `http://127.0.0.1:8080/v1`, token `dev-token`

Cleartext loopback is a debug-only convenience. Release builds require HTTPS.

## Security/privacy

- SQLCipher AES-256 database; passphrase wrapped by Android Keystore.
- API key and sync token stored only in Keystore-encrypted preferences.
- Database, preferences, DataStore, and model files are excluded from backups.
- Raw SMS is never sent to the sync API.
- Remote LLM mode is opt-in per host and may send message text to that provider.
  Local mode never calls the remote parser.
- No raw message bodies in logs or WorkManager input.
- See `docs/PRIVACY.md` and `docs/PLAY_STORE.md` for policy notes.

## Testing

- Unit tests cover parsing, SQLCipher, secrets, WorkManager seams, remote
  provider HTTP, local model download/checksum, outbox sync, ingestion, and UI
  validation logic.
- Instrumentation covers SQLCipher reopen, Keystore, DataStore, and the full
  on-device flow where available.
- The four locked fixtures are in `app/src/test/resources/fixtures` and
  `docs/SAMPLES.md`.

## Known limitations

- Force-stopping the app prevents SMS broadcast/WorkManager delivery until it is
  opened again. OEM battery managers can delay background work.
- The model download currently requires keeping the app open.
- Local inference is CPU-only and may fall back to rules on low-RAM/OOM devices.
- SMS only: RCS or banking-app push notifications are not read.
- The sync API is user-provided; the contract is documented, not hosted here.
- Dashboard aggregates one currency at a time; there is no exchange-rate
  conversion.
- Inbox import scans at most the newest 2,000 matching messages.
- Bank templates are currently limited to the four locked CIB/HSBC samples.
