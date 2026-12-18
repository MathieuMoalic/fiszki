package pl.fiszki.core.duplicates

import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind

/** One side of a merge: a word with its cards and decks, as currently stored. */
data class MergeSide(
    val word: Word,
    val cards: List<Card>,
    val deckIds: Set<Long>,
) {
    val totalStability: Double get() = cards.sumOf { it.stability ?: 0.0 }
}

/**
 * What [DuplicateService.merge] writes. Apply in this order so the one-card-per-(word, direction)
 * rule holds at every step: move [logMoves], delete [cardsToDelete], update [cardsToUpdate], update
 * [keptWord] and its decks, delete the dropped word.
 */
data class MergePlan(
    val keptWord: Word,
    val droppedWordId: Long,
    val deckIds: Set<Long>,
    /** The surviving card of each direction, re-pointed at the kept word, statuses made coherent. */
    val cardsToUpdate: List<Card>,
    /** Cards that lost to the other word's card of the same direction. */
    val cardsToDelete: List<Long>,
    /** (fromCardId, toCardId): logs of each deleted card go to the surviving card of its direction. */
    val logMoves: List<Pair<Long, Long>>,
)

/** The pure part of a duplicate merge: who wins, which cards survive, how fields combine. */
object MergePlanner {

    fun plan(a: MergeSide, b: MergeSide, nowMillis: Long): MergePlan {
        val (kept, dropped) = rank(a, b)
        val survivors = mutableListOf<Card>()
        val deletions = mutableListOf<Long>()
        val moves = mutableListOf<Pair<Long, Long>>()
        for (direction in Direction.entries) {
            val mine = kept.cards.firstOrNull { it.direction == direction }
            val theirs = dropped.cards.firstOrNull { it.direction == direction }
            val winner = bestCard(mine, theirs) ?: continue
            val loser = if (winner === mine) theirs else mine
            survivors += winner.copy(wordId = kept.word.id)
            if (loser != null) {
                deletions += loser.id
                moves += loser.id to winner.id
            }
        }
        return MergePlan(
            keptWord = mergeFields(kept.word, dropped.word, nowMillis),
            droppedWordId = dropped.word.id,
            deckIds = kept.deckIds + dropped.deckIds,
            cardsToUpdate = coherent(survivors, nowMillis),
            cardsToDelete = deletions,
            logMoves = moves,
        )
    }

    /** (kept, dropped): higher total stability wins; ties go to the older word, then the lower id. */
    fun rank(a: MergeSide, b: MergeSide): Pair<MergeSide, MergeSide> {
        val order = compareByDescending<MergeSide> { it.totalStability }
            .thenBy { it.word.createdAt }
            .thenBy { it.word.id }
        return if (order.compare(a, b) <= 0) a to b else b to a
    }

    /**
     * The card that keeps more memory: higher stability, then more reviews, then an unlocked one;
     * [mine] (the kept word's) on a full tie.
     */
    internal fun bestCard(mine: Card?, theirs: Card?): Card? {
        if (mine == null || theirs == null) return mine ?: theirs
        val order = compareByDescending<Card> { it.stability ?: -1.0 }
            .thenByDescending { it.reps }
            .thenBy { if (it.status == CardStatus.LOCKED) 1 else 0 }
        return if (order.compare(mine, theirs) <= 0) mine else theirs
    }

    /** Never leaves the word with nothing to study: FR_PL unlocks when PL_FR is retired or locked. */
    internal fun coherent(cards: List<Card>, nowMillis: Long): List<Card> {
        val plFr = cards.firstOrNull { it.direction == Direction.PL_FR }
        val frPl = cards.firstOrNull { it.direction == Direction.FR_PL }
        var fixedPlFr = plFr
        var fixedFrPl = frPl
        if (plFr != null && plFr.status == CardStatus.LOCKED) {
            fixedPlFr = plFr.copy(status = CardStatus.ACTIVE, due = minOf(plFr.due, nowMillis))
        }
        if (frPl != null && frPl.status == CardStatus.LOCKED && fixedPlFr?.status != CardStatus.ACTIVE) {
            fixedFrPl = if (frPl.state == FsrsState.NEW) {
                frPl.copy(status = CardStatus.ACTIVE, due = nowMillis, activatedByHandover = true)
            } else {
                frPl.copy(status = CardStatus.ACTIVE)
            }
        }
        if (frPl == null && plFr != null && plFr.status != CardStatus.ACTIVE) {
            fixedPlFr = plFr.copy(status = CardStatus.ACTIVE, due = minOf(plFr.due, nowMillis))
        }
        return listOfNotNull(fixedPlFr, fixedFrPl)
    }

    /** Fills the kept word's empty fields from the dropped one; the example pair travels together. */
    fun mergeFields(kept: Word, dropped: Word, nowMillis: Long): Word {
        val takeExample = kept.examplePl.isNullOrBlank() && kept.exampleFr.isNullOrBlank()
        return kept.copy(
            gender = kept.gender ?: dropped.gender.takeIf { kept.kind == WordKind.NOUN },
            plPerfective = kept.plPerfective?.takeIf { it.isNotBlank() }
                ?: dropped.plPerfective.takeIf { kept.kind == WordKind.VERB && dropped.kind == WordKind.VERB },
            examplePl = if (takeExample) dropped.examplePl else kept.examplePl,
            exampleFr = if (takeExample) dropped.exampleFr else kept.exampleFr,
            note = kept.note?.takeIf { it.isNotBlank() } ?: dropped.note,
            builtinKey = kept.builtinKey ?: dropped.builtinKey,
            createdAt = minOf(kept.createdAt, dropped.createdAt),
            updatedAt = nowMillis,
        )
    }
}
