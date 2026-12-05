# Offline speech

VoiceDay bundles the MIT-licensed Whisper Tiny English model in Q5_1 format. The model file is about 31 MiB. The app reads microphone audio at 16 kHz and uses whisper.cpp to update the draft and finish each phrase locally.

- [Whisper model and license](https://github.com/openai/whisper)
- [whisper.cpp 1.9.6](https://github.com/ggml-org/whisper.cpp/releases/tag/v1.9.6)
- [Whisper Tiny English Q5_1 weights](https://huggingface.co/ggerganov/whisper.cpp/blob/main/ggml-tiny.en-q5_1.bin)

The Android build uses the pinned whisper.cpp source archive under `src/main/cpp/vendor`. The app packages the model under `src/main/assets/voice-model`, along with the original license notices.

The emulator smoke test uses a [LibriSpeech sample recording](https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17/blob/main/test_wavs/0.wav) as 16 kHz PCM.
