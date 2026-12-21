---
name: Expenses Tracker
description: A private on-device bank-SMS expense ledger for Android.
colors:
  primary: "#006B57"
  on-primary: "#FFFFFF"
  primary-container: "#A6F2D8"
  on-primary-container: "#00201A"
  secondary: "#4B635B"
  on-secondary: "#FFFFFF"
  secondary-container: "#CEE9DF"
  on-secondary-container: "#08201A"
  tertiary: "#7A5900"
  on-tertiary: "#FFFFFF"
  tertiary-container: "#FFDF9E"
  on-tertiary-container: "#261A00"
  error: "#B3261E"
  on-error: "#FFFFFF"
  error-container: "#F9DEDC"
  on-error-container: "#410E0B"
  background: "#FBFDF9"
  on-background: "#191C1A"
  surface: "#FBFDF9"
  on-surface: "#191C1A"
  surface-variant: "#DBE5DF"
  on-surface-variant: "#3F4944"
  surface-container-lowest: "#FFFFFF"
  surface-container-low: "#F5F8F4"
  surface-container: "#EFF3EF"
  surface-container-high: "#E9EEE9"
  surface-container-highest: "#E3E8E3"
  outline: "#6F7973"
  outline-variant: "#BEC9C2"
  dark-primary: "#4FD8B4"
  dark-on-primary: "#00382C"
  dark-primary-container: "#005142"
  dark-on-primary-container: "#A6F2D8"
  dark-secondary: "#B2CCC2"
  dark-on-secondary: "#1D352E"
  dark-secondary-container: "#334B44"
  dark-on-secondary-container: "#CEE9DF"
  dark-tertiary: "#F5C24C"
  dark-on-tertiary: "#402D00"
  dark-tertiary-container: "#5C4200"
  dark-on-tertiary-container: "#FFDF9E"
  dark-error: "#FFB4AB"
  dark-on-error: "#690005"
  dark-error-container: "#93000A"
  dark-on-error-container: "#FFDAD6"
  dark-background: "#0E1512"
  dark-on-background: "#E1E8E2"
  dark-surface: "#0E1512"
  dark-on-surface: "#E1E8E2"
  dark-surface-variant: "#3F4944"
  dark-on-surface-variant: "#BEC9C2"
  dark-surface-container-lowest: "#090F0C"
  dark-surface-container-low: "#151E1A"
  dark-surface-container: "#1A2420"
  dark-surface-container-high: "#24302B"
  dark-surface-container-highest: "#2E3A34"
  dark-outline: "#89938D"
  dark-outline-variant: "#3F4944"
typography:
  display:
    fontFamily: "Roboto, sans-serif"
    fontSize: "45sp"
    fontWeight: 400
    lineHeight: "52sp"
  headline:
    fontFamily: "Roboto, sans-serif"
    fontSize: "24sp"
    fontWeight: 400
    lineHeight: "32sp"
  title-large:
    fontFamily: "Roboto, sans-serif"
    fontSize: "22sp"
    fontWeight: 600
    lineHeight: "28sp"
  title-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "16sp"
    fontWeight: 600
    lineHeight: "24sp"
  body-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
  body-small:
    fontFamily: "Roboto, sans-serif"
    fontSize: "12sp"
    fontWeight: 400
    lineHeight: "16sp"
  label-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "12sp"
    fontWeight: 500
    lineHeight: "16sp"
  label-small:
    fontFamily: "Roboto, sans-serif"
    fontSize: "11sp"
    fontWeight: 500
    lineHeight: "16sp"
  amount:
    fontFamily: "Roboto, sans-serif"
    fontSize: "16sp"
    fontWeight: 600
    lineHeight: "24sp"
    fontFeature: "tnum"
rounded:
  sm: "4px"
  md: "12px"
  card: "14px"
  sheet: "28px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "24px"
  xxl: "32px"
