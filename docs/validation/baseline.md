# Baseline validation — v5 planning

Date: 2026-11-26
Branch: `master` at `8200a70` plus uncommitted post-Phase-7 work
Device: `expenses_api34` / `emulator-5554`

## Commands

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
```

## Results

| Command | Result |
| --- | --- |
| `scripts/build.ps1` | `BUILD SUCCESSFUL in 22s` |
| `scripts/test.ps1` | `BUILD SUCCESSFUL in 2s` (tasks up-to-date) |
| `scripts/connected-test.ps1` | `BUILD SUCCESSFUL in 20s`; 8 tests finished, 1 skipped (`LocalLlmEngineInstrumentationTest.realEngineReturnsExtractableJsonForSyntheticMessage`, local model not downloaded) |

## Notes

- The working tree contains uncommitted post-Phase-7 work. T00 must commit it as
  the v5 baseline before creating worktrees.
- No app crash or `FATAL EXCEPTION` was reported by the connected run.
- The emulator uses API 34; `expenses_api34` is available and running.
