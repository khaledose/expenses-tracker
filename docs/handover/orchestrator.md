# Orchestrator handover — v5

## Current branch

- Integration: `v5/integration`
- Latest merge commit: `579dc61` (T06) + docs commit `bd9a52c`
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

Integration build + unit tests are green. The last full integration connected
run was disrupted by concurrent installs from T04; rerun once T04 is idle.

## Running

- **T04** outbox v2 + profile/category sync —
  `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T04-sync`,
  branch `v5/T04-sync`.
- **T11** transactions feed v2 + review wiring —
  `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T11-feed`,
  branch `v5/T11-feed`.

## Next tasks

1. After T04: start T09 (Banks & Profiles) and T10 (Categories), using T04's
   `SyncOutboxWriter` for merge/delete/reassign requeue.
2. After T11: T12 manual entry/editor, T14 billing/invoice.
3. After T09/T10: T15 settings subpages and T16 dashboard.
4. T17 full E2E, T18 docs.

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
