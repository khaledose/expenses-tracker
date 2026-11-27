# Requirements v7 — Profiles UX, full-screen forms, and Dashboard

Status: **implemented and validated**, 2026-11-27. Final evidence:
`docs/validation/v7-e2e.md`.

Baseline: `master` at `acbf814` (v6 merged). Baseline gates on this checkout:

| Gate | Result |
| --- | --- |
| `scripts/build.ps1` | PASS |
| `scripts/test.ps1` | PASS |
| `emulator-5554` connected | PASS — 149 tests, 1 skipped (local model), 0 failed |
| `scripts/emulator-smoke.ps1` | PASS (`v7-final`) |

Baseline connected note: a first attempt failed in `AppShellTest` because the
AVD was asleep ("No compose hierarchies found"). `scripts/connected-test.ps1`
and `scripts/emulator-smoke.ps1` now wake the device, dismiss the keyguard, and
set `stayon true`.

Final task gates:

| Task | Result |
| --- | --- |
| T01 schema v5 + billing dates | 125 connected, migration PASS, smoke PASS |
| T04 full-screen forms | 124 connected, smoke PASS, screenshots |
| T02 profile data | 125 connected, smoke PASS, fresh-install evidence |
| T05 dashboard data | 914 unit/Room, 125 connected, smoke PASS |
| T03 Profiles UX | 132 connected, smoke PASS, 12 screenshots, manual E2E |
| T06 dashboard UI | 149 connected, smoke PASS, 6 screenshots |
| T07 integration/E2E/docs | 149 connected, smoke PASS, four-fixture device E2E |

This round has three product changes and one deferred v5 deliverable:

1. Profiles becomes a true two-surface flow: a profile list and a profile
   detail surface with wallets, transaction counts, and a wallet editor page.
2. Every **form** modal becomes a full-screen editor. Confirmations, Material
   date/time pickers, and the transaction filter bottom sheet stay as they are.
3. Credit-card billing is anchored on **full dates**, not day-of-month numbers.
4. Dashboard (v5 T17) is implemented; v5 T18 becomes this round's integration
   task. v5 T16 (Settings subpages) already shipped as v5 T15 and is not in
   scope.

## 1. Locked decisions

| # | Decision |
| --- | --- |
| V7-D1 | The Profiles destination lists **profiles only** (the current profile groups). Wallets are not shown in the list. |
| V7-D2 | A profile row opens a **profile detail surface** in this order: Profile name, Type, Sender ID, Wallets. The Wallets section header carries the only add action (+). |
| V7-D3 | A wallet row opens a **full-screen wallet editor** in this order: Wallet name, Type, Last 4 digits, Sender ID override, then the credit billing cycle (credit only), then merge/delete. |
| V7-D4 | Each non-Cash profile owns **exactly zero or one** global sender ID. Each wallet owns **exactly zero or one** sender override. Uniqueness remains global across both. |
| V7-D5 | Cash is seeded as a profile group **with no wallets**. Cash can have zero, one, or many wallets. The seeded Cash wallet and the "last Cash wallet" protection are removed. |
| V7-D6 | Cash remains undeletable as a group; a Cash wallet is deletable like any other wallet, and deleting it moves its transactions to Unassigned. |
| V7-D7 | Credit billing stores a **cycle start day** (1–31) and an **inclusive cycle length** (1–60). The start clamps to short months and stays sticky; the cycle end is the statement due date. Both inputs are required together. |
| V7-D8 | All displays use full dates (`20 Nov 2026`), never bare day numbers. The wallet row shows the current cycle in full dates; the due date is not repeated because it is the cycle end. |
| V7-D9 | **Forms** are full-screen: profile editor, wallet editor, merchant editor, category editor, budget editor (already), transaction editor (already). Confirmation dialogs, Material date/time pickers, the sender picker overlay, and the transaction filter bottom sheet are unchanged. |
| V7-D10 | Dashboard uses the D8 spend definition: `direction = DEBIT`, excluding `TRANSFER` and `CASH_WITHDRAWAL`; income is shown separately and never silently subtracted. |
| V7-D11 | Dashboard filters are profile + date range + currency. Currency defaults to EGP when present, otherwise the first currency with rows. |
| V7-D12 | Since the app is not live, v4→v5 migrates dev databases but no legacy-data compatibility promise is made beyond the migration test. |

