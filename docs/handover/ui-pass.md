# UI pass — handover

Branch: `ui/pass`, merged to `master` and pushed. Goal: one calm, engineered
Material 3 ledger. No new features, no new screens, no raw SMS outside Review
detail.

## Contract (kept)

- Gutter 16 dp everywhere, including Dashboard sections and charts.
- Rows: 56 dp settings/list/hub, 72 dp feed/review; composite rows grow with
  their content.
- Form: full-screen, 16 dp gutters, 16 dp field gap, sticky 64 dp save bar with a
  hairline divider, 48 dp minimum control, 12 dp button radius.
- Icons: 24 action, 20 inline status, 16 chip/close, 32 progress.
- Sections: `titleSmall`, 16 dp gutter, at most one short line.
- Actions: one filled primary per screen, outlined secondary, text tertiary.
- Status: text + color, never color alone. Existing test tags and behaviour kept.

## What shipped, per phase

**Phase 1 — primitives.** `ui/theme/Dimens.kt` (`AppDimens`) and
`ui/components/{AppFormScreen,AppSaveBar,AppSection,AppButton,AppListRow}.kt`.
Transaction editor, budget form, merchant editor, category form, profile editor,
wallet editor, and the Dashboard section headers use the shared shell/bar.

**Phase 2 — layout and rows.** Settings hub, Profiles, Merchants, Categories,
Review queue, Sync status, SMS access, and Budgets rows moved onto the shared row
system; Dashboard chart/section alignment fixed and the visible trend-summary
paragraph removed (semantics kept); content bottom padding added so sticky save
bars never sit on the last field; one selected-chip treatment across
Transactions, Dashboard, SMS, and Parser.

**Phase 3 — copy.** Settings hub is labels only; Parser keeps one privacy line;
wallet/profile editors drop restating helper paragraphs (ranges stay in labels);
Budgets drops the header disclaimer and per-row "Alert at N%"; Dashboard states
D8 in one line; Review detail is one flat status row; profile rows read
`Type · N wallets` + sender; Review queue is title, meta, status with full dates.

**Phase 4 — verify.** Findings fixed in this phase:

1. `TransactionsScreenshotTest` seeded the previous invoice cycle as
   `21 Oct - 20 Nov`, contradicting the full-date rule. Fixture is now
   `21 Oct 2026 - 20 Nov 2026`.
2. The font-1.3 captures for the Dialog-hosted forms (transaction editor,
   merchant editor, category form/delete) were byte-identical to their 1.0
   shots: a `Dialog` reads `fontScale` from the activity configuration, not the
   test's `LocalDensity`. Those shots now have separate 1.3-only tests guarded by
   a JUnit assumption, so a normal run skips instead of overwriting them, and the
   real 1.3 files were recaptured with the system font scale at 1.3 (command in
   the validation README).
3. On-device check of the wallet editor showed the section header "Sender
   override" immediately followed by a second "Sender override" label above "No
   override" (same for "Sender ID" in the empty profile editor). `ProfileValueRow`
   now takes an optional label and both empty states omit the duplicate.

**Phase 5 — button unification.** Every filled and outlined action in the feature
UI now uses `AppButton`/`AppOutlinedButton` at the 12 dp ledger shape (26 call
sites): Parser, Sync server, SMS access, Notifications, Data management (error
colours preserved), the filter sheets, Budgets pickers, CategoryPicker,
ProfilePicker, SenderPicker, Review category, and “Load more”. Chips stay pills;
IconButton, SegmentedButton, Checkbox, Switch, RadioButton, and dialog text
actions stay Material defaults. Screenshot evidence was refreshed after the
sweep.

Accepted, not changed:

- `dashboard_dark.png` and `dashboard_categories_dark.png` are byte-identical:
  at normal font both scroll anchors fit one viewport. Kept as anchors.
- Profile/wallet editors keep the bottom dock visible because they live inside
  the tab's navigation stack; the device check shows one navigation inset on the
  save bar, not two.
- In harness captures of dialog forms the system status bar is dimmed by the
  dialog scrim. The real app check (Add transaction on `emulator-5554`) shows a
  legible status bar and no double top inset.

## Commands and results (final)

```powershell
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
# BUILD SUCCESSFUL — Finished 172 tests on expenses_api34(AVD) - 14
# 0 failed, 4 skipped (1 pre-existing local-LLM test + 3 large-font capture tests)

powershell -ExecutionPolicy Bypass -File scripts/build.ps1   # BUILD SUCCESSFUL
powershell -ExecutionPolicy Bypass -File scripts/test.ps1    # BUILD SUCCESSFUL
# 120 unit suites, 964 tests, 0 failures, 0 errors, 0 skipped

powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task ui-pass
# EMULATOR_SMOKE_PASS task=ui-pass serial=emulator-5554
```

Screenshot evidence was pulled from
`/sdcard/Android/data/com.expensetracker/files/` into
`docs/validation/ui-pass/` (see the README there): 76 PNGs (74 suite captures,
`smoke.png`, and one device shot of the fixed empty-override state).

## Residual issues

- No budget-form screenshot exists in the suite; the form is covered by
  `BudgetsScreenTest` assertions, not by a capture.
- Profile/pair detail rows use ` - ` between cycle dates while `DESIGN.md`
  writes an en dash; the app is internally consistent, so it was left alone.
- Text-only actions remain Material `TextButton`s: they have no visible fill or
  outline, so the 12 dp button shape does not apply. They keep the existing
  minimum touch targets.
- `git diff --check` is clean; the only whitespace warnings are the repo's
  existing CRLF notices.
- `.opencode/skills/impeccable/*`, `.agents/skills/ponytail`, and
  `skills-lock.json` are the requested tooling update and are included.

## Branch state

`ui/pass` is merged to `master` and pushed to `origin`, including the refreshed
`docs/validation/ui-pass/` evidence. The implementation lives in the shared
components under `ui/components` and `ui/theme/Dimens.kt`; 130 files changed
across the pass.
