# Requirements v5 — Review, Task Breakdown, and Execution Plan

Status: **approved for execution**, with the 2026-11-26 scope change below.

Scope change: **CSV import/export is removed from v5 for now.** The existing
SMS inbox import stays, because it is already shipped and is part of the SMS
Access settings surface. "Data Management" keeps only "delete all data" until
CSV is reintroduced.

Design system: every UI task must follow **Impeccable** and the existing
`DESIGN.md` visual system. The plan's UI gates now include an
Impeccable review pass; see §7.5.

Source: `Expense Tracker Requirements (v5)` supplied 2026-11-26.

Baseline inspected: `master` at `8200a70` plus the uncommitted post-Phase-7
work (transactions feed, editor, inbox import, settings refresh). Baseline gates
on `emulator-5554`:

| Gate | Result |
| --- | --- |
| `scripts/build.ps1` | PASS |
| `scripts/test.ps1` | PASS (up-to-date) |
| `scripts/connected-test.ps1` | PASS (8 tests, 1 skipped: local model not downloaded) |

Baseline evidence: `docs/validation/baseline.md`.

---

## 1. Verdict

The requirements are coherent as a product, but they are **not incremental UI
work**. Four items replace assumptions that are currently treated as
non-negotiable:

1. **Categories stop being a fixed enum.** Add/remove categories, icon/color,
   budgets per category, and user-created categories require a `categories` table
   and a stable transaction foreign key. This is the largest schema change.
2. **The CIB/HSBC sender allowlist becomes dynamic.** Unknown senders can
   auto-create banks, and unknown last-4s auto-create cards. Today unknown
   senders are rejected before any parsing. This changes ingestion, security,
   and false-positive behavior.
3. **Persistence is no longer unconditional for low-confidence parses.** Today
   every rule/LLM result is persisted immediately. v5 routes low-confidence and
   failed parses to a review queue and creates the transaction only on approve.
4. **Sync stops being transactions-only.** Profiles and categories need pending
   state, ordering, and (probably) delete tombstones. The server contract is not
   defined in this repository.

