# Product

Expenses Tracker turns bank SMS into a private, on-device expense ledger. The
primary user opens the app to answer one question fast: *what did I spend, and is
it saved?*

## Platform

android

## Mode

**Operate.** This is a utility used in short, frequent sessions. Scanability,
trust, and predictable Android behavior outrank expression.

## Positioning

A local-first Android ledger for people who pay with CIB/HSBC cards, InstaPay,
wallets, and cash. SMS is ingested automatically; the user can also add a
transaction manually when there is no SMS. Data stays on the device unless the
user explicitly configures a sync server or a remote parser.

## Users and scene

One person checking a card charge on a phone, often one-handed, sometimes in
poor light, occasionally with large system font. They care about the merchant,
the amount, the date, the profile/card, the category, and whether the row
reached the sync API. They sometimes need to correct a parse or approve a
low-confidence result.

## Scope (v7)

- Two-level Profiles: top-level Cash, bank, mobile-wallet, or other account;
  child wallets/cards. A profile owns at most one global sender ID; a wallet can
  override with one sender ID. Cash starts with no wallets and supports many.
- Profiles list shows profiles only; opening one shows its details and wallets,
  each wallet with a live transaction count and its own editor.
- Automatic bank/card creation from recognized financial SMS, with a parser
  toggle and setup flags.
- Merchant mappings created from transactions: raw name, display alias, and a
  default category that applies to future automatic rows. Managed in Settings.
- Review queue for low-confidence and failed parses, under Settings → Sync
  status; open a message to approve or reject it.
- Manual transaction entry.
- Category management with icon/color.
- Credit-card billing anchored on a monthly cycle start day and inclusive
  cycle length, with the cycle end as the due date, invoice filters, and
  reminders.
- Budgets with repeating or fixed periods.
- Dashboard with spend, income, category, trend, top-category, and budget
  summaries.
- Notifications for budgets, invoices, review, parse failures, and new cards.
  Review notifications open Settings → Sync status.
- The downloaded local AI model is stored in shared
  `Download/ExpensesTracker/models`, is kept by "Delete all data", and survives
  an app reinstall.
- CSV import/export is intentionally deferred; SMS inbox import remains.
- Multi-device sync is out of scope; one device per server, local data wins.

## Non-negotiables

- Raw SMS text is never shown in the feed, lists, notifications, logs, or sync
  payload. It may be shown only in the Sync status message detail, where the user
  must fill in or approve the parse (or inspect/delete the message).
- Amounts use minor units and tabular numerals; never floats.
- Every parsed row can be corrected and re-queued.
- The feed stays usable with thousands of local rows.
- Rule parsing is authoritative for amount, currency, date, direction, and bank.
- Material 3 structure: top app bar, bottom navigation, modal bottom sheet,
  full-screen editor, snackbars, Material pickers. No iOS patterns.
- Manual entry and review approval both create a normal transaction that syncs
  like any other row.

## Five-second test

1. Screen title and the row count are visible immediately.
2. The newest transactions are visible without scrolling past a wall of filters.
3. Filters open on demand, not permanently.
4. A row shows merchant, amount, time, profile, origin, and only the status that
   needs attention.
5. Tapping a row opens the full correction form; the add action is one tap away.
