package pl.fiszki.app.ui.study

import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Rating
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.MistakeExplanation
import pl.fiszki.core.study.TodayCounts

data class StudyUiState(
    val content: StudyContent = StudyContent.Loading,
    val canUndo: Boolean = false,
    /** A rating, undo or load is in flight: the buttons are disabled so a double tap rates once. */
    val busy: Boolean = false,
    val audioAvailable: Boolean = false,
    /** The card last rated Encore, for the "Expliquer" button; cleared by the next rating. */
    val lastFailed: CardWithWord? = null,
    val explain: ExplainState? = null,
    val message: StudyMessage? = null,
    val tally: SessionTally = SessionTally(),
)

sealed interface StudyContent {
    data object Loading : StudyContent

    data class Reviewing(
        val item: CardWithWord,
        val revealed: Boolean,
        val intervals: Map<Rating, IntervalLabel>,
        val counts: QueueCounts,
        /** Cards left including the one shown. */
        val remaining: Int,
    ) : StudyContent

    data class Finished(
        val today: TodayCounts,
        /** When a (re)learning card comes back today, if any. */
        val nextDue: Long?,
        /** New cards of this selection that today's new-card limit keeps back. */
        val newHeldBack: Int = 0,
    ) : StudyContent

    data object Failed : StudyContent
}

data class QueueCounts(
    val new: Int = 0,
    val learning: Int = 0,
    val review: Int = 0,
)

/** Ratings given in this session (survives process death through the SavedStateHandle). */
data class SessionTally(val ratings: List<Rating> = emptyList()) {
    val total: Int get() = ratings.size
    fun count(rating: Rating): Int = ratings.count { it == rating }

    /** Share of ratings that were not Encore; null before the first one. */
    val successRate: Double? get() = if (ratings.isEmpty()) null else 1.0 - count(Rating.AGAIN).toDouble() / ratings.size
}

data class ExplainState(
    val item: CardWithWord,
    val status: ExplainStatus,
)

sealed interface ExplainStatus {
    data object Loading : ExplainStatus

    data class Ready(
        val explanation: MistakeExplanation,
        val save: NoteSaveState = NoteSaveState.NotSaved,
    ) : ExplainStatus

    data class Error(val error: AiError) : ExplainStatus
}

enum class NoteSaveState { NotSaved, Saving, Saved, Failed }

sealed interface StudyMessage {
    /** First handover: the word now also asks FR → PL. */
    data class HandedOver(val word: String) : StudyMessage

    /** An FR → PL lapse brought the PL → FR card back. */
    data class Reactivated(val word: String) : StudyMessage

    /** The reactivated PL → FR card was retired again. */
    data class Retired(val word: String) : StudyMessage

    data object RateFailed : StudyMessage

    data object UndoFailed : StudyMessage
}
