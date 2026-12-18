package pl.fiszki.app.ui.stats

import android.app.Application
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.study.fakes.FakeCardRepository
import pl.fiszki.app.ui.study.fakes.FakeReviewLogRepository
import pl.fiszki.app.ui.study.fakes.FakeSettingsRepository
import pl.fiszki.app.ui.study.fakes.MainDispatcherRule
import pl.fiszki.app.ui.study.fakes.Samples
import pl.fiszki.app.ui.study.fakes.TestClock
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.stats.DayCount
import pl.fiszki.core.stats.StudyStats

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StatsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock()
    private val cards = FakeCardRepository()
    private val logs = FakeReviewLogRepository()
    private val settings = FakeSettingsRepository(study = StudySettings(dayStartHour = 5))

    private data class Call(val cards: List<Card>, val logs: List<ReviewLog>, val now: Long, val dayStartHour: Int)

    private val calls = mutableListOf<Call>()
    private var fail = false

    private fun stats(total: Int) = StudyStats(
        reviewsPerDay = listOf(DayCount(LocalDate.of(2026, 12, 18), total)),
        knownWords = 1,
        masteredWords = 0,
        totalWords = 2,
        cardsByState = CardStateCounts(new = 1),
        retention = 0.9,
        streakDays = 2,
        reviewsToday = total,
    )

    private fun TestScope.viewModel(): StatsViewModel {
        val vm = StatsViewModel(
            cards = cards,
            logs = logs,
            settings = settings,
            clock = clock,
            computer = { c, l, now, _, hour ->
                calls += Call(c, l, now, hour)
                if (fail) error("bad data")
                stats(l.size)
            },
            computeDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        vm.state.launchIn(backgroundScope)
        advanceUntilIdle()
        return vm
    }

    @Test
    fun computesFromEveryCardAndLog() = runTest(main.dispatcher) {
        val card = Samples.card(1, Samples.kawa).card
        cards.allFlow.value = listOf(card)
        val vm = viewModel()

        val loaded = assertIs<StatsUiState.Loaded>(vm.state.value)
        assertEquals(stats(0), loaded.stats)
        assertEquals(Call(listOf(card), emptyList(), clock.now, 5), calls.single())
        assertEquals(listOf(0L), logs.observedSince)
    }

    @Test
    fun recomputesWhenLogsChangeOrOnRefresh() = runTest(main.dispatcher) {
        val vm = viewModel()
        logs.logsFlow.value = listOf(
            ReviewLog(
                cardId = 1, rating = pl.fiszki.core.model.Rating.GOOD, reviewedAt = clock.now, elapsedDays = 0,
                scheduledDays = 1, stateBefore = pl.fiszki.core.model.FsrsState.NEW, stabilityAfter = 1.0,
                difficultyAfter = 5.0, durationMs = 1,
            ),
        )
        advanceUntilIdle()
        assertEquals(1, assertIs<StatsUiState.Loaded>(vm.state.value).stats.reviewsToday)

        vm.refresh()
        advanceUntilIdle()
        assertEquals(3, calls.size)
    }

    @Test
    fun aCalculatorFailureShowsAnError() = runTest(main.dispatcher) {
        fail = true
        val vm = viewModel()
        assertEquals(StatsUiState.Failed, vm.state.value)
    }
}
