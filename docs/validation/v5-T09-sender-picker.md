# v5 T09 follow-up — inbox sender picker validation

Status: **complete**.

## What shipped

- The bank editor's **SMS sender IDs** section now has a **Choose from inbox**
  button next to the manual sender field.
- A full-screen picker lists distinct inbox senders with message count and last
  message date. Rows already on the current bank or bound to another bank are
  visible but disabled, with "Already in this bank" / "Used by <bank>".
- Multi-select: **Add 1 sender** / **Add N senders** merges the selection into
  the editor's sender list. Save still commits the bank; closing the editor
  discards the additions.
- Search filters the channel list.
- `READ_SMS` is requested only after the user taps **Choose from inbox** and
  confirms the prominent disclosure. Denial, a provider failure, an empty
  inbox, or a missing sender leaves manual typing usable. "Open app settings"
  covers permanent denial and grants made outside the prompt.

## Privacy design

`AndroidSmsSenderDirectory` queries `Telephony.Sms.Inbox.CONTENT_URI` with a
projection of **`ADDRESS` and `DATE` only**:

```kotlin
arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE)
```

- Message bodies are never requested, stored, displayed, logged, or
  transmitted by this flow.
- The scan is newest-first, capped at 20,000 messages, aggregated in memory,
  and reports truncation.
- SQL functions are avoided for OEM provider compatibility, matching
  `SmsInboxReader`.
- Manual sender IDs are still normalized with `SeedData.normalizeSender`, and
  `BankManagementService` remains the final uniqueness authority.

Copy updated in `SettingsText`, `docs/PRIVACY.md`, and `docs/PLAY_STORE.md` so
the app-wide disclosure no longer implies `READ_SMS` is import-only.

## Files changed

- `app/src/main/java/com/expensetracker/ingest/SmsSenderDirectory.kt` (new)
- `app/src/main/java/com/expensetracker/ingest/SmsModule.kt`
- `app/src/main/java/com/expensetracker/ui/profiles/ProfilesUiState.kt`
- `app/src/main/java/com/expensetracker/ui/profiles/ProfilesText.kt`
- `app/src/main/java/com/expensetracker/ui/profiles/ProfilesViewModel.kt`
- `app/src/main/java/com/expensetracker/ui/profiles/BanksProfilesScreen.kt`
- `app/src/main/java/com/expensetracker/ui/profiles/SenderPicker.kt` (new)
- `app/src/main/res/drawable/ic_search.xml` (new)
- `app/src/main/java/com/expensetracker/ui/settings/SettingsText.kt`
- Unit tests:
  `app/src/test/java/com/expensetracker/ingest/SmsSenderDirectoryTest.kt` (new),
  `app/src/test/java/com/expensetracker/ui/profiles/ProfilesViewModelTest.kt`
- Instrumentation:
  `app/src/androidTest/java/com/expensetracker/ui/profiles/ProfilesScreenTest.kt`,
  `app/src/androidTest/java/com/expensetracker/ui/profiles/ProfilesScreenshotTest.kt`
- Docs: `docs/DECISIONS.md`, `docs/PRIVACY.md`, `docs/PLAY_STORE.md`,
  `docs/REQUIREMENTS_V5_PLAN.md`, this file.

No schema or dependency changes.

## Automated tests added

| Suite | Tests | Covers |
| --- | --- | --- |
| `ingest/SmsSenderDirectoryTest` | 6 | aggregation, count/latest date, case-insensitive dedupe, newest spelling, blank addresses, date window, truncation, limit 0; every cursor omits `BODY` |
| `ui/profiles/ProfilesViewModelTest` | +5 | permission needed/granted/denied, owner blocking, add without duplicates, query filter, failure leaves the editor open |
| `androidTest/ui/profiles/ProfilesScreenTest` | +3 | picker rows/selection/disabled rows/add flow, prominent disclosure, empty state |
| `androidTest/ui/profiles/ProfilesScreenshotTest` | +1 | dialog light/dark captures |

## Gates (exact commands and results)

Run from `D:\Projects\expenses-tracker` on 2026-11-26 against
`emulator-5554` (`expenses_api34`, API 34). `ANDROID_SERIAL` was pinned so the
test APKs were not installed on the physically connected phone.

