package pl.fiszki.app.ui.study

import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Rating
import pl.fiszki.core.study.NextCard
import pl.fiszki.core.study.RateOutcome
import pl.fiszki.core.study.StudySession

/** The part of [StudySession] the review screen drives; an interface so ViewModel tests can fake it. */
interface ReviewSession {
    suspend fun next(): NextCard

    suspend fun rate(cardId: Long, rating: Rating, durationMs: Long): RateOutcome

    val canUndo: Boolean

    fun showFirst(cardId: Long) {}

    suspend fun undo(): CardWithWord?
}

class StudySessionReviewSession(private val session: StudySession) : ReviewSession {
    override suspend fun next(): NextCard = session.next()

    override suspend fun rate(cardId: Long, rating: Rating, durationMs: Long): RateOutcome =
        session.rate(cardId, rating, durationMs)

    override val canUndo: Boolean get() = session.canUndo

    override fun showFirst(cardId: Long) = session.showFirst(cardId)

    override suspend fun undo(): CardWithWord? = session.undo()
}
