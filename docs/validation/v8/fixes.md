# v8 post-round fixes — validation

Two user-reported defects were reproduced on `emulator-5554` (API 34) and fixed.

## 1. Parsed transactions were missing from Transactions

### Reproduction

1. Install the debug APK and grant SMS permissions.
2. Send the locked HSBC fixture (`hsbc_credit_card_use_en.txt`) with
   `scripts/send-sms.ps1 -Fixture hsbc_credit_card_use_en`.
3. The parser stores a parsed transaction dated **23 November 2026** (the bank
   date in the body), while the device clock is **1 December 2026**.
4. Open Transactions: the screen reads "0 transactions this month" even though
   Settings → Sync status reports `Parsed 1` and `Pending 1`.

The same happens after approving the CIB review item: the approved row is dated
25 November and the month default hid it.

### Root cause

`TransactionsViewModel` seeded the feed with `DateRangePreset.THIS_MONTH`
(first of month .. today). Parsed and imported rows keep the bank date from the
body, so a row processed on 1 December can legitimately be dated in November.
The app treated that as an empty ledger.

### Fix

- The first view is now **All time + Newest first**, with `preset = ALL_TIME`.
- `This month` is still a period preset; selecting it is treated as an explicit
  filter with the active-filter badge and a removable date chip.
- `TransactionsUiState.isDefaultMonthView` and the month-only copy were removed;
  the summary and empty state use the shared count/empty strings.

### Emulator evidence

- `docs/validation/v8/transactions_all_time.png` — two rows visible without a
  filter: 25 November (approved review item) and 23 November (imported HSBC
  fixture), summary "2 transactions".
- After the CIB item was approved in Settings → Sync status, the Transactions tab
  immediately showed the 25 November row.

Regression tests:

- `TransactionsViewModelTest.defaultViewShowsEveryDateNewestFirst` — all three
  fake rows (October and November) reach the state with no date bounds.
- `TransactionsScreenTest.explicitMonthSelectionReadsAsAnActiveFilter` — an
  explicit month still shows "No matches", the active filter description, and
  the date chip.

## 2. Message detail layout was collapsed

### Reproduction

Open Settings → Sync status → Received → any row. Status, supporting text,
"Original message", the body card, "Parsed transaction", merchant/amount/date,
and the action buttons were emitted back-to-back with no vertical rhythm. The
parsed amount was separated from its merchant only by type size, and the
destructive actions sat directly under the date.

### Fix

- The status and receipt time form a tight caption (4 dp) with the supporting
  line below.
- "Original message" and "Parsed transaction" use the shared `SectionHeader`
  (16 dp above, 8 dp below) and one `surfaceContainerLow` card each.
- The parsed card leads with merchant and amount; the amount uses the direction
  colour from `moneyColor`, and the direction is also stated in words next to the
  date ("Expense · 23 Nov 2026 · 03:35"). A reference, when present, is a
  trailing line.
- The body is selectable (`SelectionContainer`), matching the review form.
- A divider with 24 dp above and a 16 dp action block below separates the
  buttons from the data.
- Received rows that are still review items now report the same state word in
  the detail as in the list ("Awaiting review" or "Failed"), instead of the
  misleading "Queued".

### Emulator evidence

- `docs/validation/v8/message_detail.png` — received/parsed HSBC row: caption,
  original message card, parsed transaction card with "Expense · 23 Nov 2026 ·
  03:35", divider, then "Parse again" / "Delete message".

Tests:

- `ProcessingStatusTextTest` — direction words, minor-unit amount formatting,
  and bank-local timestamps.
- `SettingsSubpagesScreenTest.parsedDetailGroupsMerchantAmountDirectionAndReference`
  — the parsed card shows merchant, amount, direction/date, and reference.
- `ProcessingStatusStoreTest.receivedDetailUsesTheSameStateWordAsTheList`.

## Gates

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1     # BUILD SUCCESSFUL
powershell -ExecutionPolicy Bypass -File scripts/test.ps1      # BUILD SUCCESSFUL
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task v8
```