| Command | Result |
| --- | --- |
| `powershell -ExecutionPolicy Bypass -File scripts/build.ps1` | **BUILD SUCCESSFUL** |
| `powershell -ExecutionPolicy Bypass -File scripts/test.ps1` | **BUILD SUCCESSFUL**; 782 tests, 0 failures, 0 skipped |
| `powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1` | **BUILD SUCCESSFUL**; `Starting 102 tests`, `Finished 103 tests`, 0 failed, 1 skipped (local model not downloaded) |
| `powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task v5-T09-sender-picker` | **EMULATOR_SMOKE_PASS task=v5-T09-sender-picker serial=emulator-5554**; no `FATAL EXCEPTION` |

### First connected run

The first connected attempt failed before the screen was awake:

```
java.lang.IllegalStateException: No compose hierarchies found in the app.
```

All 11 `ProfilesScreenTest` cases failed this way, including pre-existing ones.
`adb shell dumpsys power` showed `mWakefulness=Asleep`. After
`KEYCODE_WAKEUP`, `wm dismiss-keyguard`, `svc power stayon true`, and a longer
screen-off timeout, the same 11 tests passed with 0 failures. This was an
emulator-state issue, not a code regression.

## Task scenario (installed app)

1. Granted `READ_SMS`, injected three bank messages with
   `adb emu sms send`, and opened Settings → Banks & profiles → CIB.
2. Tapped **Choose from inbox**.
3. Picker listed VODACASH, HSBC (disabled, "Used by HSBC Egypt"), CIB (disabled,
   "Already in this bank"), and older emulator senders with counts and dates.
4. No message text appeared anywhere in the surface.

## Screenshots

In `docs/validation/v5-T09-sender-picker/`:

| File | Contents |
| --- | --- |
| `sender_picker_light.png` | harness capture, light, selected row |
| `sender_picker_dark.png` | harness capture, dark |
| `sender_picker_real_light.png` | installed app, real inbox, light |
| `sender_picker_real_dark.png` | installed app, dark |
| `sender_picker_real_font130.png` | installed app, font scale 1.3; rows and labels do not clip |
| `smoke.png` | emulator smoke launch |

The Compose harness cannot apply a font-scale override to a dialog window
(`LocalDensity` is not inherited by the dialog's own window), so the 1.3×
evidence was captured from the installed app with `settings put system
font_scale 1.3`. Night mode and font scale were restored afterwards.

## Impeccable review pass

`impeccable context --target app/src/main/java/com/expensetracker/ui/profiles/SenderPicker.kt`
was loaded before the final review. The surface stays in **Operate** mode and
follows the shipped Material 3 system:

- Existing color roles, type scale, 12 dp button shape, 16/12 dp row padding,
  flat list + hairline dividers. No new palette, icon family, card, or shadow.
- Status is textual: "Already in this bank" and "Used by <bank>" accompany the
  disabled checkbox; color is secondary.
- Rows are at least 64 dp, every button is at least 48 dp, and the title/back
  path uses the shared top app bar.
- Search is on the picker itself rather than a second layer; the bottom action
  stays visible and announces the selected count.
- Light, dark, and 1.3× font renders were inspected. At 1.3× the sender,
  count/date, and ownership lines wrap or ellipsize without clipping, and the
  bottom action remains reachable.
- The copy explicitly states "Message text is not read," so the privacy
  behavior is visible at the point of use, not only in Settings.

No durable design-system change was needed, so `DESIGN.md` was not edited.

## Privacy / safety checks

- `rg -n "Telephony\\.Sms\\.BODY" app/src/main/java/com/expensetracker/ingest/SmsSenderDirectory.kt`
  → only the comment warning not to add it.
- `rg -n "Log\\.|println|System\\.out"` over the new picker/directory → no
  matches.
- `rg -n "\\.body|body\\s*="` over `ui/profiles` → only `typography.body*`
  styles.
- No sender ID, message count/date, or body is written to logs, notifications,
  sync, or crash reports.
- No secrets or API keys touched.

## Known limitations

- The list shows every inbox sender, including personal numbers and OTP
  senders, because it never reads message text to classify them. Search and
  recency ordering are the filters. A future "likely bank messages" toggle
  would require body reads and a separate disclosure decision.
- RCS/chat messages outside the SMS provider are not listed; manual typing
  still works.
- The picker is not a system Messages picker. Android provides no API to return
  a sender selected in another app.
- Inboxes larger than 20,000 messages are truncated with a visible note.
