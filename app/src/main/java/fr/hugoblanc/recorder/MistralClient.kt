package fr.hugoblanc.recorder

import java.io.File
import java.io.IOException
import java.time.Duration
import java.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/** The API said no, and asking again would not help. */
class RejectedException(message: String) : Exception(message)

class MistralClient(private val url: String = "https://api.mistral.ai/v1/audio/transcriptions") {
    private val http = OkHttpClient.Builder()
        .writeTimeout(Duration.ofMinutes(2))
        // Nothing comes back until the whole recording is transcribed.
        .readTimeout(Duration.ofMinutes(30))
        .build()

    /**
     * [voices] come back under their name, and [vocabulary] is spelled as given.
     * Throws [RejectedException] for good, [IOException] when a later attempt may work.
     */
    fun transcribe(
        audio: File,
        apiKey: String,
        voices: List<VoiceSample> = emptyList(),
        vocabulary: List<String> = emptyList(),
    ): Transcript {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", MODEL)
            .addFormDataPart("language", "fr")
            .addFormDataPart("timestamp_granularities", "segment")
            .addFormDataPart("diarize", "true")
            .addFormDataPart("file", audio.name, audio.asRequestBody("audio/ogg".toMediaType()))
            .apply {
                voices.forEach {
                    val clip = Base64.getEncoder().encodeToString(it.wav.readBytes())
                    addFormDataPart("speaker_references[${it.id}]", clip)
                }
                vocabulary.forEach { addFormDataPart("context_bias", it) }
            }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .post(body)
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            when {
                response.isSuccessful -> return Transcript.fromMistral(
                    json = text,
                    model = MODEL,
                    names = voices.associate { it.id to it.name },
                )
                response.code == 401 -> throw RejectedException("Clé Mistral refusée")
                response.code == 429 || response.code >= 500 -> throw IOException("Mistral indisponible (${response.code})")
                else -> throw RejectedException("Erreur Mistral ${response.code} : ${text.take(200)}")
            }
        }
    }

    companion object {
        const val MODEL = "voxtral-small-transcribe-3"
    }
}
