package dev.voiceday.speech

import android.content.res.AssetManager

internal object WhisperNative {
    init {
        System.loadLibrary("voiceday_whisper")
    }

    external fun open(assets: AssetManager, modelPath: String): Long
    external fun transcribe(handle: Long, samples: FloatArray, count: Int, threads: Int, finalPass: Boolean): ByteArray?
    external fun close(handle: Long)
}
