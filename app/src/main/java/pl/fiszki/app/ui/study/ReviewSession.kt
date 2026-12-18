package pl.fiszki.app.ui.study

import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Rating
import pl.fiszki.core.study.NextCard
import pl.fiszki.core.study.RateOutcome
import pl.fiszki.core.study.StudySession
import pl.fiszki.core.study.UndoEntry

/** The part of [StudySession] the review screen drives; an interface so ViewModel tests can fake it. */
interface ReviewSession {
    suspend fun next(): NextCard

    suspend fun rate(cardId: Long, rating: Rating, durationMs: Long): RateOutcome

    val canUndo: Boolean

    fun showFirst(cardId: Long) {}

    suspend fun undo(): CardWithWord?

    /** The last rating's undo data as a small string for saved state, or null. */
    fun undoToken(): String? = null

    /** Puts back what [undoToken] returned in an earlier session; false when it no longer applies. */
    suspend fun restoreUndo(token: String): Boolean = false

    suspend fun cardWithWord(cardId: Long): CardWithWord? = null
}

class StudySessionReviewSession(private val session: StudySession) : ReviewSession {
    override suspend fun next(): NextCard = session.next()

    override suspend fun rate(cardId: Long, rating: Rating, durationMs: Long): RateOutcome =
        session.rate(cardId, rating, durationMs)

    override val canUndo: Boolean get() = session.canUndo

    override fun showFirst(cardId: Long) = session.showFirst(cardId)

    override suspend fun undo(): CardWithWord? = session.undo()

    override fun undoToken(): String? = session.lastUndo?.encode()

    override suspend fun restoreUndo(token: String): Boolean =
        UndoEntry.decode(token)?.let { session.restoreUndo(it) } ?: false

    override suspend fun cardWithWord(cardId: Long): CardWithWord? = session.cardWithWord(cardId)
}