## 2. Scope boundaries

In scope:

- Schema v5 and migration, billing domain rewrite, invoice filter/reminder
  plumbing.
- Profiles list/detail/editor/wallet-editor redesign, single global sender,
  cash seed removal, wallet transaction counts.
- Full-screen merchant and category editors; audit of remaining modals.
- Dashboard data layer, ViewModel, UI, shell wiring, tests, screenshots.
- DESIGN.md/PRODUCT.md/PHASES.md updates and v7 validation evidence.

Out of scope:

- CSV import/export (still withdrawn).
- New sync payloads or server changes (profile date fields are local; keep the
  existing profile payload shape unless sync already serializes these fields —
  see `docs/DECISIONS.md`).
- Multi-currency conversion or exchange rates. Dashboard shows one currency at
  a time.
- Creating a wallet automatically at first launch.
- A navigation library or a redesign of the four-tab dock.

## 3. Schema v5 (v7.1: schema v6 cycle fields)

`ExpensesDatabase.version = 6` after v7.1 T08. The v5 date columns remain for a
safe migration; the domain reads the cycle columns only.

### `profiles` (changed)

Add nullable cycle inputs:

```
billingStartDay INTEGER NULL   -- 1..31, credit only
billingCycleDays INTEGER NULL  -- 1..60 inclusive, credit only
```

- The legacy `closingDate`/`dueDate` columns stay in place so `MIGRATION_5_6`
  can backfill from them. New and edited rows leave them null.
- A credit wallet is configured only when both cycle inputs are present and in
  range. Its cycle end is the statement due date.
- Non-credit wallets force both to null.
- Validation errors are `CYCLE_START_DAY_INVALID` and `CYCLE_LENGTH_INVALID`.

No other table changes. Sender uniqueness still uses `bank_senders` and
`profile_sender_overrides`. The single-sender rule is a service/UI rule, not a
new unique index, because removing extra rows is a write decision.

### Migration v4 → v5

1. Rebuild `profiles` with `closingDate`/`dueDate`, preserving ids, group,
   bank, type, name, last4, flags, timestamps, and tombstones.
2. Backfill: when both old days are valid, compute the anchor pair from the
   migration date in `Africa/Cairo` with the v7 calculator (closing on or after
   today; due = next occurrence after closing). If either old day is missing or
   invalid, leave both dates null (the wallet stays "Needs setup").
3. Recreate indexes and the `banks`/`profile_groups` foreign keys exactly as
   the v4 schema has them.
4. Export `app/schemas/…/5.json`. No destructive fallback.
5. Add `MIGRATION_4_5` to `DatabaseModule` and to every migration test builder.

### Migration v5 → v6 (v7.1 T08)

1. `ALTER TABLE profiles ADD COLUMN billingStartDay INTEGER` and
   `billingCycleDays INTEGER`.
2. For every CREDIT row with a non-null legacy `closingDate`, derive
   `startDay = closing.plusDays(1).dayOfMonth`, the occurrence of that day on or
   before `closing`, and `cycleDays = DAYS.between(startDate, closing) + 1`.
   This preserves the old statement period; the derived due date becomes the
   cycle end.
3. Export `app/schemas/…/6.json`, add `MIGRATION_5_6`, and keep the legacy
   columns unread. No destructive fallback.

## 4. Billing cycle model

New pure domain types in `domain/billing`:

