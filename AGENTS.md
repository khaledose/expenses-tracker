# Agent Working Agreement

This repository is a greenfield Android app: bank-SMS expense ingestion with an on-device or remote LLM parser, local encrypted storage, and an outbox-based sync engine.

Read these first:

1. `docs/IMPLEMENTATION_PLAN.md` — product and technical decisions.
2. `docs/PHASES.md` — phase boundaries and acceptance criteria.
3. `docs/SAMPLES.md` — the four locked CIB/HSBC fixtures.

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

- Work only inside the assigned phase. Do not implement future-phase features.
- Read existing code before editing. Keep package structure and naming consistent.
- The only surfaces are the transactions feed and the setup/settings page, reachable from a bottom navigation dock. The feed supports filtering, pagination, and per-row correction of parsed fields; there is no manual-entry UI.
- Raw SMS bodies must never be written to logs, analytics, crash reports, or the sync API.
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

If instrumentation tests are added:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
```

The orchestrator will independently inspect the diff, build, and run tests before accepting the phase.
