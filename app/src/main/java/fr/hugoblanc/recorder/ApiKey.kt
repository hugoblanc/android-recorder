package fr.hugoblanc.recorder

import android.content.Context
import java.io.File

/**
 * The user's Mistral key, in app-private storage and excluded from cloud backup.
 * Typed in the app, or sent by scripts/set-mistral-key.sh, which writes the same file.
 */
class ApiKey(context: Context) {
    private val file = File(context.filesDir, "mistral_key")

    fun read(): String? = file.takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null }

    fun write(key: String) = file.writeText(key.trim())
}
