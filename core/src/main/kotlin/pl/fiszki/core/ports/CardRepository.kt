package pl.fiszki.core.ports

import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction

interface CardRepository {
    suspend fun getCard(id: Long): Card?

    suspend fun getCardWithWord(id: Long): CardWithWord?

    suspend fun getCardsForWord(wordId: Long): List<Card>

    suspend fun getCard(wordId: Long, direction: Direction): Card?

    /**
     * ACTIVE cards of words in [selection], each card once even when its word sits in several
     * selected decks. This is the input of [pl.fiszki.core.study.DailyQueueBuilder].
     */
    suspend fun getActiveCards(selection: DeckSelection): List<CardWithWord>

    /** Same as [getActiveCards], re-emitted whenever cards, words or memberships change (home counters). */
    fun observeActiveCards(selection: DeckSelection): Flow<List<CardWithWord>>

    fun observeAllCards(): Flow<List<Card>>

    fun observeStateCounts(): Flow<CardStateCounts>

    suspend fun getAllCards(): List<Card>

    /** Inserts and returns the ids, in order. Non-zero ids are kept as is (used by backup restore). */
    suspend fun insert(cards: List<Card>): List<Long>

    /** Updates every field, including [Card.wordId] (merging duplicates moves cards between words). */
    suspend fun update(card: Card)

    suspend fun update(cards: List<Card>)

    suspend fun delete(id: Long)

    suspend fun deleteAll()
}
