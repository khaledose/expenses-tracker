# Google Play Policy Notes

## SMS permission

The app requests `RECEIVE_SMS` only. It does not request `READ_SMS`, `SEND_SMS`,
or default-SMS-handler access.

Google Play's SMS/Call Log policy lists **SMS-based money management** (for
example budgeting apps) as a possible exception, but it requires:

- a Permissions Declaration Form,
- a prominent disclosure and consent before requesting the permission,
- a privacy policy,
- proof that SMS access is core functionality,
- strict limits: no exfiltration of unrelated personal SMS content.

The app filters to two allowlisted bank senders before storage and never sends
raw SMS to the sync API. In remote LLM mode, message text may be sent to a
user-configured parsing provider; this must be disclosed and consented to per
host.

Play review is not guaranteed. For personal/sideload distribution, Play review
does not apply, but the same privacy controls should remain.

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
