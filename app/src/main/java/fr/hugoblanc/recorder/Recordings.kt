package fr.hugoblanc.recorder

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Audio files on disk, in app-private storage. The file name is the start time. */
class Recordings(private val context: Context) {
    private val dir = File(context.filesDir, "recordings").apply { mkdirs() }

    fun newFile(): File =
        File(dir, LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".ogg")

    fun list(): List<File> =
        dir.listFiles { f -> f.extension == "ogg" }.orEmpty().sortedByDescending { it.name }

    fun transcript(audio: File): Transcript? =
        transcriptFile(audio).takeIf { it.exists() }?.let { Transcript.fromJson(it.readText()) }

    fun hasTranscript(audio: File): Boolean = transcriptFile(audio).exists()

    fun saveTranscript(audio: File, transcript: Transcript) {
        // Deleted while it was being transcribed.
        if (!audio.exists()) return
        // Written aside then renamed, so that a half-written file is never read.
        val partial = sidecar(audio, "json.part")
        partial.writeText(transcript.toJson(audio, title(audio).orEmpty()))
        check(partial.renameTo(transcriptFile(audio))) { "Could not save the transcript" }
        SyncWorker.enqueue(context)
    }

    /** Transcripts that the Mac does not have in their current version. */
    fun unsent(): List<File> = list().filter { audio ->
        val transcript = transcriptFile(audio)
        val sent = sidecar(audio, "sent")
        transcript.exists() && (!sent.exists() || sent.readText() != transcript.lastModified().toString())
    }

    fun send(audio: File, send: (String) -> Unit) {
        val transcript = transcriptFile(audio)
        // Taken first: an edit made during the transfer must be sent too.
        val version = transcript.lastModified().toString()
        send(transcript.readText())
        if (audio.exists()) sidecar(audio, "sent").writeText(version)
    }

    /** The title given by the user, if any. */
    fun title(audio: File): String? = sidecar(audio, "title").takeIf { it.exists() }?.readText()

    /** A blank title goes back to the date. */
    fun setTitle(audio: File, title: String) {
        val file = sidecar(audio, "title")
        if (title.isBlank()) file.delete() else file.writeText(title.trim())
        transcript(audio)?.let { saveTranscript(audio, it) }
    }

    fun delete(audio: File) {
        listOf("json", "json.part", "title", "sent").forEach { sidecar(audio, it).delete() }
        audio.delete()
    }

    private fun transcriptFile(audio: File) = sidecar(audio, "json")

    private fun sidecar(audio: File, extension: String) = File(dir, "${audio.nameWithoutExtension}.$extension")
}
