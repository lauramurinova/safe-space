package lauramurinova.com.pico.content

import android.content.Context
import java.io.File

private const val PREFS_NAME = "safe_space"
private const val KEY_SPLAT_PATH = "last_splat_path"
private const val KEY_DOG_MODEL_PATH = "last_dog_model_path"
private const val PERSISTED_SPLAT_FILENAME = "safe-space-current.spz"

/**
 * Persists which generated splat is the user's current safe place, so relaunching the app can
 * reopen it directly instead of paying for a fresh Marble generation every time.
 */
object SafeSpaceStorage {

    /**
     * Returns the last generated splat, if any. Also recovers generations made before this
     * persistence existed (they were left in cacheDir, unreachable after a process restart) by
     * migrating the most recent one into durable storage.
     */
    fun loadLastSplat(context: Context): File? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedPath = prefs.getString(KEY_SPLAT_PATH, null)
        if (savedPath != null) {
            val file = File(savedPath)
            if (file.exists()) return file
        }

        val recovered = context.cacheDir
            .listFiles { f -> f.name.startsWith("safe-space-") && f.name.endsWith(".spz") }
            ?.maxByOrNull { it.lastModified() }
            ?: return null

        val destination = File(context.filesDir, PERSISTED_SPLAT_FILENAME)
        recovered.copyTo(destination, overwrite = true)
        saveLastSplat(context, destination)
        return destination
    }

    fun saveLastSplat(context: Context, file: File) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SPLAT_PATH, file.absolutePath)
            .apply()
    }

    fun loadLastDogModel(context: Context): File? {
        val savedPath = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DOG_MODEL_PATH, null)
            ?: return null
        val file = File(savedPath)
        return if (file.exists()) file else null
    }

    fun saveLastDogModel(context: Context, file: File) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DOG_MODEL_PATH, file.absolutePath)
            .apply()
    }
}
