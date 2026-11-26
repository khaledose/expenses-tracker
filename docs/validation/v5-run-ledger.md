# v5 run ledger

Status values: `queued`, `running`, `blocked`, `review`, `merged`, `failed`.
A fresh orchestrator session must read this file before resuming.

| Task | Branch | Worktree | Base | State | Gates | Reviewer | Handovers |
| --- | --- | --- | --- | --- | --- | --- | --- |
| T00 Baseline + harness | `master` / `v5-baseline` | `D:\Projects\expenses-tracker` | `0d79d4e` | merged | build/test/connected PASS | orchestrator | 0 |
| T01 Core schema v2 | `v5/T01-schema` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T01-schema` | `0d79d4e` | merged | build/test/connected/smoke PASS | orchestrator | 0 |
| T02 Core repositories | `v5/T02-repositories` | absorbed into T01 | `0d79d4e` | closed | — | — | 0 |
| T03 Settings v2 | `v5/T03-settings` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T03-settings` | `0d79d4e` | merged | build/test/connected/smoke PASS | orchestrator | 0 |
| T04 Outbox/sync v2 | `v5/T04-sync` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T04-sync` | `a13bd2f` | merged | build/test/connected/smoke PASS; conflicts resolved | orchestrator | 0 |
| T05 Ingestion v2 | `v5/T05-ingestion` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T05-ingestion` | `ff65d71` | merged | build/test PASS; integration connected pending | orchestrator | 0 |
| T06 Review queue | `v5/T06-review` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T06-review` | `ea63b12` | merged | build/test/connected/smoke PASS; integration device gate pending | orchestrator | 0 |
| T07 App shell | `v5/T07-shell` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T07-shell` | `1ff4d25` | merged | build/test/connected/smoke PASS | orchestrator | 0 |
| T08 Notifications | `v5/T08-notifications` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T08-notifications` | `1ff4d25` | merged | build/test/connected/smoke PASS | orchestrator | 0 |
| T09 Banks & profiles | `v5/T09-profiles` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T09-profiles` | `229b709` | merged | build/test + integration connected (75 tests) + smoke PASS | orchestrator | 0 |
| T10 Categories | `v5/T10-categories` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T10-categories` | `229b709` | merged | build/test + integration connected (75 tests) + smoke PASS | orchestrator | 0 |
| T11 Feed v2 | `v5/T11-feed` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T11-feed` | `579dc61` | merged | build/test + full integration connected (51 tests) + smoke PASS | orchestrator | 0 |
| T12 Manual entry | `v5/T12-manual` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T12-manual` | `b078329` | ready to merge | build/test/connected (84 tests)/smoke PASS | orchestrator | 0 |
| T13 Budgets | `v5/T13-budgets` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T13-budgets` | `6850297` | merged | build/test/connected/smoke PASS | orchestrator | 0 |
| T08b New-card bridge | `v5/integration` | main checkout | `ea63b12` | merged | build/test PASS | orchestrator | 0 |
| T14 Billing/invoice | `v5/T14-billing` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T14-billing` | `b078329` | ready to merge | build/test/connected (80 tests)/smoke PASS | orchestrator | 0 |
| T15 CSV/data | — | — | — | withdrawn | CSV import/export removed | — | 0 |
| T16 Settings pages | `v5/T15-settings` | `C:\Users\khaledose\.local\share\opencode\worktree\2bfef7\v5-T15-settings` | `b078329` | ready to merge | task id T15; build/test/connected (86 tests)/smoke PASS | orchestrator | 0 |
| T17 Dashboard | `v5/T17-dashboard` | TBD | `v5/integration` | queued | — | — | 0 |
| T18 Integration/E2E | `v5/T18-e2e` | TBD | `v5/integration` | queued | — | — | 0 |
| T19 Docs/release | `v5/T19-docs` | TBD | `v5/integration` | queued | — | — | 0 |

## Orchestrator notes

- Baseline: `docs/validation/baseline.md`.
- Blocking decisions D1–D10: `docs/REQUIREMENTS_V5_PLAN.md` §3.1.
- Emulator: `emulator-5554` only; validation is serial.
