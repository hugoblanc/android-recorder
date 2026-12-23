package fr.hugoblanc.recorder

import android.content.Context
import java.io.File

/** Names and terms that Mistral would otherwise misspell, one per line. */
class Vocabulary(context: Context) {
    private val file = File(context.filesDir, "vocabulary.txt")

    fun read(): List<String> = if (file.exists()) parse(file.readText()) else emptyList()

    fun write(text: String) = file.writeText(parse(text).joinToString("\n"))

    companion object {
        /** They share the model's context with the audio, so the list stays short. */
        const val MAX_TERMS = 100

        fun parse(text: String): List<String> =
            text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_TERMS)
    }
}
