# Requirements v6 — Profiles hierarchy and Merchants

Status: **implemented and validated**, 2026-11-26. Final evidence:
`docs/validation/v6-e2e.md`.

Baseline: `v5/integration` at the checkpoint commit containing the T09
sender-picker work. Baseline gates on `emulator-5554`:

| Gate | Result |
| --- | --- |
| `scripts/build.ps1` | PASS |
| `scripts/test.ps1` | PASS |
| `scripts/connected-test.ps1` | PASS (102 tests, 1 skipped: local model not downloaded) |
| `scripts/emulator-smoke.ps1 -Task v6-baseline` | PASS |

Final v6 integration gates:

| Gate | Result |
| --- | --- |
| `scripts/build.ps1` | PASS |
| unit tests | PASS |
| connected tests on `emulator-5554` | PASS — 118 tests, 1 skipped, 0 failed |
| `scripts/emulator-smoke.ps1 -Task v6-final` | PASS |
| Profiles/Merchants manual E2E | PASS |

## 1. Locked product decisions

1. **Two levels.** A top-level **Profile** represents Cash, a bank, a mobile
   wallet, or another account. Child **Wallets/Cards** represent the actual
   instrument a transaction belongs to.
2. Non-cash profiles own **one or more global sender IDs**. Each wallet may have
   **at most one sender override**, which wins over the profile's global sender.
3. **Merchant category wins on new automatic rows.** The first transaction seeds
   the merchant category. Editing a single transaction does not rewrite the
   merchant. Changing the merchant in Settings → Merchants affects future rows.
4. Settings item **Banks & profiles** becomes **Profiles**. A new **Merchants**
   item is added.

## 2. Schema v4

Keep `profiles` as the wallet level so existing transaction references and sync
payloads stay stable. Add the parent group above it.

### `profile_groups` (new)

```
id TEXT PK
type TEXT NOT NULL          -- CASH | BANK | MOBILE_WALLET | OTHER
name TEXT NOT NULL
bankId TEXT NULL            -- internal parser bank; null for Cash/sender-less
autoCreated INTEGER NOT NULL
needsSetup INTEGER NOT NULL
createdAt INTEGER NOT NULL
updatedAt INTEGER NOT NULL
deletedAt INTEGER NULL
```

Indices: `type`, `bankId`, `deletedAt`.

### `profile_sender_overrides` (new)

```
id INTEGER PK AUTOINCREMENT
profileId TEXT NOT NULL     -- wallet id
sender TEXT NOT NULL
normalizedSender TEXT NOT NULL UNIQUE
```

Index `profileId`. Global senders stay in the existing `bank_senders` table,
using the group's internal bank. Sender uniqueness is enforced across
`bank_senders` and `profile_sender_overrides` by the management service.

### `merchants` (new)

```
id TEXT PK
name TEXT NOT NULL
normalizedName TEXT NOT NULL UNIQUE
alias TEXT NULL
categoryId TEXT NOT NULL
createdAt INTEGER NOT NULL
updatedAt INTEGER NOT NULL
deletedAt INTEGER NULL
```

Indices: `categoryId`, `deletedAt`.

### Changed

- `profiles`: add non-null `groupId`; rebuild the table in migration. Keep
  `ProfileType` as the wallet type (`CASH`, `DEBIT`, `CREDIT`, `PREPAID`,
  `WALLET`, `UNSPECIFIED`).
- `transactions`: add nullable `merchantId` + index. Keep `merchant` and
  `merchantNormalized`.
- `bank_senders`: retained as the global-sender table for the group's bank.

### Migration v3 → v4

1. Create the three new tables.
2. Seed `profile-group-cash` with type `CASH`.
3. Create one `BANK` group per existing bank, linked to that bank.
4. Create `MOBILE_WALLET` / `OTHER` groups for orphan wallets (profiles with no
   live bank), one group per orphan.
5. Rebuild `profiles` with `groupId` and assign every wallet.
6. Backfill merchants from existing transactions by `merchantNormalized`; use
   the latest spelling as `name`, the most recent non-null `categoryId` (or
   `category-other`), and attach `merchantId` to every row.
7. Export schema 4. No destructive fallback.

### Sender routing

1. Wallet override match → exact wallet, forced profile.
2. Global group sender (`bank_senders`) → bank → group; last-4 selects/creates
   a wallet inside the group.
3. Legacy bank sender → same as global.

No last-4 with a group sender: use the single null-last-4 wallet; if auto-create
is on, create/use an `Account` wallet; if several null-last-4 wallets exist,
leave Unassigned.

Auto-create off: only existing sender bindings and wallets are used; unknown
cards stay Unassigned.

## 3. UI

### Settings → Profiles

- Label **Profiles**, screen tag `screen_profiles`.
- Order: Cash, Banks, Mobile wallets, Other.
- Group header row: type, sender count, wallet count, badges.
- Wallet rows underneath: type, masked last-4, override indicator, setup state.
- Group editor: name, type, multiple global senders, inbox picker. Cash hides
  senders. Delete blocked while wallets exist; Cash cannot be deleted.
- Wallet editor: name, type, last-4, one optional sender override, credit
  closing/due days. Delete moves transactions to Unassigned. Merge is restricted
  to wallets in the same group.
