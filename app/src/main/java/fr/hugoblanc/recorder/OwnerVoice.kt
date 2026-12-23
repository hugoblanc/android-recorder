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
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.log10
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class VoiceSample(val name: String, val wav: File)

/** The phone owner's name and a few seconds of their voice, sent with every transcription. */
class OwnerVoice(context: Context) {
    private val dir = File(context.filesDir, "voice").apply { mkdirs() }
    private val wavFile = File(dir, "owner.wav")
    private val nameFile = File(dir, "owner.txt")

    fun read(): VoiceSample? =
        if (wavFile.exists() && nameFile.exists()) VoiceSample(nameFile.readText(), wavFile) else null

    fun delete() {
        wavFile.delete()
        nameFile.delete()
    }

    /**
     * Records for [SECONDS] and replaces the previous sample only once complete.
     * Mistral asks for 3 to 15 seconds and prefers lossless audio, hence WAV.
     */
    @SuppressLint("MissingPermission") // The caller asks for the microphone first.
    suspend fun record(name: String, onLevel: (Float) -> Unit) = withContext(Dispatchers.IO) {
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
        wavFile.writeBytes(wav(samples, SAMPLE_RATE))
        nameFile.writeText(name.trim())
    }

    companion object {
        const val SECONDS = 10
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
