package fr.hugoblanc.recorder

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteOrder

/** Decodes part of a recording to a WAV file. */
fun extractWav(audio: File, startSec: Double, endSec: Double): ByteArray {
    val startUs = (startSec * 1_000_000).toLong()
    val endUs = (endSec * 1_000_000).toLong()
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(audio.path)
        val format = extractor.getTrackFormat(0)
        extractor.selectTrack(0)
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec = decoder
        decoder.configure(format, null, null, 0)
        decoder.start()

        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val samples = ShortArray(((endSec - startSec) * sampleRate).toInt())
        var filled = 0
        var inputDone = false
        val info = MediaCodec.BufferInfo()
        while (filled < samples.size) {
            if (!inputDone) {
                val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                    if (size < 0 || extractor.sampleTime > endUs) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
            if (index >= 0) {
                if (info.presentationTimeUs >= startUs) {
                    val channels = decoder.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val pcm = decoder.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    // The first channel is enough: recordings are mono.
                    var i = 0
                    while (i < info.size / 2 && filled < samples.size) {
                        samples[filled++] = pcm.get(i)
                        i += channels
                    }
                }
                decoder.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        if (filled == 0) throw IOException("No audio decoded")
        return wav(samples.copyOf(filled), sampleRate)
    } catch (e: IllegalStateException) {
        throw IOException("Could not decode the recording", e)
    } finally {
        codec?.release()
        extractor.release()
    }
}

private const val TIMEOUT_US = 10_000L
