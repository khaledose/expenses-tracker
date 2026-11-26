# Orchestrator handover — v5

## Current branch

- Integration: `v5/integration`
- Latest merge commit: `7adbc64` (T15) + test fix `c29a428`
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
| T10 Categories | build/test + full integration device gate; route wired by T15 |
| T12 Manual entry | branch gates + full integration device gate |
| T14 Billing/invoice | branch gates + full integration device gate |
| T15 Settings subpages | branch gates + full integration device gate |

Integration build + unit tests are green. Full post-merge device gate on
`emulator-5554`: **99 tests, 0 failures, 1 pre-existing local-model skip**.
The app is installed on the physical SM-S908E (`R5CT21RWTFX`).

Important: `connectedDebugAndroidTest` targets every connected device. Run it
with `ANDROID_SERIAL=emulator-5554` and keep the phone out of the device list
for test runs. A dual-device run installed the test APK and reinstall cycle on
the phone, which cleared its local app data.

## Running

None.

## Next tasks

1. T16 dashboard (T11/T13/T14 are merged).
2. T17 full E2E across SMS ingestion, review, manual entry, budgets, invoice
   filter, sync, and restart.
3. T18 docs/release and close
   `docs/validation/v5-integration-followups.md`.
4. Re-verify the physical phone install without running connected tests.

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
