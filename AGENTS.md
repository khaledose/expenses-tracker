# Agent Working Agreement

This repository is an Android app: bank-SMS expense ingestion with an on-device or remote LLM parser, local encrypted storage, two-level profiles/merchant mappings/categories/budgets, and an outbox-based sync engine. The current product round is v8; see `docs/REQUIREMENTS_V8_POLISH.md`. The v7 baseline remains in `docs/REQUIREMENTS_V7_PROFILES_DASHBOARD.md`.

Read these first:

1. `PRODUCT.md` — product truth and v7 scope.
2. `DESIGN.md` — the Impeccable/Material 3 design system. Every UI change must align with it.
3. `docs/REQUIREMENTS_V7_PROFILES_DASHBOARD.md` — v7 profiles UX, full-screen forms, dashboard, decisions, tasks, and gates.
4. `docs/REQUIREMENTS_V6_PROFILES_MERCHANTS.md` — v6 profiles/merchants baseline.
5. `docs/REQUIREMENTS_V5_PLAN.md` — v5 review, decisions, tasks, and gates.
6. `docs/IMPLEMENTATION_PLAN.md` — original product and technical decisions.
7. `docs/PHASES.md` — phase boundaries and acceptance criteria.
8. `docs/SAMPLES.md` — the four locked CIB/HSBC fixtures.

## Environment

- OS: Windows, PowerShell.
- JDK 17: `C:\Users\khaledose\AppData\Local\jdk17\jdk-17.0.21.1+2`
- Android SDK: `C:\Users\khaledose\AppData\Local\Android\Sdk`
- Gradle 8.14.3: `C:\Users\khaledose\AppData\Local\gradle-8.14.3\bin\gradle.bat`
- Emulator AVD: `expenses_api34` (x86_64, API 34)
- App package/namespace: `com.expensetracker`
- `local.properties` already points at the SDK.

Use `scripts/build.ps1` and `scripts/test.ps1`. They set `JAVA_HOME` and `ANDROID_HOME`.

**Important Windows/Gradle gotcha:** never pipe a Gradle invocation into `Select-Object`, `Tee-Object`, or another command that waits for stdout EOF. The Gradle/Kotlin daemons can inherit the pipe and keep the shell alive long after the build has finished. Run `scripts/build.ps1` directly, or redirect to a file, then read the file.

## Toolchain

- AGP `8.13.2`
- Gradle `8.14.3`
- Kotlin `2.4.21` (metadata emitted as `2.3.0` for Hilt 2.58)
- KSP `2.3.14`
- Compose compiler plugin `2.4.21`
- compileSdk / targetSdk `36`, minSdk `26`
- Java/Kotlin JVM target `17`
- Hilt `2.58`, androidx.hilt `1.4.0` — Hilt 2.59+ requires AGP 9
- Room `2.8.5`, WorkManager `2.12.0`
- SQLCipher `4.20.0`
- LiteRT-LM `0.20.0`
- OkHttp `5.4.0`, kotlinx.serialization `1.13.0`
- Compose BOM `2026.06.01`, activity-compose `1.13.0`, lifecycle `2.10.0`
- DataStore `1.3.0`, core-ktx `1.18.0`
- JUnit4, Robolectric `4.18.1`, MockWebServer, WorkManager test, Room test, coroutines-test.

Do not change these versions unless a build failure requires it. If you must change one, record the reason in `docs/DECISIONS.md`.

## Rules

- Work only inside the assigned phase/task. Do not implement future-phase features.
- Read existing code before editing. Keep package structure and naming consistent.
- Surfaces are the Dashboard, Transactions, Budgets, and Settings tabs under a bottom navigation dock. Settings is a hub with Profiles, Categories, Merchants, Parser, Sync server, Sync status, Notifications, SMS access, and Data management. Transactions supports filtering, pagination, per-row correction, and manual entry.
- Raw SMS bodies must never be written to logs, analytics, crash reports, feed rows, notifications, status lists, or the sync API. They may be displayed only in the Sync status message detail (Settings → Sync status → open a row), where the user can approve or reject a parse or inspect and delete the message. Update the task's validation evidence to prove no body leaked elsewhere.
- UI work must read `DESIGN.md` and use the existing Material 3 roles, type scale, shapes, spacing, shared components, and Impeccable review pass. Do not invent a parallel design system.
- Never commit API keys, sync tokens, model files, or `local.properties`.
- Use `BigDecimal`/minor units for money. Never use `Double` for amounts.
- All timestamps are `java.time`; use `Africa/Cairo` for bank-local parsing.
- Exactly four locked fixtures must keep passing after every phase.
- Add tests for every parser/rule/branch you introduce.
- Run the build and tests before reporting. A phase is not done because code was written; it is done when it compiles and the relevant tests pass.
- Report failing commands verbatim, with the likely cause and the workaround attempted.
- If a build cannot run because of the environment, say so explicitly and leave the exact command for the orchestrator.

## Token budget / handover

Each phase gets a fresh session with a 200k-token budget.

- Stay focused; do not paste large files into the response.
- If you approach the budget, stop feature work and write `docs/handover/<phase>.md` containing:
  - what is complete,
  - files changed,
  - exact commands/results,
  - remaining work,
  - known blockers.
- Do not leave the repo in a non-compiling state if you can avoid it. If you must, state exactly which file/line is broken.
- Do not claim a phase is complete unless the acceptance criteria are met.

## Validation gates

Every phase must end with:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
```

If instrumentation tests are added, or the task touches data/UI:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task <task>
```

The emulator is shared. Never install two worktrees at once; check that no other
task is using `emulator-5554` before the emulator steps.

The orchestrator will independently inspect the diff, build, run tests, and
repeat the task scenario before accepting the phase.
