# Phase Map

Each phase runs in a fresh subagent session. The orchestrator validates the build, tests, and diff before accepting it. A phase that exceeds its budget must write `docs/handover/<phase>.md` and stop; a fresh agent continues.

## Phase 0 — Scaffold

Deliverable:

- Gradle Kotlin DSL project, single `:app` module.
- Version catalog, wrapper, `local.properties`, scripts, `.gitignore`.
- Hilt application, minimal Compose setup screen, theme.
- Manifest permissions and LiteRT GPU native-library declarations.
- Dependency graph for Room/SQLCipher, WorkManager, DataStore, OkHttp/serialization, LiteRT.
- Smoke tests.

Acceptance: `assembleDebug` and `testDebugUnitTest` pass, APK exists.

## Phase 1 — Domain, database, configuration

Deliverable:

- Domain enums/models.
- Room entities/DAOs/database with SQLCipher + Keystore passphrase.
- Outbox entity/DAO.
- DataStore settings repository and secret store.
- Bank config asset loader with CIB/HSBC, exact senders, templates.
- Four fixture resources.
- Unit tests for models, config, DAO behavior where feasible.

Acceptance: build + tests pass. SQLCipher schema v1 is created. No parser/sync logic yet.

## Phase 2 — Deterministic parsing

Deliverable:

- Arabic/English normalization.
- Template detection and rule parsers for CIB credit, CIB debit, CIB InstaPay, HSBC credit.
- Time fallback, direction, currency, balance exclusion, category map.
- Shared LLM prompt builder, response DTO, validator, merge layer (no network/engine).
- Fixture tests for all four plus synthetic variants.

Acceptance: exact canonical records for four fixtures; all edge tests pass.

## Phase 3 — LLM providers

Deliverable:

- `LlmParser`, `LlmRouter`, provider config snapshot.
- OpenAI-compatible client: models list, chat completions, JSON fallback, timeouts, one retry, MockWebServer tests.
- LiteRT-LM local provider, model download/checksum/status manager, RAM gate, engine lifecycle.
- Key loading from secret store; no key leakage.
- Tests for routing, fallback, request/response, errors.

Acceptance: build + tests pass. Remote flow covered by MockWebServer. Local provider compiles; device/model runtime is validated in Phase 7.

## Phase 4 — SMS ingestion and processing

Deliverable:

- Manifest receiver and exact allowlist.
- Multipart SMS handling, timestamp, fingerprint, raw insert.
- OTP/promo prefilter.
- `ProcessSmsWorker` rule/LLM pipeline and atomic transaction + outbox insert.
- WorkManager Hilt wiring.
- Receiver/worker tests using Robolectric/fakes.

Acceptance: injecting the four fixtures creates correct transactions and pending outbox rows; duplicates do not create duplicates.

## Phase 5 — Sync

Deliverable:

- Sync API client with configurable base URL/token.
- Outbox state machine, batching, idempotency, per-item results.
- One-time + periodic workers, network constraint, connectivity callback.
- Retry/backoff, 401 pause, 409 success, blocked items.
- MockWebServer tests and offline/online tests.

Acceptance: offline rows sync when online; server 500 retries; 400 blocks only that item; no duplicates after retry.

## Phase 6 — Setup/settings UI

Deliverable:

- Compose setup screen: SMS permission, parser mode, local model management, remote URL/key/model/consent/test, sync URL/token/test, status counts, debug reparse/sync.
- API keys masked; no raw SMS display.
- ViewModels and validation.
- Instrumentation tests for the main flows.

Acceptance: app launches to setup; provider switch and configuration persist; permission flow works on emulator.

## Phase 7 — Integration, hardening, validation

Deliverable:

- End-to-end instrumentation: synthetic SMS → transaction → mock sync; offline/online; restart.
- SQLCipher reopen, WorkManager wiring, APK install/launch.
- Fix all findings.
- README, privacy notice, Play policy notes, final test report.
- Final `assembleDebug`, unit tests, connected tests.

Acceptance: all gates pass; final report lists exact commands/results and remaining known limitations.

## Post-Phase 7 — Inbox import, transaction feed, bottom dock

Deliverable:

- Optional `READ_SMS` inbox import (in Settings) that feeds existing CIB/HSBC
  messages through the raw-first ingestion pipeline.
- Compose transactions page showing parsed fields and live outbox sync status,
  with bank and bank-local date-range filters.
- Growing-limit pagination so the whole local history is reachable, 50 rows at a
  time.
- Per-row correction dialog; saving re-queues the outbox row for sync.
- Material 3 bottom navigation between Transactions and Settings.
- No Room schema change; the feed is a read-only join over existing tables.

Acceptance: build and unit tests pass; re-importing is idempotent; the four
locked fixtures keep passing; the app launches to the feed and Settings remains
reachable.

## v6 — Profiles hierarchy and Merchants

Deliverable:

- Settings item renamed Profiles; two-level groups + wallets/cards, global sender
  IDs, one wallet override, Cash multiple wallets.
- Merchants settings surface with alias and default category; automatic merchant
  creation on transaction writes and category precedence on future automatic
  rows.
- Schema v4 with migration/backfill and preserved CIB/HSBC fixtures.

Acceptance: build/unit/connected/smoke pass; manual Profiles + Merchants E2E
passes; see `docs/validation/v6-e2e.md`.

## v7 — Profiles UX, full-screen forms, Dashboard

Deliverable:

- Profiles list shows profiles only; profile detail shows name, type, one sender
  ID, and wallets with per-wallet transaction counts; full-screen profile and
  wallet editors.
- Cash profile seeded with zero wallets; Cash wallets deletable.
- Schema v5: credit billing anchors are full closing/due dates; migration from
  v4 and full-date displays.
- Merchant and category forms are full-screen; confirmations, pickers, and the
  transaction filter sheet stay as they are.
- Dashboard (v5 T17): summary, trend, category breakdown, top categories, and
  budget status with profile/date/currency filters.

Acceptance: build/unit/connected/smoke pass; v7 E2E on `emulator-5554`;
four locked fixtures unchanged; see `docs/validation/v7-e2e.md`.
