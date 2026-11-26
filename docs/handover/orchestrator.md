# Orchestrator handover — v5

## Current branch

- Integration: `v5/integration`
- Latest merge commit: `ca7d2af` (T10) + evidence `e535e76` + docs `b078329`
- Baseline tag: `v5-baseline`
- Main checkout: `D:\Projects\expenses-tracker`

## Merged and accepted

| Task | Evidence |
| --- | --- |
| T00 baseline + harness | baseline build/test/connected; tag `v5-baseline` |
| T01 schema v2 + repositories | build/test/connected/smoke; migration test |
| T03 settings v2 | build/test/connected/smoke |
| T05 dynamic ingestion | build/test/connected/smoke |
| T07 shell/settings hub | build/test/connected/smoke |
| T08 notifications | build/test/connected/smoke |
| T08b new-card bridge | build/test |
| T13 budgets | build/test/connected/smoke |
| T06 review queue | build/test/connected/smoke |
| T04 multi-entity sync | build/test/connected/smoke; integration conflicts resolved |
| T11 transactions feed | build/test/connected/smoke; integration conflicts resolved |
| T09 Banks & Profiles | build/test + full integration device gate |
| T10 Categories | build/test + full integration device gate; route unwired (T15) |

Integration build + unit tests are green. Post-T10 full device gate:
75 tests, 0 failures, 1 pre-existing local-model skip, smoke PASS
(`docs/validation/v5-post-T10-integration/`).

## Running

- **T12** manual entry/editor — **ready to merge**, branch `v5/T12-manual`,
  worktree `...\v5-T12-manual`; gates green (84 connected tests).
- **T14** billing/invoice — **ready to merge**, branch `v5/T14-billing`,
  worktree `...\v5-T14-billing`; gates green (80 connected tests).
- **T15** settings subpages — **ready to merge**, branch `v5/T15-settings`,
  worktree `...\v5-T15-settings`; gates green (86 connected tests). Deletes the
  legacy `SettingsScreen.kt` and wires all eight subpages, including Categories.

## Next tasks

1. Merge T14, then T12, then T15; resolve
   AppRoot/MainActivity/TransactionDao/TransactionsScreen/Settings conflicts
   carefully. T12 and T14 both touch the Transactions editor/filter; merge T14
   first. T15 deletes the legacy `SettingsScreen.kt` and replaces the Parser
   bridge, so merge it last.
2. Run the full integration build/unit/connected/smoke gate after each merge.
3. T16 dashboard after T14.
4. T17 full E2E, then T18 docs.
5. Close `docs/validation/v5-integration-followups.md`.

## Known follow-ups

`docs/validation/v5-integration-followups.md` is the live list. Highest priority:

- Wire immediate budget alerts after SMS persist, manual entry, and review
  approval.
- Wire review banner + queue/detail (T11 owns).
- Replace the temporary Parser settings bridge (T15 owns).
- Wire notification deep links (T15/T17).
- Re-queue transactions after profile/category merge/delete (T09/T10).
- Update existing seeded category purple rows to ink-green (T10).
- Full four-fixture + unknown-sender + review + manual + budget + sync E2E.

## Validation rules

- Read `docs/REQUIREMENTS_V5_PLAN.md` §7 before accepting.
- Every task: build, unit tests, connected tests, emulator smoke, Impeccable pass
  for UI, validation file with exact commands.
- Emulator is shared. Hold `%TEMP%\opencode\emulator-5554.lock` around
  connected/smoke. Never install concurrently; concurrent installs kill the
  instrumentation process and look like a test crash.
- Keep the display awake for Compose tests.
- Raw SMS only in the Review detail; never in feed/logs/notifications/sync.
- Money is minor units; `java.time` in `Africa/Cairo`.

## Worktrees

All v5 worktrees live under
`C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\`.
