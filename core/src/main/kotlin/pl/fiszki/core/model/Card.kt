package pl.fiszki.core.model

import kotlinx.serialization.Serializable

/** PL_FR: Polish prompt, French answer (recognition). FR_PL: French prompt, Polish answer (recall). */
enum class Direction { PL_FR, FR_PL }

/**
 * LOCKED: not studied yet (FR_PL before handover).
 * ACTIVE: in the study rotation.
 * RETIRED: kept with its FSRS memory but out of the rotation (PL_FR after handover).
 */
enum class CardStatus { LOCKED, ACTIVE, RETIRED }

/**
 * FSRS memory state. NEW has no stability/difficulty yet; py-fsrs models it as Learning at step 0
 * with null stability, and the scheduler treats the two the same way.
 */
enum class FsrsState { NEW, LEARNING, REVIEW, RELEARNING }

enum class Rating(val value: Int) {
    AGAIN(1),
    HARD(2),
    GOOD(3),
    EASY(4);

    companion object {
        fun fromValue(value: Int): Rating = entries.first { it.value == value }
    }
}

/**
 * One study direction of a [Word]. There are always exactly two cards per word, one per [Direction].
 *
 * [step] is the index in the learning/relearning steps (null in REVIEW and NEW).
 * [stability] and [difficulty] are null while NEW. [due] and [lastReview] are epoch millis.
 * [scheduledDays] is the interval in whole days set by the last review (0 while in (re)learning steps).
 * [activatedByHandover] is true for an FR_PL card unlocked by the handover: its first review does not
 * count toward the daily new-card limit.
 */
@Serializable
data class Card(
    val id: Long = 0,
    val wordId: Long,
    val direction: Direction,
    val status: CardStatus,
    val state: FsrsState = FsrsState.NEW,
    val step: Int? = null,
    val stability: Double? = null,
    val difficulty: Double? = null,
    val due: Long,
    val lastReview: Long? = null,
    val reps: Int = 0,
    val lapses: Int = 0,
    val scheduledDays: Int = 0,
    val activatedByHandover: Boolean = false,
) {
    val isNew: Boolean get() = state == FsrsState.NEW

    companion object {
        /** The two cards of a freshly added word: PL_FR active and due now, FR_PL locked. */
        fun newPair(wordId: Long, nowMillis: Long): List<Card> = listOf(
            Card(wordId = wordId, direction = Direction.PL_FR, status = CardStatus.ACTIVE, due = nowMillis),
            Card(wordId = wordId, direction = Direction.FR_PL, status = CardStatus.LOCKED, due = nowMillis),
        )
    }
}

data class CardWithWord(
    val card: Card,
    val word: Word,
)

data class CardStateCounts(
    val new: Int = 0,
    val learning: Int = 0,
    val review: Int = 0,
    val relearning: Int = 0,
    val locked: Int = 0,
    val retired: Int = 0,
)
