# OpenAI-Compatible Parser Provider

## Configuration

User supplies:

- Base URL, for example `https://api.openai.com/v1`
- API key (secret store only)
- Model ID, chosen from `GET /models` or entered manually
- Structured-output mode: `AUTO` by default

Normalize the base URL by trimming whitespace and trailing slashes. If it already ends
with `/chat/completions`, use it as the chat endpoint and derive `/models` by replacing
that suffix. Otherwise append `/chat/completions` and `/models`.

Only `https://` is allowed in release builds. Reject `file://` and other schemes. Do not
follow redirects, or strip the `Authorization` header on cross-host redirects.

## Requests

Headers:

```http
Authorization: Bearer <key>
Content-Type: application/json
Accept: application/json
```

Chat body:

```json
{
  "model": "<model-id>",
  "messages": [
    {"role": "system", "content": "<prompt>"},
    {"role": "user", "content": "<sms>"}
  ],
  "temperature": 0,
  "max_completion_tokens": 256,
  "response_format": {"type": "json_object"}
}
```

Compatibility:

- Try JSON Schema if requested/supported.
- Fall back to `json_object`.
- Fall back to no `response_format`.
- If a provider rejects `temperature` or `max_completion_tokens`, retry once with the
  minimal payload and cache the capability for the endpoint/model.
- No streaming.
- One SMS per request.
- Timeouts: 10 s connect, 30 s read.

Models list:

```http
GET {base}/models
Authorization: Bearer <key>
```

Parse `data[].id`. Treat 404/405 as “manual model ID required”, not as a hard failure.

## Response

Read `choices[0].message.content`, which must be a JSON object. Some providers put the
JSON in `content` as an array of parts; support plain string first, then concatenate text
parts. Never trust the response; pass it through the shared JSON extractor and validator.

## Errors

| Status | Behavior |
|---|---|
| 400 unsupported optional field | retry once with minimal payload, then report |
| 401/403 | auth error, no retry; fall back to local/rules |
| 404 model/endpoint | permanent provider/configuration error |
| 408/409/425/429/5xx | transient; at most one retry |
| timeout/IO | transient; local/rules fallback |

## Privacy and secrets

- The API key is loaded from `SecretStore` at call time; never put it in the settings
  object, Room, logs, URLs, or sync requests.
- Remote parsing requires `ParserSettings.consentHost` to match the normalized endpoint
  origin (`scheme://host[:port]`). A legacy host-only value is accepted only for HTTPS on
  the default port, so scheme or port changes cannot silently reuse consent.
- OTP/promotional messages are filtered before this client is called.
- Test connection uses a synthetic message, not a stored user SMS.
