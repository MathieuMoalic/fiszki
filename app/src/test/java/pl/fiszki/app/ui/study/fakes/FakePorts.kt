package pl.fiszki.app.ui.study.fakes

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordWithDecks
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.ExampleSentence
import pl.fiszki.core.ports.ExplainMistakeRequest
import pl.fiszki.core.ports.GenerateCardsRequest
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.MistakeExplanation
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.Speaker
import pl.fiszki.core.ports.SpeakerAvailability
import pl.fiszki.core.ports.WordRepository

private fun unused(): Nothing = throw UnsupportedOperationException("not used by these tests")

class FakeSpeaker(initial: SpeakerAvailability = SpeakerAvailability.READY) : Speaker {
    private val _availability = MutableStateFlow(initial)
    override val availability: StateFlow<SpeakerAvailability> = _availability.asStateFlow()
    val spoken = mutableListOf<String>()
    var warmUps = 0
    var stops = 0

    fun setAvailability(value: SpeakerAvailability) { _availability.value = value }

    override fun warmUp() { warmUps++ }
    override fun speak(text: String) { if (_availability.value == SpeakerAvailability.READY) spoken += text }
    override fun stop() { stops++ }
    override fun shutdown() = Unit
}

class FakeAiAssistant : AiAssistant {
    var explainResult: AiResult<MistakeExplanation> = AiResult.Success(MistakeExplanation("explication"))
    val explainRequests = mutableListOf<ExplainMistakeRequest>()

    override suspend fun explainMistake(request: ExplainMistakeRequest): AiResult<MistakeExplanation> {
        explainRequests += request
        return explainResult
    }

    override suspend fun generateCards(request: GenerateCardsRequest): AiResult<List<AiCardProposal>> = unused()
    override suspend fun exampleSentence(word: Word): AiResult<ExampleSentence> = unused()
    override suspend fun testConnection(): AiResult<String> = unused()
}

class FakeSettingsRepository(
    selection: DeckSelection = DeckSelection.All,
    study: StudySettings = StudySettings(),
) : SettingsRepository {
    val selectionFlow = MutableStateFlow(selection)
    val studyFlow = MutableStateFlow(study)

    override val studySettings: Flow<StudySettings> = studyFlow
    override suspend fun getStudySettings(): StudySettings = studyFlow.value
    override suspend fun updateStudySettings(transform: (StudySettings) -> StudySettings) { studyFlow.value = transform(studyFlow.value) }
    override val aiSettings: Flow<AiSettings> = MutableStateFlow(AiSettings())
    override suspend fun getAiSettings(): AiSettings = AiSettings()
    override suspend fun updateAiSettings(baseUrl: String, model: String) = unused()
    override suspend fun getApiKey(): String? = null
    override suspend fun setApiKey(key: String?) = unused()
    override val deckSelection: Flow<DeckSelection> = selectionFlow
    override suspend fun setDeckSelection(selection: DeckSelection) { selectionFlow.value = selection }
    override suspend fun getSeededStarterVersion(): Int = 0
    override suspend fun setSeededStarterVersion(version: Int) = unused()
    override suspend fun getSeededStarterKeys(): Set<String> = emptySet()
    override suspend fun setSeededStarterKeys(keys: Set<String>) = unused()
}

class FakeDeckRepository(decks: List<DeckWithCount> = emptyList(), unassigned: Int = 0) : DeckRepository {
    val decksFlow = MutableStateFlow(decks)
    val unassignedFlow = MutableStateFlow(unassigned)

    override fun observeDecks(): Flow<List<DeckWithCount>> = decksFlow
    override fun observeUnassignedCount(): Flow<Int> = unassignedFlow
    override suspend fun getDecks(): List<Deck> = decksFlow.value.map { it.deck }
    override suspend fun getDeck(id: Long): Deck? = decksFlow.value.firstOrNull { it.deck.id == id }?.deck
    override suspend fun findByBuiltinKey(key: String): Deck? = unused()
    override suspend fun findByName(name: String): Deck? = unused()
    override suspend fun insert(deck: Deck): Long = unused()
    override suspend fun rename(id: Long, name: String) = unused()
    override suspend fun delete(id: Long) = unused()
    override suspend fun deleteAll() = unused()
}

