# Setup / Settings Surface

This is the only frontend for now. No transaction list.

## Screen

One scrollable Compose screen with sections:

1. **SMS access**
   - Prominent disclosure: only CIB/HSBC transaction messages are read; raw
     messages stay encrypted on-device; unknown senders are ignored.
   - Runtime `RECEIVE_SMS` status and request button.
   - Do not request `READ_SMS`.

2. **Parser**
   - On-device / API segmented choice.
   - On-device: model status, download progress, download/delete, device
     capability note.
   - API: base URL, password API-key field (never prefilled), saved/clear state,
     fetch models, model dropdown or manual ID, structured-output mode, consent
     checkbox, test connection.
   - Consent stores the normalized origin (`scheme://host[:port]`). Changing the
     origin clears consent.

3. **Sync**
   - Base URL, password token field, saved/clear state.
   - Save and "Sync now".
   - Explain that unsynced transactions queue and retry.

4. **Status**
   - Transactions, pending/synced/blocked outbox counts.
   - Raw SMS count.
   - Model state.
   - Refresh button.
   - Manual sync.

## Data/UI rules

- API key and sync token are written via `SecretStore` on `Dispatchers.IO`.
- Never prefill or log a secret; show only "saved" and a clear action.
- Use typed provider/sync errors; never surface response bodies.
- Model download progress comes from `LocalModelManager.status`.
- Keep the app open during a model download for this phase; a background download
  worker is a later refinement.
- Settings persist immediately through `SettingsRepository`.
- Remote test connection uses synthetic text and does not require consent.
- Real remote parsing requires consent.
- Local mode never calls remote.
- If local model is not ready/device unsupported, the app tells the user rules
  fallback is active.
- No transaction content is rendered.

## ViewModel

- Hilt `@HiltViewModel`.
- Collect settings and model status as StateFlow.
- Expose typed UI state (busy flags, messages, remote model list, counts).
- Reload counts after sync/download/actions and on resume.
- Validate remote URL with the existing endpoint parser.
- Use `SyncScheduler` for manual sync.

## Acceptance

- App launches to the setup screen.
- Permission can be granted; settings persist across restart.
- API key/token are masked and not readable after save.
- Model download shows progress and readiness.
- Fetch models/test connection work against the mock OpenAI server.
- Manual sync works against the mock sync server.
- Status counts update after an SMS is ingested.