```kotlin
data class BillingAnchor(
    val startDay: Int,
    val cycleDays: Int,
) {
    val isValid: Boolean get() = startDay in 1..31 && cycleDays in 1..60
}

data class BillingCycle(
    val closingDate: LocalDate,  // == periodEndInclusive, kept for compatibility
    val dueDate: LocalDate,      // == periodEndInclusive
    val periodStart: LocalDate,
    val periodEndInclusive: LocalDate,
)
```

Rules:

- Monthly cadence. The cycle starts on `startDay` each month, clamped to the
  month length and sticky (Jan 31 → Feb 28 → **Mar 31**, not Mar 28).
- `periodEndInclusive = periodStart + cycleDays - 1`; the statement due date is
  that end date. Invoice reminders still fire 3 and 1 days before it.
- `cycleFor(anchor, date)` returns the cycle containing `date`. If `date` sits
  after a short cycle ended, it returns the next start-based cycle.
- `lastClosedCycle(anchor, date)` returns the cycle before the current one.
- `previousCycle(anchor, cycle)` returns the previous monthly start-based cycle.
- Invalid or incomplete anchors return `null`/empty lists.

Plumbing changes:

- `Profile.billingStartDay` / `Profile.billingCycleDays` replace the date pair.
- `InvoiceProfile` exposes the two ints, `hasBillingCycle`, and `billingAnchor`.
- `InvoiceSchedule.availableCycles` / `reminderFor` accept `BillingAnchor?`.
- `InvoiceReminderEvaluator`, `InvoiceFilterUi`, and `BillingCycleText` use
  full dates and the derived due date.
- `ProfilesViewModel`/`ProfilesUiState` carry two numeric text fields and a
  live cycle preview. There are no billing date pickers.

## 5. Profiles UX

### 5.1 Profiles list (`screen_profiles`)

- Top app bar: "Profiles", back, one add action.
- Flat rows, one per profile group, ordered Cash, banks, mobile wallets, other,
  alphabetical within type.
- Row: profile name; `Type · N wallets`; `Sender · CIB` or `No sender ID`
  (Cash omits the sender line); auto-created/needs-setup badges when present.
- No wallet rows here.
- Unassigned is not a profile and has no row here; it remains a transaction
  destination and a Transactions wallet filter.
- Empty/loading/error states remain.

### 5.2 Profile detail (`screen_profile_detail`)

Content order is fixed:

1. **Profile name** — read-only value row.
2. **Type** — read-only value row.
3. **Sender ID** — the one global sender or "No sender ID"; Cash shows
   "Not used for Cash".
4. **Wallets · N** — section heading with the only `+` action on the right.
5. Wallet rows.

The three profile fields are read-only on this surface. The top app bar's one
Edit action opens the full-screen profile editor; this keeps "profile page"
(distribution: name, type, sender, wallets) separate from "edit profile".

Wallet row content:

- Wallet name.
- `Type · •••• 1234` (last-4 masked; hidden for Cash).
- For credit: `Closes 20 Nov 2026 · due 25 Nov 2026` using the current cycle.
- `Override · <sender>` when present.
- `N transactions` / `No transactions`.
- Auto-created/needs-setup badges.
- Chevron; tap opens the wallet editor.

Empty wallets: one short line explaining that the profile has no wallets yet
and that the `+` adds one. No second add button.

Top app bar: back and one "Edit" action (pencil) that opens the profile editor.
System Back returns to Profiles.

### 5.3 Profile editor (`screen_profile_editor`)

Full-screen page, not a dialog. Order:

1. Profile name (required).
2. Type (Cash locked; otherwise Bank / Mobile wallet / Other).
3. Sender ID:
   - one assigned value with "Remove" when set, or a read-only row: label
     "Sender ID", value "No sender ID", supporting "Choose from inbox to add one.",
   - "Choose from inbox" is the only add path, opening the single-select sender
     picker,
   - uniqueness errors inline.
4. Delete profile: hidden for Cash; blocked with an explanation while wallets
   exist.
5. Sticky "Save changes".

Cash hides the sender section entirely.

