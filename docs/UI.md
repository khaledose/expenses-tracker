# App Surfaces

Two Compose pages under one bottom navigation dock:

- **Transactions** — date-grouped, filtered transaction feed with a full-screen
  correction editor.
- **Settings** — setup/configuration plus the optional inbox import.

There is still no manual transaction entry.

The visual and interaction contract is `DESIGN.md`; product intent is
`PRODUCT.md`.

## App shell

- Material 3 `NavigationBar` with Transactions and Settings.
- The app-level `Scaffold` owns the dock and navigation-bar inset. Each page's
  top app bar consumes the status-bar inset; the shell adds no second top inset.
- The selected page survives configuration changes.
- Page content never nests a second scrolling container.

## Transactions page

1. **Top app bar**
   - Title `Transactions`.
   - Filter icon with a small active badge. Opens the filter sheet.
   - Sync icon. Shows a spinner while a manual sync is being queued.

2. **Summary**
   - `102 transactions`, `1 transaction`, `No matches`, or `No transactions`.
   - When a filter is active, a single scrollable row of removable chips for the
     bank and date range. Each chip's close icon clears that filter; the sheet
     also offers Clear all.

3. **Feed**
   - Newest first, grouped by bank-local date with Today / Yesterday /
     `25 November 2026` headers.
   - Flat 72 dp minimum rows with inset dividers, no per-row cards.
   - Merchant or category; `Category · Instrument`; tabular amount with the
     debit/credit sign; time. An inferred time is prefixed with `~`.
   - One status only when it matters: Blocked (error red), Review (low
     confidence or partial/failed parse), Pending (amber). Clean synced rows show
     no status.
   - The whole row is clickable and opens the editor.
   - Long histories page automatically within four rows of the end; a footer
     shows `Showing X of Y` and a fallback Load more button while more rows
     exist. The footer disappears when the list is complete.
   - Empty filtered state offers Clear filters. The unfiltered empty state
     offers Open settings.
   - First page is 50 rows; the query stays SQL-filtered and limited.

4. **Filter sheet**
   - `ModalBottomSheet` at the partial (about half-screen) anchor, drag handle.
   - Bank chips (All banks plus banks present locally), period chips in a
     `FlowRow`, and a Custom range button that opens the Material date-range
     picker.
   - Chips apply immediately. Clear all resets; Done hides the sheet.

5. **Correction editor**
   - Full-screen dialog with a top app bar (close, `Edit transaction`) and a
     sticky Save changes button.
   - Amount and currency; direction segmented control; Date and Time open the
     Material date/time pickers instead of asking for typed formats; merchant;
     category dropdown; instrument segmented control plus last four digits;
     optional reference.
   - Inline validation only. Saving marks the row PARSED, preserves the raw SMS
     link and parser provenance, and re-queues the outbox row.

Raw SMS bodies are never rendered. The feed observes Room, so parse and sync
state changes appear without a manual refresh.

## Settings page

One scrollable page below a pinned `Settings` top app bar. Flat sections
separated by dividers, no cards:

1. **SMS access** — permission state, request/open-settings actions.
2. **Import messages** — one short disclosure, inbox permission state, five
   range chips (This week, This month, This year, All messages, Custom), an
   optional custom start date, import action, scan summary.
3. **Parser** — On-device / API segmented choice; local model status, progress,
   download/delete, capability line; remote base URL, API key (masked),
   model fetch/select, structured-output mode, consent, test.
4. **Sync** — base URL, masked token, save, sync now, configured state.
5. **Status** — transaction/raw/pending/synced/blocked counts, model state,
   refresh.

Sections show at most one supporting sentence; policy disclosures are kept
accurate but not repeated. API keys and tokens are never prefilled or logged.
Required controls and test tags from the previous phase are preserved.

## Data/UI rules

- API key and sync token are written via `SecretStore` on `Dispatchers.IO`.
- Use typed provider/sync errors; never surface response bodies.
- Model download progress comes from `LocalModelManager.status`.
- Settings persist immediately through `SettingsRepository`.
- Remote test connection uses synthetic text and does not require consent.
- Real remote parsing requires consent; local mode never calls remote.
- Only parsed transaction fields are rendered; raw SMS bodies are not.

## ViewModels

- `SettingsViewModel`: Hilt `@HiltViewModel`; settings/model/counts StateFlows,
  typed busy flags and notices, plus `READ_SMS` state and inbox-import progress.
- `TransactionsViewModel`: Hilt `@HiltViewModel`; observes
  `TransactionFeedStore` with a filter and growing page limit, precomputes the
  date-grouped display feed on the IO dispatcher, owns filter state, correction
  saves, and sync now.
- Both are activity-scoped through `by viewModels()` in `MainActivity`.

## Acceptance

- App launches to the date-grouped feed under the dock.
- Both pages are reachable without losing their state.
- The filter sheet opens at partial height and filters in SQL.
- Every row is reachable through automatic or manual pagination.
- Tapping a row opens a full-screen editor; saving persists corrected values and
  returns the row to Pending sync.
- Light and dark themes, font scale 1.3, and an empty filtered result render
  without clipping.
