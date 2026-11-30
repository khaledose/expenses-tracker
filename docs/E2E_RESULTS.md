# Phase 7A — End-to-End Validation Results

Date: 2026-11-25
Device: `expenses_api34` AVD, API 34, x86_64, 4,016,092 kB reported RAM
App: debug APK, `com.expensetracker`, version `0.1.0`

## Commands used

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell pm grant com.expensetracker android.permission.RECEIVE_SMS
adb shell svc power stayon true

python -u tools/mock_sync_server.py --port 8080 --token <mock-token>
python -u tools/mock_openai_server.py --port 11434 --token <mock-key>
adb reverse tcp:8080 tcp:8080
adb reverse tcp:11434 tcp:11434

adb emu sms send CIB "<synthetic fixture>"
adb emu sms send HSBC "<synthetic fixture>"
adb shell content query --uri content://sms/inbox --projection address:body:date --sort "date DESC"
adb shell input tap/swipe/text ...   # setup screen
adb shell am force-stop com.expensetracker
adb shell cmd connectivity airplane-mode enable|disable
adb shell svc wifi disable|enable
adb shell svc data disable|enable

powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
```

The mock sync token and mock OpenAI key are throwaway local harness values and are not
reproduced here.

## Baseline

- Reinstalled the current debug APK over existing data, launched to the setup screen.
- No `FATAL EXCEPTION` or app crash in logcat.
- Existing data before reinstall: counts `1 transaction / 1 raw SMS / 1 pending`.
- Status counts matched the pre-existing data and the configured parser was On-device
  with no model.

## Rule path

- Sent the locked CIB credit-card fixture (`EGP 87.21`, Flash Technolog, card 4017).
- Counts went from `1/1/1` to `2/2/2` (transactions/raw SMS/pending) with sync still
  unconfigured.
- Sent a CIB OTP message (`verification code`, `OTP`). Counts stayed `2/2/2`; no raw SMS
  was created for the OTP.
- Sent a valid transaction body from `OTHERBANK`. Counts stayed unchanged; the exact
  sender allowlist rejected it.
- No SMS body was written to logcat by the app.

## Sync path

Configured in the UI:

- sync base URL `http://127.0.0.1:8080/v1`
- mock token through the password field (only "Sync token saved" was shown afterwards)

Tapping **Sync now** moved both pending rules rows through the outbox. Mock `/state`
evidence (values are the locked synthetic fixture; no raw body, card suffix, or token):

```json
{
  "occurredAt": "2026-11-25T11:02:00+02:00",
  "occurredOn": "2026-11-25",
  "timePrecision": "EXACT",
  "bankCode": "CIB",
  "merchant": "Flash Technolog",
  "amountMinor": 8721,
  "currency": "EGP",
  "direction": "DEBIT",
  "category": "SHOPPING",
  "channel": "CARD",
  "reference": null,
  "parserVersion": "rules-1.0"
}
```

The request contained only the documented transaction fields. It contained no raw SMS
body, no ending-4017 card suffix, no API key, and no sync token. Counts changed to
`0 pending / 2 synced`.

## Remote parser path

Configured in the UI:

- base URL `http://127.0.0.1:11434/v1`
- mock key saved through the password field
- model `mock-parser`
- consent checked for `http://127.0.0.1:11434`
- **Fetch models** returned 2 models
- **Test connection** returned `Connection OK - model mock-parser, mode JSON_SCHEMA,
  33 ms`

Sent the synthetic CIB message
`Your account was debited for EGP 15.00 at MOCK SHOP on 25/11/26 12:00`.
The mock OpenAI server logged one `POST /v1/chat/completions 200`. The resulting
transaction synced with:

```json
{
  "occurredAt": "2026-11-21T13:45:00+02:00",
  "occurredOn": "2026-11-21",
  "bankCode": "CIB",
  "merchant": "MOCK MERCHANT",
  "amountMinor": 100,
  "currency": "EGP",
  "direction": "DEBIT",
  "category": "SHOPPING",
  "channel": "CARD",
  "parserVersion": "llm-1.0"
}
```

`parserVersion` is the LLM path because rules produced no draft for this template. The
mock returns fixed fields (`1.00`, `2026-11-21`, `MOCK MERCHANT`), so the amount/date are
the mock's values, not the text's.

One initial **Test connection** attempt reported "Provider could not be reached" after
**Fetch models** had already succeeded. Restarting the mock OpenAI harness made the same
call succeed immediately. The failure was not reproducible and no code path or log
evidence implicated the app; it is recorded as a harness/socket transient, not a defect.

## Local model path (historical)

The evidence below was captured with the previous Qwen3-0.6B artifact. It is not
evidence for the current Gemma 4 E4B artifact; re-run on a device with at least
8 GB RAM and roughly 8 GB free disk before claiming local inference is validated.

- Downloaded Qwen3-0.6B through the setup UI (keep-screen-open flow).
- Final file: `343,490,560` bytes plus the `.sha256` sidecar in app-private
  `files/models`; status showed **Ready**.
- The emulator reported 3.8 GiB total RAM; the local capability gate accepted it.
- The real LiteRT engine initialized and ran on CPU. There was no OOM and no process
  crash; the first inference (model load plus decode) took roughly 14 seconds.

