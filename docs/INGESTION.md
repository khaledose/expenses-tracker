# SMS Ingestion Design

## Receiver

- `RECEIVE_SMS` + manifest receiver for `android.provider.Telephony.SMS_RECEIVED`.
- Receiver protected with `android.permission.BROADCAST_SMS` and `exported=true`
  (system-only sender); app must hold `RECEIVE_SMS` at runtime.
- Join multipart bodies; use the first message's sender and `timestampMillis`.
- Use `goAsync()` only for a short DB insert + WorkManager enqueue.
- Never write the SMS body into WorkManager input data. WorkManager's database is not
  SQLCipher-encrypted.
- Unknown sender, OTP/verification, and non-transaction candidate messages are dropped
  before storage.
- Exact sender allowlist is case-insensitive/trimmed; no prefix matching.

## Raw-first persistence

1. Compute `SHA-256(sender|timestamp|body)`.
2. Insert encrypted `raw_sms` with `INSERT OR IGNORE`.
3. If duplicate, read the existing row. If it already has a transaction, stop.
4. Enqueue unique `ProcessSmsWorker` with only the `rawSmsId`.
5. If parsing later fails, the encrypted raw row remains for a future reparse.

This ordering avoids losing a message if model inference is slow or the process dies.

## Worker

- Idempotent: if `transactionRepository.findTransactionForRawSms(rawId)` exists, stop.
- Load raw body from SQLCipher.
- Resolve bank by stored `bankId` (or sender fallback).
- Build the current parser via the LLM router/settings.
- Run `ParserPipeline`; rules remain authoritative.
- Persist transaction + outbox atomically against the existing raw row.
- Enqueue sync via a `SyncScheduler` interface (Phase 5 implementation).
- Parse failure: leave raw row, no transaction, return success to avoid infinite retry.
- Transient DB error: `Result.retry()`.
- No raw SMS logging.

## Inbox import

Live broadcasts only cover messages that arrive while the app is installed. The
Settings screen offers an optional `READ_SMS` import for older messages:

1. Ask for `READ_SMS` only when the user taps the import action. Granting it
   starts the import immediately; denying it shows a recovery hint.
2. `AndroidSmsInboxReader` queries `Telephony.Sms.Inbox` newest first and maps
   only rows whose trimmed sender exactly matches the bank directory allowlist.
   Non-bank bodies are skipped while scanning and never stored.
3. `DefaultSmsInboxImporter` passes each match to the same `SmsIngestor` used by
   the receiver, so OTP/marketing/balance filters and fingerprints apply
   identically.
4. Every new or still-pending raw row gets a unique `ProcessSmsWorker`; parsing
   is never done inline. Re-importing is idempotent: an existing processed row
   is reported as already imported and is not enqueued.
5. The scan is capped at 2,000 matches (`SmsInboxReader.DEFAULT_LIMIT`). The
   summary tells the user when older messages were skipped.

The imported body is handled exactly like a broadcast body: encrypted at rest,
never placed in WorkManager input data, and never logged.

## Filters

Drop OTP/verification messages before storing. Candidate heuristic: currency/amount or
transaction verbs (charged, used for, debit, credit, purchase, refund, transfer, خصم,
تحويل, شراء, استرداد). Do not send OTP or marketing messages to a remote LLM.

Implementation (`SmsCandidateFilter`, pure): OTP indicators are checked first and win
even when an amount is present. Marketing indicators then reject the message unless it
also carries both money and a strong charge/transfer verb. Remaining messages need a
currency/amount or a transaction verb. Arabic uses substring matching because Java word
boundaries do not apply to Arabic script. See `DECISIONS.md` (Phase 4) for the exact
lists.

## Testing

- Ingest each of the four fixtures; raw row and bank id present.
- Duplicate delivery creates one raw row.
- OTP, unknown sender, and non-candidate messages create nothing.
- Processing is idempotent and creates exactly one transaction + outbox row.
- Parse failure leaves raw SMS and creates no transaction.
- Sync scheduler invoked once after successful persistence.
- No body content in WorkManager input data or logs.
- Inbox cursor mapping filters by sender, maps subscription/date, and reports
  truncation at the scan limit.
- Re-importing the same rows creates no duplicate raw rows and does not enqueue
  already-processed messages.
