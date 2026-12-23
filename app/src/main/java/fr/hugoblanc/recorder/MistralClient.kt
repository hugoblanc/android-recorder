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
     * [voice] is the owner's sample, which lets the API recognise them.
     * Throws [RejectedException] for good, [IOException] when a later attempt may work.
     */
    fun transcribe(audio: File, apiKey: String, voice: VoiceSample? = null): Transcript {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", MODEL)
            .addFormDataPart("language", "fr")
            .addFormDataPart("timestamp_granularities", "segment")
            .addFormDataPart("diarize", "true")
            .addFormDataPart("file", audio.name, audio.asRequestBody("audio/ogg".toMediaType()))
            .apply {
                if (voice != null) {
                    val clip = Base64.getEncoder().encodeToString(voice.wav.readBytes())
                    addFormDataPart("speaker_references[$OWNER_ID]", clip)
                }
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
                    names = if (voice == null) emptyMap() else mapOf(OWNER_ID to voice.name),
                )
                response.code == 401 -> throw RejectedException("Clé Mistral refusée")
                response.code == 429 || response.code >= 500 -> throw IOException("Mistral indisponible (${response.code})")
                else -> throw RejectedException("Erreur Mistral ${response.code} : ${text.take(200)}")
            }
        }
    }

    companion object {
        // The name itself is not sent: it may hold characters a form field cannot.
        private const val OWNER_ID = "owner"
        const val MODEL = "voxtral-small-transcribe-3"
    }
}
