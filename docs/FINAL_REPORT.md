# Final Report

Status: **implementation complete and validated** (backend + minimal setup UI).

## Delivered

- CIB/HSBC SMS receiver with exact sender allowlist, OTP/marketing/balance
  filtering, multipart reassembly, duplicate fingerprinting, and raw-first
  encrypted persistence.
- Four deterministic templates plus InstaPay direction handling and date-only
  received-time fallback.
- On-device Gemma 4 E4B through LiteRT-LM, with checksum-verified download,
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
- Bottom navigation with a filtered, paginated transactions feed (parsed fields
  plus live outbox status), per-row corrections, and an optional `READ_SMS` inbox
  import in Settings.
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
- Local model download requires keeping the app open and a ~3.66 GB transfer.
- Force-stop/OEM battery management can delay SMS/work delivery.
- Local Gemma 4 E4B extraction is assistive: rules stay authoritative for amount,
  currency, date, direction, and bank.
- Android cannot read RCS or banking-app push notifications as SMS.
- The transactions feed supports bank/date filters, pagination, and per-row
  corrections; manual entry is not implemented. Inbox import is capped at the
  newest 2,000 matching messages.
- Play distribution requires the SMS Permissions Declaration, privacy policy,
  prominent disclosure, and review; see `docs/PLAY_STORE.md`.

## UX overhaul (post-phase 7)

The feed, filters, editor, settings surface, and app shell were rebuilt against
`DESIGN.md` (Impeccable's Android guidance on a Material 3 structure).

Delivered:

- Complete light/dark Material 3 palette, type scale with tabular amounts, shape
  scale, authored 24 dp icon family, and shared `AmountText` / `SectionHeader` /
  `EmptyState` / `AppTopAppBar` primitives.
- Transactions: pinned top app bar, count summary, removable active-filter chips,
  date-grouped 72 dp flat rows, one actionable status per row, automatic
  pagination, explicit empty/loading states.
- Filter bottom sheet at the partial (about half-screen) anchor with bank,
  period, and custom-range controls; chips apply immediately.
- Full-screen correction editor with segmented controls, Material date/time
  pickers, inline validation, and a sticky save bar.
- Settings: pinned app bar, flat sections with dividers, concise copy, compact
  status counts; themed bottom dock.
- Feed display strings are precomputed off the main thread once per Room
  emission; rows no longer create cards, formatters, or per-row buttons.

Emulator evidence (debug build, `emulator-5554`, SwiftShader software GL):

| Metric | Before | After |
| --- | --- | --- |
| Row height | ~190 dp | 72 dp |
| Rows per screen | ~2.5 | ~9 |
| Median frame | 25 ms | 20–21 ms (13–14 ms warm) |
| 90th percentile | 36 ms | 32 ms |
| 99th percentile | 73 ms | 48–65 ms |
| Janky frames | 9.7 % | 5.4–6.4 % |

Flows exercised on the emulator: clean seed of 60 CIB messages, light/dark feed,
filter sheet, bank filter, custom date range, empty filtered state, full-screen
editor, date/time pickers, validation error, successful correction and re-queue,
settings in both themes, and font scale 1.3. No app crash or fatal exception was
logged. The emulator's software renderer makes absolute frame times pessimistic;
the median is now at or near the 60 Hz budget and the feed is more than three
times denser.

Final gates after the UX work:

| Gate | Result |
| --- | --- |
| `scripts/build.ps1` | PASS |
| `scripts/test.ps1` | PASS, 0 failures |
| `:app:lintDebug` | PASS, 0 errors (24 warnings) |
| Debug install/launch on `emulator-5554` | PASS |
| Light/dark, font scale 1.3, empty state, editor | PASS |
