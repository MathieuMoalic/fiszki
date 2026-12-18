package pl.fiszki.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import pl.fiszki.app.AppContainer
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.stats.StudyStats

sealed interface StatsUiState {
    data object Loading : StatsUiState
    data object Failed : StatsUiState
    data class Loaded(val stats: StudyStats) : StatsUiState
}

/** Inputs of [pl.fiszki.core.stats.StatsCalculator.compute], so tests can stub the calculator. */
fun interface StatsComputer {
    fun compute(cards: List<Card>, logs: List<ReviewLog>, nowMillis: Long, zone: java.time.ZoneId, dayStartHour: Int): StudyStats
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    cards: CardRepository,
    logs: ReviewLogRepository,
    settings: SettingsRepository,
    private val clock: Clock,
    private val computer: StatsComputer,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val refreshes = MutableStateFlow(0)

    // The streak can reach further back than the 30-day chart, so this reads every log.
    val state: StateFlow<StatsUiState> = combine(
        cards.observeAllCards(),
        logs.observeSince(0L),
        settings.studySettings.map { it.dayStartHour }.catch { emit(StudySettings().dayStartHour) },
        refreshes,
    ) { allCards, allLogs, dayStartHour, _ -> Triple(allCards, allLogs, dayStartHour) }
        .mapLatest<Triple<List<Card>, List<ReviewLog>, Int>, StatsUiState> { (allCards, allLogs, dayStartHour) ->
            val stats = withContext(computeDispatcher) {
                computer.compute(allCards, allLogs, clock.nowMillis(), clock.zone(), dayStartHour)
            }
            StatsUiState.Loaded(stats)
        }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(StatsUiState.Failed)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState.Loading)

    /** "Today" moves: recompute when the screen comes back. */
    fun refresh() = refreshes.update { it + 1 }

    companion object {
        fun create(container: AppContainer): StatsViewModel = StatsViewModel(
            cards = container.cardRepository,
            logs = container.reviewLogRepository,
            settings = container.settingsRepository,
            clock = container.clock,
            computer = { cards, logs, now, zone, hour ->
                container.statsCalculator.compute(cards, logs, now, zone, dayStartHour = hour)
            },
        )
    }
}
