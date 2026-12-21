# Decisions

## Phase 0 — AndroidX / network versions vs AGP 8.13.2

The plan's newest library versions are built for `compileSdk 37` / AGP `9.1.0`, while this
phase is explicitly pinned to AGP `8.13.2` / `compileSdk 36`. `checkDebugAarMetadata`
rejected them. The newest versions that still build against AGP 8.13.2 / compileSdk 36
were selected:

| Declared | Used | Reason |
| --- | --- | --- |
| Compose BOM `2026.11.01` | `2026.06.01` | BOM 2026.11.01 resolves Compose UI/Foundation `1.13.0` and Material3 `1.5.0`, whose AAR metadata requires compileSdk 37 and AGP 9.1.0. BOM 2026.06.01 resolves Compose `1.11.4` and Material3 `1.4.0` (minCompileSdk 35, min AGP 8.6.0). |
| Lifecycle `2.11.1` | `2.10.0` | `lifecycle-*-compose:2.11.1` requires compileSdk 37 / AGP 9.1.0; `2.10.0` requires compileSdk 35 / AGP 8.6.0. |
| OkHttp `5.5.1` | `5.4.0` | `okhttp-android:5.5.1` requires compileSdk 37; `5.4.0` requires compileSdk 36. |
| AndroidX Core (unspecified) | `1.18.0` | `core-ktx:1.19.1` requires compileSdk 37 / AGP 9.1.0; `1.18.0` requires compileSdk 36 / AGP 8.9.1. |

Everything else (Room 2.8.5, WorkManager 2.12.0, DataStore 1.3.0, Hilt dependencies 2.58,
AndroidX Hilt 1.4.0, SQLCipher 4.20.0, LiteRT-LM 0.20.0, kotlinx-serialization 1.13.0,
activity-compose 1.13.0) is unchanged.

## Phase 0 — Hilt version

- **Declared by plan:** Hilt `2.60.1`
- **Used:** Hilt `2.58`
- **Reason:** `com.google.dagger:hilt-android-gradle-plugin:2.60.1` fails configuration with
  `The Hilt Android Gradle plugin is only compatible with Android Gradle plugin (AGP) version 9.0.0 or higher (found Android Gradle Plugin version 8.13.2)`.
  The project is pinned to AGP `8.13.2`. Hilt `2.59` drops the explicit version
  check but references `com.android.build.api.artifact.ScopedArtifact$POST_COMPILATION_CLASSES`,
  which is not available in AGP 8.13.2, so configuration still fails; `2.59.1` reintroduces
  the AGP 9 check. Hilt `2.58` is the newest release that configures against AGP 8.13.2 and
  keeps the same Hilt/AndroidX Hilt dependency line (`androidx.hilt:hilt-*:1.4.0`).
- **Impact:** No API change for this phase. Revisit when AGP 9 is adopted.

## Phase 0 — Hilt / Kotlin metadata compatibility

Hilt 2.58's annotation processor bundles a `kotlin-metadata` reader that supports metadata
up to `2.3.0`. Kotlin `2.4.21` emits metadata `2.4.0` and its default stdlib carries
metadata `2.4.0`, so `hiltJavaCompileDebug` failed with:

```text
[Hilt] Provided Metadata instance has version 2.4.0, while maximum supported version is 2.3.0.
```

Workaround applied in `app/build.gradle.kts`:

- compile Kotlin with `-Xmetadata-version=2.3.0`;
- force `org.jetbrains.kotlin:kotlin-stdlib:2.3.21` for all configurations.

The runtime stdlib is therefore `2.3.21` while the Kotlin compiler remains `2.4.21`.
Revisit when the project can move to AGP 9 / Hilt 2.60+.

## Gradle 8.14.3

Kotlin 2.4.21 emits an informational warning that Gradle 8.14.3 will become unsupported
in Kotlin 2.5.0 (minimum 8.14.4). Gradle remains at the planned `8.14.3`; the warning does
not affect the build.

## Phase 1 — SQLCipher 4.20.0 API

The artifact `net.zetetic:sqlcipher-android:4.20.0` was inspected from the resolved AAR.
It does not expose the old `SQLiteDatabase.loadLibs(context)` entry point. The supported
flow, verified by `javap` against the AAR and exercised by an on-device test, is:

- `System.loadLibrary("sqlcipher")` once before opening the database;
- `net.zetetic.database.sqlcipher.SupportOpenHelperFactory(byte[])` with a 32-byte
  passphrase passed to `Room.databaseBuilder(...).openHelperFactory(...)`.

The passphrase is generated with `SecureRandom`, stored as AES-256-GCM ciphertext in a
private SharedPreferences file, and the wrapping key is non-exportable in
`AndroidKeyStore`. `fallbackToDestructiveMigration()` is intentionally absent.

## Phase 1 — DataStore tests on Windows

`androidx.datastore` 1.3.0 writes by renaming a `.tmp` file over the target. On Windows
`File.renameTo` cannot replace an existing file, so the second write in a JVM unit test
fails with:

```text
java.io.IOException: Unable to rename ...settings.preferences_pb.tmp to ...settings.preferences_pb
```

Unit tests therefore exercise `SettingsRepository` against an in-memory DataStore fake.
Real file-backed persistence is covered by `SettingsDataStoreInstrumentationTest` on the
emulator (connected tests). No production behavior depends on the fake.

## Phase 1 — Default local model id

The plan does not pin an exact local model filename. `ParserSettings` defaults to the
stable identifier `Qwen3-0.6B`; Phase 3 can map that id to the downloaded `.litertlm`
file and its SHA-256 without a settings migration.

## Phase 1 — raw SMS retention foreign key

`transactions.rawSmsId` is nullable and uses `ON DELETE SET NULL` rather than CASCADE.
The raw SMS body is retained only for audit/reparse and may be purged by a later retention
policy; parsed transactions and their outbox rows must survive that purge. Covered by
`DatabaseDaoTest.deletingRawSmsRetainsTransactionAndNullsReference`.

## Phase 3A — remote consent is stored as an origin

`ParserSettings.consentHost` keeps its name (no Room/DataStore migration), but Phase 6 must
store the normalized origin from `RemoteEndpoint.consentOrigin`
(`https://host` or `https://host:port`). The remote parser compares origins, so changing
`http`↔`https` or the port invalidates consent. A legacy host-only value is accepted only
for the canonical HTTPS default port and never for HTTP or a custom port.

## Phase 3A — structured-output compatibility probing

The client has no provider registry. For `AUTO` it walks JSON Schema → `json_object` →
none, then caches the working mode per normalized endpoint + model id. A 400/422 with an
error body mentioning `temperature`/`max_completion_tokens` (or an unrecognized body) first
retries once without those optional fields; a body mentioning `response_format`/
`json_schema` advances the structured mode instead. Capabilities are in-memory only and
reset on process death. Transient statuses (408/409/425/429/5xx/timeouts) get exactly one
retry; `Retry-After` is honored up to 30 s.

