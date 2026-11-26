# v7 E2E — Profiles UX, full-screen forms, billing dates, Dashboard

Date: 2026-11-27
Device: `emulator-5554` (`expenses_api34`, API 34)
Branch: `master` (integration)
APK: `app/build/outputs/apk/debug/app-debug.apk`
Final app-code commit before docs: `94f95da` plus the T07 docs commit.

## Final gates

| Gate | Result |
| --- | --- |
| `scripts/build.ps1` | PASS |
| `scripts/test.ps1` | PASS — 924 tests, 0 failed |
| `scripts/connected-test.ps1` | PASS — 149 tests, 1 skipped (local model), 0 failed |
| `scripts/emulator-smoke.ps1 -Task v7-final` | PASS |
| Four locked CIB/HSBC fixtures | PASS in `FixtureParsingTest`; also injected on device |
| `logcat` raw-body/PII grep | none |
| `FATAL EXCEPTION` | none |

## Scenario

### 1. Fresh install and Profiles

The connected run uninstalls the app, then the smoke script installs a fresh
debug APK. Settings → Profiles showed:

- Cash — `Cash · No wallets`
- Commercial International Bank (CIB) — `Bank · 1 wallet` after the first CIB
  SMS (later 3)
- HSBC Egypt — `Bank · 1 wallet`
- Unassigned — `0 transactions without a profile`

Opening CIB showed the fixed order: Profile name, Type, Sender ID, Wallets
(`+`), then wallet rows. A wallet row showed type, masked last-4, count, and
badges. No wallet rows appeared on the Profiles list. See
`profiles-list.png`, `profile-detail-cib.png`, `cib-detail-final.png`.

### 2. SMS permission and four fixtures

A fresh install has no runtime `RECEIVE_SMS`; the E2E granted it with
`pm grant com.expensetracker android.permission.RECEIVE_SMS` (the in-app
disclosure/flow is covered by Compose/ViewModel tests and the earlier v5 E2E).

`scripts/send-sms.ps1` was fixed during this run:

- fixture bodies are read as UTF-8 through .NET, and
- the console output encoding is forced to UTF-8 before `adb emu sms send`.

Without that, Arabic fixtures were mangled by Windows PowerShell; the mangled
attempts were rejected from the review queue. With the fix, all four fixtures
were injected:

| Fixture | Result |
| --- | --- |
| CIB credit 4017, EGP 87.21 | Low confidence 60% → approved in Review |
| CIB InstaPay 3248, EGP 200.00 | Auto-saved; category Transfer |
| CIB debit 4816, EUR 261.16 | Low confidence 60% → approved in Review |
| HSBC credit 9701, EGP 179.99 | Auto-saved; Subscriptions |

The feed then showed 4 transactions across 25/23/21/19 November 2026.

### 3. Wallet counts and billing dates

After ingestion, CIB had 3 wallets (3248, 4017, 4816), each with
`1 transaction`; HSBC had one wallet with `1 transaction`; Cash stayed at zero
and Unassigned stayed at 0. Opening CIB 4017 and setting
`Closing date 20 Nov 2026` / `Due date 25 Nov 2026` saved successfully; the
detail then showed `Closes 20 Dec 2026 · due 25 Dec 2026` (the current cycle)
and the `Needs setup` badge disappeared. See `billing-dates-detail.png`.

### 4. Dashboard

Default filter (This month, All profiles, EGP), 1–27 Nov 2026:

- Total spend **EGP 267.20** = 87.21 shopping + 179.99 subscriptions.
- 2 debit transactions; the 200.00 transfer was excluded by D8.
- Income **EGP 0.00**, shown separately.
- Trend peak 23 Nov 2026 at EGP 179.99; summary total 267.20.
- Category breakdown: Subscriptions 67% / EGP 179.99, Shopping 33% / EGP 87.21.
- Top categories repeated the same values with ranks 1 and 2.
- Budgets: quiet “No budgets in this currency yet” line; no fake progress bar.

Filter checks:

- Profile = CIB 4017 → **EGP 87.21**, 1 transaction, Shopping 100%.
- Clear → **EGP 267.20**.
- Currency = EUR → **EUR 261.16**, 1 transaction, Other 100%, peak 21 Nov 2026.
- Clear filters → EGP 267.20 again.

See `dashboard-egp.png`, `dashboard-categories.png`, `dashboard-eur.png`, and
`dashboard-egp-final.png`.

### 5. Review and privacy

- The two low-confidence fixtures were approved; parsed fields only were
  visible in the queue.
- The raw body appeared only in the review detail, as required.
- The two mangled attempts were rejected through the confirmation dialog.
- Review queue ended empty.
- `adb logcat -d` contained no fixture body phrases, merchant names, or
  Arabic PII; no `FATAL EXCEPTION`.

## Screenshots

`docs/validation/v7-final/`:

- `smoke.png`
- `profiles-list.png`
- `profile-detail-cib.png`
- `cib-detail-final.png`
- `billing-dates-detail.png`
- `dashboard-egp.png`
- `dashboard-categories.png`
- `dashboard-eur.png`
- `dashboard-egp-final.png`

Feature-task screenshots remain under `docs/validation/v7-T03/`,
`docs/validation/v7-T04/`, and `docs/validation/v7-T06/`.

## Known limitations

- Dashboard shows one currency at a time; no exchange conversion.
- Sync was not exercised in this E2E (no server configured); sync behavior is
  covered by the existing MockWebServer/integration suites.
- The local-model instrumentation test remains skipped because the model is not
  downloaded on the emulator.
- Instrumented Arabic SMS injection depends on UTF-8 console settings; the
  script now sets them, and the four fixture unit tests remain authoritative.
