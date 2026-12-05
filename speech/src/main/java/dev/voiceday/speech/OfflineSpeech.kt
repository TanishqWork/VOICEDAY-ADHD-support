package dev.voiceday.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

sealed interface SpeechUpdate {
    data object Listening : SpeechUpdate
    data class Transcript(val text: String, val level: Float) : SpeechUpdate
    data class Finished(val text: String, val needsReview: Boolean = false) : SpeechUpdate
}

class OfflineSpeech(context: Context) {
    private val assets = context.applicationContext.assets

    @SuppressLint("MissingPermission") // The capture screen requests microphone access before starting a session.
    fun listen(stop: AtomicBoolean): Flow<SpeechUpdate> = flow {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, encoding)
        check(minimum > 0) { "Microphone audio is unavailable." }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            channel,
            encoding,
            maxOf(minimum, SAMPLE_RATE * 2 * 3),
        )
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone audio is unavailable." }
            if (stop.get()) {
                emit(SpeechUpdate.Finished(""))
                return@flow
            }
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Could not start the microphone." }
            coroutineScope {
                val frames = Channel<FloatArray>(capacity = 96)
                launch {
                    try {
                        readMicrophone(recorder, stop, frames)
                    } finally {
                        frames.close()
                        recorder.stop()
                    }
                }
                OfflineDecoder(assets).use { decoder ->
                    emit(SpeechUpdate.Listening)
                    for (samples in frames) {
                        val level = microphoneLevel(samples)
                        val text = decoder.accept(samples, level, allowPreview = !stop.get())
                        emit(SpeechUpdate.Transcript(text, level))
                    }
                    val transcript = decoder.finish()
                    emit(SpeechUpdate.Finished(transcript, decoder.needsReview))
                }
            }
        } finally {
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            } finally {
                recorder.release()
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun readMicrophone(
        recorder: AudioRecord,
        stop: AtomicBoolean,
        frames: Channel<FloatArray>,
    ) {
        val buffer = ShortArray(MIC_CHUNK_SAMPLES)
        var filled = 0
        while (!stop.get()) {
            currentCoroutineContext().ensureActive()
            val read = recorder.read(buffer, filled, buffer.size - filled, AudioRecord.READ_NON_BLOCKING)
            check(read >= 0) { "The microphone stopped responding." }
            filled += read
            if (filled == buffer.size) {
                frames.send(pcmSamples(buffer, filled))
                filled = 0
            } else {
                delay(10)
            }
        }
        val tail = recorder.read(buffer, filled, buffer.size - filled, AudioRecord.READ_NON_BLOCKING)
        filled += tail.coerceAtLeast(0)
        if (filled > 0) frames.send(pcmSamples(buffer, filled))
    }

    private fun pcmSamples(buffer: ShortArray, count: Int): FloatArray =
        FloatArray(count) { index -> buffer[index] / 32768f }
}