Cleartext HTTP is rejected by `RemoteEndpointParser` unless the caller passes the debug
flag, and then only for loopback hosts. `app/src/debug` adds a loopback-only network
security config so that exception is usable on a device; release builds inherit Android's
TLS-only default.

## Phase 3A — remote error bodies

Provider error bodies are read only to classify a 400/422 compatibility probe. They are
never logged, never persisted, and never included in a `RemoteCallError` message. The model
response itself is returned as raw text (or an empty-envelope typed error) so Phase 2's
`LlmResponseParser`/`LlmFieldValidator` remain the only validators.

## Phase 3B — local inference is CPU-only

`LiteRtEngineGenerator` always uses `Backend.CPU()`. The subphase brief explicitly prefers
predictable background behaviour over GPU speed, and a GPU/OpenCL initialization failure can
stall the process on unsupported devices. A GPU attempt can be added later behind the same
`LiteRtGenerator` boundary; it must catch initialization failure and retry with CPU. The
emulator has no useful OpenCL path, so Phase 7 validates CPU inference.

## Phase 3B — no local fallback after a remote failure

When `ParserType.REMOTE` is selected, `LlmRouter` returns only a `RemoteLlmParser`. Consent,
key, and model checks remain inside that parser. A remote failure propagates, `ParserPipeline`
catches it, and the deterministic rules result is used (`RULES_FALLBACK`). Falling back to the
local model inside the same parse would either lose the real provider metadata or require a
second merge pass; Phase 3B therefore treats rules as the only safe fallback. If this changes,
the router must return a composite parser that reports the provider that actually answered.

## Phase 3B — model deletion releases the engine without a Hilt cycle

`DefaultLocalModelManager.delete()` must release a loaded LiteRT engine, but the generator
also depends on the manager for the verified model path. Both inject a singleton
`LocalEngineRegistry`; the generator registers a `release()` hook and the manager invokes it
before deleting files. `release()` closes the engine but allows lazy re-initialization after
a later download, while `close()` permanently shuts the generator's executor down.

## Phase 3B — download storage headroom

The downloader requires the remaining bytes plus 32 MiB of free space before starting or
resuming. This covers filesystem metadata and avoids filling the device exactly to zero.
Storage, HTTP, network, size, checksum, and IO failures are typed in `LocalModelError`; no
response body is ever retained. A network/IO interruption keeps the `.part` for resume; a
size or checksum failure deletes it so a corrupt artifact can never be promoted. The
`.sha256` sidecar is written only after a successful atomic rename, and startup trusts the
sidecar plus exact size instead of re-hashing the whole artifact on every process start.

## Phase 4 — no Room schema change

The Phase 1 schema already had everything ingestion needs: a unique
`raw_sms.fingerprint`, nullable `raw_sms.bankId`, `transactions.rawSmsId` with
`ON DELETE SET NULL`, and a unique `outbox.transactionId`. Phase 4 therefore
adds only repository methods (`insertRawSms`, `findRawSms`,
`persistTransactionForRaw`) and no entity, column, index, or schema version.
`persistTransactionForRaw` performs the existence check, transaction insert,
and outbox insert inside one `withTransaction` block; it never inserts a second
raw row.

## Phase 4 — candidate filter ordering and marketing rule

`SmsCandidateFilter` is pure and runs before any database write:

1. OTP/verification indicators win unconditionally, including messages that
   also contain an amount, so OTP text can never reach a remote LLM.
2. Marketing is rejected unless the message also has both money
   (currency/amount) and a strong charge/transfer verb (`charged`, `used for`,
   `debited`, `credited`, `refund`, `transfer`, `withdraw`, `deposit`, `خصم`,
   `تحويل`, `استرداد`, `سحب`, `إيداع`). Generic marketing words such as
   "purchase" and "credit card" are deliberately not strong verbs because
   promotional copy uses them constantly.
3. Anything else needs a currency/amount or a transaction verb.

Arabic matching uses substring checks because Java's `\b` is defined over ASCII
word characters and does not work for Arabic script.

## Phase 4 — receiver and WorkManager payload

`SmsReceiver` is exported with `android:permission="android.permission.BROADCAST_SMS"`
so only the telephony stack can send the broadcast. It reads
`displayOriginatingAddress` (falling back to `originatingAddress`), concatenates
multipart bodies in delivery order without a separator, uses the first segment's
`timestampMillis`, and treats the `subscription` extra as optional (both int and
long layouts are accepted). WorkManager input carries only
`raw_sms_id`; the body exists solely in the SQLCipher `raw_sms` row.

The default `androidx.startup` WorkManager initializer is removed in the
manifest and `ExpensesTrackerApp` implements `Configuration.Provider` with
`HiltWorkerFactory`. WorkManager initialization remains lazy (on database access),
matching Phase 1's choice not to open SQLCipher during `Application.onCreate`.

`WorkInfo` does not expose a worker's input data, so the unit test inspects the
scheduler's internal `buildRequest` (`WorkRequest.workSpec.input`) and separately
uses `WorkManagerTestInitHelper` to assert unique-work behavior.

## Phase 4 — processor result and retry semantics

`DefaultSmsProcessor` distinguishes terminal outcomes from transient failures:

- raw row gone, already processed, parse failure: terminal; worker returns
  `Result.success()` (a parse failure must not loop);
- persisted: terminal success, outbox already written atomically, then
  `SyncScheduler.scheduleNow()`;
- database/IO exception: propagated to `ProcessSmsWorker`, which returns
  `Result.retry()`.

Work is unique per raw row with `ExistingWorkPolicy.KEEP` and is expedited with
`RUN_AS_NON_EXPEDITED_WORK_REQUEST`. There is no network constraint because an
LLM failure falls back to rules.

`SyncScheduler` is an interface bound to `NoOpSyncScheduler` in Phase 4. Phase 5
replaces that single binding; no networking is present.

## Phase 5 — no Room schema change

`transactions.serverId` already existed in the Phase 1 schema. Phase 5 adds only
`TransactionDao.updateServerId` and a `TransactionRepository.markSynced`
overload that writes the server id and the outbox state in one transaction. The
schema version stays `1`; the exported schema is unchanged.

`SyncStore` is a narrow interface implemented by `TransactionRepository`. It
keeps the engine independent of Room and lets unit tests cover impossible states
(such as an outbox row whose transaction has vanished).

## Phase 5 — sync endpoint normalization

`SyncEndpointParser` mirrors `RemoteEndpointParser`:

- blank disables sync and maps to `NotConfigured` (no request);
- only http/https with a real host; credentials, query, and fragment are
  rejected;
- cleartext is allowed only in debug builds and only for loopback hosts, so the
  release APK remains TLS-only;
- an empty/root base path becomes `/v1/transactions:batch`, a path ending in
  `/v1` (or any custom prefix) gets `/transactions:batch` appended, and a full
  `.../transactions:batch` URL is accepted unchanged.

The sync client uses its own OkHttp instance (15 s connect, 30 s read, 60 s
call, no redirects, no connection-retry) so it cannot share cookies, timeouts,
or headers with the LLM clients.

## Phase 5 — outbox status semantics

