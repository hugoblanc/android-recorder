package fr.hugoblanc.recorder

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    /** Typed by the user or suggested by Mistral. */
    fun title(audio: File): String? =
        sidecar(audio, "title").takeIf { it.exists() }?.readText()?.takeIf { it.isNotEmpty() }

    /** A blank title goes back to the date. It is kept as such, so that none is suggested again. */
    fun setTitle(audio: File, title: String) {
        sidecar(audio, "title").writeText(title.trim())
        transcript(audio)?.let { saveTranscript(audio, it) }
        mutableTitleChanges.update { it + 1 }
    }

    fun untitled(): List<File> = list().filter { hasTranscript(it) && !sidecar(it, "title").exists() }

    /** Never replaces the user's choice, nor brings back a deleted recording. */
    fun suggestTitle(audio: File, title: String) {
        if (title.isNotBlank() && audio.exists() && !sidecar(audio, "title").exists()) setTitle(audio, title)
    }

    fun delete(audio: File) {
        listOf("json", "json.part", "title", "sent").forEach { sidecar(audio, it).delete() }
        audio.delete()
    }

    private fun transcriptFile(audio: File) = sidecar(audio, "json")

    private fun sidecar(audio: File, extension: String) = File(dir, "${audio.nameWithoutExtension}.$extension")

    companion object {
        private val mutableTitleChanges = MutableStateFlow(0)

        /** Moves whenever a title does, for the screens to read it again. */
        val titleChanges: StateFlow<Int> = mutableTitleChanges.asStateFlow()
    }
}
