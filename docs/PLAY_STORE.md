# Google Play Policy Notes

## SMS permission

The app requests `RECEIVE_SMS` for live bank notifications and `READ_SMS` for
two optional actions: importing older inbox messages on the Settings page, and
listing sender IDs in the bank editor's **Choose from inbox** picker. It does not
request `SEND_SMS` or default-SMS-handler access. `READ_SMS` is requested at
runtime only after the user taps the relevant action and after a prominent
disclosure. Denying it leaves live ingestion fully usable.

The sender picker deliberately scans only sender IDs and dates; it never
projects the SMS body column. This keeps channel selection outside the
message-content path and gives the reviewer a concrete, verifiable limit.

Google Play's SMS/Call Log policy lists **SMS-based money management** (for
example budgeting apps) as a possible exception, but it requires:

- a Permissions Declaration Form,
- a prominent disclosure and consent before requesting the permission,
- a privacy policy,
- proof that SMS access is core functionality,
- strict limits: no exfiltration of unrelated personal SMS content.

The app filters to two allowlisted bank senders before storage and never sends
raw SMS to the sync API. The inbox reader skips every non-allowlisted body while
scanning and never stores or uploads it. In remote LLM mode, message text may be
sent to a user-configured parsing provider; this must be disclosed and consented
to per host.

Play review is not guaranteed. For personal/sideload distribution, Play review
does not apply, but the same privacy controls should remain.

## All files access (local model)

The local AI model is stored in the public `Download/ExpensesTracker/models`
folder so it survives "Delete all data" and an app reinstall. Android 11+
requires `MANAGE_EXTERNAL_STORAGE` for that path. This permission makes the app
**ineligible for Google Play distribution**; the app is intended for
personal/sideload use. If Play distribution is ever required, the model must
move back to app-private storage (and be re-downloaded after a reinstall) or use
a user-selected Storage Access Framework location. Without the grant the app
already falls back to app-private storage, so only the reinstall guarantee is
lost.

## Data safety

If remote parsing or sync is enabled, the app transmits financial transaction
data (and, for remote parsing, message text) off-device. Complete the Data Safety
form accordingly. API keys and sync tokens are user-provided and stored locally.

## Ads/analytics

No ads, analytics SDKs, or tracking are included. Do not add third-party SDKs
that collect SMS or financial data without updating the disclosure and policy.

## Required before publishing

- Final privacy policy URL with operator identity/contact and retention terms.
- Prominent disclosure in the SMS permission flow.
- Permissions Declaration Form.
- Verify that remote parsing providers are clearly named and consented.
- Test with the target Play SDK requirements.