- `2xx` per-item accepted -> `SYNCED` plus `transactions.serverId`;
- `409` -> the whole batch is treated as accepted (server upserts on
  `clientId`);
- `401/403` -> `AuthFailure`; rows are untouched and the worker returns success
  so it waits for the periodic/manual retry instead of hot-looping;
- whole-batch `400/422` -> each item is retried once in its own request;
  an item rejected again is `BLOCKED` with `HTTP_400`/`HTTP_422`;
- retryable per-item rejection -> `PENDING` with exponential `nextAttemptAt`
  (60 s doubling, capped at 1 h);
- missing per-item result -> retried with the same backoff and `NO_RESULT`;
- `408/425/5xx`, timeouts, IO, and malformed `2xx` bodies -> transient; rows are
  untouched and WorkManager backs off;
- `429` -> each row gets `nextAttemptAt = now + Retry-After` (default 60 s,
  capped at 30 min) and the run is transient.

`lastError` only ever stores a short, sanitized identifier-shaped code; response
bodies, URLs, and secrets are never persisted or logged.

The engine holds a `Mutex`; a concurrent caller returns `Completed` because the
active run already owns the queue. A run processes at most five batches of 50 and
returns `HasMore` if due rows remain.

## Phase 5 — scheduling and connectivity

`WorkManagerSyncScheduler` enqueues unique one-time work `sync-now`
(`KEEP`, `CONNECTED`, exponential backoff from 10 s) and unique periodic work
`sync-periodic` (15 minutes, `CONNECTED`, `KEEP`). Neither carries input data:
all state is in the encrypted outbox.

`SyncWorker` maps `Completed`/`NotConfigured`/`AuthFailure` to success,
`Transient`/`HasMore` to `Result.retry()`, and unexpected exceptions to retry.

`ExpensesTrackerApp.onCreate` installs the periodic work and starts
`ConnectivityMonitor`, which uses `registerDefaultNetworkCallback` and schedules
an immediate sync only when the network has both `INTERNET` and `VALIDATED`
capabilities. This is a while-process-alive optimization; WorkManager remains
the durable path. No foreground service is used.

The payload contains exactly: `clientId`, `occurredAt`, `occurredOn`,
`timePrecision`, `bankCode`, `merchant`, `amountMinor`, `currency`, `direction`,
`category`, `channel`, `reference`, `parserVersion`. `occurredAt` is formatted in
`Africa/Cairo` with seconds (`2026-11-25T11:02:00+02:00`). Raw SMS, card/account
suffixes, API keys, the sync token, confidence, and `serverId` never leave the
device.

## Phase 6 — setup-screen seams

The setup ViewModel uses three small read-only seams instead of reaching into
implementation types:

- `SetupStatusStore` (implemented by `TransactionRepository`) returns a
  `SetupCounts` aggregate. This is the same narrow-interface pattern as
  `SyncStore`, keeps Room out of the UI layer, and makes ViewModel tests
  possible with a fake. No DAO, entity, or schema change.
- `SyncEndpoint.baseUrl` reconstructs the normalized configuration value from
  `batchUrl` (`scheme://host[:port]` plus the base path, with the batch suffix
  removed). Persisting that value re-parses to the identical request target, so
  user-entered paths and root URLs both normalize without changing sync
  behavior. `batchUrl` remains the request target.
- `@IoDispatcher` (provided as `Dispatchers.IO` by `CoroutinesModule`) is
  injected into the ViewModel so every DataStore/SecretStore/model/network call
  runs off the main thread and tests can supply one deterministic test
  scheduler.

Secret drafts live only in the composable's plain `remember` state (never
seeded from storage, never `rememberSaveable`, cleared after a successful
save/test) and are written via `SecretStore`. The UI state contains booleans
only. A remote save persists the normalized base URL and either the endpoint
origin (`consentOrigin`) or `null` consent; the checkbox is unchecked whenever
the URL text changes. "Test connection" saves first and then calls
`RemoteModelCatalog.testConnection` with its synthetic message; "Fetch models"
uses the saved settings and saved key. Device model download remains a
foreground, keep-app-open operation for this phase.

## Phase 7A — LiteRT-LM response-format opt-in

LiteRT-LM 0.20.0 rejects `ResponseFormat.json(schema)` unless the conversation was
created with `ConversationConfig.enableResponseFormat = true`. Without it, every
local parse throws `IllegalArgumentException` after the engine loads, the pipeline
correctly falls back to rules, and local mode silently never enriches anything.
`LiteRtEngineGenerator` now sets the flag. The issue only appears on a real engine,
so it is covered by `LocalLlmEngineInstrumentationTest` (configuration assertion plus
a real inference with the downloaded model) rather than a JVM test; the LiteRT-LM
classes are compiled for a newer JVM than the unit-test runtime.

## Post-Phase 7 — inbox import and transaction feed

- **`READ_SMS` is optional, not a replacement for `RECEIVE_SMS`.** It is declared
  in the manifest and requested at runtime only from the Transactions page after
  the user taps the import action and reads the prominent disclosure. (The import
  action later moved to Settings.) Live
  ingestion continues to work when it is denied. This changes the earlier
  "no transaction list / no `READ_SMS`" phase boundary; see `PLAY_STORE.md` for
  the policy implications.
- **The importer reuses `SmsIngestor`.** Existing inbox rows are not parsed
  inline. Each match goes through the same allowlist, OTP/marketing/balance
  filter, fingerprint dedupe, encrypted raw insert, and unique
  `ProcessSmsWorker` as a broadcast. Re-importing is therefore idempotent, and
  the parser stays off the UI thread.
- **The inbox reader filters on the cursor, not in the provider selection.**
  Some OEM telephony providers reject SQL functions in the selection, so the
  reader queries `Telephony.Sms.Inbox` newest first and compares trimmed
  senders against `BankDirectory.senders`. Non-bank bodies are skipped and never
  stored. The scan is capped at 2,000 matching messages and reports truncation.
- **No Room schema change.** The feed is a LEFT JOIN over `transactions`,
  `raw_sms`, and `outbox`, exposed through the narrow `TransactionFeedStore`
  interface. The schema stays version 1. Raw SMS bodies are not exposed to the
  UI.
- **Navigation is state-based.** Two destinations live under one Material 3
  `NavigationBar`; `rememberSaveable` keeps the selected page across
  configuration changes. Adding a navigation library was unnecessary for two
  pages. Both ViewModels are activity-scoped with `by viewModels()`.

## Phase 7A — live setup counts

The setup screen originally loaded status counts only on init, resume, and explicit
refresh. A transaction arriving while the screen was open left the counts stale, which
made the status acceptance criterion depend on a manual tap. `SetupStatusStore` now
exposes `observeCounts()`. `TransactionRepository` implements it with Room `Flow`
counts over `transactions`, `raw_sms`, and `outbox`; `SettingsViewModel` collects it on
the injected IO dispatcher. The manual refresh remains as a fallback. The interface has
a default one-shot flow so existing test fakes stay simple. This adds no schema or
contract change to the sync payload.