components:
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.on-primary}"
    rounded: "{rounded.md}"
    padding: "16px 24px"
  button-outlined:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.primary}"
    rounded: "{rounded.md}"
    padding: "16px 24px"
  filter-chip:
    backgroundColor: "{colors.surface-container-high}"
    textColor: "{colors.on-surface-variant}"
    rounded: "{rounded.sm}"
    height: "32px"
  transaction-row:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.on-surface}"
    height: "72px"
  bottom-nav:
    backgroundColor: "{colors.surface-container}"
    textColor: "{colors.on-surface-variant}"
    height: "80px"
  settings-row:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.on-surface}"
    height: "56px"
---

# Design System: Expenses Tracker

## Overview

**Creative North Star: "The Private Ledger"**

Expenses Tracker is a calm, private paper ledger that happens to run on Android.
It is used in short, frequent sessions: one person checking a card charge,
usually one-handed, sometimes in poor light, occasionally with large system
font. The interface should feel trustworthy, dense enough to scan, and quiet
enough that money and status are the only things that draw the eye.

This is an **Operate** surface. Material 3 governs structure, navigation, and
interaction. Brand is expressed through the ink-green palette, tabular money,
precise spacing, and a consistent authored icon family — never through off-spec
controls or decoration. The app is not a dashboard to admire; it is a ledger to
finish.

**Key characteristics:**

- Calm neutral surfaces; ink-green is the only brand color.
- Flat rows and dividers, not nested cards.
- Money is always tabular and never floats.
- One primary action per screen; the feed stays the center of gravity.
- Dark theme is first-class; large text and one-handed use are default tests.
- Native Android expectations: system Back, edge-to-edge insets, Material
  pickers, sheets, and dialogs.

## Colors

Material 3 roles only. Never hard-code a raw hex in a composable; use the theme
roles. Dynamic color is intentionally disabled so the ledger identity is stable.

### Light

| Role | Value |
| --- | --- |
| primary | `#006B57` |
| onPrimary | `#FFFFFF` |
| primaryContainer | `#A6F2D8` |
| onPrimaryContainer | `#00201A` |
| secondary | `#4B635B` |
| onSecondary | `#FFFFFF` |
| secondaryContainer | `#CEE9DF` |
| onSecondaryContainer | `#08201A` |
| tertiary | `#7A5900` |
| onTertiary | `#FFFFFF` |
| tertiaryContainer | `#FFDF9E` |
| onTertiaryContainer | `#261A00` |
| error | `#B3261E` |
| onError | `#FFFFFF` |
| errorContainer | `#F9DEDC` |
| onErrorContainer | `#410E0B` |
| background | `#FBFDF9` |
| onBackground | `#191C1A` |
| surface | `#FBFDF9` |
| onSurface | `#191C1A` |
| surfaceVariant | `#DBE5DF` |
| onSurfaceVariant | `#3F4944` |
| surfaceContainerLowest | `#FFFFFF` |
| surfaceContainerLow | `#F5F8F4` |
| surfaceContainer | `#EFF3EF` |
| surfaceContainerHigh | `#E9EEE9` |
| surfaceContainerHighest | `#E3E8E3` |
| outline | `#6F7973` |
| outlineVariant | `#BEC9C2` |
| inverseSurface | `#2E312F` |
| inverseOnSurface | `#EFF1EE` |
| scrim | `#000000` |

### Dark

| Role | Value |
| --- | --- |
| primary | `#4FD8B4` |
| onPrimary | `#00382C` |
| primaryContainer | `#005142` |
| onPrimaryContainer | `#A6F2D8` |
| secondary | `#B2CCC2` |
| onSecondary | `#1D352E` |
| secondaryContainer | `#334B44` |
| onSecondaryContainer | `#CEE9DF` |
| tertiary | `#F5C24C` |
| onTertiary | `#402D00` |
| tertiaryContainer | `#5C4200` |
| onTertiaryContainer | `#FFDF9E` |
| error | `#FFB4AB` |
| onError | `#690005` |
| errorContainer | `#93000A` |
| onErrorContainer | `#FFDAD6` |
| background | `#0E1512` |
| onBackground | `#E1E8E2` |
| surface | `#0E1512` |
| onSurface | `#E1E8E2` |
| surfaceVariant | `#3F4944` |
| onSurfaceVariant | `#BEC9C2` |
| surfaceContainerLowest | `#090F0C` |
| surfaceContainerLow | `#151E1A` |
| surfaceContainer | `#1A2420` |
| surfaceContainerHigh | `#24302B` |
| surfaceContainerHighest | `#2E3A34` |
| outline | `#89938D` |
| outlineVariant | `#3F4944` |
| inverseSurface | `#E1E8E2` |
| inverseOnSurface | `#2E312F` |
| scrim | `#000000` |

