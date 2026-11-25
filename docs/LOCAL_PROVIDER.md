# Local LiteRT Provider Notes

## Artifact and paths

- File: `Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm`
- Size: `343,490,560`
- SHA-256: `bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0`
- Store under `filesDir/models/` (excluded from backup).
- Download to `.part`, verify size + SHA-256, then atomically rename.
- Keep a small `.sha256` sidecar only after successful verification; never trust a
  partial file.

## Runtime facts verified from `litertlm-android:0.20.0`

```kotlin
Engine(
    EngineConfig(
        modelPath = path,
        backend = Backend.CPU(), // try GPU and fall back to CPU
        cacheDir = cacheDir,
        maxNumTokens = 4096,
    )
).also { it.initialize() }

val conversation = engine.createConversation(
    ConversationConfig(
        systemInstruction = Contents.of(systemPrompt),
        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
        maxOutputToken = 256,
        thinkingConfig = ThinkingConfig(false),
    )
)
val reply: Message = conversation.sendMessage(
    userPrompt,
    responseFormat = ResponseFormat.json(jsonSchema),
)
val text = reply.toString() // delegates to Contents.toString()
```

- `initialize`, `sendMessage`, `cancelProcess`, and `close` are blocking.
- Use one dedicated background executor for engine/conversation lifecycle.
- Close conversation before engine, exactly once.
- Do not initialize on the main thread.
- No streaming needed for one-shot extraction.
- `ResponseFormat.json(schema)` constrains the local model; still validate with
  `LlmResponseParser` and `LlmFieldValidator`.

## Device gating

- 64-bit device.
- At least a nominal 4 GB RAM, preferably 6 GB. Android reports a 4 GB device as
  roughly 3.7–3.9 GiB, so the gate uses 3.5 GiB and still rejects `isLowRamDevice`.
- Catch `OutOfMemoryError` / native init failures and fall back to rules.
- The model card reports roughly 1.5-2.1 GB peak RSS; the emulator should be given
  at least 4 GB RAM for manual runtime validation.

## Router behavior

- Local selected + model ready: local only. Never call remote.
- Local selected + model unavailable: rules only.
- Remote selected: remote; on failure, rules. It does not silently switch to local,
  because that would misreport provider metadata.
- Remote requires matching consent host + key + model; never silently bypass consent.
- The rule parser remains authoritative for numeric/date/direction fields.

## Test strategy

Unit tests use a fake `LocalEngine` and fake download server; do not require the model.
The real engine is validated on a device in Phase 7 with the checksum-verified artifact.
