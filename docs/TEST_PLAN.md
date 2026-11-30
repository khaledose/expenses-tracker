# End-to-End Test Plan

## v6 Profiles + Merchants

1. Fresh install; Settings → Profiles shows Cash, CIB, and HSBC.
2. Create a Mobile wallet profile with global sender `VODA`; add a wallet with
   override sender `VODA-VIP`.
3. Send a synthetic financial SMS from `VODA-VIP`; verify it lands on that wallet
   and not on another profile.
4. Open Settings → Merchants; edit the auto-created merchant alias and category.
5. Send a second SMS from the same merchant; verify the feed shows the alias and
   the merchant category automatically, while the first row keeps its original
   category.
6. Capture Profiles/Merchants in light, dark, and font scale 1.3; assert no raw
   SMS body in logcat or sync and no crash.

# Phase 7 E2E


## Prerequisites

- Emulator `expenses_api34` running with 8 GB RAM and ~8 GB free disk for
  local-model testing.
- `adb` at `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`.
- Install the debug APK.
- Grant SMS permissions (the second is optional and only needed for inbox
  import testing):

```powershell
adb shell pm grant com.expensetracker android.permission.RECEIVE_SMS
adb shell pm grant com.expensetracker android.permission.READ_SMS
```

- Start the local mocks:

```powershell
python tools/mock_sync_server.py --port 8080 --token dev-token
python tools/mock_openai_server.py --port 11434 --token dev-key
adb reverse tcp:8080 tcp:8080
adb reverse tcp:11434 tcp:11434
```

## Rule-only path (no model yet)

1. Launch the app.
2. In settings choose On-device; model not downloaded -> rules fallback.
3. Send a locked CIB fixture:

```powershell
adb emu sms send CIB "Your credit card ending with#4017 was charged for EGP 87.21 at Flash Technolog on 25/11/26  at 11:02. Card available limit is EGP  160498.61. For more details, please visit https://cib.eg/mb"
```

4. Verify one transaction and one pending sync row in the status UI.
5. Verify no body content appears in logcat or sync payload.

## Inbox import path

1. With `READ_SMS` denied, open Transactions, tap `Allow inbox access`, and
   verify the permission dialog and the disclosure.
2. Grant it and verify the import starts automatically.
3. Verify the summary counts and that parsed rows appear in the feed with a sync
   status.
4. Import again; verify no duplicate raw rows or transactions appear.
5. Revoke `READ_SMS`; verify the page reports the missing permission and does not
   crash.

## Remote parser path

1. Set base URL `http://127.0.0.1:11434/v1`, key `dev-key`, model `mock-parser`.
2. Confirm the consent checkbox; save.
3. Use "Fetch models" and "Test connection".
4. Send the CIB debit-card fixture. Rules classify PayPal as OTHER, so the
   remote parser is consulted and returns SHOPPING.
5. Verify the transaction's category and that the mock server received a request.

## Sync path

1. Set sync base URL `http://127.0.0.1:8080/v1`, token `dev-token`.
2. Tap manual sync or wait for the one-time/periodic worker.
3. Verify mock server accepted the transaction and outbox is SYNCED.
4. Turn airplane mode on, send another fixture, verify it stays PENDING, then
   restore network and verify automatic sync.

## Local model path

1. Use an AVD with >= 8 GB RAM or a physical device.
2. Download the model from settings; verify progress and checksum success.
3. Send the CIB debit-card fixture; verify local inference returns a category.
4. If the model fails to initialize, verify the app still stores the rules result
   and marks the parse as fallback/partial rather than crashing.

## Regression

- All four fixtures.
- Duplicate SMS delivery creates no duplicate transaction.
- Unknown sender and OTP are ignored.
- App restart retains pending outbox and retries.
- SQLCipher DB reopens.
- Unit, connected, and lint/build gates.
