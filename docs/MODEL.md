# Local LLM Model

## Selected artifact

- Repository: `litert-community/gemma-4-E4B-it-litert-lm`
- File: `gemma-4-E4B-it.litertlm`
- Quantization: Gemma 4 mobile mix of 2-bit, 4-bit, and 8-bit weights
- Size: `3,659,530,240` bytes (~3.41 GiB)
- SHA-256: `0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0`
- Download URL:
  `https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm?download=true`
- License: Apache-2.0 (conversion repo); base model `google/gemma-4-E4B-it` is
  Apache-2.0 with the Gemma 4 license at
  `https://ai.google.dev/gemma/docs/gemma_4_license`.

The model must be downloaded to app-private storage, checksum-verified, and never
bundled in the APK or committed. Prefer a resumable download. Verify size and SHA-256
before the first inference. Reject partial/corrupt files and allow deletion.

## Runtime

Dependency: `com.google.ai.edge.litertlm:litertlm-android:0.20.0` (minSdk 24).
Gemma 4 requires LiteRT-LM v0.17 or later, so 0.20.0 is sufficient. The model
supports up to a 32k context; the app caps it at 2,048 tokens to match the
published memory figures.

Verified API shape in 0.20.0:

```kotlin
val engine = Engine(
    EngineConfig(
        modelPath = absoluteModelPath,
        backend = Backend.CPU(), // try Backend.GPU() first on real devices
        cacheDir = context.cacheDir.absolutePath,
        maxNumTokens = 2048,
    )
)
engine.initialize()
val conversation = engine.createConversation(
    ConversationConfig(
        systemInstruction = Contents.of(systemPrompt),
        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
        maxOutputToken = 256,
        thinkingConfig = ThinkingConfig(false),
    )
)
val reply = conversation.sendMessage(
    userPrompt,
    responseFormat = ResponseFormat.json(jsonSchema),
)
```

`Engine.initialize`, `Conversation.sendMessage`, and `close` are blocking. Run them on a
single dedicated background executor. Close the conversation before the engine, exactly
once. Do not initialize on the main thread.

Use `ThinkingConfig(false)` for latency. Gemma 4 thinking must be disabled
(`enable_thinking=false` in the chat template). Prefer GPU on
real devices, fall back to CPU when GPU initialization fails. The emulator has no useful
OpenCL path; test CPU there.

## RAM

The model card reports roughly 3.3 GB peak process RSS on Android CPU for a
1,024-token prompt with a 2,048-token KV cache (3,139 MB on Linux ARM). Gate
local inference to devices with at least 6 GB RAM (prefer 8 GB) and fall back to
rules on low-RAM devices or out-of-memory errors. Decode is about 17 tok/s on an
S26 Ultra CPU, so the first inference is noticeably slower than the previous
0.6B model.

## Security

- The model file is public, so no secret is involved, but verify the checksum.
- Do not log prompts or replies containing SMS text.
- Model directory is excluded from backup.
