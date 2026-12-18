package pl.fiszki.app.data.repo

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import pl.fiszki.app.data.db.CardDao
import pl.fiszki.app.data.db.CardWithWordRelation
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.ports.CardRepository

class RoomCardRepository(private val dao: CardDao) : CardRepository {

    override suspend fun getCard(id: Long): Card? = dao.get(id)?.toDomain()

    override suspend fun getCardWithWord(id: Long): CardWithWord? = dao.getWithWord(id)?.toDomain()

    override suspend fun getCardsForWord(wordId: Long): List<Card> = dao.getForWord(wordId).map { it.toDomain() }

    override suspend fun getCard(wordId: Long, direction: Direction): Card? = dao.get(wordId, direction)?.toDomain()

    override suspend fun getActiveCards(selection: DeckSelection): List<CardWithWord> = when (selection) {
        DeckSelection.All -> dao.getActiveAll()
        is DeckSelection.Some ->
            if (selection.isEmpty) emptyList() else dao.getActiveInDecks(selection.deckIds, selection.includeUnassigned)
    }.map(CardWithWordRelation::toDomain)

    override fun observeActiveCards(selection: DeckSelection): Flow<List<CardWithWord>> {
        val rows = when (selection) {
            DeckSelection.All -> dao.observeActiveAll()
            is DeckSelection.Some ->
                if (selection.isEmpty) return flowOf(emptyList())
                else dao.observeActiveInDecks(selection.deckIds, selection.includeUnassigned)
        }
        return rows.map { list -> list.map(CardWithWordRelation::toDomain) }.distinctUntilChanged()
    }

    override fun observeAllCards(): Flow<List<Card>> = dao.observeAll().map { list -> list.map { it.toDomain() } }.distinctUntilChanged()

    /** new/learning/review/relearning count ACTIVE cards by FSRS state; locked and retired count by status. */
    override fun observeStateCounts(): Flow<CardStateCounts> = dao.observeStateCounts().map {
        CardStateCounts(
            new = it.newCount,
            learning = it.learningCount,
            review = it.reviewCount,
            relearning = it.relearningCount,
            locked = it.lockedCount,
            retired = it.retiredCount,
        )
    }.distinctUntilChanged()

    override suspend fun getAllCards(): List<Card> = dao.getAll().map { it.toDomain() }

    override suspend fun insert(cards: List<Card>): List<Long> =
        if (cards.isEmpty()) emptyList() else dao.insert(cards.map { it.toEntity() })

    override suspend fun update(card: Card) = dao.update(card.toEntity())

    override suspend fun update(cards: List<Card>) {
        if (cards.isNotEmpty()) dao.update(cards.map { it.toEntity() })
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun deleteAll() = dao.deleteAll()
}
