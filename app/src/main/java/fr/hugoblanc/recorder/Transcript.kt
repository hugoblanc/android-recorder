package fr.hugoblanc.recorder

import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

/** Times are in seconds from the start of the recording. */
data class Segment(val speaker: String, val start: Double, val end: Double, val text: String)

/** Consecutive segments of one speaker, merged for reading. */
data class Turn(val speaker: String, val start: Double, val text: String)

data class Transcript(val segments: List<Segment>, val model: String) {
    /** Giving two voices the same name merges them. */
    fun renamed(from: String, to: String) =
        copy(segments = segments.map { if (it.speaker == from) it.copy(speaker = to) else it })

    val turns: List<Turn>
        get() = segments.fold(emptyList()) { turns, segment ->
            val last = turns.lastOrNull()
            if (last?.speaker == segment.speaker) {
                turns.dropLast(1) + last.copy(text = "${last.text} ${segment.text}")
            } else {
                turns + Turn(segment.speaker, segment.start, segment.text)
            }
        }

    /** The longest stretch of one speaker, within the 3 to 15 seconds the API takes as a sample. */
    fun clipOf(speaker: String): ClosedFloatingPointRange<Double>? {
        val longest = segments.filter { it.speaker == speaker }.maxByOrNull { it.end - it.start } ?: return null
        if (longest.end - longest.start < 3.2) return null
        return longest.start..minOf(longest.end, longest.start + 12)
    }

    val text: String
        get() = turns.joinToString("\n\n") { "${it.speaker} : ${it.text}" }

    /**
     * Same fields as the files of meet-transcriber (the Chrome extension), so that
     * its MCP server can read them once they are copied to the Mac.
     */
    fun toJson(audio: File, title: String): String {
        val startedAt = LocalDateTime.parse(audio.nameWithoutExtension, FILE_NAME_FORMAT)
        return JSONObject()
            .put("id", "phone-${audio.nameWithoutExtension}")
            .put("source", "android-recorder")
            .put("title", title)
            .put("url", "")
            .put("date", startedAt.atZone(ZoneId.systemDefault()).toInstant().toString())
            .put("duration", segments.maxOfOrNull { it.end } ?: 0.0)
            .put("model", model)
            .put("speakers", JSONArray(segments.map { it.speaker }.distinct()))
            .put("text", text)
            .put(
                "segments",
                JSONArray(
                    segments.map {
                        JSONObject()
                            .put("speaker", it.speaker)
                            .put("start", it.start)
                            .put("end", it.end)
                            .put("text", it.text)
                    },
                ),
            )
            .toString(2)
    }

    companion object {
        private val FILE_NAME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

        fun fromJson(json: String): Transcript =
            JSONObject(json).let { root ->
                Transcript(
                    segments = objects(root.getJSONArray("segments")).map { segment(it, it.getString("speaker")) },
                    model = root.getString("model"),
                )
            }

        /**
         * A voice sent as a sample comes back under its id and gets its name from [names].
         * The others become A, B, C in order of appearance.
         */
        fun fromMistral(json: String, model: String, names: Map<String, String>): Transcript {
            val letters = mutableMapOf<String, String>()
            val segments = objects(JSONObject(json).getJSONArray("segments")).map {
                val id = if (it.isNull("speaker_id")) "?" else it.getString("speaker_id")
                segment(it, names[id] ?: letters.getOrPut(id) { ('A' + letters.size).toString() })
            }
            return Transcript(segments.filter { it.text.isNotEmpty() }, model)
        }

        private fun objects(array: JSONArray) = List(array.length()) { array.getJSONObject(it) }

        private fun segment(json: JSONObject, speaker: String) = Segment(
            speaker = speaker,
            start = json.optDouble("start", 0.0),
            end = json.optDouble("end", 0.0),
            text = json.getString("text").trim(),
        )
    }
}