## Post-Phase 7 — filters, pagination, corrections, import relocation

- **Manual growing-LIMIT pagination instead of Paging 3.** The feed queries
  `transactions` with a SQL filter and a `LIMIT` that grows by 50 when the user
  taps `Load more`. This keeps the first paint cheap on large histories and
  reaches every row without adding a dependency or changing the Room schema.
  Ordering is `occurredAt DESC, createdAt DESC, id DESC`, so pages are stable
  even when two rows share a timestamp.
- **Filters run in SQL.** Bank and date range are query arguments, not
  in-memory filters, so filtered counts and pages stay correct. Date bounds are
  converted from inclusive bank-local (`Africa/Cairo`) dates to a half-open
  `occurredAt` interval, reusing the existing `occurredAt` index. Bank options
  come from `SELECT DISTINCT bankId`, so the UI never offers an empty bank.
- **Corrections reuse the existing row and re-queue the outbox.** A new
  `TransactionEditor` seam copies the editable fields onto the stored entity,
  marks the row `PARSED` with confidence `1.0`, preserves `rawSmsId`,
  `serverId`, and parser provenance, then resets the outbox row to `PENDING`.
  The correction is therefore uploaded again even if the original row had
  already synced. No schema change was required.
- **`READ_SMS` import moved to Settings.** The transactions page is now about
  transactions only. The permission/import state moved to `SettingsViewModel`
  and the import card sits directly below SMS access. The raw-first, idempotent
  importer is unchanged.



## v5 T07 - app shell state and Compose UI test dependencies

- **State-based shell, no Navigation Compose.** The dock selection and the Settings
  back stack are 
ememberSaveable state inside AppShell: an index for
  AppDestination and a sealed SettingsRoute (Root / Subpage). A custom
  Saver restores the subpage by enum name, and a SaveableStateHolder keyed by
  destination keeps per-tab UI state. This matches the existing architecture,
  keeps system Back working through BackHandler, and adds no dependency.
- **Compose UI test artifacts.** ndroidx.compose.ui:ui-test-junit4
  (ndroidTestImplementation) and ndroidx.compose.ui:ui-test-manifest
  (debugImplementation) were missing despite T00. Both are versionless catalog
  entries resolved by the existing Compose BOM 2026.06.01, so no version changes.
  The manifest artifact supplies the empty ComponentActivity used by
  createAndroidComposeRule and avoids Hilt in shell tests.

## v5 T10 - category management

- **Delete/reassign is one SQLite transaction.** `CategoryManagementService`
  validates the destination and budget choice, re-queues the source category's
  transactions, re-parents them in one `UPDATE`, moves or deletes the single
  budget, tombstones the category, and enqueues the tombstone. A transaction
  can never be left pointing at a removed category, and the early-return errors
  write nothing. `OTHER` is rejected because it is the parser/LLM fallback.
- **Seeded identity lives in `systemKey`, never in the display fields.** Name,
  icon, and color are editable; `updateDetails` copies them onto the stored row
  while preserving `id`, `systemKey`, and `createdAt`, so parser/LLM resolution
  keeps working after a rename or recolor.
- **Legacy default-color repair is conservative.** Databases seeded before v5
  used Material purple `#6750A4`; v5 seeds `#006B57`. The repair runs from the
  Room open callback (and idempotently from the Categories ViewModel) and only
  updates rows where `systemKey IS NOT NULL`, `deletedAt IS NULL`,
  `color = '#6750A4'`, and `updatedAt = createdAt`. The timestamp guard means a
  row the user edited is never overwritten; after the repair the row no longer
  matches, so repeated opens are no-ops. It does not bump the schema version
  because no table or index changes.
- **Budget disposition is a user choice.** A removed category can move its
  budget to the destination or delete it. Moving onto a category that already
  has a budget is rejected (`DESTINATION_BUDGET_EXISTS`) instead of creating two
  budgets for one category; the dialog tells the user to delete it instead.
- **Category appearance is persisted data, not a theme role.** Icon keys and
  six hex swatches (ink green, sage, amber, clay, deep teal, slate) are stored on
  the row and rendered as a filled swatch with a white glyph. The authored
  palette lives in `CategoryVisuals`; the old Material purple is absent from the
  choices. Edits may keep a legacy/synced value that is outside the palette, but
  a new choice must come from it.

## v5 T09 follow-up - inbox sender picker

- **No Android API returns a sender chosen in Messages.** The bank editor
  therefore reads the inbox itself. The picker is a full-screen surface inside
  the existing editor dialog rather than a second window, so back handling and
  focus stay predictable.
- **The picker scan is body-free.** SmsSenderDirectory projects only
  ADDRESS and DATE, groups them in memory, and never requests BODY. That
  makes the prominent-disclosure claim ("reads sender IDs and dates only")
  verifiable and keeps the raw-SMS rule intact. Do not add BODY to that
  projection.
- **Reads are bounded.** The scan stops at 20,000 messages and reports
  truncation. SQL functions are avoided for OEM provider compatibility, matching
  SmsInboxReader.
- **Manual typing remains the fallback.** Missing permission, provider failure,
  an empty inbox, RCS messages, or a sender not in the scan never blocks the
  editor.
- **Ownership is shown before save.** Channels already on this bank or bound to
  another bank are visible but disabled, while BankManagementService still
  enforces uniqueness as the final authority.

## v6 T06 - Settings destinations for Profiles and Merchants

- **Settings identity is explicit and stable.** `SettingsDestination.PROFILES`
  replaces `BANKS_PROFILES` (`settings_item_profiles` / `screen_profiles`),
  and `MERCHANTS` is new (`settings_item_merchants` / `screen_merchants`).
  The enum order is the hub order: SMS access, Parser, Sync server,
  Processing & sync status, Profiles, Merchants, Categories, Notifications,
  Data management. Do not reintroduce a combined "Banks & profiles" row.
- **The Profiles screen keeps its public composable name.**
  `BanksProfilesScreen` is the historical symbol; only the visible title, the
  destination, and the shell slot (`profilesContent`) read "Profiles". Renaming
  the composable would churn T02 tests without a product benefit.
- **Profiles and Merchants are separate destinations.** A profile groups
  cash/bank/wallet instruments; a merchant is a transaction-derived payee. They
  never share a row, because editing a merchant must not imply editing the card
  that paid.
- **The notification profile-editor deep link targets PROFILES.** The T14
  invoice/new-card path stages the wallet editor and opens the Profiles subpage;
  it must not depend on the removed enum constant.
- **Saved-state keys stay destination names.** `SettingsRouteSaver` persists
  `sub:<enum name>`, so renaming a destination is a state-restoration boundary.
  The rename is acceptable in this round because the destination id also changes
  in the product; no migration of a saved route is attempted.

## v6 T01/T04 - Profiles, senders, and merchants

- **`profiles` stays the wallet level.** Top-level groups live in
  `profile_groups`; transactions keep `profileId` pointing at a wallet. This
  preserves existing sync client ids and avoids a second transaction rewrite.
