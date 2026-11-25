package com.expensetracker.data.llm.local

import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Indirection that lets [DefaultLocalModelManager] release a loaded engine
 * before deleting the model file without a Hilt dependency cycle.
 */
@Singleton
class LocalEngineRegistry @Inject constructor() {

    private val releaser = AtomicReference<(() -> Unit)?>(null)

    fun register(releaser: () -> Unit) {
        this.releaser.set(releaser)
    }

    /** Closes any loaded LiteRT engine; safe when nothing is loaded. */
    fun releaseLoadedEngine() {
        releaser.get()?.invoke()
    }
}