**Color rules:**

- Money direction is red for an expense (`DEBIT`) and green for income
  (`CREDIT`). Use `moneyColor`/`moneyTone`; never a raw hex. The status word
  ("Blocked", "Pending", "Review") still carries state, so colour is never the
  only signal.
- Green is brand and positive money (`CREDIT`). It is not decoration.
- Amber (`tertiary`) means pending, needs review, setup needed, or an incomplete
  step.
- Error red means blocked or failed, not a missing permission. The same red also
  marks an expense amount; the status word disambiguates.
- Synced rows get no colored status.
- Never set colored text on a colored container; use the matching `on*` role.
- Dividers use `outlineVariant` at full opacity, 1 px.

## Typography

Roboto system face; Material 3 scale. No custom font download.

| Use | Role | Weight |
| --- | --- | --- |
| Screen title | `titleLarge` | 600 |
| Section heading | `titleSmall` | 600 |
| Merchant / primary cell | `titleMedium` | 600 |
| Body | `bodyMedium` | 400 |
| Supporting | `bodySmall` | 400 |
| Chips / short labels | `labelMedium` | 500 |
| Status / metadata | `labelSmall` | 500 |
| Amount | `titleMedium` | 600, tabular figures |

Amount text must set `fontFeatureSettings = "tnum"` so columns do not dance.
Never use all-caps or wide letter-spacing for headings. Never use monospace for
money.

## Layout

- Spacing scale: `4 / 8 / 12 / 16 / 24 / 32` dp.
- Screen horizontal padding: 16 dp. List rows: 16 dp horizontal, 12 dp vertical.
- Minimum touch target: 48 dp, with 8 dp between adjacent targets.
- Edge-to-edge: the app Scaffold owns system bar insets; pages use zero content
  insets and do not double-apply.
- Bottom navigation: 3–5 peer destinations on compact width. The app uses four:
  Dashboard, Transactions, Budgets, Settings. On expanded width, use a
  navigation rail; never stretch a phone bottom bar onto a tablet.
- Top app bar for screen context. Pair with one primary action at most.
- Settings is a hub of sections and lists, not nested cards. Subpages use a top
  app bar with a back icon that also honors the system Back gesture.
- No nested scrolling containers. Lists own their scroll; sheets own theirs.

## Elevation & Depth

Elevation is tonal. Default to flat surfaces and 1 px dividers. Use the
`surfaceContainer*` roles for grouped regions, not drop shadows. Sheets and
dialogs may use the standard Material tonal elevation. Never stack cards inside
cards; never use arbitrary shadows for decoration.

## Shapes

- Chips: pill.
- Buttons: 12 dp.
- Cards: 14 dp.
- Bottom sheets: 28 dp top corners.
- Dialogs and menus: Material defaults.
- Avoid mixing corner languages. A new surface inherits these values.

## Components

### App shell

- `NavigationBar` with four items: Dashboard, Transactions, Budgets, Settings.
- Authored 24 dp vector icons, 2 dp stroke, one visual family. Never use emoji
  or text glyphs as icons.
- Each destination keeps its own state; re-selecting the current destination
  returns to its root. System Back always works.

### Transactions

- `TopAppBar`: title "Transactions"; actions: filter (badged only when the user
  narrows beyond the month default), sync, and add-manual (one primary action).
  No subtitle paragraph.