- **Global senders stay in `bank_senders`; overrides use
  `profile_sender_overrides`.** Every non-cash group gets an internal parser bank
  when it first needs a sender. Uniqueness is enforced across both tables by the
  management service because SQLite cannot express a cross-table unique index.
- **Merchant identity is `normalizedMerchant`.** The raw name is kept for sync,
  the alias is local display, and the default category applies only to future
  automatic rows. Manual/review categories are explicit for that row and never
  rewrite the mapping.
- **Merchant rows and profile groups are local-only.** The sync wire contract
  remains transactions/profiles(wallets)/categories. Sender IDs, overrides,
  aliases, and merchant categories never cross the API.

## v7 T01 - Billing anchor dates

- **Credit billing stores full dates, not day numbers.** `profiles.closingDate` /
  `dueDate` are nullable epoch-day anchors. The statement repeats monthly from
  the anchor; the closing→due month offset is preserved and month-end clamping is
  sticky (31 Jan → 28 Feb → 31 Mar). Both dates are required together and due
  must be strictly after closing.
- **Migration v4→v5 rebuilds profiles.** Every id/group/bank/type/name/last4/
  flag/timestamp/tombstone is preserved, live credit rows are backfilled from
  the old days using the migration date in Africa/Cairo, tombstones stay
  date-less, and the old columns are removed. No destructive fallback.
- **The sync payload is unchanged.** It never serialized closing/due fields.
- **Invoice filters, reminders, and profile labels all use full dates.**

## v7 T02 - Cash, one sender, wallet counts

- **Fresh installs and data reset create the Cash profile with zero wallets.**
  `seedCashProfile` was removed; the frozen v1→v2 seed still creates the
  historical Cash wallet for migration compatibility.
- **Every wallet is deletable, including the last Cash wallet.** Delete moves
  transactions to Unassigned and re-queues them. The Cash profile itself remains
  undeletable, and a profile with live wallets is still blocked from deletion.
- **A profile owns at most one global sender.** The service rejects 2+ with
  `TOO_MANY_SENDERS` before any write; a legacy multi-sender dev row collapses to
  one on its next successful save. A wallet still has at most one override.
- **Manual entry with no Cash wallet stays Unassigned.** It never auto-creates a
  wallet. The editor shows the Unassigned/profile picker normally.
- **Wallet transaction counts are a narrow read seam.** `ProfileUsageStore`
  exposes `observeUsage()`; rows with no profile are excluded and missing ids
  mean zero.

## v7 T03 - Profiles surfaces

- **Profiles list → detail → editor.** The list shows profiles only (plus the
  Unassigned summary). Detail fixes the order name, type, sender, Wallets (+),
  then wallet rows. Editors are full-screen pages inside the Settings
  destination, not dialogs; system Back unwinds one level.
- **Wallet rows show the current credit cycle in full dates and a live
  transaction count.** The editor shows the stored anchor pair with Material
  date pickers; the detail shows the cycle currently in progress.
- **The new-card deep link opens the wallet editor with Detail underneath.** It
  stages the id before the first snapshot and falls back to Detail then List if
  the wallet is gone.
- **No AppRoot change was needed.** Profiles owns its route stack; the shell
  keeps the single Settings subpage.

## v7 T04/T06 - Forms and dashboard

- **Forms are full-screen; confirmations/pickers/sheet are not.** Merchant and
  category editors now match the transaction/budget/profile/wallet pattern.
  Delete/merge/reject/data-reset confirmations, Material date/time pickers, the
  sender picker overlay, and the transaction filter bottom sheet stay as they
  were.
- **Dashboard reads are separate from transactions.** A read-only `DashboardDao`
  + `DashboardRepository` use the D8 predicate (debits only, excluding TRANSFER
  and CASH_WITHDRAWAL) with one currency at a time. Credits are separate and
  never netted. Day buckets group by stored `occurredOn`, so Cairo days are
  exact.
- **Dashboard budget totals cover active budgets only.** Ended and upcoming rows
  stay visible with their standing but do not inflate the current budgeted vs
  spent band. The same `BudgetMath`/`BudgetSpendStore` as the Budgets tab is
  used.
- **The device scripts keep the AVD awake.** A sleeping emulator makes Compose
  activities fail with "No compose hierarchies found"; `connected-test.ps1` and
  `emulator-smoke.ps1` now wake/unlock and set stay-on before running.

## v7.1 T01 - Settings order and Sync status rename

- **The hub leads with the lists users edit, then the setup surfaces.** The
  `SettingsDestination` enum order, which drives rendering, is now Profiles,
  Categories, Merchants, Parser, Sync server, Sync status, Notifications,
  SMS access, Data management. This supersedes the v6 T06 order recorded above.
- **"Sync status" replaces "Processing & sync status" everywhere.** The enum
  constant `PROCESSING_STATUS`, its item/screen tags, route, and screen content
  are unchanged; only the visible label, supporting line, user-facing references,
  and docs changed. The old prefix described an internal phase rather than the
  destination.
- **Copy that no longer fit the destination was corrected, not reflowed.** The
  Sync server supporting line drops "Admin:" because the destination is a regular
  setup page, not an admin area; Profiles drops "mobile" and "cards/wallets"
  because "wallets" covers both levels.

## v7.1 T02 - Minimal SMS access and import ranges

- **Five ranges, lower bound only.** This week, This month (default), This year,
  All messages, Custom. `SmsImportRange.lowerBound` is pure and takes a `Clock`,
  the custom date, and the locale first day of week. `SmsInboxImporter.import`
  keeps its single `from` parameter.
- **This week follows the locale week.** It starts at 00:00 Africa/Cairo on
  `WeekFields.of(Locale.getDefault()).firstDayOfWeek`, so Monday-first and
  Sunday-first devices each get their own week. This month starts on day 1, This
  year on 1 January, and All messages has no lower bound.
- **Custom is a single start date.** The Material single-date picker is labelled
  "Import from"; the chosen date is the inclusive lower bound at 00:00 Cairo and
  the scan runs through now. Import with Custom but no date opens the picker, and
  the ViewModel refuses the import as a second guard, so a custom import can never
  silently become "All messages". Cancel leaves the previous range selected.
- **The page keeps one short disclosure on the surface.** The long disclosure and
  permanent-denial paragraphs moved into a "How SMS access works" Material dialog;
  the visible prominent-disclosure sentence stays beside the import action. The
  raw-SMS privacy guarantee is unchanged, and the page is now two compact sections.
- **The section copy follows the label.** The visible section is "Import
  messages"; the transactions empty state and the UI/privacy docs use the same
  label instead of the retired "Import existing messages".

## v7.1 T03 - Queue state has one home

- **Sync server ends at the Sync section.** The Queue section, its pending /
  synced / blocked lines, and the "Full queue details are under Sync status."
  note were removed. The Sync section is now the page's only and last section
  (`showDivider = false`), so the page ends cleanly after the sync controls with
  no empty divider or dangling explanation.
- **Queue counts and rows live only on Sync status.** `SettingsUiState.counts`
  stays because the Sync status screen still reads it; the Sync server body no
  longer references it. The hub supporting line and all Sync status copy are
  unchanged.
