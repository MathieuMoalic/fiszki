package pl.fiszki.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.fiszki.app.AppContainer
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.study.SessionOverview
import pl.fiszki.core.time.StudyDay

data class HomeUiState(
    val decks: List<DeckWithCount> = emptyList(),
    val unassignedCount: Int = 0,
    val selection: DeckSelection = DeckSelection.All,
    val totalWords: Int? = null,
    val counts: HomeCounts = HomeCounts.Loading,
) {
    val isCollectionEmpty: Boolean get() = totalWords == 0

    fun isDeckSelected(deckId: Long): Boolean =
        selection is DeckSelection.Some && deckId in selection.deckIds

    val isUnassignedSelected: Boolean
        get() = selection is DeckSelection.Some && selection.includeUnassigned

    /** Decks are picked but none of them holds a word (e.g. a deck just created). */
    val isSelectionEmpty: Boolean
        get() {
            if (selection !is DeckSelection.Some || totalWords == null || totalWords == 0) return false
            val inDecks = decks.filter { it.deck.id in selection.deckIds }.sumOf { it.wordCount }
            val unassigned = if (selection.includeUnassigned) unassignedCount else 0
            return inDecks + unassigned == 0
        }
}

sealed interface HomeCounts {
    data object Loading : HomeCounts
    data object Failed : HomeCounts

    data class Ready(val overview: SessionOverview) : HomeCounts {
        val due: Int get() = overview.queue.learningCount + overview.queue.reviewCount
        val new: Int get() = overview.queue.newCount
        val reviewsToday: Int get() = overview.today.totalReviews
        val streakDays: Int get() = overview.streakDays
        val canStudy: Boolean get() = !overview.queue.isEmpty
        val nextDue: Long? get() = overview.queue.nextDue
        val newHeldBack: Int get() = overview.queue.newHeldBack
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val decks: DeckRepository,
    words: WordRepository,
    private val cards: CardRepository,
    private val logs: ReviewLogRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val overview: suspend (DeckSelection) -> SessionOverview,
) : ViewModel() {

    private val refreshes = MutableStateFlow(0)

    private val deckList = decks.observeDecks().catch { emit(emptyList()) }
    private val unassigned = decks.observeUnassignedCount().catch { emit(0) }

    private val selection = combine(settings.deckSelection.catch { emit(DeckSelection.All) }, deckList) { stored, list ->
        DeckSelectionToggle.sanitize(stored, list.mapTo(HashSet()) { it.deck.id })
    }.distinctUntilChanged()

    private val dayStartHour = settings.studySettings
        .map { it.dayStartHour }
        .catch { emit(StudySettings().dayStartHour) }
        .distinctUntilChanged()

    private val counts = combine(selection, dayStartHour, refreshes) { sel, hour, _ -> sel to hour }
        .flatMapLatest { (sel, hour) ->
            val todayStart = StudyDay.startMillis(clock.nowMillis(), clock.zone(), hour)
            combine(cards.observeActiveCards(sel), logs.observeSince(todayStart)) { _, _ -> sel }
                .mapLatest<DeckSelection, HomeCounts> { HomeCounts.Ready(overview(it)) }
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(HomeCounts.Failed)
                }
        }

    val state: StateFlow<HomeUiState> = combine(
        deckList,
        unassigned,
        selection,
        words.observeCount().map<Int, Int?> { it }.catch { emit(null) },
        counts,
    ) { deckList, unassignedCount, sel, total, counts ->
        HomeUiState(
            decks = deckList,
            unassignedCount = unassignedCount,
            selection = sel,
            totalWords = total,
            counts = counts,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun selectAll() = persist(DeckSelection.All)

    fun toggleDeck(deckId: Long) = persist(DeckSelectionToggle.toggleDeck(state.value.selection, deckId))

    fun toggleUnassigned() = persist(DeckSelectionToggle.toggleUnassigned(state.value.selection))

    /** Recomputes today's counts (the study day may have rolled over, or a session just ended). */
    fun refresh() = refreshes.update { it + 1 }

    private fun persist(selection: DeckSelection) {
        viewModelScope.launch {
            try {
                settings.setDeckSelection(selection)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        fun create(container: AppContainer): HomeViewModel = HomeViewModel(
            decks = container.deckRepository,
            words = container.wordRepository,
            cards = container.cardRepository,
            logs = container.reviewLogRepository,
            settings = container.settingsRepository,
            clock = container.clock,
            overview = { selection -> container.newStudySession(selection).overview() },
        )
    }
}
