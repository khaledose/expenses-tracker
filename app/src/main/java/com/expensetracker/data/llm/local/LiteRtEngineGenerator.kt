package com.expensetracker.data.llm.local

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * CPU-only LiteRT-LM generator.
 *
 * Lifecycle:
 * - one daemon executor owns every blocking native call;
 * - the [Engine] is created and initialized lazily on that executor, then
 *   reused for all parses;
 * - a fresh one-shot [Conversation] is created per parse and always closed
 *   before the next call, so chat history cannot grow across messages;
 * - [release] closes the loaded engine but allows lazy re-initialization;
 *   [close] permanently shuts the executor down;
 * - conversation/engine close exactly once, conversation before engine.
 *
 * CPU is used deliberately: background SMS processing must stay predictable,
 * and a GPU/OpenCL failure could stall or freeze the process. Native failures
 * and [OutOfMemoryError] mark the generator unavailable until the engine is
 * released; the pipeline then falls back to rules.
 */
class LiteRtEngineGenerator(
    private val cacheDir: File,
    private val modelFileProvider: () -> File?,
    private val engineRegistry: LocalEngineRegistry,
) : LiteRtGenerator {

    private val closed = AtomicBoolean(false)
    private val callMutex = Mutex()

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, THREAD_NAME).apply { isDaemon = true }
    }
    private val executorDispatcher = executor.asCoroutineDispatcher()

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var unavailable: Boolean = false

    init {
        engineRegistry.register { release() }
    }

    override suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        jsonSchema: String,
    ): String = callMutex.withLock {
        if (closed.get()) throw LocalEngineException(LocalEngineFailure.ENGINE_CLOSED)
        withContext(executorDispatcher) {
            generateBlocking(systemPrompt, userPrompt, jsonSchema)
        }
    }

    override fun release() {
        if (closed.get()) return
        runCatching {
            executor.execute {
                unavailable = false
                closeEngine()
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            executor.execute {
                closeEngine()
                executor.shutdown()
            }
        }
    }

    private fun generateBlocking(
        systemPrompt: String,
        userPrompt: String,
        jsonSchema: String,
    ): String {
        if (closed.get()) throw LocalEngineException(LocalEngineFailure.ENGINE_CLOSED)
        if (unavailable) throw LocalEngineException(LocalEngineFailure.INITIALIZATION_FAILED)

        val modelFile = modelFileProvider()
            ?: throw LocalEngineException(LocalEngineFailure.MODEL_NOT_READY)
        val loaded = engine ?: initializeEngine(modelFile)

        val conversation: Conversation = try {
            loaded.createConversation(conversationConfig(systemPrompt))
        } catch (outOfMemory: OutOfMemoryError) {
            markUnavailable()
            throw LocalEngineException(LocalEngineFailure.OUT_OF_MEMORY, outOfMemory)
        } catch (error: Throwable) {
            markUnavailable()
            throw LocalEngineException(LocalEngineFailure.INITIALIZATION_FAILED, error)
        }

        var failed = false
        try {
            val reply = conversation.sendMessage(
                userPrompt,
                responseFormat = ResponseFormat.json(jsonSchema),
            )
            return reply.toString()
        } catch (outOfMemory: OutOfMemoryError) {
            failed = true
            throw LocalEngineException(LocalEngineFailure.OUT_OF_MEMORY, outOfMemory)
        } catch (error: Throwable) {
            failed = true
            throw LocalEngineException(LocalEngineFailure.INFERENCE_FAILED, error)
        } finally {
            // Conversation must be closed before the engine, including on a
            // native/OOM failure, so markUnavailable runs after this block.
            runCatching { conversation.close() }
            if (failed) markUnavailable()
        }
    }

    private fun initializeEngine(modelFile: File): Engine {
        if (!cacheDir.isDirectory) cacheDir.mkdirs()
        var created: Engine? = null
        try {
            created = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(),
                    cacheDir = cacheDir.absolutePath,
                    maxNumTokens = MAX_NUM_TOKENS,
                ),
            )
            created.initialize()
            engine = created
            unavailable = false
            return created
        } catch (outOfMemory: OutOfMemoryError) {
            runCatching { created?.close() }
            markUnavailable()
            throw LocalEngineException(LocalEngineFailure.OUT_OF_MEMORY, outOfMemory)
        } catch (error: Throwable) {
            runCatching { created?.close() }
            markUnavailable()
            throw LocalEngineException(LocalEngineFailure.INITIALIZATION_FAILED, error)
        }
    }

    internal fun conversationConfig(systemPrompt: String): ConversationConfig =
        ConversationConfig(
            systemInstruction = Contents.of(systemPrompt),
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
            maxOutputToken = MAX_OUTPUT_TOKENS,
            thinkingConfig = ThinkingConfig(false),
            // LiteRT-LM rejects ResponseFormat.json unless this opt-in is set;
            // without it every local parse fails after the engine loads.
            enableResponseFormat = true,
        )

    private fun markUnavailable() {
        unavailable = true
        closeEngine()
    }

    /** Must run on the single executor so it cannot race a conversation. */
    private fun closeEngine() {
        val current = engine
        engine = null
        if (current != null) runCatching { current.close() }
    }

    private companion object {
        const val THREAD_NAME: String = "litert-local-engine"
        const val MAX_NUM_TOKENS: Int = 4096
        const val MAX_OUTPUT_TOKENS: Int = 256
    }
}