class FakeCardRepository : CardRepository {
    val activeFlow = MutableStateFlow<List<CardWithWord>>(emptyList())
    val allFlow = MutableStateFlow<List<Card>>(emptyList())
    val observedSelections = mutableListOf<DeckSelection>()

    override fun observeActiveCards(selection: DeckSelection): Flow<List<CardWithWord>> {
        observedSelections += selection
        return activeFlow
    }
    override fun observeAllCards(): Flow<List<Card>> = allFlow
    override fun observeStateCounts(): Flow<CardStateCounts> = allFlow.map { CardStateCounts() }
    override suspend fun getCard(id: Long): Card? = unused()
    override suspend fun getCardWithWord(id: Long): CardWithWord? = unused()
    override suspend fun getCardsForWord(wordId: Long): List<Card> = unused()
    override suspend fun getCard(wordId: Long, direction: Direction): Card? = unused()
    override suspend fun getActiveCards(selection: DeckSelection): List<CardWithWord> = activeFlow.value
    override suspend fun getAllCards(): List<Card> = allFlow.value
    override suspend fun insert(cards: List<Card>): List<Long> = unused()
    override suspend fun update(card: Card) = unused()
    override suspend fun update(cards: List<Card>) = unused()
    override suspend fun delete(id: Long) = unused()
    override suspend fun deleteAll() = unused()
}

class FakeReviewLogRepository : ReviewLogRepository {
    val logsFlow = MutableStateFlow<List<ReviewLog>>(emptyList())
    val observedSince = mutableListOf<Long>()

    override fun observeSince(fromMillis: Long): Flow<List<ReviewLog>> {
        observedSince += fromMillis
        return logsFlow.map { logs -> logs.filter { it.reviewedAt >= fromMillis } }
    }
    override suspend fun insert(log: ReviewLog): Long = unused()
    override suspend fun insert(logs: List<ReviewLog>) = unused()
    override suspend fun delete(id: Long) = unused()
    override suspend fun getForCard(cardId: Long): List<ReviewLog> = unused()
    override suspend fun getSince(fromMillis: Long): List<ReviewLog> = logsFlow.value.filter { it.reviewedAt >= fromMillis }
    override suspend fun getAll(): List<ReviewLog> = logsFlow.value
    override suspend fun countNewIntroducedSince(fromMillis: Long): Int = unused()
    override suspend fun countReviewsSince(fromMillis: Long): Int = unused()
    override suspend fun moveLogs(fromCardId: Long, toCardId: Long) = unused()
    override suspend fun deleteAll() = unused()
}

class FakeWordRepository(count: Int = 0) : WordRepository {
    val countFlow = MutableStateFlow(count)

    override fun observeCount(): Flow<Int> = countFlow
    override fun observeWords(selection: DeckSelection): Flow<List<WordWithDecks>> = unused()
    override fun observeWord(id: Long): Flow<WordWithDecks?> = unused()
    override suspend fun getWord(id: Long): Word? = unused()
    override suspend fun getWordWithDecks(id: Long): WordWithDecks? = unused()
    override suspend fun getWords(ids: Collection<Long>): List<Word> = unused()
    override suspend fun getAllWords(): List<Word> = unused()
    override suspend fun getAllWordsWithDecks(): List<WordWithDecks> = unused()
    override suspend fun findByBuiltinKey(key: String): Word? = unused()
    override suspend fun insert(word: Word): Long = unused()
    override suspend fun update(word: Word) = unused()
    override suspend fun delete(id: Long) = unused()
    override suspend fun setDecks(wordId: Long, deckIds: Set<Long>) = unused()
    override suspend fun addToDecks(wordId: Long, deckIds: Set<Long>) = unused()
    override suspend fun removeFromDeck(wordId: Long, deckId: Long) = unused()
    override suspend fun getDeckIds(wordId: Long): Set<Long> = unused()
    override suspend fun getAllMemberships(): List<Pair<Long, Long>> = unused()
    override suspend fun deleteAll() = unused()
}
