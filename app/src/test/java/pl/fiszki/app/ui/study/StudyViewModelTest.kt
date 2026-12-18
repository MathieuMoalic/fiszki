package pl.fiszki.app.ui.study

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.study.fakes.FakeAiAssistant
import pl.fiszki.app.ui.study.fakes.FakeReviewSession
import pl.fiszki.app.ui.study.fakes.FakeSpeaker
import pl.fiszki.app.ui.study.fakes.MainDispatcherRule
import pl.fiszki.app.ui.study.fakes.Samples
import pl.fiszki.app.ui.study.fakes.TestClock
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.Confusable
import pl.fiszki.core.ports.MistakeExplanation
import pl.fiszki.core.ports.SpeakerAvailability
import pl.fiszki.core.study.HandoverEvent

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StudyViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock()
    private val speaker = FakeSpeaker()
    private val ai = FakeAiAssistant()
    private val settings = MutableStateFlow(StudySettings())
    private val notes = mutableListOf<Pair<Long, String>>()

    private val kawa = Samples.card(10, Samples.kawa)
    private val robicFrPl = Samples.card(20, Samples.robic, Direction.FR_PL, FsrsState.REVIEW)
    private val dom = Samples.card(30, Samples.dom, state = FsrsState.LEARNING)

    private fun TestScope.viewModel(
        store: FakeReviewSession.Store,
        handle: SavedStateHandle = SavedStateHandle(),
        memory: StudyMemory = StudyMemory(),
        selection: DeckSelection = DeckSelection.All,
    ): StudyViewModel {
        val vm = StudyViewModel(
            session = FakeReviewSession(store),
            speaker = speaker,
            ai = ai,
            appendToNote = { id, text -> notes += id to text },
            studySettings = settings,
            clock = clock,
            handle = handle,
            memory = memory,
            selection = selection,
        )
        runCurrent()
        return vm
    }

    private fun StudyViewModel.reviewing(): StudyContent.Reviewing = assertIs(state.value.content)

    @Test
    fun showsTheFirstCardHiddenWithIntervalsAndCounts() = runTest(main.dispatcher) {
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa, dom)))

        val shown = vm.reviewing()
        assertEquals(kawa, shown.item)
        assertFalse(shown.revealed)
        assertEquals(2, shown.remaining)
        assertEquals(IntervalLabel.Minutes(1), shown.intervals[Rating.AGAIN])
        assertEquals(IntervalLabel.Days(8), shown.intervals[Rating.EASY])
        assertEquals(QueueCounts(new = 2), shown.counts)
        assertFalse(vm.state.value.canUndo)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun autoPlaysPolishFrontOfPlFrCardOnce() = runTest(main.dispatcher) {
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa)))
        assertEquals(listOf("kawa"), speaker.spoken)
        assertEquals(1, speaker.warmUps)

        vm.reveal()
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf("kawa"), speaker.spoken)
    }

    @Test
    fun frPlCardSpeaksOnlyOnRevealWithBothAspects() = runTest(main.dispatcher) {
        val vm = viewModel(FakeReviewSession.Store(listOf(robicFrPl)))
        assertTrue(speaker.spoken.isEmpty())

        vm.reveal()
        assertEquals(listOf("robić, zrobić"), speaker.spoken)
    }

    @Test
    fun noAutoPlayWhenTheSettingIsOff() = runTest(main.dispatcher) {
        settings.value = StudySettings(autoPlayAudio = false)
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa)))
        assertTrue(speaker.spoken.isEmpty())

        vm.speakCurrent()
        assertEquals(listOf("kawa"), speaker.spoken)
    }

    @Test
    fun hidesAudioUntilTheVoiceIsReadyThenPlaysTheCurrentFront() = runTest(main.dispatcher) {
        speaker.setAvailability(SpeakerAvailability.INITIALIZING)
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa)))
        assertFalse(vm.state.value.audioAvailable)
        assertTrue(speaker.spoken.isEmpty())

        speaker.setAvailability(SpeakerAvailability.READY)
        runCurrent()
        assertTrue(vm.state.value.audioAvailable)
        assertEquals(listOf("kawa"), speaker.spoken)
    }

    @Test
    fun missingVoiceKeepsAudioHidden() = runTest(main.dispatcher) {
        speaker.setAvailability(SpeakerAvailability.MISSING_VOICE)
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa)))
        assertFalse(vm.state.value.audioAvailable)
        vm.speakCurrent()
        assertTrue(speaker.spoken.isEmpty())
    }

    @Test
    fun ratingIsIgnoredUntilRevealed() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa))
        val vm = viewModel(store)

        vm.rate(Rating.GOOD)
        advanceUntilIdle()
        assertTrue(store.rated.isEmpty())
    }

    @Test
    fun ratingRecordsDurationAndShowsTheNextCard() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val vm = viewModel(store)
        clock.advanceSeconds(7)
        vm.reveal()

        vm.rate(Rating.GOOD)
        advanceUntilIdle()

        assertEquals(listOf(FakeReviewSession.RateCall(10, Rating.GOOD, 7_000)), store.rated)
        val shown = vm.reviewing()
        assertEquals(dom, shown.item)
        assertFalse(shown.revealed)
        assertEquals(listOf(Rating.GOOD), vm.state.value.tally.ratings)
        assertTrue(vm.state.value.canUndo)
        assertNull(vm.state.value.lastFailed)
    }

    @Test
    fun aDoubleTapRatesOnce() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val vm = viewModel(store)
        vm.reveal()

        vm.rate(Rating.GOOD)
        vm.rate(Rating.EASY)
        advanceUntilIdle()

        assertEquals(1, store.rated.size)
    }

    @Test
    fun answerDurationIsCapped() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa))
        val vm = viewModel(store)
        clock.advanceSeconds(3_600)
        vm.reveal()

        vm.rate(Rating.HARD)
        advanceUntilIdle()

        assertEquals(StudyViewModel.MAX_ANSWER_MILLIS, store.rated.single().durationMs)
    }

    @Test
    fun theSameCardComingBackIsSpokenAgain() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa))
        val vm = viewModel(store)
        vm.reveal()
        store.queue.addLast(kawa)

        vm.rate(Rating.AGAIN)
        advanceUntilIdle()

        assertEquals(listOf("kawa", "kawa"), speaker.spoken)
    }

    @Test
    fun undoRestoresTheCardAndTheTally() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val vm = viewModel(store)
        vm.reveal()
        vm.rate(Rating.AGAIN)
        advanceUntilIdle()
        assertNotNull(vm.state.value.lastFailed)

        vm.undo()
        advanceUntilIdle()

        val shown = vm.reviewing()
        assertEquals(kawa, shown.item)
        assertFalse(shown.revealed)
        assertTrue(store.rated.isEmpty())
        assertEquals(0, vm.state.value.tally.total)
        assertFalse(vm.state.value.canUndo)
        assertNull(vm.state.value.lastFailed)
    }

    @Test
    fun encoreOffersAnExplanationThatCanBeSavedToTheNote() = runTest(main.dispatcher) {
        val explanation = MistakeExplanation(
            explanation = "« Kawa » est féminin.",
            mnemonic = "Pense au café du matin.",
            confusables = listOf(Confusable("kawał", "la blague")),
        )
        ai.explainResult = AiResult.Success(explanation)
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa, dom)))
        vm.reveal()
        vm.rate(Rating.AGAIN)
        advanceUntilIdle()
        assertEquals(kawa, vm.state.value.lastFailed)

        vm.explainLastMistake()
        assertIs<ExplainStatus.Loading>(vm.state.value.explain?.status)
        advanceUntilIdle()

        val request = ai.explainRequests.single()
        assertEquals(Samples.kawa, request.word)
        assertEquals(Direction.PL_FR, request.direction)
        val ready = assertIs<ExplainStatus.Ready>(vm.state.value.explain?.status)
        assertEquals(explanation, ready.explanation)

        vm.saveExplanationToNote()
        advanceUntilIdle()
        assertEquals(listOf(1L to explanation.toNoteText()), notes)
        assertEquals(NoteSaveState.Saved, assertIs<ExplainStatus.Ready>(vm.state.value.explain?.status).save)

        vm.saveExplanationToNote()
        advanceUntilIdle()
        assertEquals(1, notes.size)

        vm.dismissExplain()
        assertNull(vm.state.value.explain)
    }

    @Test
    fun savingTheNoteUpdatesTheCardOnScreenWhenItIsTheSameWord() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa))
        val vm = viewModel(store)
        vm.reveal()
        store.queue.addLast(kawa)
        vm.rate(Rating.AGAIN)
        advanceUntilIdle()

        vm.explainLastMistake()
        advanceUntilIdle()
        vm.saveExplanationToNote()
        advanceUntilIdle()

        assertEquals("explication", vm.reviewing().item.word.note)
    }

    @Test
    fun anAiFailureIsShownAndCanBeRetried() = runTest(main.dispatcher) {
        ai.explainResult = AiResult.Failure(AiError.NoApiKey)
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa, dom)))
        vm.reveal()
        vm.rate(Rating.AGAIN)
        advanceUntilIdle()

        vm.explainLastMistake()
        advanceUntilIdle()
        assertEquals(AiError.NoApiKey, assertIs<ExplainStatus.Error>(vm.state.value.explain?.status).error)

        ai.explainResult = AiResult.Success(MistakeExplanation("ok"))
        vm.retryExplain()
        advanceUntilIdle()
        assertIs<ExplainStatus.Ready>(vm.state.value.explain?.status)
        assertEquals(2, ai.explainRequests.size)
    }

    @Test
    fun aNonEncoreRatingClearsTheExplainOffer() = runTest(main.dispatcher) {
        val vm = viewModel(FakeReviewSession.Store(listOf(kawa, dom)))
        vm.reveal()
        vm.rate(Rating.AGAIN)
        advanceUntilIdle()
        vm.reveal()
        vm.rate(Rating.GOOD)
        advanceUntilIdle()

        assertNull(vm.state.value.lastFailed)
    }

    @Test
    fun handoverEventsBecomeMessages() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(Samples.card(40, Samples.robic), dom))
        store.events = mapOf(40L to HandoverEvent.HANDED_OVER)
        val vm = viewModel(store)
        vm.reveal()
        vm.rate(Rating.EASY)
        advanceUntilIdle()

        assertEquals(StudyMessage.HandedOver("robić / zrobić"), vm.state.value.message)
        vm.consumeMessage()
        assertNull(vm.state.value.message)
    }

    @Test
    fun aFailedRatingKeepsTheCardAndSaysSo() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa))
        store.failRate = true
        val vm = viewModel(store)
        vm.reveal()

        vm.rate(Rating.GOOD)
        advanceUntilIdle()

        assertEquals(StudyMessage.RateFailed, vm.state.value.message)
        assertTrue(vm.reviewing().revealed)
        assertEquals(0, vm.state.value.tally.total)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun survivesProcessDeathWithoutLosingRatingsOrTheRevealedCard() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val handle = SavedStateHandle()
        val first = viewModel(store, handle)
        first.reveal()
        first.rate(Rating.GOOD)
        advanceUntilIdle()
        clock.advanceSeconds(4)
        first.reveal()

        // A new process: new session over the same store, the handle restored from the saved bundle.
        val restoredHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) })
        clock.advanceSeconds(10)
        val second = viewModel(store, restoredHandle)

        val shown = second.reviewing()
        assertEquals(dom, shown.item)
        assertTrue(shown.revealed)
        assertEquals(listOf(Rating.GOOD), second.state.value.tally.ratings)
        assertEquals(1, store.rated.size)

        second.rate(Rating.HARD)
        advanceUntilIdle()
        assertEquals(14_000, store.rated.last().durationMs)
        assertEquals(listOf(Rating.GOOD, Rating.HARD), second.state.value.tally.ratings)
    }

    @Test
    fun undoAndExplainSurviveProcessDeath() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val handle = SavedStateHandle()
        val first = viewModel(store, handle)
        first.reveal()
        first.rate(Rating.AGAIN)
        advanceUntilIdle()

        val restoredHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) })
        val second = viewModel(store, restoredHandle)
        advanceUntilIdle()
        assertTrue(second.state.value.canUndo)
        assertEquals(kawa, second.state.value.lastFailed)

        second.undo()
        advanceUntilIdle()
        assertTrue(store.rated.isEmpty())
        assertEquals(kawa, second.reviewing().item)
        assertFalse(second.state.value.canUndo)
    }

    @Test
    fun aNewVisitToRevisionCanStillUndoTheLastRating() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val memory = StudyMemory()
        val first = viewModel(store, memory = memory)
        first.reveal()
        first.rate(Rating.GOOD)
        advanceUntilIdle()

        val second = viewModel(store, memory = memory)
        advanceUntilIdle()
        assertTrue(second.state.value.canUndo)
        assertNull(second.state.value.lastFailed, "only an Encore offers Expliquer")
    }

    @Test
    fun aRatingGivenUnderAnotherDeckSelectionIsNotOfferedForUndo() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val memory = StudyMemory()
        val first = viewModel(store, memory = memory)
        first.reveal()
        first.rate(Rating.AGAIN)
        advanceUntilIdle()

        val oneDeck = viewModel(store, memory = memory, selection = DeckSelection.Some(setOf(7L)))
        advanceUntilIdle()
        assertFalse(oneDeck.state.value.canUndo)
        assertNull(oneDeck.state.value.lastFailed)

        val all = viewModel(store, memory = memory)
        advanceUntilIdle()
        assertTrue(all.state.value.canUndo, "the selection it was given under still offers it")
    }

    @Test
    fun aStaleUndoIsDropped() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val memory = StudyMemory()
        val first = viewModel(store, memory = memory)
        first.reveal()
        first.rate(Rating.AGAIN)
        advanceUntilIdle()
        store.rated += FakeReviewSession.RateCall(dom.card.id, Rating.GOOD, 1)

        val second = viewModel(store, memory = memory)
        advanceUntilIdle()
        assertFalse(second.state.value.canUndo)
        assertNull(second.state.value.lastFailed)
        assertNull(memory.last)
    }

    @Test
    fun comingBackToTheScreenKeepsTheCardOnScreenAndItsReveal() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa, dom))
        val vm = viewModel(store)
        vm.reveal()
        advanceUntilIdle()
        // A learning card falls due while the user edits the word.
        store.queue.remove(dom)
        store.queue.addFirst(dom)

        vm.refresh()
        advanceUntilIdle()
        val shown = vm.reviewing()
        assertEquals(kawa, shown.item)
        assertTrue(shown.revealed)
    }

    @Test
    fun anEmptyQueueFinishesAndWakesUpWhenALearningCardIsDue() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(emptyList())
        store.nextDue = clock.now + 5 * 60_000
        val vm = viewModel(store)
        val finished = assertIs<StudyContent.Finished>(vm.state.value.content)
        assertEquals(store.nextDue, finished.nextDue)

        store.queue.addLast(dom)
        advanceTimeBy(5 * 60_000 + 2_000)
        runCurrent()

        assertEquals(dom, vm.reviewing().item)
    }

    @Test
    fun aLoadFailureShowsAnErrorThatRefreshClears() = runTest(main.dispatcher) {
        val store = FakeReviewSession.Store(listOf(kawa))
        store.failNext = true
        val vm = viewModel(store)
        assertEquals(StudyContent.Failed, vm.state.value.content)

        store.failNext = false
        vm.refresh()
        advanceUntilIdle()
        assertEquals(kawa, vm.reviewing().item)
    }

    @Test
    fun spokenTextSeparatesAspectsWithAComma() {
        assertEquals("robić, zrobić", StudyViewModel.spokenText(Samples.robic))
        assertEquals("kawa", StudyViewModel.spokenText(Samples.kawa))
    }
}