End-to-end with On-device selected:

- Sent the synthetic `Your account was debited for EGP 15.00 at MOCK SHOP ...` message.
- Local inference produced a valid LLM result; it synced as `parserVersion: "llm-1.0"`,
  merchant `MOCK SHOP`, amount `1500 EGP`, category `GROCERIES`, direction `DEBIT`.
- Sent the locked CIB debit-card PayPal fixture. Rules remained authoritative for
  `26116 EUR`, `PAYPAL SAMMELKARTE`, and date/time; category stayed `OTHER` and
  `parserVersion` stayed `rules-1.0` (the merge path preserves the rules version and
  the model's category was `OTHER`). The transaction stored and synced normally.
- The real engine is also covered by
  `LocalLlmEngineInstrumentationTest.realEngineReturnsExtractableJsonForSyntheticMessage`,
  which passed on the emulator with the downloaded model (0 skipped in the final
  connected run). That result applies to the historical Qwen3 artifact only.

## Duplicate, restart, offline

- Duplicate-delivery semantics are covered by `SmsIngestorTest` and
  `DatabaseDaoTest` (same fingerprint inserts one raw row; processing is idempotent).
  The emulator console cannot pin the SMS timestamp, so a byte-identical redelivery was
  not reproducible from `adb`. This is the one validation performed at unit/DAO level
  instead of on-device.
- Stopped the mock sync server, sent the locked HSBC fixture, and confirmed
  `pending 1`. Forced-stop/relaunched the app: counts still showed `3 transactions /
  3 raw SMS / 1 pending`. Restarted the mock, tapped **Sync now**: `0 pending / 3
  synced`, and `/state` showed the HSBC record with `timePrecision: RECEIVED_TIME` and
  category `SUBSCRIPTIONS`.
- Airplane mode itself prevents the emulator console from injecting SMS. The offline
  equivalent used Wi-Fi + mobile data off while the radio stayed up: the InstaPay
  fixture queued (`4/4/1`), and re-enabling Wi-Fi synced it automatically without
  tapping **Sync now** (`4/4/0`, category `TRANSFER`, channel `INSTAPAY`, reference
  `5c762bc4`).

## Defects found and fixed

1. **Local inference always failed.** `LiteRtEngineGenerator` requested
   `ResponseFormat.json(schema)` without `ConversationConfig.enableResponseFormat =
   true`. LiteRT-LM 0.20.0 throws
   `IllegalArgumentException: response_format cannot be used unless
   enableResponseFormat=True`, which the pipeline correctly hid as a typed
   `INFERENCE_FAILED` and rules fallback. The live device behaved exactly like this.
   Fixed in `LiteRtEngineGenerator` and covered by
   `LocalLlmEngineInstrumentationTest.conversationConfigOptsIntoJsonResponseFormat` plus
   the real-engine test above.
2. **Status counts stayed stale while the setup screen was open.** After an SMS or a
   sync completed, the counts only changed after tapping **Refresh status** or
   leaving/returning to the screen. Added live Room count flows through
   `SetupStatusStore.observeCounts()`; `SettingsViewModel` now collects them. Verified
   on device: an inbound fixture changed the visible counts from `4/4/0/4` to `5/5/0/5`
   with no refresh. Covered by `SettingsViewModelTest.observedCountsUpdateWithoutManualRefresh`
   and `DatabaseDaoTest.observedCountsReactToNewRows`.

## Test gates

| Gate | Result |
| --- | --- |
| `scripts/build.ps1` | `BUILD SUCCESSFUL` |
| `scripts/test.ps1` | 323 tests, 0 failures, 0 skipped |
| `scripts/connected-test.ps1` | 7 tests, 0 failures, 0 skipped |

The final connected run includes the real-model test, so it takes longer than earlier
runs but completed in 30 s.

## Limitations and notes

- The working tree already contained an uncommitted change lowering the local-model RAM
  gate from 4 GiB to 3.5 GiB (`DeviceCapability.kt` and its test). It was kept because a
  nominal 4 GB emulator reports 3.8 GiB; without it the local path would be rejected as
  unsupported. This validation did not author that change. This note is superseded by the
  Gemma 4 E4B swap: the gate is now 5.5 GiB (nominal 6 GB) with 8 GiB preferred.
- Gradle's `connectedDebugAndroidTest` uninstalls the target app after the run. The
  app/model data used during validation was therefore removed by the gate, not by a
  manual `pm clear`. The APK was reinstalled and the model re-downloaded afterwards.
- The emulator has no usable GPU/OpenCL path; local validation is CPU-only, as decided
  in Phase 3B.
- The local 0.6B model can produce semantically wrong optional fields (it returned a
  `reference` value that was not in the synthetic message). Structural validation passes
  and rules remain authoritative for amount/currency/date/direction, but the local model
  should not be treated as a high-accuracy semantic parser.
- Remote success in this run used a fixed-response mock. It validates routing, consent,
  transport, JSON extraction, persistence, and sync, not a specific provider's JSON
  quality.
- `docs/LOCAL_PROVIDER.md` still says a remote failure may fall back to the local model,
  while the code and `docs/DECISIONS.md` deliberately fall back to rules only. The code
  and decisions are authoritative; the doc note is left for a later cleanup pass.
