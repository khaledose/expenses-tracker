# Orchestrator handover — v7

Status: active, 2026-11-26.

## Plan

`docs/REQUIREMENTS_V7_PROFILES_DASHBOARD.md` is the source of truth for v7
scope, schema v5, UI rules, task briefs, gates, and the E2E scenario.

## Baseline

- Main checkout: `D:\Projects\expenses-tracker`
- `master` = integration at `c3e4a21`
- `v7/integration` is fast-forwarded to the same commit.
- Baseline gates: build PASS, unit PASS, 119 connected (1 skipped) PASS, smoke
  PASS. Scripts now wake/unlock the AVD before device gates.

## Merged

| Task | Branch | Evidence |
| --- | --- | --- |
| T04 full-screen merchant/category forms | `v7/T04-fullscreen-forms` | 124 connected PASS, smoke PASS, screenshots in `docs/validation/v7-T04/` |
| T01 schema v5 + billing anchor dates | `v7/T01-billing-dates` | 125 connected PASS, migration test PASS, smoke PASS, evidence in `docs/validation/v7-T01.md` |
| T02 profile data behavior | `v7/T02-profile-data` | 125 connected PASS, smoke PASS, fresh-install evidence in `docs/validation/v7-T02/` |

Both merges are in `master`/`v7/integration`. Post-merge build + unit tests pass.
Post-T01 integration device gate: 125 connected tests, 1 skipped, 0 failed;
smoke PASS (`docs/validation/v7-post-T01/`).
Post-T02 integration device gate: 125 connected tests, 1 skipped, 0 failed;
smoke PASS (`docs/validation/v7-post-T02/`).

## Running

| Task | Worktree | Branch | State |
| --- | --- | --- | --- |
| T03 Profiles UX | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v7-T03-profiles-ux` | `v7/T03-profiles-ux` | agent running |
| T05 Dashboard data | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v7-T05-dashboard-data` | `v7/T05-dashboard-data` | agent running |

## Next

1. Review T03 and T05; run serial emulator gates for each.
2. Merge T03 and T05, then spawn T06 (Dashboard UI) from the merged base.
3. Then T07 (integration/E2E/docs).

## Emulator discipline

- Lock: `%TEMP%\opencode\emulator-5554.lock`.
- Always `$env:ANDROID_SERIAL = "emulator-5554"`.
- Never install two worktrees at once.
- Keep the display awake; `scripts/connected-test.ps1` now does this.

## Token protocol

Each task: at ~150k write `docs/handover/v7-Txx.md`, commit WIP, stop. Hard cap
200k. A fresh agent continues in the same worktree.
