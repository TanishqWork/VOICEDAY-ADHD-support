package dev.voiceday.speech

import android.content.res.AssetManager
import kotlin.math.sqrt

internal const val SAMPLE_RATE = 16_000
internal const val MIC_CHUNK_SAMPLES = SAMPLE_RATE / 10
private const val PHRASE_SAMPLES = 25 * SAMPLE_RATE
private const val FIRST_PREVIEW_SAMPLES = SAMPLE_RATE * 6 / 5
private const val PREVIEW_SAMPLES = 2 * SAMPLE_RATE
private const val MIN_VOICED_SAMPLES = SAMPLE_RATE / 5
private const val END_SILENCE_SAMPLES = SAMPLE_RATE * 7 / 10
private const val SPEECH_LEVEL = .025f

internal fun microphoneLevel(samples: FloatArray): Float {
    val energy = samples.fold(0f) { sum, sample -> sum + sample * sample }
    return (sqrt(energy / samples.size) * 8).coerceIn(0f, 1f)
}

internal class OfflineDecoder(assets: AssetManager) : AutoCloseable {
    private val handle = WhisperNative.open(assets, "voice-model/whisper.bin")
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    private val phrase = FloatArray(PHRASE_SAMPLES + MIC_CHUNK_SAMPLES)
    private val confirmed = StringBuilder()
    private var size = 0
    private var voiced = 0
    private var quiet = 0
    private var nextPreview = FIRST_PREVIEW_SAMPLES
    private var preRoll = FloatArray(0)
    private var preview = ""
    var needsReview = false
        private set

    init {
        check(handle != 0L) { "Could not load the bundled Whisper model." }
    }

    fun accept(
        samples: FloatArray,
        level: Float = microphoneLevel(samples),
        allowPreview: Boolean = true,
    ): String {
        val speech = level >= SPEECH_LEVEL
        if (size == 0) {
            if (!speech) {
                preRoll = samples
                return confirmed.toString()
            }
            preRoll.copyInto(phrase)
            size = preRoll.size
            preRoll = FloatArray(0)
        }

        samples.copyInto(phrase, size)
        size += samples.size
        if (speech) {
            voiced += samples.size
            quiet = 0
        } else {
            quiet += samples.size
        }
        if (quiet >= END_SILENCE_SAMPLES || size >= PHRASE_SAMPLES) {
            commitPhrase()
            if (!speech) preRoll = samples
        } else if (allowPreview && speech && size >= nextPreview) {
            val text = decode(finalPass = false)
            if (text.isNotEmpty()) preview = text
            nextPreview = size + PREVIEW_SAMPLES
        }
        return if (preview.isEmpty()) confirmed.toString()
            else if (confirmed.isEmpty()) preview
            else "$confirmed $preview"
    }

    fun finish(): String {
        commitPhrase()
        return confirmed.toString()
    }

    private fun commitPhrase() {
        if (voiced >= MIN_VOICED_SAMPLES) {
            val text = decode(finalPass = true).ifEmpty {
                if (preview.isNotEmpty()) needsReview = true
                preview
            }
            if (text.isNotEmpty()) {
                if (confirmed.isNotEmpty()) confirmed.append(' ')
                confirmed.append(text)
            }
        }
        size = 0
        voiced = 0
        quiet = 0
        preview = ""
        nextPreview = FIRST_PREVIEW_SAMPLES
    }

    private fun decode(finalPass: Boolean): String =
        checkNotNull(WhisperNative.transcribe(handle, phrase, size, threads, finalPass)) {
            "Could not transcribe this audio."
        }.decodeToString().trim()

    override fun close() = WhisperNative.close(handle)
}
