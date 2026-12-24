package fr.hugoblanc.recorder

import java.io.File
import java.io.IOException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MistralClientTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var audio: File
    private lateinit var client: MistralClient

    @Before
    fun setUp() {
        server.start()
        client = MistralClient(server.url("/").toString())
        audio = folder.newFile("2026-12-23_18-47-27.ogg").apply { writeText("OggS") }
    }

    @After
    fun tearDown() = server.close()

    private fun answer(code: Int, body: String = "") {
        server.enqueue(MockResponse(code = code, body = body))
    }

    @Test
    fun `sends the audio with diarization and merges turns by speaker`() {
        answer(
            200,
            """{"segments":[
                {"speaker_id":"speaker_2","start":0.5,"end":1.0,"text":" Bonjour."},
                {"speaker_id":"speaker_2","start":1.0,"end":2.0,"text":" Ça va ?"},
                {"speaker_id":"speaker_1","start":2.5,"end":3.0,"text":" Oui."},
                {"speaker_id":null,"start":3.0,"end":3.5,"text":" "}]}""",
        )

        val transcript = client.transcribe(audio, "test-key")

        assertEquals(listOf(Turn("A", 0.5, "Bonjour. Ça va ?"), Turn("B", 2.5, "Oui.")), transcript.turns)
        val request = server.takeRequest()
        val sent = request.body!!.utf8()
        assertEquals("Bearer test-key", request.headers["Authorization"])
        assertTrue(sent.contains("name=\"diarize\""))
        assertTrue(sent.contains("filename=\"2026-12-23_18-47-27.ogg\""))
        assertTrue(sent.contains("OggS"))
    }

    @Test
    fun `the owner's sample is sent and their voice comes back under their name`() {
        answer(
            200,
            """{"segments":[
                {"speaker_id":"speaker_1","start":0,"end":1,"text":"Salut."},
                {"speaker_id":"owner","start":1,"end":2,"text":"Bonjour."}]}""",
        )
        val wav = folder.newFile("voice.wav").apply { writeText("RIFF") }

        val transcript = client.transcribe(audio, "k", listOf(VoiceSample("owner", "Zoé", wav)), listOf("Nomily"))

        assertEquals(listOf("A", "Zoé"), transcript.segments.map { it.speaker })
        val sent = server.takeRequest().body!!.utf8()
        assertTrue(sent.contains("name=\"speaker_references[owner]\""))
        assertTrue(sent.contains("UklGRg=="))
        assertTrue(sent.contains("name=\"context_bias\""))
        assertTrue(sent.contains("Nomily"))
    }

    @Test
    fun `the title comes from the transcript, cleaned up`() {
        val content = JSONObject().put("title", " Budget du\nsite web. ").toString()
        val message = JSONObject().put("message", JSONObject().put("content", content))
        answer(200, JSONObject().put("choices", JSONArray().put(message)).toString())

        assertEquals("Budget du site web", client.title("A : Le budget \"web\".", "k"))

        val request = server.takeRequest()
        assertEquals("/chat/completions", request.url.encodedPath)
        val messages = JSONObject(request.body!!.utf8()).getJSONArray("messages")
        assertEquals("A : Le budget \"web\".", messages.getJSONObject(1).getString("content"))
    }

    @Test
    fun `wav header describes the samples that follow`() {
        val bytes = wav(shortArrayOf(1, -2), 24_000)

        assertEquals(48, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals(4, bytes[40].toInt())
        assertEquals(listOf<Byte>(1, 0, -2, -1), bytes.takeLast(4))
    }

    @Test
    fun `saved file is read back and has the fields the MCP server lists`() {
        val transcript = Transcript(listOf(Segment("A", 0.0, 2.0, "Bonjour."), Segment("B", 2.0, 4.5, "Salut.")), "model")

        val json = transcript.toJson(audio, "Point produit")

        assertEquals(transcript, Transcript.fromJson(json))
        val saved = JSONObject(json)
        assertEquals("phone-2026-12-23_18-47-27", saved.getString("id"))
        assertEquals("Point produit", saved.getString("title"))
        assertEquals(4.5, saved.getDouble("duration"), 0.0)
        assertEquals("A : Bonjour.\n\nB : Salut.", saved.getString("text"))
    }

    @Test
    fun `renaming reaches every segment and only long enough speech makes a sample`() {
        val transcript = Transcript(
            listOf(
                Segment("A", 0.0, 2.0, "Court."),
                Segment("B", 2.0, 30.0, "Long."),
                Segment("A", 30.0, 32.0, "Court."),
            ),
            "model",
        )

        assertEquals(listOf("Marie", "B", "Marie"), transcript.renamed("A", "Marie").segments.map { it.speaker })
        assertEquals(null, transcript.clipOf("A"))
        assertEquals(2.0..14.0, transcript.clipOf("B"))
    }

    @Test
    fun `search ignores case and accents`() {
        val text = "Zoé : On déploie l'été prochain."

        assertTrue("ete" in normalize(text))
        assertEquals(text.length, normalize(text).length)
        assertEquals(text, excerpt(text, "deploie"))
    }

    @Test
    fun `vocabulary is trimmed, without duplicates`() {
        assertEquals(listOf("Voxtral", "Nomily"), Vocabulary.parse(" Voxtral, Nomily\n\nVoxtral "))
    }

    @Test
    fun `a refused key or request is final, an outage is not`() {
        answer(401)
        assertThrows(RejectedException::class.java) { client.transcribe(audio, "k") }
        answer(400, "bad audio")
        assertThrows(RejectedException::class.java) { client.transcribe(audio, "k") }
        answer(429)
        assertThrows(IOException::class.java) { client.transcribe(audio, "k") }
        answer(503)
        assertThrows(IOException::class.java) { client.transcribe(audio, "k") }
    }

    @Test
    fun `a dictation comes back as plain text, without diarization`() {
        answer(200, """{"text":" On se voit demain ? ","segments":[]}""")

        assertEquals("On se voit demain ?", client.dictate(audio, "k", listOf("Nomily")))

        val sent = server.takeRequest().body!!.utf8()
        assertTrue(sent.contains("Nomily"))
        assertTrue(!sent.contains("diarize"))
    }

    @Test
    fun `a cleaned dictation is read from the field asked for`() {
        answer(200, """{"choices":[{"message":{"content":"{\"texte\":\" Salut. \"}"}}]}""")

        assertEquals("Salut.", client.clean("euh salut", "nettoie", "k"))
    }
}