- **The existing sync contract is untouched.** Base URL, masked token, clear
  token, Save, Test connection, Sync now, configured status, and test result keep
  their tags and behavior. Save remains the only primary action; Test connection
  and Sync now stay outlined.

## v7.1 T04 - Sync status opens on the counters

- **No section heading above the six counters.** The top app bar already names
  the surface, so the "Counts" title and its "every count opens..." explanation
  were removed. `section_processing_counts` now sits on a plain `Column` so
  existing UI tests keep finding the block, and the counters keep their order,
  labels, supporting lines, count alignment, chevron, tags, and click behavior.
- **One privacy line, only where it applies.** The opened lists no longer repeat
  "This list is a local status view..." on the sync-only surfaces (Synced,
  Pending). Received, Failed, and Awaiting review keep the short "Message text is
  never shown here." line; the guarantee is unchanged, the copy is shorter.
- **The loading state stays in place.** `LinearProgressIndicator` remains above
  the rows, so the counters do not jump when counts arrive.

## v7.1 T05 - Profiles list ends at the last profile

- **Unassigned has no Profiles row.** The list shows profiles only and ends
  after the last group with its existing 24 dp bottom padding. Unassigned remains
  a transaction destination and a Transactions wallet-filter option, so deleting
  a wallet still moves its rows to Unassigned.
- **The summary row's data path was removed end to end.**
  `ProfilesUiState.unassignedCount`, the ViewModel's snapshot field,
  `TransactionDao.observeUnassignedProfileCount()`, and the unused
  `ProfilesText` copy are gone; `ProfilesViewModel` no longer depends on
  `TransactionDao`. Profile ordering, wallet counts, detail, and the add action
  are unchanged.

## v7.1 T06 - Category palettes fill the editor width

- **The chooser rows are weight-based, not fixed-size.** Each icon cell is
  `Modifier.weight(1f).aspectRatio(1f)` inside a full-width row with an 8 dp
  gap, so the tap target grows with the content width instead of sitting in a
  48 dp cluster on the left. The five-per-row chunking stays, giving ten
  icons two balanced rows.
- **Six colors now make one complete row.** `COLOR_ROW_SIZE` is 6, so the six
  authored swatches fill the row with no ragged trailing gap. The circular
  swatch is inset 4 dp inside the touch cell; the old fixed 30 dp circle and
  48 dp cell sizing are gone.
- **Touch size and selection are unchanged in contract.** Every cell keeps a
  48 dp minimum height, its test tag, content description, `selectable` /
  radio semantics, and its explicit selected state (primary container for
  icons, border plus check for colors) in light and dark.


## v7.1 T07 - Type is Expense or Income

- **Direction stays the persisted vocabulary.** Direction is unchanged in the
  domain, parser, database, and sync payload. Only the editor vocabulary moved:
  DEBIT is labelled Expense and CREDIT is labelled Income
  (TransactionsText.directionLabel). The transaction and review forms offer a
  two-option segmented control labelled "Type"; UNKNOWN is never an option.
- **Legacy unknown rows save as Expense.** The editor shows Expense selected and
  TransactionEditParser normalizes UNKNOWN to DEBIT, so saving cannot
  reintroduce a raw unknown direction. A parsed CREDIT row stays Income unless
  the user picks Expense.
- **Instrument provenance is no longer user-editable in the transaction editor.**
  The Instrument segmented control and the card last-4 field were removed from
  add/edit, while TransactionEditDraft and TransactionEditParser continue to
  carry the parsed instrument type and last-4 through unchanged. The review
  detail keeps those fields for parse provenance.
- **The editor field set is fixed and ordered**: Amount, Currency, Type, Date,
  Time, Merchant, Category, Wallet, Reference, Notes. The wallet picker keeps the
  shared ProfilePicker component and its tags; only the visible label changed
  from "Profile" to "Wallet".
- **Manual entry gains an optional Reference.** It is trimmed,
  whitespace-normalized, capped at 120 characters (rejected, never truncated),
  blank stays null, and it is persisted to TransactionDraft.reference like a
  parsed reference.

## v7.1 T08 - Credit-card cycle start and length

- **Two cycle inputs replace the two date pickers.** `BillingAnchor(startDay,
  cycleDays)` is valid only for `startDay in 1..31` and `cycleDays in 1..60`.
  The cycle starts on that day each month, clamped to short months and sticky
  (31 Jan ? 28 Feb ? 31 Mar). Its end is `start + cycleDays - 1` inclusive.
- **The due date is the cycle end.** This is the only derivation available from
  the two inputs. `BillingCycle` keeps its `closingDate` and `dueDate` property
  names for source compatibility, but both equal `periodEndInclusive`, and the
  invoice reminders still fire 3 and 1 days before it. Wallet rows print the
  period only so the same date is never shown twice.
- **The current cycle contains today.** When a short cycle leaves a gap before
  the next monthly start, the current cycle is the next start-based cycle and
  the previous cycle is the one that just ended. `lastClosedCycle` is the cycle
  before the current one.
- **Schema v6 keeps the legacy dates unread.** `profiles` gains nullable
  `billingStartDay`/`billingCycleDays`; `closingDate`/`dueDate` stay for a safe
  migration and new rows leave them null. `MIGRATION_5_6` backfills every CREDIT
  row with a closing date: `startDay = closing.plusDays(1).dayOfMonth`, the start
  is that day on or before the close (previous month when it would fall later),
  and `cycleDays = daysBetween(start, closing) + 1`. This preserves the old
  statement period; the old separate due date is intentionally not stored.
- **Validation is two explicit errors.** `CYCLE_START_DAY_INVALID` and
  `CYCLE_LENGTH_INVALID` replace the three date errors, and a credit wallet's
  `needsSetup` stays true until both are valid. Non-credit wallets store null
  for both.
- **The editor is a confidence check, not a form.** Two stacked full-width
  numeric fields carry short supporting rules, followed by one read-only line
  such as "21 Oct 2026 - 20 Nov 2026 � due 20 Nov 2026". Errors stay inline; no
  billing date pickers remain.

## v7.1 T09 - Organized filters and sorting

- **One approved filter set.** Period (This month default, Last 30 days, Last 3
  months, This year, All time, Custom range), Wallet, Category, Merchant,
  EGP Amount range, and Sync status. The Bank filter is removed from the model,
  store, DAO, UI, and tests; the Wallet picker covers accounts, cards, and banks.
  Type, Source, and free-text search are intentionally absent.
- **Default view and Clear all are different intents.** The page opens on This
  month + Newest first, so the filter badge and date chip are visible by default.
  "Clear all" is the explicit show-everything action: it clears every narrowing
  filter and resets to All time + Newest first.
- **Sorting lives on `TransactionFilter`.** `TransactionSort` has five orders and
  travels with the filter into SQL, so pagination and the growing LIMIT agree.
  Sorting is not a narrowing filter and does not affect `isActive`, the badge, or
  the chips. Selecting an order resets the page and scrolls the feed to the top.