- Summary line under the app bar: row count plus a compact sort text button that
  shows the current order and opens a Material dropdown menu. In the normal
  month view the count names the period ("3 transactions this month").
  Removable active-filter chips follow on their own line only for real filters.
- Needs Review banner at the top when the queue is non-empty: one line, pending
  count, tap opens the queue. Use `tertiary`.
- Feed: date-grouped list for the date sorts only. Amount and merchant sorts
  render a flat list with no date headers, because a repeated or out-of-date
  header would contradict the order; every row already shows its own date and
  time. Group header `labelLarge` in `onSurfaceVariant`. Rows are flat,
  separated by inset dividers. No per-row card.
- Row: merchant or category, category · wallet · origin, amount, time, and only
  the status that needs attention (Pending, Blocked, Review). Synced shows no
  status. The amount is `error` red for an expense and `primary` green for
  income; unknown stays `onSurfaceVariant`.
- There is no review banner or review stack on this surface. Review is a Sync
  status list.
- Default view is **This month + Newest first**. The default month is the normal
  view, not an active filter: it gets no badge and no removable chip, and an
  empty feed reads "No transactions this month". "Clear all" is the explicit
  show-everything action and resets to **All time + Newest first**.
- Filters open in a modal bottom sheet, not permanently on screen. The sheet is
  an organized decision list with one control per section, in this order:
  **Sort, Period, Wallet, Category, Merchant, Amount, Sync status**. Each
  section uses `SectionHeader` and at most one short supporting line; no chip
  walls.
- Period: This month, Last 30 days, Last 3 months, This year, All time, Custom
  range (Material date-range picker). Invoice cycles belong **inside** Period
  under one small "Invoice cycle" label: when exactly one credit wallet is
  selected, show its current and previous cycles as chips with full dates and
  one "Due <date>" line for the selected/current cycle. A wallet that still
  needs setup gets one short line and a "Set billing cycle" action. All wallets,
  Unassigned, and non-credit wallets show no invoice hint. Selecting a cycle
  clears the date-preset selection so only one period control reads as active.
- Wallet: one picker row (All wallets / Unassigned / each wallet). The visible
  word is "Wallet", never "Profile". Category and Merchant are one picker row
  each; the category picker shows `CategorySwatch` + name and the merchant
  picker has a search field with the alias winning over the raw name.
- Amount: minimum and maximum in EGP in one row, minor-unit safe, with one short
  "Applies to EGP transactions." note. Chips format the range as tabular money.
- Sync status: All / Pending / Synced / Blocked chips.
- Sort: Newest first (default), Oldest first, Highest amount, Lowest amount,
  Merchant A–Z. The same five choices appear in the summary menu and the sheet's
  Sort picker. Selecting one applies immediately, resets pagination, and returns
  the feed to the top.
- There is no Bank filter, Type filter, Source filter, or free-text search; the
  Wallet picker covers accounts, cards, and banks.
- Pagination loads the next page automatically; keep a fallback load-more button.

### Transaction editor

- Full-screen, not a dialog. Own `Scaffold` with a top app bar: close icon, title
  "Edit transaction" or "Add transaction", no overflow.
- One scrolling column with 16 dp padding and exactly these fields, in order:
  Amount, Currency, Type, Date, Time, Merchant, Category, Wallet, Reference,
  Notes. Inline field errors only; no helper paragraphs.
- Type is a compact two-option segmented control labelled "Type": **Expense**
  (persisted `DEBIT`) or **Income** (persisted `CREDIT`). `UNKNOWN` is a parser
  outcome and is never offered; an older unknown row shows Expense and saves as
  `DEBIT`. A parsed `CREDIT` row stays Income unless the user chooses Expense.
- Instrument type and card last-4 are parser provenance, not editor fields. They
  are not shown or editable here and pass through unchanged on save.
- "Wallet" is the user-facing word for the shared `ProfilePicker`; its component,
  options, and test tags are unchanged.
- Amount and Currency sit in one row with the same text style and minimum
  height, and their errors render on one shared line below the row. A per-field
  supporting line is not allowed because it makes the two boxes different
  heights.