### 5.4 Wallet editor (`screen_wallet_editor`)

Full-screen page. Order:

1. Wallet name.
2. Type (filtered by the parent profile; locked to Cash for a Cash group).
3. Last 4 digits (hidden for Cash).
4. Sender ID override (hidden for Cash): one assigned value with "Remove" or a
   read-only "No override" row, "Choose from inbox" as the only add path
   (single-select inbox picker), uniqueness inline.
5. Credit billing (credit type only):
   - "Cycle start day" - numeric, 1–31, supporting "Short months use their last day."
   - "Cycle length (days)" - numeric, 1–60.
   - Read-only preview of the current cycle in full dates and the derived due
     date.
   - Validation: both required for credit; out-of-range values report inline.
6. Merge into another wallet (same profile only, hidden for Cash).
7. Delete wallet (Cash wallets included; deleting moves transactions to
   Unassigned).
8. Sticky "Save changes".

### 5.5 Navigation and deep links

- Routes inside the Profiles destination: List → Detail → (ProfileEditor |
  WalletEditor). Each route answers system Back.
- Re-selecting Settings returns to the Settings hub (existing shell behavior).
- The "new card" notification deep link (`openEditProfile(profileId)`) opens
  the wallet editor for that profile with Detail underneath it. If the wallet
  is gone, fall back to Detail, then List.
- The wallet editor is never rendered as a centered dialog.

## 6. Single sender ID

- `ProfileGroupDraft.senders` may remain a list for migration continuity, but
  every write must leave **at most one** row.
- The service rejects two or more with a validation error; the UI never offers
  multi-select for profiles.
- A wallet override is also at most one and cannot equal any global sender
  (existing rule).
- Existing dev databases with several senders are not auto-pruned; the next
  save through the profile editor leaves exactly one.
- Tests: create with 0, create with 1, reject 2, duplicate across profiles,
  duplicate against an override, replace sender, remove sender.

## 7. Cash without a wallet

- `DatabaseSeeder.seed` creates categories, banks, the Cash group, and BANK
  groups only. It does not create `profile-cash`.
- `DatabaseSeeder.seedV2` stays frozen for the v1→v2 historical path.
- `ProfileManagementService`: Cash wallets are deletable; remove the
  `CASH_PROFILE_ID` / `liveInGroup <= 1` guards. The Cash **group** still
  cannot be deleted.
- `ProfilesUiState`/UI remove `isProtectedCash` and `PROTECTED_CASH`.
- Data reset produces the same zero-wallet Cash state.
- Tests: fresh seed, data reset, delete last Cash wallet, delete Cash group
  blocked, add multiple Cash wallets.

## 8. Full-screen form rule

Convert these forms:

| Surface | Current | Target |
| --- | --- | --- |
| Merchant edit | `AlertDialog` | full-screen editor page (or full-size `Dialog` with `Scaffold`) |
| Category create/edit | `AlertDialog` | full-screen editor |
| Profile create/edit | full-size `Dialog` | full-screen page |
| Wallet create/edit | full-size `Dialog` | full-screen page |
| Budget create/edit | full-size `Dialog` | already compliant; audit only |
| Transaction create/edit | full-size `Dialog` | already compliant |
| Sender picker | full-size `Dialog` | keep |
| Transaction filters | `ModalBottomSheet` | keep |

Leave as dialogs: delete/merge/reject confirmations, Material date/time
pickers, custom date-range picker, data-management confirmation.

Acceptance audit: `docs/validation/v7-T04.md` lists every `AlertDialog`,
`Dialog`, `DatePickerDialog`, and `ModalBottomSheet` call site with a keep or
convert decision.

## 9. Dashboard (v5 T17)

### 9.1 Data

New read-only data seam, no schema change:

- `DashboardDao` queries (or `TransactionDao` queries) parameterized by
  `profileId`, `unassignedOnly`, `currency`, `fromInstant`, `toExclusiveInstant`:
  - total debit spend (D8 exclusions),
  - total credits,
  - per-category spend + transaction count,
  - per-day debit spend (group by `occurredOn`),
  - distinct currencies.
- Budget summary reuses `BudgetRepository.observeBudgets()` and
  `BudgetSpendStore.spend(...)`; one progress row per budget in the selected
  currency, evaluated with `BudgetMath.progress`.
- Repository combines flows with `combine`; no polling. A transaction write
  already bumps `observeLastUpdatedAt`, so the dashboard refreshes.

### 9.2 Ranges and filters

- Presets: This month (default), Last month, Last 30 days, This year, All time,
  Custom.
- Dates are bank-local (`Africa/Cairo`); SQL windows are half-open instants.
- Profile filter: All profiles, Unassigned, one selected profile (reuse
  `ProfilePicker`).
- Currency filter in the sheet; default EGP if present, otherwise first.
- Active filter chips are removable above the summary.

### 9.3 Screen order

1. Top app bar "Dashboard"; one filter action with active badge.
2. Active filter chip row (period, profile, currency) that opens a bottom sheet.
3. Summary band (`surfaceContainer`): total spend (tabular, large), period in
   full dates, transaction count, and a separate income line.
4. One-line D8 definition: "Debits only · transfers and cash withdrawals are
   excluded".
5. Budget status band: number of budgets on track / near / over; total budgeted
   vs spent; tap opens Budgets.
6. Trend chart: Canvas, daily ≤ 45 days, weekly ≤ 180 days, monthly beyond.
   Values labelled and an accessible text summary is exposed.
7. Category breakdown: one horizontal proportion band for the top 5 + Other,
   with a legend that repeats names and amounts.
8. Top categories: ranked rows with name, amount, share, and transaction count.
9. Empty state: "No spending in this period" + a "Show all time" action.
10. Loading and error states; light/dark/font-1.3 verified.

No nested cards. Charts are readable without color. No chart dependency.

## 10. Task graph

Every task runs in a fresh session with a 200k hard cap. At ~150k the agent
writes `docs/handover/v7-Txx.md`, commits WIP, and stops. The next session
continues from that handover.

```
T00 plan + baseline (this session)
  |
  +--> T01 schema v5 + billing anchor dates ----+
  |                                             |
  +--> T04 full-screen form audits/editors      |
                                                |
              T02 profile data behavior --------+
                 |                |
              T03 profiles UX    T05 dashboard data
                 |                |
                 |              T06 dashboard UI
                 |                |
                 +------> T07 integration/E2E/docs
```

| Wave | Task | Depends on | Parallel |
| --- | --- | --- | --- |
| 0 | T00 Plan/baseline | — | orchestrator |
| 1 | T01 Schema v5 + billing dates | T00 | with T04 |
| 1 | T04 Full-screen forms | T00 | with T01 |
| 2 | T02 Profile data behavior | T01 | 1 |
| 3 | T03 Profiles UX | T02 | with T05 |
| 3 | T05 Dashboard data | T02 | with T03 |
| 4 | T06 Dashboard UI | T05 | 1 |
| 5 | T07 Integration/E2E/docs | all | orchestrator |

Emulator work is serial regardless of parallelism. A task may build and run
unit tests in parallel; connected tests and smoke runs take the shared
`emulator-5554` lock.

## 11. Task briefs

### T01 — Schema v5 + billing anchor dates

Owns:

- `app/src/main/java/com/expensetracker/data/local/ProfileEntity.kt`
- `data/local/EntityMappers.kt` (profile mapping only)
- `data/local/ExpensesDatabase.kt`, `data/local/Migrations.kt`,
  `data/local/DatabaseModule.kt`
- `app/schemas/**/5.json`
- `domain/model/Profile.kt`
- `domain/billing/*`
- `data/repository/InvoiceRepository.kt`,
  `data/repository/ProfileRepository.kt` (draft fields),
  `data/repository/ProfileManagementService.kt` (date validation only)