In addition, **manual entry directly contradicts `AGENTS.md`** ("there is no
manual-entry UI"). That rule must be amended if v5 is accepted.

Everything else — profiles, billing cycle, budgets, dashboard, notifications —
is additive and can be built on top of those four changes. CSV import/export is
withdrawn from this round.

**Recommendation:** accept the four core changes explicitly, lock the decisions
in §3, and land a single core schema/repository foundation before any parallel
feature work. Do not let feature agents invent their own category/profile model.

---

## 2. What already exists

| Area | Current state | v5 delta |
| --- | --- | --- |
| Bank identity | `banks.json` asset, exact CIB/HSBC allowlist, immutable `BankDirectory` | `banks` + sender IDs in DB, editable, auto-created banks |
| Profiles | None; transaction stores `bankId`, `instrumentType`, `instrumentLast4` | `profiles`, nullable `transaction.profileId`, Cash seed, merge/delete |
| Categories | Fixed `Category` enum; LLM constrained to it | `categories` table, seeded from enum, user CRUD, icon/color |
| Transactions | SMS-only, `parseStatus`, `confidence`, no origin/notes | origin (SMS/manual/import), notes, profile/category FKs, manual create |
| Review | None; failures leave the raw SMS unprocessed | `review_items`, `rejected_messages`, approve/reject flow |
| Budgets | None | `budgets` + period math + progress + alerts |
| Dashboard | None | aggregates + charts + filters + budget summary |
| Settings | One long screen | menu hub + 8 subpages |
| Sync | Transaction outbox only; `outbox.transactionId` FK | multi-entity outbox, profile/category sync, ordering, tombstones |
| Notifications | None | channels, permission, 6 event types, dedupe, daily invoice worker |
| Bottom nav | Transactions, Settings | Dashboard, Transactions, Budgets, Settings |
| Tests | 4 locked fixtures, 323 unit tests, 7 instrumentation tests | all retained + new suites |

Locked fixtures remain authoritative for amount, currency, date/time,
direction, merchant, category mapping, and balance exclusion. They may produce a
review item instead of a persisted transaction if their confidence is below the
chosen threshold; fixture tests must still assert the exact parsed record.

---

## 3. Requirements review

### 3.1 Blocking decisions

These change the core or require a product/API decision. Recommended answers are
what the task specs below assume.

| # | Decision | Why it matters | Recommended answer |
| --- | --- | --- | --- |
| D1 | Categories become editable rows instead of the enum | Every transaction, budget, filter, sync payload, and LLM mapping touches it | Yes. Seed one row per current enum value with `systemKey`; transactions reference `categoryId`; LLM still emits enum keys and the resolver maps them to seeded rows. Custom categories are user/manual only. |
| D2 | Low-confidence/failed parses are not persisted until approved | Reverses the current persist-first invariant and changes feed/budget counts | Yes. `confidence < threshold` (default **0.65**) or no draft → review item. A successful draft at/above threshold persists immediately. Threshold is user-configurable. |
| D3 | Review shows the original SMS body | `AGENTS.md`, `PRODUCT.md`, and `DESIGN.md` all say raw SMS is never shown in the app | Allow the body in the **review detail only**, never in the feed, logs, analytics, crash reports, or sync. Update privacy docs and the agent agreement. Without it, a "parse failure" review is impossible to fill in. |
| D4 | Unknown senders can auto-create banks | Today unknown senders are ignored; opening this up risks spam/phishing creating fake banks | Yes, but only for messages that pass the existing OTP/marketing filter **and** a strong financial candidate check (amount + currency + date + direction/verb, or a validated LLM `isTransaction`). Never auto-create from OTP, promo, or balance-only texts. Keep the toggle; default ON per requirements, show a notification, allow deleting the bank. |
| D5 | Sync profiles/categories | No server contract exists; deletes and ordering matter | Additive endpoints `/v1/profiles:batch` and `/v1/categories:batch`; sync categories → profiles → transactions. Use soft-delete tombstones (`deletedAt`) so deletes propagate. If the server cannot change, defer this item rather than silently sending new fields to an old server. |
| D6 | Manual entry is allowed | Direct conflict with `AGENTS.md` | Accept and amend `AGENTS.md`. Manual rows get `origin=MANUAL`, `rawSmsId=null`, confidence 1.0. |
| D7 | How bank accounts (InstaPay) map to profiles | Profile types do not include "bank account" | Auto-create as type `UNSPECIFIED`, last-4 set, needs-setup flag. User can change it to `DEBIT`. Do not add an `ACCOUNT` profile type to the locked list. |
| D8 | Budget period anchors and "spend" definition | Ambiguous, and wrong definitions double-count transfers | Monthly = calendar month; weekly = Monday–Sunday; every N days = anchored on the budget start date; fixed = exact dates. Spend = `direction=DEBIT` excluding `TRANSFER` and `CASH_WITHDRAWAL`, because cash is counted when it is spent manually. State this in the UI. |
| ~~D9~~ | ~~CSV duplicate key~~ | Withdrawn with CSV | Not implemented in this round. |
| ~~D10~~ | ~~CSV import origin~~ | Withdrawn with CSV | Origin is SMS or MANUAL only. |

### 3.2 Ambiguities and recommended resolutions

| Topic | Issue | Resolution to implement |
| --- | --- | --- |
| Cash profile | "Deleting a profile is always allowed" vs built-in Cash | Cash is seeded and cannot be deleted or merged; its name can be edited. All other profiles can be deleted. |
| Needs-setup flag | "Flagged until you edit them" vs credit cards needing days | Keep a stored flag but derive readiness: bank clears on first edit; card clears when type ≠ UNSPECIFIED and, for credit, closing + due days are set. An edit that leaves it incomplete keeps the flag. |
| Matching uniqueness | Two profiles could share bank + last4 | Unique `(bankId, last4)` where `last4` is non-null. Last-4 is a card/account identifier, not a name. |
| Replaced card | Changed last 4 is always a new card | Enforce no fuzzy merge/suggestion. Manual merge is the only way. |
| Invoice due date | Example only covers closing 20 / due 15 | Due date = next occurrence of `dueDay` **strictly after** the closing date; clamp to month end. Closing 20 / due 25 → same-month 25; closing 20 / due 15 → next-month 15. |
| Invoice filter | "Only for Credit" + "all profiles" | Enable only when exactly one profile is selected and it is type CREDIT with both days set. Hide otherwise. |
| Manual currency | Requirement lists amount, not currency | Editor requires currency (default EGP), stored as minor units. |
| Manual time | Requirement says date only | Date plus optional time; default the current time, precision RECEIVED_TIME-like semantics for manual. Store `occurredAt` in Africa/Cairo. |
| Category removal | "Choose where its transactions go" | Require a destination category; move all transactions, re-queue them for sync, and move/delete that category's budgets after an explicit confirmation. Never leave orphan FKs. |
| Bank deletion | Not specified | Block deletion while profiles reference the bank; offer to edit/merge profiles first. Cash never has a bank. |
| Bank merge | Not requested | Not implemented. Users can edit sender IDs; document that duplicate auto-created banks must be cleaned manually. |
| Auto-create during import | Importing 2,000 SMS could create many entities/notifications | Same rules, but aggregate "New cards detected" into one summary notification and mark imported items as such. |
| Review rejection | "Not viewable or restorable" | On reject: store SHA-256(sender + body), delete the review row and the raw SMS row. Check the rejected hash before parsing. Do not offer any UI to inspect rejected items. |
| Review approval | "Approve creates the transaction" | Approval is a validated editor. Create the transaction + outbox in one DB transaction, delete the review row, keep the raw SMS link. |
| Status counters | "Received, parsed, awaiting review, failed, synced, pending" | Received = raw SMS rows; parsed = transactions; awaiting review = open low-confidence items; failed = failure-reason review items; synced/pending = outbox. Each opens a list; raw-SMS lists show sender/date/status only, never body. |
| Notification thresholds | Budget has a threshold and Notifications has thresholds | Budget threshold is the source of truth (default 80%). Notifications page sets the default for new budgets and toggles each type. |
| Delete all data | Not scoped | Wipe Room tables, DataStore settings, secrets, model files, notification dedupe state, and scheduled work. Keep permissions. Require typed confirmation. |
| Dashboard "spend" | Not defined | Use D8. Show credits/income separately, never subtract them from spend silently. |
| Trend default | Not specified | Last 6 months, grouped by day for ≤ 31 days, by week for ≤ 180 days, by month otherwise. |
| Origin on approved review | Parser provenance | Keep the original parser metadata, set confidence 1.0 and `parseStatus=PARSED`, `origin=SMS`. |

### 3.3 Things that should not change

- The four locked fixtures and their exact money/date/merchant/direction
  assertions.
- Minor-unit money (`Long`/`BigDecimal`), never `Double`.
- `java.time`, `Africa/Cairo` for bank-local dates.
- SQLCipher + Keystore, no plaintext database, no backup.
- Raw SMS never in logs, analytics, crash reports, or sync payloads.
- Rule parsing remains authoritative for amount/currency/date/direction/bank.
- LLM remains enrichment/fallback, never a blocker for a high-confidence rule
  result.
- No foreground service; WorkManager + BroadcastReceiver.
- Sync token and LLM key never cross endpoints.
- Existing pagination/filter performance approach (SQL, growing LIMIT).

---

## 4. Target architecture

### 4.1 Data model (schema v2)

New/changed tables. Names are indicative; the core agent owns the final DDL.

```
banks(id TEXT PK, name, auto_created, needs_setup, created_at, updated_at, deleted_at?)
bank_senders(id, bank_id FK, sender, normalized_sender UNIQUE)
profiles(id TEXT PK, type, name, bank_id nullable FK, last4, closing_day,
         due_day, auto_created, needs_setup, created_at, updated_at, deleted_at?)
categories(id TEXT PK, system_key nullable UNIQUE, name, icon, color,
           created_at, updated_at, deleted_at?)
transactions(
  id TEXT PK, raw_sms_id nullable, bank_id nullable, profile_id nullable,
  category_id, origin, notes, ...existing canonical fields...,
  created_at, updated_at)
review_items(id TEXT PK, raw_sms_id UNIQUE FK, reason, confidence,
             parsed_json nullable, created_at)
rejected_messages(id TEXT PK, message_hash UNIQUE, created_at)
budgets(id TEXT PK, category_id FK, amount_minor, currency, period_type,
        interval_days nullable, start_date, end_date nullable, threshold_percent,
        created_at, updated_at)
notification_events(id TEXT PK, key UNIQUE, fired_at)  -- dedupe
outbox(id PK, entity_type, entity_id, state, attempt_count, last_error,
       next_attempt_at, created_at, UNIQUE(entity_type, entity_id))
```

Backfill rules for existing v1 data:

1. Seed `Cash` profile (type CASH, no bank, no last4, not deletable).
2. Seed one category per current enum value; keep `systemKey` = enum name.
3. Seed CIB and HSBC banks from `banks.json` plus their senders.
4. For each distinct `(bankId, instrumentType, instrumentLast4)` in existing
   transactions, create a profile:
   - `CREDIT_CARD` → CREDIT
   - `DEBIT_CARD` → DEBIT
   - `ACCOUNT` → UNSPECIFIED (D7)
   - `autoCreated=true`, `needsSetup=true`, name from bank + last4.
5. Map each transaction's enum category to the seeded category id; set
   `origin=SMS`, `notes=null`, `profileId` from rule 4.
6. Rebuild the outbox as entity type `TRANSACTION` for each existing row.
7. Never use `fallbackToDestructiveMigration()`. Migration must be tested by
   opening a real v1 SQLCipher database with a row, migrating, and asserting the
   row survives with a profile and category.

### 4.2 Ingestion flow

```
SMS broadcast / inbox import
  -> candidate filter (OTP, marketing, non-financial)
  -> sender lookup in DB
       known  -> bank-specific rules (CIB/HSBC) -> LLM enrichment
       unknown + auto-create ON
              -> strong financial recognition / LLM isTransaction
              -> create bank (auto, needs setup configured as sender)
       unknown + auto-create OFF -> ignore (today's behavior)
  -> parse
       no draft OR confidence < threshold -> review_item (no transaction)
       draft >= threshold -> transaction + outbox
  -> profile resolution
       bank + last4 match -> use it
       bank + new last4 -> create profile (type inferred or UNSPECIFIED)
       no last4 -> Unassigned (nullable profile)
  -> notifications: review added, parser failure, new card
```

Important details:

- Rejected hash is checked before parsing.
- Auto-created banks/cards are created inside the same DB transaction as the
  transaction/review item so a crash cannot orphan them.
- `SmsReceiver` still stores only the raw row and enqueues the worker with the
  row id. No body in WorkManager input.
- Unknown-sender support must not weaken the OTP/marketing filter; those are
  rejected before any LLM call or bank creation.

### 4.3 Review flow

- Low confidence: prefilled editor + score + reason; approve creates one
  transaction; reject stores the hash and deletes the item/raw row.
- Failure: empty/partial editor; same approve/reject.
- The review detail is the only place a raw SMS body may be displayed.
- Approve/reject must be idempotent under double-tap: unique `raw_sms_id` on
  review items, transaction unique `raw_sms_id`, hash unique.
- Review items do not count as transactions, do not affect budgets/dashboard,
  and do not sync.

### 4.4 Sync flow

- Categories → profiles → transactions; deletions before creations where the
  server needs it.
- One outbox row per entity, unique `(entity_type, entity_id)`, state machine
  reused from today.
- Transaction payload adds `profileClientId`, `categoryClientId`, `origin`,
  `notes` (subject to privacy review; notes are user data, not SMS).
- Profile/category payload excludes secrets; includes client id, type/name,
  bank sender ids, last4? **Do not send last4 or sender IDs** if the server does
  not need them; use stable client ids and display names. Decide in T04.
- Soft-delete tombstones so a delete is not lost.
- Bulk operations (profile merge/delete, category reassign) re-queue affected
  transactions.
- Local remains source of truth; server upserts on client id; 409 = synced.
- Multi-device conflict resolution is explicitly out of scope; no Lamport
  clocks, vector clocks, or timestamps in the contract.

### 4.5 UI navigation

Bottom dock: **Dashboard · Transactions · Budgets · Settings**.

Settings becomes a hub with subpages:

```
SMS Access
Parser
Sync Server (admin)
Processing & Sync Status
Categories
Banks & Profiles
Notifications
Data Management
```

Use state-based navigation inside `AppRoot`/Settings (a small back stack) rather
than adding Navigation Compose, unless the agent hits a real limitation. The app
already uses state-based navigation and has no navigation dependency.

### 4.6 Notifications

One Android notification channel per type (or grouped channels), Android 13
`POST_NOTIFICATIONS` runtime permission, no foreground service.

- Budget near/exceeded: evaluated after transaction insert and on a periodic
  daily worker; dedupe per budget + period + kind.
- Invoice due: daily worker; 3-day and 1-day offsets; dedupe per profile +
  due date + offset.
- Review added / parser failures: aggregate with a short debounce (for example
  one notification per worker run/import), not one per historical row.
- New card: one per auto-created card, tap opens the profile editor; import
  aggregates into one summary.

All notification payloads are built from parsed fields; no raw SMS body.

### 4.7 Design system governance — Impeccable

The project uses **Impeccable** (`impeccable` skill, installed under
`.opencode/skills/impeccable`) as the design vocabulary and review gate. The
existing visual system is `DESIGN.md` at the project root (moved from
`docs/DESIGN.md`) and recorded in the Impeccable format with YAML tokens.

Rules for every UI task:

- Read `DESIGN.md`, `PRODUCT.md`, and the nearest existing screens before
  editing.
- Reuse the existing Material 3 color roles, type scale, shape scale, spacing,
  components, and test-tag conventions. Do not invent a parallel design system.
- New surfaces follow the Operate mode: scanability, native Android
  expectations, and Material 3 structure outrank expression.
- After implementation, run the Impeccable review pass for the changed surface:
  `/impeccable audit <surface>` and `/impeccable polish <surface>` (or the
  equivalent reference flow). Fix material findings before the emulator gate.
- Capture light/dark screenshots and a font-scale-1.3 pass on the emulator.
  Browser screenshots are not valid evidence for a native Android screen.
- If a task introduces a durable new pattern (a shared picker, budget row,
  dashboard chart, settings subpage scaffold), record it in `DESIGN.md` and
  reuse it; do not let each feature invent its own variant.
- A task that changes the visual system must say so explicitly and update
  `DESIGN.md` and `docs/DECISIONS.md`; otherwise it is an extension, not a
  redesign.

`PRODUCT.md` must carry `## Platform` = `android` so Impeccable applies the
Material 3 native guidance. `DESIGN.md` must carry the machine-readable
frontmatter tokens below so later agents and the Impeccable context loader see
the same system.

---

## 5. Task breakdown

Each task is one fresh agent session with a 200k-token budget. Work happens in
its own git worktree. The orchestrator reviews the diff and runs the gates before
merging. Tasks are sized to leave headroom for reading, tests, and handover.

### 5.1 Dependency graph

```
T00 baseline
  |
  T01 core schema v2
  |        \
  T02 core repositories    T03 settings/prefs
  |        \                 /
  T04 outbox/sync          /
  |        \              /
  |         T05 ingestion v2 ---- T06 review queue
  |              |                    |
  T07 app shell/settings hub          |
  T08 notifications infra ------------+
  |                                   |
  +--> T09 banks & profiles  <--------+
  +--> T10 categories
  +--> T11 transactions feed v2
  +--> T13 budgets
  |
  T12 manual entry/editor (after T11 + T09 + T10)
  T14 billing cycle/invoice (after T09 + T11 + T08)
  T16 settings subpages (after T07 + T03 + T08 + T13)
  T17 dashboard (after T11 + T13 + T14)
  |
  T18 integration + E2E
  T19 docs/release

  T15 (CSV import/export) is withdrawn for this round.
```

### 5.2 Worktree discipline

- Branch names: `v5/T00-baseline`, `v5/T01-schema`, ….
- Base every independent task on the then-current `v5/integration` commit.
- Base dependent tasks on integration **after** their dependency is merged, not
  on the dependency's feature branch. This keeps merge order simple.
- Each agent may edit only its "Owns" paths. If it needs a shared change, it
  writes a request in `docs/handover/v5-Txx.md` and stops rather than editing
  another owner's file.
- Each agent commits on its own branch and writes
  `docs/validation/v5-Txx.md` with commands, results, screenshots, and known
  limitations.
- The orchestrator merges with `--no-ff`, then re-runs the gates. Never merge a
  branch whose own gates are red.
- Maximum 3 implementation agents plus the orchestrator at once. Gradle and the
  single emulator are the bottleneck; the emulator validation queue is strictly
  serial.
- T02 freezes these seams so T04/T05/T06 can run independently:
  `TransactionWriter.persist(...)`, `SyncOutboxWriter.enqueue(entityType, id)`,
  `ProfileRepository.findOrCreate(...)`, `CategoryRepository.resolve(enum)`.
  If a later task needs a signature change, it must request it in its handover
  instead of editing another owner's file.

### 5.3 Task table

| Task | Wave | Depends on | Agent focus | Owns (indicative) |
| --- | --- | --- | --- | --- |
| T00 Baseline + harness | 0 | — | Freeze current work, add validation scripts, integration branch | `scripts/`, `docs/validation/`, `docs/handover/` |
| T01 Core schema + repositories | 0 | T00 | Entities, DAOs, migration, seed/backfill, core repositories, transaction persistence | `data/local/*`, `domain/model/*`, `data/repository/*` core, `app/schemas/*` |
| T02 Core repositories | — | T01 | **Absorbed into T01** so the schema and repository change land coherently | — |
| T03 Settings v2 | 0 | T01 | Threshold, auto-create, notification prefs, defaults | `data/settings/*`, `domain/model/ParserSettings.kt`, `data/secret/*` if needed |
| T04 Outbox/sync v2 | 1 | T02, T03 | Multi-entity sync engine, profile/category clients, tombstones, ordering, mock server | `data/sync/*`, `tools/mock_sync_server.py` |
| T05 Ingestion v2 | 1 | T02, T03 | Dynamic banks, unknown sender, generic parse, auto-create cards, profile matching | `domain/parse/*`, `domain/config/BankDirectory.kt`, `ingest/SmsIngestor.kt`, `ingest/SmsProcessor.kt` |
| T06 Review queue | 1 | T05 | Review routing, approve/reject, rejected hash, idempotency | `ingest/SmsProcessor.kt`, `data/repository/ReviewApprovalService*`, `domain/model/Review*` |
| T07 App shell/settings hub | 1 | T01 | 4-tab dock, settings hub, back stack, placeholders, UI test deps | `MainActivity.kt`, `ui/AppRoot.kt`, `ui/settings/SettingsHub*`, placeholder screens |
| T08 Notifications infra | 1 | T03 | Channels, permission, dedupe, workers, deep links | `notifications/*`, `data/notifications/*`, `AndroidManifest.xml`, `ExpensesTrackerApp.kt` |
| T09 Banks & profiles | 2 | T02, T03, T07 | CRUD UI, sender IDs, merge/delete service, setup flags, billing-day fields, picker | `ui/profiles/*`, `data/repository/ProfileManagementService*`, `ui/components/ProfilePicker*` |
| T10 Categories | 2 | T02, T07 | CRUD UI, icon/color, delete reassign service, picker | `ui/categories/*`, `data/repository/CategoryManagementService*`, `ui/components/CategoryPicker*` |
| T11 Feed v2 + review banner | 3 | T02, T06, T07 | Filters (profile/bank/category/date), origin/sync row, review banner, pagination | `ui/transactions/Transactions*`, `domain/model/TransactionFilter.kt`, `TransactionFeedStore*` |
| T12 Manual entry/editor | 4 | T09, T10, T11 | Create manual transaction, notes, currency, profile/category, validation | `ui/transactions/TransactionEdit*`, `TransactionsScreen.kt`, `TransactionsViewModel.kt` |
| T13 Budgets | 3 | T02 | Period math, progress, CRUD UI, ended state, threshold | `ui/budgets/*`, `domain/budget/*`, `data/repository/BudgetRepository*` |
| T14 Billing/invoice | 4 | T08, T09, T11 | Invoice period calculator, filter, 3/1-day reminders | `domain/billing/*`, `notifications/Invoice*`, `data/repository/InvoiceRepository*` |
| ~~T15~~ | — | — | **Withdrawn:** CSV import/export removed from this round | — |
| T16 Settings subpages | 4 | T03, T07, T08, T13 | SMS date range, parser, sync, status lists, notification prefs, delete-all data | `ui/settings/*` except hub |
| T17 Dashboard | 4 | T11, T13, T14 | Aggregations, charts, filters, budget summary | `ui/dashboard/*`, `data/repository/DashboardRepository*` |
| T18 Integration/E2E | 4 | all | Merge, fix, full gates, emulator E2E | any (orchestrator-controlled) |
| T19 Docs/release | 4 | all | Amend AGENTS/PRODUCT/plan/privacy/play/sync/test docs | `AGENTS.md`, `docs/*`, `README.md` |

### 5.4 Detailed task briefs

Each brief is the seed prompt for the agent. It must include the worktree path,
base branch, owned files, acceptance tests, and handover rule.

#### T00 — Baseline freeze and validation harness

- Commit the current uncommitted post-Phase-7 work as-is on `master`; tag
  `v5-baseline`; create `v5/integration`.
- Add `scripts/emulator-smoke.ps1`:
  - install the debug APK, launch `com.expensetracker/.MainActivity`, wait,
  - fail on `FATAL EXCEPTION`/`AndroidRuntime` crash in `logcat`,
  - screenshot into `docs/validation/<task>/`,
  - never print raw SMS or secrets.
- Add `scripts/send-sms.ps1` with sender/body parameters, plus a fixture mode
  that reads the four locked files.
- Add `scripts/with-emulator.ps1` or a documented mutex note so only one
  worktree uses the emulator at a time.
- Add Compose UI test dependencies if missing (`ui-test-junit4`,
  `ui-test-manifest`), aligned with the current BOM; record any version change in
  `docs/DECISIONS.md`.
- Add `docs/handover/TEMPLATE.md` and `docs/validation/TEMPLATE.md`.
- Install Impeccable into `.opencode` (already done during planning), add
  `## Platform` = `android` to `PRODUCT.md`, and move `docs/DESIGN.md` to
  `DESIGN.md` with the Impeccable YAML frontmatter. Update references.
- Gate: baseline build/tests/connected pass; scripts run on `emulator-5554`;
  `impeccable context` resolves `PRODUCT.md` and `DESIGN.md` as a native Android
  project.

#### T01 — Core schema v2 + migration

- Implement §4.1 exactly, including the v1 backfill.
- Keep the existing `Category` enum as the parser/LLM vocabulary; the new
  `categories` table is the user-facing model, linked by `systemKey`.
- Keep existing canonical transaction fields; add profile/category/origin/notes;
  make bank optional for manual/cash rows.
- Outbox v2 is part of schema v2: remove the transaction-only FK, add
  `(entity_type, entity_id)` uniqueness, and keep the existing state/retry
  columns. T04 implements the engine against this DAO.
- Export schema v2; write a migration test that seeds a v1 DB with one CIB row,
  migrates, and asserts amount/date/category/profile are preserved.
- Keep all existing DAO/repository tests compiling by updating them to the new
  fields; do not weaken assertions.
- No UI, no parser behavior change.
- Gate: build + unit tests + connected SQLCipher reopen/migration test.

#### T02 — Core repositories and read models

- Repository interfaces/implementations for banks, profiles, categories,
  review items, rejected hashes, and notification dedupe. Budget CRUD belongs to
  T13; budget tables/DAOs are created in T01.
- Profile resolution service: `findOrCreate(bankId, inferredType, last4, now)`.
- Category mapping from parser enum to seeded category.
- Transaction persistence: profile/category/origin/notes; outbox enqueue.
- Read models for filters and counts.
- Tests: CRUD, unique constraints, transaction persistence, migration from T01.
- No UI. Merge/delete/reassign orchestration is owned by T09/T10 so this task
  stays a stable dependency for the parallel feature lanes.

#### T03 — Settings and preferences v2

- Add `confidenceThreshold` (default 0.65), `autoCreateEnabled` (default true),
  notification toggles (budget near, budget exceeded, invoice due, review added,
  parser failures, new card), default budget threshold (80%), and any admin/sync
  flags.
- Keep secrets in `SecretStore`; never move keys/tokens to DataStore.
- DataStore keys + defaults + validation ranges (threshold 0..1, days 1..31).
- Unit tests with the in-memory DataStore fake; instrumentation test for real
  file-backed persistence if Windows still needs it.
- No UI.

#### T04 — Outbox v2 and profile/category sync

- Generalize the sync engine and clients to `TRANSACTION`, `PROFILE`,
  `CATEGORY`; use the outbox entity/DAO created in T01.
- Preserve today's per-item status handling, retry/backoff, 401 pause, 409
  success, batch split, sanitized errors.
- Add `/v1/profiles:batch` and `/v1/categories:batch` clients, or one combined
  envelope if the API owner prefers; document the choice.
- Handle a null bank on manual/Cash rows (omit `bankCode` or send null, and make
  the mock server accept it) and a null profile on Unassigned rows.
- Order categories → profiles → transactions. A transaction referencing an
  unsynced profile must wait or be sent after the profile.
- Soft-delete tombstones for profile/category; re-queue affected transactions on
  merge/delete/reassign.
- Never send raw SMS, last4, sender IDs, keys, or tokens unless explicitly
  required and approved; default to stable ids + names.
- Update `tools/mock_sync_server.py` to accept the new endpoints and expose
  state for validation.
- Tests: MockWebServer, ordering, tombstones, 409/400/429/401, restart.

#### T05 — Ingestion v2: dynamic banks and auto-creation

- Replace the asset-only `BankDirectory` lookup with a repository that reads
  banks + sender IDs from the DB, seeded from the asset.
- Known CIB/HSBC templates keep priority.
- Unknown sender + auto-create ON: require the OTP/marketing filter and a strong
  financial candidate (amount + currency + date + direction/verb) before
  creating a bank; use the LLM only as a validator/enricher, never as the sole
  reason to create a bank from a promotional message.
- Bank name = trimmed sender; `autoCreated=true`, `needsSetup=true`; sender ID
  configured.
- Card/profile matching: bank + last4; new last4 creates a profile; type from
  credit/debit keywords, else UNSPECIFIED; no last4 → Unassigned.
- Changed last4 is always a new profile; no merge suggestion.
- Auto-create OFF: unknown sender ignored, unknown card → Unassigned.
- Emit a "new card detected" event through the notification seam.
- Tests: fixtures unchanged, unknown sender on/off, unclear type, replaced card,
  duplicate, no raw body leakage, auto-created flags.

#### T06 — Review queue and rejected hashes

- Route only low confidence + parse failure to review; auto-created entities do
  not go to review.
- Do not persist a transaction before approval.
- Review item stores raw SMS id, reason, confidence, parsed fields; unique raw
  id.
- Approve opens the same validated editor, creates exactly one transaction +
  outbox, deletes the review row, preserves parser metadata and raw link.
- Reject stores `SHA-256(sender + body)`, deletes review + raw SMS, never
  reparses; no UI to view it.
- Notification events: review added, parser failure.
- Tests: below/above threshold, failure, approve, reject, double-tap idempotency,
  restart, fixtures still parse exactly.

#### T07 — App shell and settings hub

- Add Dashboard and Budgets destinations to the bottom dock, in the required
  order.
- Add a settings hub with the 8 menu items and a state-based back stack.
- Add placeholder composables for each subpage with stable test tags.
- Keep both existing screens working; do not implement feature UI here.
- Add Compose UI tests for dock selection, hub navigation, back, and process
  recreation.
- Gate: app launches to Transactions, all four tabs reachable, Settings hub
  reachable, no crash.

#### T08 — Notification infrastructure

- Create channels and the runtime `POST_NOTIFICATIONS` flow; handle denial
  gracefully.
- Add a `Notifier` seam with typed events: budget near/exceeded, invoice due,
  review added, parser failure, new card.
- Add dedupe storage (T01 table or DataStore) and daily WorkManager work for
  budgets/invoices; transaction-triggered evaluation for budgets.
- Deep links: new card → profile editor; review → review queue; failure →
  review failure list; budget → budget detail.
- Tests: channel creation, dedupe, worker scheduling, permission denied, no raw
  SMS in payloads; emulator notification smoke.

#### T09 — Banks and profiles

- Settings subpage lists banks (sender IDs, auto-created flag, needs-setup) and
  profiles grouped under banks + Cash + Unassigned.
- Create/edit/delete profiles through T02's repository; add a
  `ProfileManagementService` for merge/delete orchestration: merge moves
  transactions to the target and re-queues them; delete moves them to
  Unassigned and re-queues them.
- Profile editor: type, name, bank, last4, closing/due days (credit only),
  needs-setup state. Cash cannot be deleted/merged.
- Bank editor: name, sender IDs, flag. Block bank deletion while profiles
  reference it.
- Follow-up: **Choose from inbox** lists distinct sender IDs, message counts,
  and last dates so the user does not type an ID. The scan projects no message
  body, requests `READ_SMS` only on tap after a prominent disclosure, and keeps
  manual typing as the fallback. See
  `docs/validation/v5-T09-sender-picker.md`.
- Reusable `ProfilePicker` for the editor/review.
- Tests: CRUD, merge, delete reassign, uniqueness, flags, UI; emulator flow.

#### T10 — Categories

- Settings subpage lists categories with icon/color.
- Add/edit/remove through T02's repository; add a
  `CategoryManagementService` for delete orchestration: destination required,
  move transactions and budgets, re-queue affected transactions.
- Seeded categories are editable (name/icon/color) but their `systemKey` stays
  for parser mapping; prevent deleting the last category used as OTHER fallback.
- Reusable `CategoryPicker`.
- Tests: CRUD, delete/reassign, duplicate names, LLM enum mapping, UI; emulator.

#### T11 — Transactions feed v2 and review banner

- Filters: profile (all/one/Unassigned), bank, category, date range, invoice
  period (T14 hook; show disabled/hidden until available).
- Row: origin (SMS/manual/import), category, profile, amount, time, sync state.
- Review banner at top with pending count; tap opens the review queue.
- Keep growing-LIMIT pagination, SQL filters, empty states, accessibility tags.
- Re-queue/refresh after edits.
- Tests: SQL filter combinations, Unassigned, pagination, review banner count,
  origin rendering, UI; emulator.

#### T12 — Manual entry and editor v2

- Add a create action on Transactions.
- Fields: amount, currency, date/time, merchant, category, profile (default
  Cash), direction, notes.
- Validation: positive minor-unit amount, required currency/category/profile,
  date plausible, merchant optional.
- Create transaction + outbox atomically; origin MANUAL; no raw SMS.
- Existing edit path gains notes/profile/category; edits re-queue outbox.
- Tests: create/edit, Cash default, Unassigned, currency, notes, sync queued,
  UI; emulator.

#### T13 — Budgets

- Data + UI for one budget per category (D8).
- Period types: weekly, monthly, every N days, fixed range; ended state.
- Progress = spend vs amount for the active period; no rollover.
- Threshold default 80%, editable.
- Dashboard summary hook.
- Tests: period math across month/year/short months/leap years, every-N
  anchor, fixed ended, progress with credits/transfers excluded, UI; emulator.

#### T14 — Billing cycle and invoice reminders

- Pure calculator per D8/§3.2; unit tests including Oct 21–Nov 20 → due Dec 15,
  day 31 clamp, leap year, due-before/after closing.
- Invoice filter in T11 only for one Credit profile with days set.
- Daily worker emits 3-day and 1-day reminders with dedupe.
- Setup prompt for credit profiles missing days.
- Tests + emulator notification check (use injected clock for math; manual
  setting of profile days in UI).

#### T15 — Withdrawn

CSV import/export is removed from this round at the product owner's request. No
agent should implement SAF import/export, CSV parsing, duplicate rules, or a CSV
origin. `T16` keeps only "delete all data" under Data Management.

#### T16 — Settings subpages

- SMS Access: status, grant, import with date range, progress/summary.
- Parser: On-device/API, key/model, confidence threshold, auto-create toggle,
  consent/test/fetch models.
- Sync Server: URL, token, test, manual sync, status.
- Processing & Sync Status: the six counters, each opening a defined list.
- Notifications: per-type toggles + default threshold.
- Data Management: delete all data only (CSV import/export is withdrawn).
- Banks/Profiles and Categories links.
- Tests: validation, masking, persistence, list navigation; emulator.

#### T17 — Dashboard

- Total spend, by-category breakdown, trend, top categories, budget summary.
- Filters: profile (one/all/Unassigned) + date range.
- Canvas chart, no chart dependency; accessible text summary.
- Use D8 spend definition; show credits separately.
- Tests: aggregation queries, date buckets, filters, empty state, UI; emulator.

#### T18 — Integration and E2E validation

- Merge all branches in dependency order; resolve conflicts; re-run gates after
  every merge.
- E2E on `expenses_api34`:
  1. fresh install, migrate an existing v1 DB if available,
  2. seed Cash, create debit/credit/wallet profiles, categories, a budget,
  3. inject four fixtures + unknown sender + unclear card + low-confidence +
     failure,
  4. verify auto-created bank/card, review queue, approve/reject,
  5. manual entry, dashboard, budget progress, invoice reminder (clock-injected
     test where device time is not safe), notification permission,
  6. mock sync with categories/profiles/transactions, offline/online, restart,
  7. assert no raw SMS in logcat/sync, no secrets, no crashes.
- Fix defects in the owning branch/worktree; re-run.
- Final evidence in `docs/validation/v5-e2e.md`.

#### T19 — Documentation and release notes

- Amend `AGENTS.md`: manual entry, review raw SMS exception, new tabs,
  categories/profiles/budgets, notification permission.
- Update `PRODUCT.md`, `IMPLEMENTATION_PLAN.md`, `PHASES.md`, `DECISIONS.md`,
  `PRIVACY.md`, `PLAY_STORE.md`, `SYNC.md`, `TEST_PLAN.md`, `README.md`.
- Document the sync API contract for profiles/categories and tombstones.
- Record every dependency/version change and every accepted trade-off.
- State that CSV import/export is deferred.

### 5.5 Agent prompt template

Every task session starts with this envelope, followed by the task brief:

```text
You are implementing task Txx of the v5 plan.

Repository: D:\Projects\expenses-tracker
Worktree:   <absolute worktree path>
Branch:     v5/Txx-<name>
Base:       v5/integration @ <commit>

Read first, in this order:
1. AGENTS.md
2. docs/REQUIREMENTS_V5_PLAN.md (this file)
3. PRODUCT.md and DESIGN.md (the Impeccable design system)
4. docs/validation/v5-Txx.md if it exists (previous handover)
5. The files in your Owns list and their tests

Rules:
- Work only in your worktree and only on the Owns paths in the brief.
- Do not edit shared files owned by another task. If blocked, write
  docs/handover/v5-Txx.md and stop.
- Do not change dependency versions unless the build requires it; record it in
  docs/DECISIONS.md.
- Never log, print, or send raw SMS bodies, API keys, sync tokens, or last-4
  values in logs/sync payloads.
- Use minor units for money and java.time in Africa/Cairo.
- Add tests for every parser/rule/branch you introduce.
- For UI changes, follow DESIGN.md and run the Impeccable audit/polish pass for
  the changed surface before the emulator gate.
- Run the four gates in §7.1 and the task-specific scenario on emulator-5554.
- Write docs/validation/v5-Txx.md with exact commands, results, screenshots, and
  known limitations.
- Commit your branch. Do not merge it yourself.
- At ~150k tokens, stop and write docs/handover/v5-Txx.md.

Deliverable: <task brief>
```

---

## 6. Execution waves

| Wave | Parallel agents | Contents | Exit criteria |
| --- | --- | --- | --- |
| 0 | Orchestrator only | T00 | baseline tagged, integration branch, harness works |
| 1 | 1 core + 1 settings | T01 → T02; T03 in parallel after T01 | v2 schema migrates, repositories tested, settings persist |
| 2 | 3 | T04; T05; T07; T08 (T04 after T02) | sync foundation, ingestion, shell, notifications compile independently |
| 3 | 3 | T06 first (after T05), then T09; T10; T11; T13 | review flow, master data UI, feed, budgets |
| 4 | 3 | T12; T14; T16; T17 | manual entry, billing, settings, dashboard |
| 5 | 1 + orchestrator | T18, T19 | full E2E, docs, final gates |

If a wave has more ready tasks than slots, order by risk: ingestion/review first,
then profiles/categories, then transactions/budgets, then dashboard/settings.
Do not merge a later wave before its dependency is merged and green.

---

## 7. Validation protocol

Every task must prove all of the following before acceptance. "It compiles" is
not enough.

### 7.1 Per-task gates

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task <Txx>
```

Plus:

- task-specific instrumentation or unit tests listed in §5.4;
- a manual scenario on `emulator-5554` with screenshots;
- `docs/validation/v5-Txx.md` containing exact commands and results;
- four locked fixtures still passing;
- no new `FATAL EXCEPTION` in logcat;
- `git diff --stat` limited to owned paths;
- no raw SMS in logs/sync; no secrets in diff;
- no version changes without a `DECISIONS.md` entry.

### 7.2 Emulator rules

- One worktree at a time owns the emulator. Use a lock file or a documented
  queue; never install two branches concurrently.
- `connectedDebugAndroidTest` uninstalls the app, so reinstall before manual
  smoke tests.
- Grant `RECEIVE_SMS` and (only when testing import) `READ_SMS` explicitly.
- Use `adb emu sms send` for the four fixtures and synthetic messages.
- Use `adb reverse` + `tools/mock_sync_server.py` for sync; add profile/category
  endpoints in T04.
- For time-dependent notifications, test the math with an injected clock and
  avoid changing the emulator clock (it destabilizes other tests). Use a
  debug-only clock injection seam if a live reminder must be demonstrated; it
  must not exist in release.
- Capture light/dark screenshots for new surfaces and check font scale 1.3.

### 7.3 Orchestrator acceptance checklist

- [ ] Diff read line by line; no unrelated refactors.
- [ ] Owned-file rule respected; no shared-file surprise edits.
- [ ] Schema version and migration correct; no destructive fallback.
- [ ] Money uses minor units/BigDecimal; no `Double` amounts.
- [ ] `java.time` + `Africa/Cairo`; no `System.currentTimeMillis` arithmetic in
      domain logic.
- [ ] Raw SMS absent from logs, sync, crash paths, and all UI except review
      detail.
- [ ] Secrets only in `SecretStore`; masked in UI; never logged.
- [ ] Sync payload reviewed field by field.
- [ ] Outbox idempotency and restart behavior tested.
- [ ] Fixture tests pass exactly.
- [ ] Accessibility tags, content descriptions, 48 dp targets, font scale.
- [ ] Documentation updated for the changed behavior.
- [ ] Independent gate run after merge.

### 7.4 Orchestrator review procedure

For each task branch:

1. `git diff --stat v5/integration...v5/Txx` — confirm only owned paths changed.
2. `git diff v5/integration...v5/Txx` — read the full diff, not the agent's
   summary.
3. Check the validation file for exact commands, not claims.
4. Re-run the four gates independently. Do not trust the agent's pasted output.
5. Install and exercise the task scenario on the emulator; capture a screenshot
   and a clean `logcat` window.
6. Run the privacy greps:
   `rg -n "Log\\.|println|body|sender"` over changed files and inspect every hit
   that could expose SMS or secrets.
7. Run the money/time greps:
   `rg -n "Double|Float|currentTimeMillis|ZoneId\\.systemDefault"` over changed
   domain/data files.
8. Merge with `--no-ff` only when all checks pass; then re-run build + unit tests
   on integration.
9. If a defect is found, send it back to the same agent session with file/line
   evidence. If the session is out of budget, start a fresh agent with the
   handover file.
10. Remove the worktree only after the merge is green; keep the branch until the
    final release tag for auditability.

### 7.5 Impeccable design gate (UI tasks)

Every task that adds or changes a Compose surface must pass this in addition to
§7.1:

1. **Context.** `impeccable context --target <surface path>` resolves
   `PRODUCT.md`, `DESIGN.md`, and the Android platform guidance. Read
   `DESIGN.md` before writing UI.
2. **Audit.** Run the Impeccable `audit` reference against the changed surface.
   Fix material findings: touch targets below 48 dp, clipped text at font scale
   1.3, off-spec Material controls, missing content descriptions, non-semantic
   color-only status, dark-theme contrast, edge-to-edge/inset problems.
3. **Polish.** Run the Impeccable `polish` reference for spacing, alignment,
   hierarchy, copy, and state consistency. Reuse existing components before
   creating a new one.
4. **Evidence.** Capture the surface on `emulator-5554` in light, dark, and font
   scale 1.3. Check the system Back gesture, tab re-selection, snackbars, sheets,
   dialogs, empty states, and error states. Record paths in the validation file.
5. **System update.** If a durable pattern was introduced, update `DESIGN.md`
   and `docs/DECISIONS.md`; otherwise leave the system untouched.

The orchestrator repeats the visual inspection independently. A green build with
an off-system screen is not accepted.

---

## 8. Handover protocol (200k budget)

If a session reaches ~150k tokens, or the agent believes it cannot finish:

1. Stop feature work.
2. Write `docs/handover/v5-Txx.md` with:
   - what is complete,
   - files changed,
   - exact commands/results,
   - tests added/passing/failing,
   - remaining work as a numbered list,
   - blockers and decisions needed,
   - the exact base commit and branch.
3. Commit the work-in-progress branch (never leave uncommitted work).
4. Do not claim acceptance.
5. The orchestrator spawns a fresh agent with the handover file as its first
   read; the new agent continues on the same branch/worktree.

The orchestrator also maintains `docs/validation/v5-run-ledger.md` with one row
per task: branch, worktree, base commit, state (queued/running/blocked/merged),
gate results, reviewer, and handover count. A fresh orchestrator session reads
this ledger first and can resume without reconstructing state from chat.

The orchestrator must also keep a budget ledger per task and stop spawning if a
task has already consumed two handovers without converging; that is a signal the
task is too large and must be split.

---

## 9. Risks and mitigations

| Risk | Impact | Mitigation |
| --- | --- | --- |
| Category enum → table breaks parser/tests/sync | High | T01/T02 first; keep `systemKey`; add mapping tests; no feature branch until green |
| Migration corrupts existing encrypted DB | High | Real v1→v2 migration test on device; no destructive fallback; backup DB in debug validation |
| Unknown-sender auto-create causes spam/phishing banks | High | Strong financial candidate + OTP/marketing filter + toggle + delete; never create from promo/OTP |
| Review shows raw SMS, violating privacy docs | High | Explicit decision D3; update privacy/Play docs; restrict to review detail; no logging |
| Review gating hides legitimate transactions | Medium | Default threshold 0.65; the 0.60 low-confidence category cases review, 0.75+ pass; badge + notification; threshold editable |
| Parallel branches conflict in shared files | High | T01/T02/T07 define interfaces first; strict ownership; merge serially; 3 agents max |
| Sync server contract absent | High | T04 defines additive endpoints + mock server; if server cannot change, defer D5 |
| Emulator queue slows validation | Medium | Serial queue, one smoke script, task-specific instrumentation; no parallel installs |
| Notifications untestable across dates | Medium | Pure period math with injected clock; unit tests; one manual permission smoke |
| Scope too large for one wave | High | Strict waves; split T12/T16 if over budget; handover protocol |
| Budget/dashboard double-count transfers/cash | Medium | D8 definition + tests; show credits separately |
| Data delete all leaves secrets/models | Medium | Explicit wipe checklist + test |

---

## 10. Proposed doc amendments (T19)

- `AGENTS.md`: remove "there is no manual-entry UI"; add manual entry, review
  raw-SMS exception, new tabs, profiles/categories/budgets, notifications.
- `PRODUCT.md`: update the product scope, `## Platform` = `android`, and the
  five-second test.
- `DESIGN.md`: canonical root design system in Impeccable format (moved from
  `docs/DESIGN.md`); record new shared patterns here.
- `docs/IMPLEMENTATION_PLAN.md`: add a "v5" section and mark conflicting
  non-negotiables as superseded.
- `docs/PHASES.md`: add the v5 waves.
- `docs/DECISIONS.md`: record D1–D10 and every version/API choice.
- `docs/PRIVACY.md` / `docs/PLAY_STORE.md`: review the raw-SMS exception and
  `POST_NOTIFICATIONS`.
- `docs/SYNC.md`: profile/category endpoints, ordering, tombstones.
- `docs/TEST_PLAN.md`: new E2E scenarios.
- `README.md`: new usage and data model summary.

---

## 11. Open questions for the product owner

These block only the tasks noted; the rest of the plan can start after the §3
blocking decisions are accepted.

1. Do you accept D1–D10, especially the category table, review gating, raw SMS
   in review detail, and manual entry?
2. Does the sync server team accept new profile/category endpoints and delete
   tombstones, or should multi-entity sync be deferred?
3. Is "one budget per category" global across all profiles (recommended), or
   should budgets also be per profile?
4. Should auto-create default ON for a fresh install, given the phishing/spam
   risk (recommended ON with a strong candidate filter and a visible toggle)?
