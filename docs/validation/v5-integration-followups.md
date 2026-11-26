# v5 integration follow-ups

Items discovered while merging tasks that need a later hook or cleanup. The
orchestrator must close these before the final E2E acceptance.

| # | Item | Owner | Status |
| --- | --- | --- | --- |
| 1 | Call `BudgetAlertEvaluator.evaluateTransaction` after a persisted SMS transaction, a manual transaction, and a review approval so budget alerts are immediate, not only daily. | T12 / integration | open |
| 2 | Wire the review queue banner and route in `TransactionsScreen`/`AppRoot` to T06's review screens. | T11 | open |
| 3 | Replace the temporary "Parser opens the old SettingsScreen" bridge with the split Settings subpages. | T15 | open |
| 4 | Read notification deep-link extras in `MainActivity` and route to Review, Budget, New card, or Invoice. | T15 / T17 | open |
| 5 | Re-queue affected transactions through T04's outbox after profile merge/delete and category reassignment. | T09 / T10 | open |
| 6 | Update existing seeded category rows that still carry the old `#6750A4` purple to the ink-green default (without overwriting a user-chosen color). | T10 | open |
| 7 | Ensure the new-card notification bridge remains bound after profile/notification refactors. | T09 / T15 | open (bridge merged) |
| 8 | Wire the final Settings status lists and Data Management delete-all to the counters/cleanup APIs. | T15 | open |
| 9 | Remove temporary instrumentation fixtures and ensure screenshots contain no real SMS/secret. | T17 | open |
| 10 | Run the full four-fixture + unknown-sender + review + manual + budget + sync E2E on `emulator-5554`. | T17 | open |