- `notifications/InvoiceReminderEvaluator.kt`
- `ui/transactions/InvoiceFilterUi.kt`
- `ui/profiles/ProfilesViewModel.kt`, `ProfilesUiState.kt`, `ProfilesText.kt`
  (compile-level, date-picker editor fields)
- `androidTest/data/local/SqlCipherMigrationV*Test.kt`
- `test/domain/billing/*`, `test/data/repository/Invoice*`,
  `test/notifications/InvoiceReminderEvaluatorTest.kt`,
  `test/ui/profiles/ProfilesViewModelTest.kt`,
  `test/ui/transactions/InvoiceFilterResolverTest.kt`,
  auth fixtures and other `Profile(...)` call sites needed to compile

Deliver:

- schema v5, `MIGRATION_4_5`, backfill, exported schema, migration tests.
- v7.1 `BillingAnchor`/`BillingCycle` calculator on cycle start/length, full-date text and labels.
- invoice filter/reminder/profile plumbing on cycle inputs.
- form state uses two numeric fields and a live cycle preview.
- no behavior redesign of the Profiles list/detail (T03 owns that).

Acceptance: build, unit tests, connected migration tests, emulator smoke;
four locked fixtures unchanged.

### T02 — Profile data behavior

Owns:

- `data/local/SeedData.kt`, `data/local/DatabaseSeeder.kt`
- `data/repository/ProfileManagementService.kt` (cash delete rules only)
- `data/repository/ProfileGroupManagementService.kt`
- `data/local/TransactionDao.kt` (profile usage query only)
- `data/repository/ProfileRepository.kt` / a small `ProfileUsageStore`
- `data/repository/ProfileRules.kt` if the cash rule moves there
- `test/data/repository/ProfileManagementServiceTest.kt`,
  `ProfileGroupManagementServiceTest.kt`, `ProfileRepositoryTest.kt`,
  `ProfileUsageStoreTest.kt` (new), `ManualTransactionPersistenceTest.kt`,
  `DataResetTest.kt`, `TransactionFeedFilterTest.kt` (only where the seeded
  Cash wallet assumption breaks), `test/data/local/SeedDataTest.kt`,
  `DatabaseDaoTest.kt`, `DatabaseDaoV2Test.kt`
- `ui/profiles/ProfilesViewModel.kt`/`ProfilesUiState.kt` minimal compile edits

Deliver:

- fresh install and reset: Cash group, zero wallets; CIB/HSBC groups.
- Cash wallets deletable; no seeded-wallet/last-wallet protection; Cash group
  still undeletable.
- max one global sender per profile in the service, with validation tests.
- `observeProfileUsage(): Flow<List<ProfileUsageRow>>` with `profileId`,
  `count`; wired through the repository seam.
- no UI redesign.

Acceptance: build, unit tests, connected tests, emulator smoke showing Cash
with no wallets and a deletable Cash wallet.

### T03 — Profiles UX redesign

Owns:

- `ui/profiles/*` (screen, state, view model, text, sender picker if needed)
- `ui/components/SectionHeader.kt` (optional trailing action)
- `ui/AppRoot.kt` only for the new-card deep-link route (coordinate in handover)
- `androidTest/ui/profiles/ProfilesScreenTest.kt`,
  `ProfilesScreenshotTest.kt`
- `test/ui/profiles/ProfilesViewModelTest.kt`

Deliver:

- Profiles list = profiles only; Unassigned is not a row there.
- Profile detail in the fixed order with full sender ID, wallets heading + `+`,
  wallet rows with the full current billing cycle and transaction counts.
- Full-screen profile editor (single sender) and wallet editor (single
  override, cycle start/length fields, merge/delete).
- Route stack + system Back + deep link behavior.
- Empty/loading/error states; light/dark/font-1.3 screenshots; Impeccable
  context/audit/polish pass.