- Use Material date/time pickers; never make the user type a format.
- Sticky bottom bar with a full-width save button; inline field errors only.
- Manual entry uses Cash by default; wallet and category pickers reuse the
  shared components. Reference is optional, trimmed, whitespace-normalized, and
  capped at 120 characters.

### Forms and dialogs

- Every create/edit form is full-screen: transaction, budget, profile, wallet,
  merchant, and category. Own a top app bar with Back/close, one scrolling
  column, inline field errors, and a sticky primary save action. Never render a
  form as a centered card dialog.
- Keep true confirmations as dialogs: delete/merge/reject and data reset.
- Keep Material date/time pickers, the custom-range picker, the sender-picker
  overlay, and the transaction filter bottom sheet in their standard modal form.

### Sync status message detail

- Review lives under Settings → Sync status. There is no review queue or review
  banner on Transactions; the Awaiting review and Failed counters are the queue.
- Opening any status row shows one full-screen detail. The original SMS body is
  rendered **only there**; never in a status list, the feed, a notification, a
  log, or the sync payload. The list carries one short line: "Message text is
  shown only after opening a row."
- Awaiting review and Failed reuse the transaction-editor form: parsed fields
  prefilled, a confidence score, the same **Type** control (Expense or Income,
  never a raw direction), and editable instrument provenance.
- Approve is the primary action; Reject is a text/destructive action and must
  confirm because it is irreversible.
- One action set per status:
  - Received: Parse again, Delete message (the parsed transaction is kept).
  - Parsed: Delete transaction (also removes its sync queue row).
  - Awaiting review / Failed: Approve, Reject.
  - Synced: Remove from list (the transaction stays).
  - Pending: Sync now, Remove from queue (the transaction stays local and
    unsynced).
- Destructive actions confirm and explain the destination of any kept data.

### Dashboard

- Start with a compact summary band (total spend, period in full dates,
  transaction count, income shown separately), then budget status, a trend
  chart, then category breakdown and top categories.
- State the D8 definition in one line: debits only, transfers and cash
  withdrawals excluded.
- Filters are a chip row + bottom sheet, not a wall of controls: date preset
  (This month default, Last month, Last 30 days, This year, All time, Custom),
  profile (All / Unassigned / one wallet), and currency. A custom range uses
  Material date pickers.
- Use `surfaceContainer` bands for grouping; no cards inside cards.
- Charts are Canvas, dependency-free, readable without color alone: label
  values and provide an accessible text summary. Daily buckets for short
  ranges, weekly then monthly for longer ones.
- The budget band reports on-track / near / over counts and total budgeted vs
  spent; tapping it opens Budgets. No fake progress when no budget exists.
- Credits never reduce spend silently. If there is income but no spending,
  still show the income line and explain that the period has no spending.

### Budgets

- Flat list of budget rows: category, period, spent/limit, progress bar, threshold
  marker. Over/near states use error/tertiary text, not color alone.
- One primary action: add budget. Editing opens a full-screen form.
- A fixed budget is one closed period chosen in one Material date-range picker;
  the form shows a single "Period range" field (`start – end`), not two date
  fields. Every-N-days budgets keep their single start date.
- Ended fixed budgets remain visible with an "Ended" label and no active
  progress animation.

### Profiles, Merchants, and Categories

Three Settings subpages built from grouped flat lists and inset dividers.

**Profiles.** A list → detail → editor flow, not a wallet list:

- The Profiles list shows **profiles only**, one flat row per profile group:
  Cash, a bank, a mobile wallet, or Other. Each row shows the profile name,
  `Type · N wallets`, its one sender ID (or "No sender ID"; Cash omits the
  sender line), and auto-created/needs-setup badges. Tapping opens the profile
  detail. One add action creates a profile. Unassigned is not a profile and has
  no row here; it remains a transaction destination and a Transactions wallet
  filter.
