# v6 Run Ledger

| Task | Branch | Base | State | Gates |
| --- | --- | --- | --- | --- |
| Baseline | `v6/integration` | `a31d88c` | merged | build/unit/connected/smoke PASS |
| T01 schema v4 | `v6/T01-foundation` | `0bad1eb` | merged `eb551aa` | build/unit/connected PASS |
| T03 ingestion routing | `v6/T03-ingestion` | `eb551aa` | merged `379227c` | build/unit/androidTest compile PASS |
| T04 merchant writes | `v6/T04-merchants-writes` | `eb551aa` | merged `6045eb2` | build/unit/androidTest compile PASS |
| T05 Merchants UI | `v6/T05-merchants-ui` | `6045eb2` | merged `328f794` | build/unit/androidTest compile PASS |
| T02 Profiles UI | `v6/T02-profiles` | `eb551aa` | merged `57328fa` | build/unit + Profiles device tests PASS |
| T06 Settings wiring | `v6/T06-settings` | `c610add` | merged `28618ce` | build/unit/androidTest compile PASS |
| T07 integration/E2E | `v6/integration` | all | complete | 118 connected tests, 1 skipped, 0 failed; smoke PASS; manual E2E PASS |

Final evidence: `docs/validation/v6-e2e.md`.
