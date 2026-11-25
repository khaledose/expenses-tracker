# Local LLM Model

## Selected artifact

- Repository: `litert-community/Qwen3-0.6B`
- File: `Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm`
- Quantization: dynamic INT4 weights, FP32 activations
- Size: `343,490,560` bytes (~327.6 MiB)
- SHA-256: `bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0`
- Download URL:
  `https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm?download=true`
- License: Apache-2.0 (Qwen3-0.6B); LiteRT-LM is Apache-2.0.

The model must be downloaded to app-private storage, checksum-verified, and never
bundled in the APK or committed. Prefer a resumable download. Verify size and SHA-256
before the first inference. Reject partial/corrupt files and allow deletion.

## Runtime

Dependency: `com.google.ai.edge.litertlm:litertlm-android:0.20.0` (minSdk 24).

Verified API shape in 0.20.0:

```kotlin
val engine = Engine(
    EngineConfig(
        modelPath = absoluteModelPath,
        backend = Backend.CPU(), // try Backend.GPU() first on real devices
        cacheDir = context.cacheDir.absolutePath,
        maxNumTokens = 4096,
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

Use `ThinkingConfig(false)` for latency. Qwen3 thinking must be disabled. Prefer GPU on
real devices, fall back to CPU when GPU initialization fails. The emulator has no useful
OpenCL path; test CPU there.

## RAM

The model card reports roughly 1.5–2.1 GB peak process RSS for a 1,355-token prompt with
a 2,048-token KV cache. Gate local inference to devices with at least 4 GB RAM (prefer
6 GB) and fall back to rules on low-RAM devices or out-of-memory errors.

## Security

- The model file is public, so no secret is involved, but verify the checksum.
- Do not log prompts or replies containing SMS text.
- Model directory is excluded from backup.
