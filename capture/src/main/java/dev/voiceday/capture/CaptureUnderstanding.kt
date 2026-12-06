package dev.voiceday.capture

data class Clarification(val question: String, val answer: String)

sealed interface CaptureUnderstanding {
    data class Actions(val requests: List<CaptureRequest>) : CaptureUnderstanding
    data class Question(val prompt: String, val choices: List<String>) : CaptureUnderstanding
    data class Message(val text: String) : CaptureUnderstanding
}