- Profile detail content order is fixed: profile name, type, sender ID, then
  the `Wallets · N` section with the only add action (`+`) on the right, then
  wallet rows. Wallet rows show name, type, masked last-4, the current credit
  cycle in **full dates**, a live transaction count, setup state, and an
  `Override · <sender>` line when present. Tapping a wallet opens its editor.
- A non-Cash profile owns **at most one** global sender ID; uniqueness is
  enforced across every profile and wallet override. A wallet may hold at most
  one sender override; that override wins over the profile's sender.
- Sender IDs and wallet overrides are chosen **only from the inbox picker**.
  There is no manual text entry or Add button. The editor shows the assigned
  value with Remove, or one read-only "No sender ID" / "No override" row with
  "Choose from inbox to add one.", followed by one "Choose from inbox" action.
- Cash is seeded as a profile with **no wallets**. It can be empty, can hold
  multiple Cash wallets, and any Cash wallet can be deleted to Unassigned. The
  Cash profile itself cannot be deleted and stays sender-less.
- Credit billing is anchored on a monthly cycle start day (1–31) and an
  inclusive cycle length in days (1–60). The start clamps to short months and
  stays sticky (31 Jan → 28 Feb → 31 Mar). The cycle end is the statement due
  date; both inputs are required for a credit wallet.
- Wallet rows show the current cycle in **full dates**. The row does not repeat
  the due date, because it is already the cycle end.
- The wallet editor uses two stacked full-width numeric fields, **Cycle start
  day** (1–31) and **Cycle length (days)** (1–60), then one read-only preview of
  the current cycle in full dates and its derived due date. There are no billing
  date pickers; validation errors stay inline.
- Order is Cash, banks, mobile wallets, Other. Badges stay textual plus color,
  never color alone.
- Deletion explains its destination: wallets block profile deletion until the
  profile is empty, deleting a wallet moves its transactions to Unassigned, and
  merge is offered only between wallets in the same profile.
- Profile and wallet editors are full-screen pages with a top app bar, sticky
  save, and system Back. They are not centered dialogs.

**Merchants.** A searchable flat list of transaction-derived payees:

- Row primary text is the alias when one exists, otherwise the merchant name.
  The supporting line is the mapped category and live transaction count; a small
  `Raw: <name>` line appears only when an alias differs from the raw name.
- Tapping a row opens a full-screen editor with a read-only name, an optional
  alias (blank clears it), and `CategoryPicker`. The category mapping applies to
  future automatic rows; editing one transaction never rewrites the merchant.
- There is no delete action in this round. Merchant names, aliases, and category
  mappings stay local; the list never reads or shows raw SMS text.
- The empty state explains that merchants appear automatically from
  transactions.

**Shared rules.**

- Auto-created or needs-setup entries carry a tertiary badge and a short
  supporting line. Do not use a warning icon as the only signal.
- Credit billing cycles are always shown as full dates (`21 Oct – 20 Nov 2026`),
  never bare day numbers or a duplicated due date.
- Category rows show icon/color, name, and usage count. Category add/edit is a
  full-screen page.
- Category choices reuse `CategoryPicker` (swatch + name, optional explicit
  "None"); the authored icon/color palette lives in `CategoryVisuals`.
- The editor icon palette is weight-based and full width: **5 icons per row**,
  so the 10 authored icons form two balanced rows. Cells fill their share of
  the row with an 8 dp gap, keep the 12 dp rounded shape, and are at least
  48 dp. The selected cell uses the primary-container fill and stays obvious in
  both themes.
- The editor color palette is weight-based and full width: **6 colors per row**,
  so the 6 authored swatches form one complete row with no ragged trailing gap.
  The circular swatch sits inset about 4 dp inside a cell of at least 48 dp; the
  selected swatch keeps its border and check mark.
- Destructive actions require a confirmation dialog and explain where
  transactions will go.

### Settings hub

- Top app bar "Settings"; a flat list of the nine destinations with a short
  supporting line and chevron. No nested cards. Order: Profiles, Categories,
  Merchants, Parser, Sync server, Sync status, Notifications, SMS access,
  Data management.
