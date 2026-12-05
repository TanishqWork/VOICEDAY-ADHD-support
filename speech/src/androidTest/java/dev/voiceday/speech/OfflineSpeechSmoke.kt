package dev.voiceday.speech

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OfflineSpeechSmoke : Instrumentation() {
    private var expectedText: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        expectedText = arguments?.getString("expectedText")
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            val recording = if (expectedText == null) {
                context.assets.open("librispeech-sample.pcm").use { it.readBytes() }
            } else {
                context.cacheDir.resolve("speech-check.pcm").readBytes()
            }
            val transcript = OfflineDecoder(targetContext.assets).use { decoder ->
                repeat(20) { check(decoder.accept(FloatArray(MIC_CHUNK_SAMPLES)).isEmpty()) }
                feedRecording(decoder, recording)
                repeat(40) { decoder.accept(FloatArray(MIC_CHUNK_SAMPLES)) }
                feedRecording(decoder, recording)
                decoder.finish()
            }
            val expected = expectedText ?: "yellow lamps"
            check(Regex(expected, RegexOption.IGNORE_CASE).findAll(transcript).count() == 2) {
                "Unexpected transcript: $transcript"
            }
            result.putString("stream", "\nOffline transcript across a four-second pause: $transcript\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "\nSpeech smoke failed: " + error.stackTraceToString() + "\n")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun feedRecording(decoder: OfflineDecoder, recording: ByteArray) {
        val audio = ByteBuffer.wrap(recording).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (audio.hasRemaining()) {
            decoder.accept(FloatArray(minOf(audio.remaining(), MIC_CHUNK_SAMPLES)) { audio.get() / 32768f })
        }
    }
}
