package fr.hugoblanc.recorder

import android.content.Context
import java.io.File
import java.io.IOException
import java.security.cert.X509Certificate
import java.time.Duration
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.decodeCertificatePem

/**
 * The receiver on the Mac (mac/receiver.py), as set up by scripts/pair-mac.sh.
 * Only its own [certificate] is trusted.
 */
class MacLink(private val url: String, private val token: String, certificate: X509Certificate) {
    private val http = HandshakeCertificates.Builder().addTrustedCertificate(certificate).build().let {
        OkHttpClient.Builder()
            .sslSocketFactory(it.sslSocketFactory(), it.trustManager)
            .callTimeout(Duration.ofMinutes(1))
            .build()
    }

    /** Throws [RejectedException] for good, [IOException] when the Mac cannot be reached. */
    fun send(transcript: String) {
        val request = Request.Builder()
            .url("$url/transcripts")
            .header("Authorization", "Bearer $token")
            .post(transcript.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use {
            when {
                it.isSuccessful -> Unit
                it.code >= 500 -> throw IOException("Mac unavailable (${it.code})")
                else -> throw RejectedException("Refusé par le Mac (${it.code}) : relance scripts/pair-mac.sh")
            }
        }
    }

    companion object {
        /** Null until the phone is paired. */
        fun read(context: Context): MacLink? {
            val dir = File(context.filesDir, "mac")
            // Written last by the script.
            val url = File(dir, "url").takeIf { it.exists() } ?: return null
            return MacLink(
                url = url.readText(),
                token = File(dir, "token").readText().trim(),
                certificate = File(dir, "cert.pem").readText().decodeCertificatePem(),
            )
        }
    }
}