- Cash supports multiple wallets; keep at least one.

### Settings → Merchants

- New destination, screen tag `screen_merchants`.
- Searchable flat list; primary text is alias if present, otherwise name; raw
  name shown when an alias exists; category and transaction count.
- Edit dialog: read-only name, alias, category picker.
- No delete in this round. Category deletion moves merchants to the destination
  category before deleting.
- Empty state explains that merchants appear automatically from transactions.

### Transactions

- Feed and editor display alias if present, otherwise the merchant name.
- Raw merchant remains stored for sync.
- Manual entry pre-fills a known merchant's category; an explicit manual category
  choice wins for that row without rewriting the merchant mapping.
- New automatic rows use an existing merchant's category.

## 4. Task graph

| Wave | Task | Depends on | Parallel agents |
| --- | --- | --- | --- |
| 0 | Baseline checkpoint | — | orchestrator |
| 1 | T01 Schema v4 + core seams | baseline | 1 |
| 2 | T02 Profiles services + UI | T01 | 3 |
| 2 | T03 Ingestion + sender routing | T01 | 3 |
| 2 | T04 Merchant write path + feed | T01 | 3 |
| 3 | T05 Merchants UI | T04 | 2 |
| 3 | T06 Settings wiring + design | T02, T04 | 2 |
| 4 | T07 Integration, E2E, docs | all | 1 + orchestrator |

## 5. Task briefs

### T01 — Schema v4 + core seams

Owns `data/local/*`, new domain models, raw repositories (`ProfileGroup`,
`ProfileSenderOverride`, `Merchant`), `SeedData`, `DatabaseSeeder`, `Migrations`,
schema export, `DataReset`.

Deliver:

- the schema and migration above
- group-aware `ProfileRepository.findOrCreate` by group + last-4
- sender-route resolution seam for ingestion
- `BankRepository.ensureAutoCreatedBank` also creates the `BANK` group
- internal bank creation for sender-bearing mobile-wallet/other groups
- updated fixtures/tests without weakening assertions
- v3→v4 SQLCipher migration test with Cash, bank card, transaction, merchant

No UI, no ingestion behavior change, no sync endpoint change.

### T02 — Profiles services + UI

Owns `ui/profiles/*`, `ProfileManagementService`, new group management service,
`ui/components/ProfilePicker`, profile tests.

Deliver group/wallet CRUD, senders, override, Cash wallets, setup states,
delete/merge rules, Profiles list/editors, two-level picker, tests.

Do not wire Settings; T06 owns it.

### T03 — Ingestion + sender routing

Owns `ingest/*`, `data/config/BankResolver.kt`, sender lookup.

Deliver override → global → legacy routing, forced wallet, group + last-4
matching, atomic unknown-sender group creation, auto-create off behavior, no
last-4 fallback, tests including the four fixtures.

### T04 — Merchant write path + feed

Owns transaction repository/editor/review approval/category management, merchant
DAOs already created by T01, transaction domain/write models, feed formatter and
transaction text.

Deliver merchant creation in every transaction write, category precedence, alias
display, edit behavior, category-delete reassignment, data reset, tests.

### T05 — Merchants UI

Owns `ui/merchants/*` and merchant UI tests. Deliver searchable list, alias and
category editing, states, light/dark/font-1.3 screenshots.

### T06 — Settings wiring + design

Owns Settings hub/destination, `AppRoot`, shell/settings tests, `DESIGN.md`.
Rename `BANKS_PROFILES` → `PROFILES`, add `MERCHANTS`, wire both screens, update
design system sections.

### T07 — Integration, E2E, docs

Merge in dependency order, rerun gates after each merge, run the emulator E2E,
update project docs and validation evidence.

## 6. Rules for every agent

- Read `AGENTS.md`, this file, `PRODUCT.md`, `DESIGN.md`, then owned code/tests.
- Work only in the assigned worktree and owned paths.
- Never log, display, or sync raw SMS bodies, sender overrides, last-4, keys, or
  tokens.
- Minor units, `java.time`, `Africa/Cairo`.
- Add tests for every branch.
- UI tasks load the Impeccable skill and run context/audit/polish.
- At ~150k tokens, write `docs/handover/v6-Txx.md`, commit WIP, and stop.
  Hard cap 200k; a fresh agent continues from the handover.
- Emulator validation is serial: only one worktree uses `emulator-5554` at a
  time. Set `ANDROID_SERIAL=emulator-5554`; otherwise Gradle may pick the
  physically connected phone.

## 7. Validation

Per task:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
$env:ANDROID_SERIAL="emulator-5554"
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task v6-Txx
```

Plus four locked fixtures, migration tests, privacy grep, Impeccable pass, and
`docs/validation/v6-Txx.md`.

## 8. E2E scenario

1. Fresh install: Cash group + wallet, CIB/HSBC groups.
2. Create a Mobile wallet profile with a global sender; add a wallet with an
   override sender.
3. Send SMS from the global sender and from the override; verify routing.
4. Inject the four locked fixtures; verify exact parsing.
5. Save a transaction for a merchant, edit alias/category, send another SMS from
   the same merchant; verify automatic category and alias display.
6. Assert no raw SMS in logcat or sync and no crash.