Acceptance: build, unit tests, connected Compose tests, emulator E2E of
list → detail → add wallet → edit → delete; counts match the Transactions
feed; no raw SMS anywhere.

### T04 — Full-screen forms (merchants + categories)

Owns:

- `ui/merchants/*`, `ui/categories/*`
- corresponding `androidTest` and screenshot tests
- `docs/validation/v7-T04.md`

Deliver:

- merchant editor and category editor as full-screen form pages with top app
  bar, scrollable content, inline errors, and sticky save.
- no changes to confirmations, pickers, or the transaction filter sheet.
- inventory of every modal call site and a keep/convert decision.
- design screenshots light/dark/font-1.3; Impeccable pass.

Acceptance: build, unit tests, connected Compose tests, emulator smoke showing
both editors fill the screen and Back cancels.

### T05 — Dashboard data layer

Owns:

- `data/local/TransactionDao.kt` (dashboard queries after T02 is merged)
- `data/repository/DashboardRepository.kt` (+ Hilt binding)
- `domain/dashboard/*`
- `ui/dashboard/DashboardUiState.kt`, `DashboardViewModel.kt`
- `test/domain/dashboard/*`, `test/data/repository/Dashboard*`,
  `test/ui/dashboard/DashboardViewModelTest.kt`

Deliver:

- D8 aggregation queries, date buckets, currency list, budget summary.
- pure range presets/default currency/granularity.
- ViewModel states: loading, error, empty, summary, trend, categories, top
  categories, budgets.
- tests for exclusions, profile/unassigned filters, date half-open windows,
  currency, empty data, month/year boundaries, budget standing.

Acceptance: build + unit/Room tests; aggregation values match seeded fixture
transactions; no UI screen yet (placeholder stays until T06).

### T06 — Dashboard UI and shell wiring

Owns:

- `ui/dashboard/DashboardScreen.kt` + new dashboard components
- `ui/AppRoot.kt` / `MainActivity.kt` dashboard wiring
- `androidTest/ui/dashboard/*`, `androidTest/ui/AppShellTest.kt`
- `androidTest/ui/transactions/*` only if shell signatures change

Deliver:

- real Dashboard per §9.3, including filter sheet, Canvas trend chart,
  category band/legend, top categories, budget band, empty/loading/error.
- chip row + bottom sheet; profile picker reused.
- tap budget band opens the Budgets tab; no other navigation added.
- accessible text summaries and labels; no color-only meaning.
- light/dark/font-1.3 screenshots; Impeccable pass.

Acceptance: build, unit tests, connected Compose tests, emulator E2E on
`emulator-5554`; dashboard totals equal a manual sum of fixture rows; filters
change the total; empty state works; no crash.

### T07 — Integration, E2E, docs

Owns:

- merge order, conflict resolution, final gates
- `docs/DESIGN.md`, `docs/PRODUCT.md` (only if scope text changes),
  `docs/PHASES.md`, `docs/DECISIONS.md`
- `docs/validation/v7-e2e.md`, `docs/validation/v7-run-ledger.md`,
  `docs/handover/orchestrator-v7.md`
- README/test-plan updates if commands changed

Deliver:

- merge T01/T04 → T02 → T03/T05 → T06; rerun build + unit + connected + smoke
  after every merge.
- update DESIGN.md: Profiles detail/editor model, single sender, Cash without
  wallets, full-date billing, full-screen form rule, Dashboard section.
- run the E2E scenario in §13 and record exact commands/results, screenshots,
  and privacy grep.
- close the v6 follow-ups that this round resolves; leave the rest listed.

Acceptance: all gates green; four locked fixtures pass; no raw SMS in logcat,
notifications, or sync; emulator screenshots for every redesigned surface.

## 12. Worktree, branch, and handover protocol

