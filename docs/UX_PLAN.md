# UX Overhaul — Task Split

Source of truth for visuals: `PRODUCT.md` and `DESIGN.md`.
Work is split so each subagent owns a non-overlapping file set and can be
accepted/rejected independently.

## T1 — Design system foundation

Owner files:
- `app/src/main/java/com/expensetracker/ui/theme/Color.kt`
- `app/src/main/java/com/expensetracker/ui/theme/Theme.kt`
- `app/src/main/java/com/expensetracker/ui/theme/Type.kt` (new)
- `app/src/main/java/com/expensetracker/ui/theme/Shape.kt` (new)
- `app/src/main/res/drawable/ic_*.xml` (new icons only)
- `app/src/main/java/com/expensetracker/ui/components/` (new shared UI)

Done when: full light/dark M3 scheme, M3 type scale with a tabular amount style,
shape scale, authored vector icons, shared `AmountText` / `StatusText` /
`SectionHeader` primitives, and the module builds.

## T2 — Feed performance and filter sheet

Owner files:
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionsScreen.kt`
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionFilterSheet.kt` (new)
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionFeedFormatter.kt` (new)
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionsUiState.kt`
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionsText.kt`
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionsViewModel.kt`
- `app/src/test/java/com/expensetracker/ui/transactions/` (new/updated tests)

Done when: top app bar, compact date-grouped rows, precomputed display rows,
automatic pagination, filter bottom sheet at partial height, active filter chips,
empty state with Settings affordance, and `TransactionsViewModelTest` plus new
formatter tests pass.

## T3 — Full-screen transaction editor

Owner files:
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionEditScreen.kt` (new)
- `app/src/main/java/com/expensetracker/ui/transactions/TransactionEditDraft.kt`
- minimal wiring in `TransactionsScreen.kt` (replace the dialog call)
- `app/src/test/java/com/expensetracker/ui/transactions/TransactionEditParserTest.kt`

Done when: the editor fills the screen, uses date/time pickers, segmented
controls, a sticky save bar, keeps the existing tags, and tests pass.

## T4 — Settings and app shell

Owner files:
- `app/src/main/java/com/expensetracker/ui/AppRoot.kt`
- `app/src/main/java/com/expensetracker/ui/settings/SettingsScreen.kt`
- `app/src/main/java/com/expensetracker/ui/settings/SettingsText.kt`
- `app/src/test/java/com/expensetracker/ui/settings/`

Done when: settings uses a top app bar, flat sections and dividers, concise copy,
no nested cards, the bottom dock uses the new theme, and settings tests pass.

## T5 — Emulator validation

Orchestrator-only. Build, unit tests, install, seed SMS, capture light/dark/
filter/editor/settings screenshots, compare `gfxinfo` jank before/after, check
font scale 1.3, restore emulator settings.

## Handover

If a session approaches 200k tokens, stop feature work and write
`docs/handover/ux-<task>.md` with changed files, command results, remaining work,
and blockers before ending.

## Results (T1–T5 complete)

| Task | State | Evidence |
| --- | --- | --- |
| T1 design foundation | complete | Full light/dark M3 palette, typography with tabular amounts, shapes, 11 authored vectors, shared components. Build green. |
| T2 feed + filters | complete | Date-grouped 72 dp rows, preformatted feed on IO, automatic pagination, half-screen filter sheet, active chips, empty states. Build/tests green. |
| T3 full-screen editor | complete | Full-screen dialog, segmented controls, Material date/time pickers, sticky save bar, inline validation. Build/tests green. |
| T4 settings + shell | complete | Pinned Settings app bar, flat sections, concise copy, status row, themed dock. Build/tests green. |
| T5 emulator validation | complete | Installed on `emulator-5554`; light/dark, font scale 1.3, filter sheet, custom range, empty state, editor, save, and validation exercised. |

### Measured scroll improvement (debug build, SwiftShader emulator)

| Metric | Before | After |
| --- | --- | --- |
| Row height | ~190 dp | 72 dp |
| Rows per screen | ~2.5 | ~9 |
| Median frame | 25 ms | 20–21 ms (13–14 ms warm) |
| 90th percentile | 36 ms | 32 ms |
| 99th percentile | 73 ms | 48–65 ms |
| Janky frames | 9.7 % | 5.4–6.4 % |

The emulator uses SwiftShader (software GL), so absolute frame times are worse
than on hardware. The median is at or near the 60 Hz budget, and row density
more than tripled.

### Final gates

- `scripts/build.ps1` — PASS.
- `scripts/test.ps1` — PASS (396 tests before the final label addition; re-run
  after the change).
- Emulator package: `com.expensetracker` on `emulator-5554`.
- No app crashes or `FATAL EXCEPTION` in logcat during the exercised flows.
