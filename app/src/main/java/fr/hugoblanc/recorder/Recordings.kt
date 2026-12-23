package fr.hugoblanc.recorder

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Audio files on disk, in app-private storage. The file name is the start time. */
class Recordings(context: Context) {
    private val dir = File(context.filesDir, "recordings").apply { mkdirs() }

    fun newFile(): File =
        File(dir, LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".ogg")

    fun list(): List<File> =
        dir.listFiles { f -> f.extension == "ogg" }.orEmpty().sortedByDescending { it.name }

    fun transcript(audio: File): Transcript? =
        transcriptFile(audio).takeIf { it.exists() }?.let { Transcript.fromJson(it.readText()) }

    fun hasTranscript(audio: File): Boolean = transcriptFile(audio).exists()

    fun saveTranscript(audio: File, json: String) {
        // Written aside then renamed, so that a half-written file is never read.
        val partial = File(dir, "${audio.nameWithoutExtension}.json.part")
        partial.writeText(json)
        check(partial.renameTo(transcriptFile(audio))) { "Could not save the transcript" }
    }

    private fun transcriptFile(audio: File) = File(dir, "${audio.nameWithoutExtension}.json")
}