- Integration base: `master` at the accepted T00 commit. Feature branches:
  `v7/T01-billing-dates`, `v7/T02-profile-data`, `v7/T03-profiles-ux`,
  `v7/T04-fullscreen-forms`, `v7/T05-dashboard-data`,
  `v7/T06-dashboard-ui`, `v7/T07-integration`.
- Each independent task gets a worktree under
  `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v7-Txx-*`.
  Dependent tasks are based on the integration branch **after** their
  dependency is merged.
- Only the owned paths may be edited. A needed shared change is requested in
  the task handover instead of edited in another task's files.
- At ~150k tokens: write `docs/handover/v7-Txx.md` with complete, files
  changed, exact commands/results, remaining work, blockers; commit WIP.
  Hard stop at 200k. The next agent continues that same worktree.
- Emulator lock: hold `%TEMP%\opencode\emulator-5554.lock` around connected and
  smoke runs. Always set `$env:ANDROID_SERIAL = "emulator-5554"`. Never install
  two worktrees at once.

## 13. Validation gates

Every task:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
$env:ANDROID_SERIAL = "emulator-5554"
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task v7-Txx
```

UI tasks additionally produce Compose tests and screenshots for light, dark,
and font scale 1.3, and run the Impeccable context/audit/polish pass.

Data tasks additionally run the SQLCipher migration test and the four locked
CIB/HSBC fixtures.

Final E2E scenario:

1. Fresh install: Cash profile with zero wallets; CIB/HSBC profile groups;
   Dashboard empty state.
2. Profiles: create a bank profile with one sender; add a debit wallet and a
   credit wallet with a cycle start day and length; verify full-date labels.
3. Send the four locked fixtures plus one unknown-sender SMS; verify routing,
   auto-create behavior, and wallet transaction counts.
4. Add an override sender to one wallet and verify it wins over the profile
   sender.
5. Dashboard: verify total spend, income line, category breakdown, trend, top
   categories, and budget status against the fixture rows; change profile,
   date range, and currency filters; verify the removal of a filter chip.
6. Manual entry and Review approval still create rows that increment wallet
   counts and dashboard totals.
7. Open merchant and category editors: each is full screen; delete/merge
   confirmations remain dialogs; the transaction filter remains a bottom sheet.
8. Verify dark theme, font scale 1.3, one-handed reach, system Back, and no
   `FATAL EXCEPTION`; grep logcat/sync payloads for raw SMS bodies.

## 14. Risks

| Risk | Mitigation |
| --- | --- |
| Billing migration loses cycle data | explicit v5→v6 migration test with closing 20/25 and month-end dates; no destructive fallback |
| Billing fields drift from the derived cycle | always recompute the current cycle in display, editor preview, and filters; tests across month/year boundaries |
| Single-sender enforcement breaks the picker | service tests plus a UI test for add/replace/remove and duplicate errors |
| Cash with zero wallets breaks manual entry defaults | manual entry already resolves Cash by id/group; add a test for "Cash profile, no wallet" saving as Unassigned or Cash row per existing rule (record the chosen behavior in T02) |
| Profiles route stack conflicts with the shell back stack | route state owned inside the Profiles destination; AppShell keeps one subpage; tests for Back from each level |
| Dashboard aggregation double-counts transfers/cash | D8 predicate in one shared SQL seam; tests for transfer and cash-withdrawal rows |
| Multi-currency dashboard is misleading | currency filter with one currency at a time; income/spend never mixed across currencies |
| Task overruns 200k | pre-split tasks, 150k handover, orchestrator resumes in a fresh session |

## 15. Manual-entry default with zero Cash wallets

Product sign-off needed only if the current code assumes `profile-cash` exists.
T02 must verify `TransactionEditorOptions` / `TransactionCreateDraft` and:

- prefer the Cash group's wallet when one exists,
- otherwise leave the profile Unassigned (manual rows are allowed to have no
  profile), rather than auto-creating a wallet.

This preserves V7-D5 (no wallet by default) and avoids invisible writes. The
decision and test are recorded in `docs/validation/v7-T02.md`.
