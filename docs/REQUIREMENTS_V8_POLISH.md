# Requirements v8 — polish round

This round fixes eight user-reported defects and one architectural move. It builds
on the v7 profiles/dashboard round and does not change the data model, the parser,
or the sync payload.

## Scope

1. **Editor pickers must list real options.** Adding or editing a transaction
   must show every active category and wallet.
2. **Money direction colours.** An expense amount is red, an income amount is
   green, in the transactions feed.
3. **The local AI model survives data reset and reinstall.** It moves to shared
   `Download/ExpensesTracker/models`, is never deleted by "Delete all data", and
   the Parser page can migrate an existing private copy.
4. **SMS custom import selects a closed range in one picker.** From and to dates
   are chosen together; the end date is inclusive.
5. **A fixed budget selects its period in one range picker.** One "Period range"
   field, one dialog.
6. **Amount and Currency align.** Same text style, same minimum height, one error
   line below the row.
7. **Review moves out of Transactions into Sync status.** Every status row opens
   a message detail with the original body and status-specific actions.
8. **Review notifications retarget** to Settings → Sync status.

## Post-round fixes

Two user-reported defects were fixed after the first v8 pass:

9. **Parsed rows are visible by default again.** The Transactions first view is
   All time + Newest first. Imported inbox messages and approved review items
   keep their bank date, which is often in an earlier month; the old This month
   default made a just-parsed row look lost. "This month" stays as an explicit
   filter.
10. **The message detail reads as groups, not a stack.** Status, original
    message, parsed transaction, and actions use the design-system rhythm:
    a tight status caption, section headings with 16 dp above and 8 dp below,
    a parsed card with merchant/amount leading, and a divider before the
    destructive actions. Direction is stated in words as well as colour.

## Decisions

See `DECISIONS.md` (v8 sections) for the full rationale:

- Shared Downloads model storage requires All files access and is not
  Play-distributable.
- Transactions has no review banner or review stack.
- Raw SMS text may be shown only in the Sync status message detail.
- Money colours reuse `error`/`primary`, never raw hex.
- Custom ranges are closed and validated; reversed ranges are refused.

## Status action matrix

| List | View message | Primary | Secondary |
| --- | --- | --- | --- |
| Received | yes | Parse again | Delete message (transaction kept) |
| Parsed | yes, when linked | — | Delete transaction (also drops its outbox row) |
| Awaiting review | yes | Approve (editable form) | Reject (confirm) |
| Failed | yes | Approve (editable form) | Reject (confirm) |
| Synced | yes, when linked | — | Remove from list (transaction stays) |
| Pending | yes, when linked | Sync now | Remove from queue (transaction stays local) |

## Acceptance criteria

- Opening Add or Edit transaction shows non-empty Category and Wallet menus after
  the first Room emission, and a regression test proves the options reach
  `TransactionsUiState`.
- A debit row renders its amount in `error`; a credit row renders it in
  `primary`; `UNKNOWN` rows stay `onSurfaceVariant`. A unit test covers the pure
  direction mapping.
- `DataReset` does not reference the model manager; `DataResetTest` proves the
  reset still wipes rows and secrets. `ModelStorageLocationTest` covers the
  API 26–28 / 29 / 30+ access rules.
- SMS Custom requires both dates, imports the whole end day, and refuses a
  reversed range. `SmsImportRangeTest`, `SmsInboxReaderTest`,
  `SmsInboxImporterTest`, and `SettingsViewModelTest` cover it.
- A fixed budget form has one range field and one range dialog; start and end
  both persist. An every-N-days budget still shows one start field.
- Amount and Currency have equal height in both add and edit forms; screenshots
  are refreshed.
- Transactions contains no review banner, queue, or review back stack. Sync
  status list rows open a detail; Received/Parsed/Synced/Pending show the body
  and their actions, and Awaiting review/Failed show the existing approve/reject
  form.
- A review notification selects Settings → Sync status and opens that item; the
  deep link is consumed once.
- The Transactions tab opens on All time + Newest first; a row dated in a prior
  month is visible without changing a filter, and an explicitly chosen period
  still shows the active-filter badge and a removable date chip.
- The message detail shows the original message and parsed transaction as
  separate cards with the spacing rhythm above; the parsed line states
  "Expense" or "Income" in words, and the action buttons sit below a divider.
- The four locked CIB/HSBC fixtures still pass.

## Privacy evidence

- List projections still exclude `raw_sms.body`; `ProcessingStatusStoreTest`
  asserts no list row contains the body and that only `loadDetail` returns it.
- No new log, notification, analytics, or sync field carries message text.
- "Delete message" keeps the parsed transaction (`ON DELETE SET NULL`);
  "Delete transaction" removes the row and its outbox entry in one Room
  transaction. `ProcessingActionsTest` covers both.

## Validation gates

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/test.ps1
powershell -ExecutionPolicy Bypass -File scripts/connected-test.ps1
powershell -ExecutionPolicy Bypass -File scripts/emulator-smoke.ps1 -Task v8
```
