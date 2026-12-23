package fr.hugoblanc.recorder

import java.io.IOException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MacLinkTest {
    private val server = MockWebServer()

    @After
    fun stop() = server.close()

    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()

    private fun link(trusted: HeldCertificate = certificate): MacLink {
        val certificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        server.useHttps(certificates.sslSocketFactory())
        server.start()
        return MacLink("https://localhost:${server.port}", "secret", trusted.certificate)
    }

    @Test
    fun `sends the transcript with the token`() {
        server.enqueue(MockResponse(code = 204))

        link().send("""{"id":"phone-1"}""")

        val request = server.takeRequest()
        assertEquals("/transcripts", request.url.encodedPath)
        assertEquals("Bearer secret", request.headers["Authorization"])
        assertEquals("""{"id":"phone-1"}""", request.body?.utf8())
    }

    @Test
    fun `a refusal is final but an outage is not`() {
        server.enqueue(MockResponse(code = 401))
        server.enqueue(MockResponse(code = 503))
        val link = link()

        assertThrows(RejectedException::class.java) { link.send("{}") }
        assertThrows(IOException::class.java) { link.send("{}") }
    }

    @Test
    fun `another machine is not trusted`() {
        val other = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()

        assertThrows(IOException::class.java) { link(trusted = other).send("{}") }
        assertEquals(0, server.requestCount)
    }
}
