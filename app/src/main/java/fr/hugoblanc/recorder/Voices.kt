package fr.hugoblanc.recorder

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.log10
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** [id] is what the API sees instead of the name, which may hold characters a form field cannot. */
data class VoiceSample(val id: String, val name: String, val wav: File)

/** Voices to recognise: the phone's owner, and the people whose voice was kept from a meeting. */
class Voices(context: Context) {
    private val dir = File(context.filesDir, "voice").apply { mkdirs() }

    fun owner(): VoiceSample? = read(OWNER_ID)

    /** Most recently kept first. */
    fun others(): List<VoiceSample> = dir.listFiles { f -> f.extension == "wav" }.orEmpty()
        .filter { it.nameWithoutExtension != OWNER_ID }
        .sortedByDescending { it.lastModified() }
        .mapNotNull { read(it.nameWithoutExtension) }

    /** What to send with a recording. */
    fun toSend(): List<VoiceSample> = (listOfNotNull(owner()) + others()).take(MAX_SENT)

    /** Replaces the sample of the same name, if there is one. */
    fun keep(name: String, wav: ByteArray) {
        val id = others().find { it.name.equals(name, ignoreCase = true) }?.id ?: "voice-${UUID.randomUUID()}"
        write(id, name, wav)
    }

    fun delete(sample: VoiceSample) {
        sample.wav.delete()
        nameFile(sample.id).delete()
    }

    private fun read(id: String): VoiceSample? {
        val wav = File(dir, "$id.wav")
        return if (wav.exists() && nameFile(id).exists()) VoiceSample(id, nameFile(id).readText(), wav) else null
    }

    private fun write(id: String, name: String, wav: ByteArray) {
        File(dir, "$id.wav").writeBytes(wav)
        nameFile(id).writeText(name.trim())
    }

    private fun nameFile(id: String) = File(dir, "$id.txt")

    /**
     * Records for [SECONDS] and replaces the previous sample only once complete.
     * Mistral asks for 3 to 15 seconds and prefers lossless audio, hence WAV.
     */
    @SuppressLint("MissingPermission") // The caller asks for the microphone first.
    suspend fun recordOwner(name: String, onLevel: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val samples = ShortArray(SAMPLE_RATE * SECONDS)
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val recorder = AudioRecord(
            // Same source as the meetings: a close match is easier to recognise.
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes, SAMPLE_RATE),
        )
        var loudSteps = 0
        var steps = 0
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IOException("Micro indisponible")
            recorder.startRecording()
            val step = SAMPLE_RATE / 20
            var filled = 0
            while (filled < samples.size) {
                coroutineContext.ensureActive()
                val read = recorder.read(samples, filled, minOf(step, samples.size - filled))
                if (read <= 0) throw IOException("Micro interrompu")
                val level = toLevel((filled until filled + read).maxOf { abs(samples[it].toInt()) })
                steps++
                if (level > SPEECH_LEVEL) loudSteps++
                onLevel(level)
                filled += read
            }
        } finally {
            recorder.release()
        }
        if (loudSteps < steps / 2) throw IOException("Trop de silence : parle sans t'arrêter, plus près du micro")
        write(OWNER_ID, name, wav(samples, SAMPLE_RATE))
    }

    companion object {
        const val SECONDS = 10
        private const val OWNER_ID = "owner"

        /** The API takes 8 samples, and 10 speakers counting the unknown ones. */
        private const val MAX_SENT = 8
        private const val SAMPLE_RATE = 24_000
        private const val SPEECH_LEVEL = 0.3f
    }
}

/** Peak amplitude (0 to 32767) to a 0..1 level on a decibel scale, as the ear hears it. */
fun toLevel(amplitude: Int): Float {
    if (amplitude <= 0) return 0f
    val decibels = 20 * log10(amplitude / 32_767f)
    return ((decibels + 55) / 50).coerceIn(0f, 1f)
}

/** 16-bit mono WAV file. */
fun wav(samples: ShortArray, sampleRate: Int): ByteArray {
    val dataSize = samples.size * 2
    return ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray())
        putInt(36 + dataSize)
        put("WAVEfmt ".toByteArray())
        putInt(16)
        putShort(1) // PCM
        putShort(1) // mono
        putInt(sampleRate)
        putInt(sampleRate * 2)
        putShort(2)
        putShort(16)
        put("data".toByteArray())
        putInt(dataSize)
        samples.forEach { putShort(it) }
    }.array()
}
