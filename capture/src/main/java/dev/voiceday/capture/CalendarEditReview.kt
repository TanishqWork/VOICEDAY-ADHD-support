package dev.voiceday.capture

sealed interface CalendarEditReview {
    data class Ready(
        val summaries: List<String>,
        val apply: suspend () -> List<CaptureFeedback>,
    ) : CalendarEditReview

    data class Blocked(val feedback: CaptureFeedback) : CalendarEditReview
}
