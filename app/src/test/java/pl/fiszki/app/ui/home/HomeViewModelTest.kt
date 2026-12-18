package pl.fiszki.app.ui.home

import android.app.Application
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.study.fakes.FakeCardRepository
import pl.fiszki.app.ui.study.fakes.FakeDeckRepository
import pl.fiszki.app.ui.study.fakes.FakeReviewLogRepository
import pl.fiszki.app.ui.study.fakes.FakeSettingsRepository
import pl.fiszki.app.ui.study.fakes.FakeWordRepository
import pl.fiszki.app.ui.study.fakes.MainDispatcherRule
import pl.fiszki.app.ui.study.fakes.Samples
import pl.fiszki.app.ui.study.fakes.TestClock
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.study.DailyQueue
import pl.fiszki.core.study.SessionOverview
import pl.fiszki.core.study.TodayCounts
import pl.fiszki.core.time.StudyDay

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock()
    private val travail = DeckWithCount(Deck(id = 1, name = "Travail & bureau"), 40)
    private val cuisine = DeckWithCount(Deck(id = 2, name = "Cuisine"), 25)
    private val decks = FakeDeckRepository(listOf(cuisine, travail), unassigned = 3)
    private val words = FakeWordRepository(count = 68)
    private val cards = FakeCardRepository()
    private val logs = FakeReviewLogRepository()
    private val settings = FakeSettingsRepository()
    private val overviewCalls = mutableListOf<DeckSelection>()
    private var overviewFails = false

    private val overview = SessionOverview(
        queue = DailyQueue(items = listOf(Samples.card(1, Samples.kawa)), learningCount = 2, reviewCount = 5, newCount = 4),
        today = TodayCounts(newIntroduced = 3, reviewsDone = 10, totalReviews = 17),
        streakDays = 6,
    )

    private fun TestScope.viewModel(): HomeViewModel {
        val vm = HomeViewModel(decks, words, cards, logs, settings, clock) { selection ->
            overviewCalls += selection
            if (overviewFails) error("db closed")
            overview
        }
        vm.state.launchIn(backgroundScope)
        advanceUntilIdle()
        return vm
    }

    @Test
    fun showsDecksCountsAndStreak() = runTest(main.dispatcher) {
        val vm = viewModel()
        val state = vm.state.value

        assertEquals(listOf(cuisine, travail), state.decks)
        assertEquals(3, state.unassignedCount)
        assertEquals(68, state.totalWords)
        assertEquals(DeckSelection.All, state.selection)
        val counts = assertIs<HomeCounts.Ready>(state.counts)
        assertEquals(7, counts.due)
        assertEquals(4, counts.new)
        assertEquals(17, counts.reviewsToday)
        assertEquals(6, counts.streakDays)
        assertTrue(counts.canStudy)
        assertEquals(listOf<DeckSelection>(DeckSelection.All), overviewCalls)
        assertEquals(StudyDay.startMillis(clock.now, clock.zone()), logs.observedSince.single())
    }

    @Test
    fun togglingDecksPersistsTheSelectionAndRecountsForIt() = runTest(main.dispatcher) {
        val vm = viewModel()

        vm.toggleDeck(1)
        advanceUntilIdle()
        assertEquals(DeckSelection.Some(setOf(1)), settings.selectionFlow.value)
        assertTrue(vm.state.value.isDeckSelected(1))

        vm.toggleDeck(2)
        advanceUntilIdle()
        assertEquals(DeckSelection.Some(setOf(1, 2)), vm.state.value.selection)
        assertEquals(DeckSelection.Some(setOf(1, 2)), overviewCalls.last())
        assertEquals(DeckSelection.Some(setOf(1, 2)), cards.observedSelections.last())

        vm.toggleUnassigned()
        advanceUntilIdle()
        assertTrue(vm.state.value.isUnassignedSelected)

        vm.selectAll()
        advanceUntilIdle()
        assertEquals(DeckSelection.All, vm.state.value.selection)
    }

    @Test
    fun aDeletedDeckFallsOutOfTheSelection() = runTest(main.dispatcher) {
        settings.selectionFlow.value = DeckSelection.Some(setOf(2))
        val vm = viewModel()
        assertEquals(DeckSelection.Some(setOf(2)), vm.state.value.selection)

        decks.decksFlow.value = listOf(travail)
        advanceUntilIdle()
        assertEquals(DeckSelection.All, vm.state.value.selection)
    }

    @Test
    fun newReviewsRefreshTheCounts() = runTest(main.dispatcher) {
        viewModel()
        val before = overviewCalls.size

        logs.logsFlow.value = listOf(
            ReviewLog(
                cardId = 1, rating = Rating.GOOD, reviewedAt = clock.now, elapsedDays = 0, scheduledDays = 1,
                stateBefore = FsrsState.NEW, stabilityAfter = 2.0, difficultyAfter = 5.0, durationMs = 1_000,
            ),
        )
        advanceUntilIdle()
        assertEquals(before + 1, overviewCalls.size)
    }

    @Test
    fun refreshRecomputes() = runTest(main.dispatcher) {
        val vm = viewModel()
        val before = overviewCalls.size
        vm.refresh()
        advanceUntilIdle()
        assertEquals(before + 1, overviewCalls.size)
    }

    @Test
    fun aFailingOverviewIsReportedNotThrown() = runTest(main.dispatcher) {
        overviewFails = true
        val vm = viewModel()
        assertEquals(HomeCounts.Failed, vm.state.value.counts)
        assertEquals(68, vm.state.value.totalWords)
    }

    @Test
    fun anEmptyCollectionIsFlagged() = runTest(main.dispatcher) {
        words.countFlow.value = 0
        val vm = viewModel()
        assertTrue(vm.state.value.isCollectionEmpty)
    }

    @Test
    fun nothingDueMeansNoStudyButton() = runTest(main.dispatcher) {
        val vm = HomeViewModel(decks, words, cards, logs, settings, clock) {
            SessionOverview(DailyQueue.EMPTY.copy(nextLearningDue = clock.now + 60_000), TodayCounts(), 0)
        }
        vm.state.launchIn(backgroundScope)
        advanceUntilIdle()
        val counts = assertIs<HomeCounts.Ready>(vm.state.value.counts)
        assertFalse(counts.canStudy)
        assertEquals(clock.now + 60_000, counts.nextLearningDue)
    }
}
