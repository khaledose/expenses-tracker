package com.expensetracker.data.llm.local

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where the local model lives.
 *
 * The model is a large, non-secret artifact, so it is kept in the user-visible
 * `Download/ExpensesTracker/models` folder whenever the app may write there.
 * That folder survives "Delete all data" and an app reinstall. When the storage
 * permission is missing the app falls back to app-private storage and the
 * Parser page says so; the download still works either way.
 */
interface ModelStorageLocation {

    /** Active model directory. Access may create the directory on first read. */
    val dir: File

    /** True when [dir] is the shared Downloads folder. */
    val isShared: Boolean

    /** Pre-shared-storage location, kept for a one-time in-place migration. */
    val legacyPrivateDir: File

    /** Re-resolves after a permission change; call from ON_RESUME. */
    fun refresh()
}

/**
 * Pure access decision so the API-level rules are unit-testable.
 *
 * - API 30+ needs "All files access" (`MANAGE_EXTERNAL_STORAGE`).
 * - API 29 honours `requestLegacyExternalStorage` and needs no runtime grant.
 * - API 26-28 need the legacy `WRITE_EXTERNAL_STORAGE` runtime permission.
 */
internal fun canUseSharedModelStorage(
    sdkInt: Int,
    isExternalStorageManager: Boolean,
    legacyWriteGranted: Boolean,
): Boolean = when {
    sdkInt >= 30 -> isExternalStorageManager
    sdkInt >= 29 -> true
    else -> legacyWriteGranted
}

@Singleton
class AndroidModelStorageLocation @Inject constructor(
    @ApplicationContext private val context: Context,
) : ModelStorageLocation {

    override val legacyPrivateDir: File = File(context.filesDir, "models")

    private val sharedDir: File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        "ExpensesTracker/models",
    )

    @Volatile
    private var cached: Resolved? = null

    override val dir: File get() = resolve().dir

    override val isShared: Boolean get() = resolve().shared

    override fun refresh() {
        cached = null
    }

    private fun resolve(): Resolved {
        cached?.let { return it }
        val shared = hasSharedAccess() &&
            (sharedDir.isDirectory || runCatching { sharedDir.mkdirs() }.getOrDefault(false))
        val resolved = Resolved(
            dir = if (shared) sharedDir else legacyPrivateDir,
            shared = shared,
        )
        cached = resolved
        return resolved
    }

    private fun hasSharedAccess(): Boolean {
        val writeGranted = Build.VERSION.SDK_INT >= 29 ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        return canUseSharedModelStorage(
            sdkInt = Build.VERSION.SDK_INT,
            isExternalStorageManager = Build.VERSION.SDK_INT >= 30 &&
                Environment.isExternalStorageManager(),
            legacyWriteGranted = writeGranted,
        )
    }

    private data class Resolved(val dir: File, val shared: Boolean)
}