- The six flow/setup destinations follow the three reference lists the user edits
  most; Sync status keeps its stable tags and only drops the old "Processing &"
  prefix from its label.
- Subpages use a top app bar with the destination name and a back icon.
- Subpages share `SettingsSubpage` (top app bar + back + one scroll column) and
  `SettingsSection` (titleSmall heading, at most one supporting line, 12 dp
  content rhythm, hairline divider between sections; the last section omits the
  divider). Status is textual via `SettingsStatusLine`; color is a secondary
  signal only.
- Secret fields are masked and never seeded from storage.

### Sync status

- Six counters sit directly under the app bar: Received, Parsed, Awaiting
  review, Failed, Synced, Pending. There is no section title or explanation above
  them; the app bar already names the surface.
- Every row stays flat, 56 dp minimum, with the count right-aligned and a
  chevron; tapping it opens that list. The loading indicator sits above the rows
  and does not shift them.
- List rows are tappable and open the message detail. Received, Parsed, Failed,
  and Awaiting review carry one short privacy line ("Message text is shown only
  after opening a row."); sync-only lists (Synced, Pending) carry no disclaimer.

### SMS access
- Two compact sections only: **Permission** then **Import messages**. No long
  disclosure paragraphs, no permanent-denial paragraph, no footer note.
- **Permission** is one status line ("SMS access granted" / "SMS access not
  granted"); only when missing, one primary "Allow SMS access" plus a text
  "Open app settings". Nothing else.
- **Import messages** is the inbox status line, one short prominent-disclosure
  sentence next to the action, five range chips in a `FlowRow` with 48 dp
  targets, an "Import from" date field only for Custom, one primary import
  button, progress while importing, and the result summary. If inbox access is
  missing the primary button reads "Allow inbox access".
- The disclosure stays one sentence ("Reads bank transaction messages only when
  you import. Message text stays on this device."). The full permission text
  lives behind a small "How SMS access works" text button at the end of the
  section that opens a Material dialog; the raw-SMS privacy guarantee is
  unchanged.
- Ranges, in order: This week, This month (default), This year, All messages,
  Custom. Lower bounds are 00:00 `Africa/Cairo`; This week starts on the locale
  week's first day, This month on day 1, This year on 1 January, and All messages
  has no bound.
- Custom is one closed range: a compact field shows `start – end` and opens one
  Material date-range picker. Both bounds are chosen in the same dialog, the end
  date is inclusive, and the end cannot precede the start. Cancelling keeps the
  previous range; a custom import never runs until both dates exist.
- One "Open app settings" action per state; never duplicate it.

### Notifications

- One channel per type or small grouped channels. Notification content uses
  parsed fields only; never raw SMS.
- Actions deep-link to the relevant screen: new card → profile editor, review →
  review queue, failure → review list, budget → budget detail.

## Do's and Don'ts

**Do**

- Use Material 3 components and theme roles.
- Keep rows flat and dense; let dividers do the grouping.
- Make money tabular; make status textual, not color-only.
- Reuse the shared `AmountText`, `SectionHeader`, `EmptyState`,
  `AppTopAppBar`, `CategoryPicker`, and `CategorySwatch` primitives.
- Test light, dark, font scale 1.3, one-handed reach, and system Back.
- Show empty, loading, error, and partial states for every new list.
- Use full dates for billing anchors, cycles, and due dates.
- Keep create/edit forms full-screen with a sticky primary action.
- Keep copy short and action-named ("Sync now", "Show results", "Save changes").

**Don't**

- Don't introduce a second palette, type scale, or icon family.
- Don't nest cards or use drop shadows for decoration.
- Don't show raw SMS in the feed, list, notification, log, or sync payload.
- Don't use iOS controls, bottom-only navigation on tablets, or Cupertino
  switches/dialogs.
- Don't hide the primary action in an overflow menu.
- Don't use color alone to communicate status.
- Don't seed a Cash wallet or show wallet rows in the Profiles list.
- Don't add a screen without a top app bar and a back path.
