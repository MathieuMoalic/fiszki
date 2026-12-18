package pl.fiszki.app.ui.words

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pl.fiszki.app.ui.navigation.NO_ID
import pl.fiszki.app.ui.navigation.WordsRoute
import pl.fiszki.core.duplicates.TextNormalizer
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.model.Word
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.WordRepository

/** Which words the list shows: every word, the words in no deck, or one deck. */
sealed interface WordsFilter {
    data object All : WordsFilter
    data object Unassigned : WordsFilter
    data class Deck(val deckId: Long) : WordsFilter

    /** The id that travels in [WordsRoute.deckId] and in the saved state. */
    val routeId: Long
        get() = when (this) {
            All -> NO_ID
            Unassigned -> WordsRoute.UNASSIGNED_DECK_ID
            is Deck -> deckId
        }

    val selection: DeckSelection
        get() = when (this) {
            All -> DeckSelection.All
            Unassigned -> DeckSelection.Some(emptySet(), includeUnassigned = true)
            is Deck -> DeckSelection.Some(setOf(deckId))
        }

    /** The deck a new word should join when added from this filter. */
    val deckIdForNewWord: Long?
        get() = (this as? Deck)?.deckId

    companion object {
        fun fromRouteId(id: Long): WordsFilter = when (id) {
            NO_ID -> All
            WordsRoute.UNASSIGNED_DECK_ID -> Unassigned
            else -> if (id > 0) Deck(id) else All
        }
    }
}

data class WordListItem(
    val word: Word,
    val deckNames: List<String>,
)

data class WordsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val filter: WordsFilter = WordsFilter.All,
    val decks: List<DeckWithCount> = emptyList(),
    val unassignedCount: Int = 0,
    /** Words in the filter before the search is applied. */
    val totalInFilter: Int = 0,
    val items: List<WordListItem> = emptyList(),
) {
    val isSearching: Boolean get() = query.isNotBlank()
}

@OptIn(ExperimentalCoroutinesApi::class)
class WordsViewModel(
    private val words: WordRepository,
    decks: DeckRepository,
    private val handle: SavedStateHandle,
    initialDeckId: Long,
    /** The search runs over every word in the filter on each keystroke: kept off the main thread. */
    compute: CoroutineContext = Dispatchers.Default,
) : ViewModel() {
    private val queryFlow = handle.getStateFlow(KEY_QUERY, "")

    /**
     * The search field's text. A text field fed through the background-filtered [state] gets its own
     * keystrokes back late, restarts the IME connection and loses letters, so it reads this instead.
     */
    var query: String by mutableStateOf(queryFlow.value)
        private set
    private val filterId = handle.getStateFlow(KEY_FILTER, initialDeckId)

    private val deckList = decks.observeDecks()

    // A deck deleted while it was the filter falls back to every word instead of an empty list.
    private val effectiveFilter = combine(filterId, deckList) { id, list ->
        val requested = WordsFilter.fromRouteId(id)
        if (requested is WordsFilter.Deck && list.none { it.deck.id == requested.deckId }) WordsFilter.All else requested
    }.distinctUntilChanged()

    private val wordsInFilter = effectiveFilter.flatMapLatest { filter ->
        words.observeWords(filter.selection).map { filter to it }
    }

    val state: StateFlow<WordsUiState> = combine(
        deckList,
        decks.observeUnassignedCount(),
        wordsInFilter,
        queryFlow,
    ) { deckList, unassigned, (filter, inFilter), q ->
        val deckNames = deckList.associate { it.deck.id to it.deck.name }
        val matching = if (q.isBlank()) {
            inFilter
        } else {
            inFilter.filter { TextNormalizer.matchesSearch(q, it.word.pl, it.word.plPerfective, it.word.fr) }
        }
        WordsUiState(
            loading = false,
            query = q,
            filter = filter,
            decks = deckList,
            unassignedCount = unassigned,
            totalInFilter = inFilter.size,
            items = matching.map { w -> WordListItem(w.word, w.deckIds.mapNotNull(deckNames::get).sorted()) },
        )
    }.flowOn(compute).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        WordsUiState(query = queryFlow.value, filter = WordsFilter.fromRouteId(initialDeckId)),
    )

    fun onQueryChange(value: String) {
        query = value
        handle[KEY_QUERY] = value
    }

    fun onFilterChange(filter: WordsFilter) {
        handle[KEY_FILTER] = filter.routeId
    }

    private companion object {
        const val KEY_QUERY = "words_query"
        const val KEY_FILTER = "words_filter"
    }
}
