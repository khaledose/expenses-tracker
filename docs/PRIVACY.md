# Privacy Notice (Draft)

Expenses Tracker processes bank transaction messages locally on the device.

## Data accessed

- SMS messages received from senders explicitly allowlisted as `CIB` and
  `HSBC`.
- If the user chooses **Import existing messages**, the app reads the SMS inbox
  to find earlier messages from those same two senders. Every other sender is
  skipped while scanning and is never stored, parsed, or uploaded.
- If the user chooses **Choose from inbox** in a bank editor, the app lists
  sender IDs, message counts, and message dates from the inbox. That scan never
  requests the message body column, so it does not read, show, store, log, or
  transmit message text.
- Messages from other senders, OTPs, balance-only alerts, and marketing are
  ignored before storage.

## On-device storage

- Raw SMS bodies and parsed transactions are stored in a SQLCipher-encrypted
  Room database.
- The database passphrase is protected by Android Keystore.
- API keys and sync tokens are stored as Keystore-wrapped ciphertext.
- Database, preferences, DataStore, and model files are excluded from Android
  backup and device-transfer.

## Local parsing

In On-device mode, message text never leaves the phone. The Qwen3-0.6B model is
downloaded to app-private storage and runs locally.

## Remote parsing (opt-in)

If the user selects API mode and consents, message text is sent to the configured
OpenAI-compatible endpoint for parsing. The app shows the normalized host before
consent. The API key is sent only to that endpoint. Raw SMS is not sent to the
sync API. The provider's own retention/training terms apply.

## On-device display

The Transactions page shows parsed fields (merchant, amount, currency, date,
bank, instrument suffix, category, parse confidence) and the outbox sync state.
A user can correct those parsed fields; the raw SMS body is never shown in the
correction dialog. The app never renders or logs raw SMS bodies.

Profile groups, wallet sender overrides, and merchant aliases/default categories
are local-only metadata. They never enter the sync payload. Merchant names come
from parsed transactions, not from raw SMS bodies.

## Sync

Only parsed transaction fields are uploaded to the user-configured sync API:
client id, timestamp/date precision, bank code, merchant, amount in minor units,
currency, direction, category, channel, reference, and parser version. Raw SMS,
card/account suffixes, API keys, and sync tokens are not included in the payload.

## User control

- SMS permissions, including the optional inbox-read permission, can be revoked
  in Android settings.
- The API key and sync token can be cleared in the app.
- The local model can be deleted.
- Sync is disabled when no URL/token is configured.

## Contact

Add the operator's contact details and retention policy before distribution.
This is a template, not legal advice.
