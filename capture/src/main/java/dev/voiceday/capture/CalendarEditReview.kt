package dev.voiceday.capture

sealed interface CalendarEditReview {
    data class Ready(
        val summaries: List<String>,
        val apply: suspend () -> List<CaptureFeedback>,
    ) : CalendarEditReview

    data class ChooseEvent(val prompt: String, val options: List<Option>) : CalendarEditReview {
        data class Option(val label: String, val select: suspend () -> CalendarEditReview)
    }

    data class Blocked(val feedback: CaptureFeedback) : CalendarEditReview
}
