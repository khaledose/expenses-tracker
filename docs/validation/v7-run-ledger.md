# v7 run ledger

Updated 2026-11-26. Each task ran in its own worktree and was merged into
`master` / `v7/integration` with `--no-ff` after its gates.

| Task | Branch | Worktree | Head commit | Merged as | Gates |
| --- | --- | --- | --- | --- | --- |
| T00 plan + baseline | `master` | main checkout | `a2d1c33` | — | build, unit, 119 connected, smoke |
| T01 schema v5 + billing dates | `v7/T01-billing-dates` | `v7-T01-billing-dates` | `9a3898f` | `c3e4a21` | build, 860 unit, 125 connected, migration PASS, smoke |
| T04 full-screen forms | `v7/T04-fullscreen-forms` | `v7-T04-fullscreen-forms` | `1429993` | first T04 merge | build, unit, 124 connected, smoke, screenshots |
| T02 profile data | `v7/T02-profile-data` | `v7-T02-profile-data` | `7d6237e` | `e40b0b0` | build, 867 unit, 125 connected, smoke, fresh install |
| T05 dashboard data | `v7/T05-dashboard-data` | `v7-T05-dashboard-data` | `30400e0` | `f6f161e` | build, 914 unit/Room, 125 connected, smoke |
| T03 profiles UX | `v7/T03-profiles-ux` | `v7-T03-profiles-ux` | `2246607` | `cc3726e` | build, 875 unit, 132 connected, smoke, 12 screenshots, manual E2E |
| T06 dashboard UI | `v7/T06-dashboard-ui` | `v7-T06-dashboard-ui` | `b13a762` | `94f95da` | build, 924 unit, 149 connected, smoke, 6 screenshots |
| T07 integration/E2E/docs | `master` | main checkout | final docs commit | — | build, 924 unit, 149 connected, smoke, four-fixture E2E, privacy grep |

## Notes

- The emulator AVD was asleep during the first baseline connected run, causing
  `AppShellTest` activity launches to fail. `scripts/connected-test.ps1` and
  `scripts/emulator-smoke.ps1` now wake/unlock it and set stay-on.
- T01's first migration test expected a tombstoned credit wallet to remain
  date-less while the migration backfilled it. The migration now skips
  tombstones, matching its documented "live credit wallet" rule.
- T06's first device run exposed six Compose selector issues (merged band
  semantics, tag case, exact-vs-substring text). The final class passes 15/15.
- The emulator is serial. Do not run smoke/install while connected tests are
  active; that aborts instrumentation.

## Final evidence

See `docs/validation/v7-e2e.md` and `docs/handover/orchestrator-v7.md`.