- **The DAO binds one integer sort code.** `observePage` uses a single ORDER BY
  with CASE branches for the five orders and unconditional
  `occurredAt DESC, id DESC` tie-breakers. Merchant A-Z orders by alias, then
  merchant name/normalized name, with `COLLATE NOCASE`. The repository owns the
  enum-to-code mapping; no enum ordinal is stored or compared.
- **Amount ranges are EGP-only.** When either bound is set, the SQL predicate
  additionally requires `t.currency = 'EGP'`; the in-memory `matches` mirror does
  the same. Amount bounds are minor units (`Long`) and the sheet converts with
  `MoneyParser.toMinor(BigDecimal, "EGP")`; blank/blank clears the range and the
  sheet refuses a max below the min instead of swapping bounds silently.
- **Date headers only for date sorts.** Newest and Oldest keep date headers;
  amount and merchant orders render a flat list, since a repeated or out-of-date
  header would contradict the order. Rows already carry their own date and time.
- **The sheet is a decision list, not a chip wall.** Sections run Sort, Period,
  Wallet, Category, Merchant, Amount, Sync status. Wallet/Category/Merchant/Sort
  are full-width 48 dp picker rows that open a Material `AlertDialog` with
  scrollable radio rows (never a second bottom sheet). The merchant dialog has a
  search field. Invoice cycles live inside Period; invoice hints stay silent for
  All wallets, Unassigned, and non-credit wallets, and only a real setup gap gets
  a line plus "Set billing cycle".
- **Wallet is the visible word.** The shared `ProfileFilter`/`ProfilePicker`
  vocabulary is unchanged internally; only the filter copy and chip label say
  "Wallet", matching the transaction editor.

## v7.1 T10 - Sender IDs only from the inbox

- **The inbox picker is the only add path.** Both editors drop the manual text
  field, the Add button, and the input error. A profile or wallet sender is set
  by choosing one channel in the single-select inbox picker; the picker's "Add
  senders" bar commits that selection and is not manual entry.
- **The empty state is a read-only row.** No assigned sender shows label
  "Sender ID" / "No sender ID" (or "Sender override" / "No override") with
  "Choose from inbox to add one.", then the one "Choose from inbox" action.
  Cash still hides the whole section.
- **Dead form state and actions are removed.** `ProfileGroupFormState` loses
  `senderInput`/`senderError`; `WalletFormState` loses `overrideInput`.
  `setGroupSenderInput`, `addGroupSender`, `setOverrideInput`,
  `applyOverrideInput`, and the two error setters are gone. Saves read only
  `form.senders.firstOrNull()` / `form.overrideSender`, with no input fallback.
- **Uniqueness is still enforced in two places.** The picker keeps owned
  channels visible but non-selectable (already added, used as another override,
  or owned by another profile), and the management services remain the final
  save-time check. Profile sender rejection now surfaces as the editor's general
  inline error, since the removed sender field no longer owns an error slot;
  wallet override rejection stays inline beside the override section.
- **Picker copy is inbox-only.** Empty, permission-denied, and scan-error copy
  tells the user to use the inbox or allow access, not to type a sender ID. The
  privacy wording still states that only sender IDs and dates are read.

## v7.1 integration - Default month is the normal view

- **The month default is not an active filter.** The Transactions page still
  opens on This month + Newest first, but that range gets no filter badge and no
  removable date chip. The summary names the period ("3 transactions this
  month"), and an empty feed reads "No transactions this month" with an
  "Open settings" action. A real filter (wallet, category, merchant, amount,
  sync status, or a non-default period) restores the badge, chips, and
  "No matching transactions" copy.
- **One period control reads as active.** When an invoice cycle is selected,
  the date-preset chips clear their selected state and the cycle chip is the
  only active period choice. The small "Invoice cycle" label sits inside
  Period; the old supporting sentence was removed.
- **SMS Access names its first section Permission.** The page title already
  says "SMS access"; the inner heading is "Permission". The full
  "How SMS access works" text button sits at the end of the Import messages
  section, after the action and result, so it no longer interrupts the flow.
- **Migration tests carry the full path.** The v1->v2, v2->v3, v3->v4, and
  v4->v5 instrumentation tests now include `MIGRATION_5_6`, so opening a real
  old encrypted database reaches v6 in one Room open. This was the only
  connected-gate failure after the schema bump.
- **The active-chip test invokes semantics clicks.** The chip row is
  horizontally scrollable; Compose pointer clicks in that row can be consumed
  by the scroll container in instrumentation. The test invokes each chip's
  `OnClick` semantics action so it verifies the removal callbacks rather than
  gesture dispatch.

## v7.2 parsing - Category rules table, merchant learning, clause exclusions

- **Category resolution is a data table, not code branches.**
  `assets/category_rules.json` is an ordered list; the first matching rule wins,
  so the document itself is the priority list (`noon food` must be declared
  before `noon`). `CategoryResolver` keeps only the two channel facts in code
  (InstaPay is always a transfer). The asset is parsed by `CategoryRulesParser`,
  which is strict: an unknown category name, a duplicate rule id, or a rule with
  no keywords fails validation.
- **Keywords are word-guarded with `\p{L}\p{N}`, not `\b`.** Java's word
  boundary is ASCII-only, so `\b` never fires at the edge of an Arabic word.
  Arabic also attaches the article and its prepositions (ال، بال، كال، وال، لل)
  to the word, so each rule compiles an optional leading prefix group.
- **A broken asset must not stop ingestion.** `CategoryRulesProvider` caches the
  compiled table and falls back to `CategoryRules.DEFAULT` if the asset cannot be
  read or validated. The strict parser is asserted directly by tests instead.
- **Merchant identity for learning is a key, not the whole string.**
  `merchants.merchantKey` is the head of the merchant after dropping digits,
  single letters, and branch/geography noise. `CARREFOUR MAADI` and
  `CARREFOUR CITY CENTRE` therefore share a key. The column is nullable and is
  **not** backfilled: a pre-v7 row keeps resolving by its unique
  `normalizedName`, and backfilling with the old value would reintroduce the
  branch noise the key exists to remove.
- **Learning is written on review approval, not on every edit.** Approval is the
  point where a human confirms a category, and it is a single-row action, so
  `MerchantLearningService` updates the merchant afterwards. Bulk edits and
  imports do not silently retrain the mapping.
- **Fees and instalment counts are exclusions, not new fields.** The generic
  parser skips an amount whose clause (before or after the number) names a fee or
  an instalment count, exactly as it already skipped balance/limit clauses. A
  false exclusion can only route a row to review; it never corrupts an amount.
- **A declined authorisation is capped, not dropped.** Declined/failed/cancelled
  wording keeps the draft so the user can see it, but confidence is pinned to
  0.50, below the default 0.65 threshold, so it cannot post unreviewed.
- **Three test contracts moved.**
  `IngestionV2Test` now asserts `DINING` for `CAFE ROSTA` because ingestion loads
  the shipped rules table. `GenericParsingTest` still asserts `OTHER` for the same
  body because a bare `ParserPipeline()` falls back to `CategoryRules.DEFAULT`,
  which holds only the structural and legacy rules. `ReviewRoutingTest`'s approval
  case is inverted on purpose: the merchant mapping is now taught on approval
  instead of staying frozen. The four locked CIB/HSBC fixtures are unchanged
  (`FLASH` -> SHOPPING low confidence, `PAYPAL` -> OTHER low confidence,
  `APPLE.COM/BILL` -> SUBSCRIPTIONS, InstaPay -> TRANSFER).

## Local model replaced with Gemma 4 E4B

The on-device model moves from Qwen3-0.6B (`343,490,560` bytes) to
`litert-community/gemma-4-E4B-it-litert-lm` /
`gemma-4-E4B-it.litertlm` (`3,659,530,240` bytes, SHA-256
`0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0`).
The artifact is still downloaded separately, checksum-verified, and excluded
from backup.

Consequences recorded here so the tradeoff is explicit:

- **Memory and device floor.** The model card reports roughly 3.3 GB peak RSS
  on Android CPU at 2,048 context. The gate therefore rises from 3.5 GiB
  (nominal 4 GB) to 5.5 GiB (nominal 6 GB), with 8 GB preferred. The LiteRT
  context cap drops from 4,096 to 2,048 tokens to match the published memory
  figures; SMS prompts and the extraction schema fit comfortably.
- **Latency.** Decode is about 17 tok/s on an S26 Ultra CPU, so local parses are
  slower than with the 0.6B model. Background work stays off the main thread and
  OOM or native failure still falls back to rules.
- **No settings migration.** There are no existing installs to migrate, so the
  stored `localModelId` is not remapped from `Qwen3-0.6B`.
- **License.** The LiteRT conversion repo and the base `google/gemma-4-E4B-it`
  are tagged Apache-2.0, with the Gemma 4 license link on the base model card.
- **Validation.** The real-engine instrumentation test is skipped unless the
  3.66 GB artifact is installed. The shared `expenses_api34` AVD reports about
  3.8 GiB and now fails the gate, so validating local inference requires raising
  the AVD to 8 GB RAM and freeing about 8 GB of disk. Until that run happens,
  `E2E_RESULTS.md` treats the local path as historical evidence only.

## v8 - Local model in shared Downloads storage

- **The model lives in `Download/ExpensesTracker/models`, not app-private
  storage.** Android deletes app-private files on uninstall, so a 3.66 GB model
  would have to be re-downloaded after a reinstall. `ModelStorageLocation`
  resolves the shared directory when the app may write there and otherwise falls
  back to `filesDir/models`; the Parser page names which one is active.
- **All files access is a deliberate tradeoff.** API 30+ needs
  `MANAGE_EXTERNAL_STORAGE` for a public directory path; API 29 uses
  `requestLegacyExternalStorage` and API 26-28 use `WRITE_EXTERNAL_STORAGE`.
  `MANAGE_EXTERNAL_STORAGE` makes the app ineligible for Play distribution. This
  is a personal, sideloaded ledger; `docs/PLAY_STORE.md` records the constraint.
- **The model is not user data.** "Delete all data" no longer deletes it; the
  Parser page owns "Delete model". The model is non-secret and its checksum
  sidecar is verified on startup.
- **Migration is explicit.** When shared storage becomes available, the Parser
  page offers "Move existing model here"; a 3.66 GB copy never runs silently at
  startup. `LocalModelManager.adoptLegacyModel` verifies the checksum, promotes
  atomically, then removes the private copy.

## v8 - Review lives in Sync status

- **Transactions has no review surface.** The Needs Review banner, the queue
  screen, and the feed/queue/detail back stack are removed. `ProcessingStatusStore`
  rows carry a typed `ProcessingTarget`, and the six Sync status lists are the
  queue.
- **The message detail is the only body surface.** It replaces the review detail
  and extends it to Received, Parsed, Synced, and Pending rows. Raw SMS may be
  rendered only there; lists still project sender, date, and state.
- **Actions are per status.** Received: parse again / delete message (the
  transaction survives via `ON DELETE SET NULL`). Parsed: delete transaction
  (its outbox row goes with it). Awaiting review / Failed: approve / reject
  through the existing `ReviewApprovalGateway`. Synced: remove from list.
  Pending: sync now / remove from queue (the transaction stays local).
- **Notification deep links retarget.** Review and parse-failure notifications
  open Settings → Sync status with that review item instead of the Transactions
  tab.

## v8 - Money direction colours

- `moneyTone(Direction)` is pure and tests the mapping; `moneyColor` renders it
  with theme roles: expense `error` red, income `primary` green, unknown
  `onSurfaceVariant`. The status word remains the state signal, so colour is
  never the only cue and no raw hex is introduced.

## v8 - One picker per closed range

- **Custom SMS import is a range.** `SmsImportRange.canImport` requires both
  bounds and rejects a reversed range; `upperBoundExclusive` returns midnight
  after the inclusive end day. `SmsInboxReader` and `SmsInboxImporter` gained a
  matching exclusive upper bound.
- **A fixed budget is one range.** The form shows a single "Period range" field
  and one `DateRangePicker`; every-N-days budgets keep their single start date.

## v8 - Editor field alignment

- Amount and Currency share `MaterialTheme.typography.Amount` and a 56 dp
  minimum height, with one shared error line below the row. Per-field supporting
  text made the boxes different heights whenever only one side was invalid.

## v8 - Editor pickers were starving

- `TransactionsViewModel` collected `TransactionEditorOptionsStore` after a
  never-completing invoice-profile collector in the same coroutine, so the
  category and wallet pickers stayed empty for the whole session. The collector
  now has its own `viewModelScope.launch`, and a regression test asserts options
  reach the state while invoice emissions continue.

## v8 - Transactions opens on the whole ledger

- **The This month default hid just-parsed rows.** Bank bodies carry their own
  date, and imported inbox messages or approved review items routinely arrive
  with a date from an earlier month. On the first day of a month the old default
  showed "No transactions this month" while a parsed row sat in Room, which read
  as data loss. The first view is now All time + Newest first.
- **The month is still available.** This month remains a normal period preset;
  choosing it now shows the active-filter badge and a removable date chip, so
  the UI is honest that a filter is applied. The dashboard keeps its own This
  month default because it is a spending summary, not a ledger.

## v8 - Message detail rhythm

- **The detail was one unspaced column.** `SettingsSubpage` supplies a plain
  content column, and the detail emitted status, headings, cards, transaction
  fields, and action buttons back-to-back. It now opens with a tight status
  caption, then uses `SectionHeader` (16 dp above, 8 dp below) for the original
  message and parsed transaction, one tonal card per group, and a divider plus
  16 dp before the actions so destructive buttons do not sit against data.
- **The parsed card leads with merchant and amount.** Direction is written as
  "Expense"/"Income" next to the date, so the red/green money colour is never
  the only carrier, and the reference is a trailing line.
- **No new components.** The fix reuses `SectionHeader`, `SettingsSubpage`,
  theme roles, and the shared button styles; it does not add a second card or
  text style.
