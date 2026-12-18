package pl.fiszki.app.ui.wordedit

import kotlin.coroutines.EmptyCoroutineContext
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.navigation.NO_ID
import pl.fiszki.app.ui.testing.FakeAiAssistant
import pl.fiszki.app.ui.testing.FakeStore
import pl.fiszki.app.ui.testing.MainDispatcherRule
import pl.fiszki.core.duplicates.NearReason
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.words.WordService

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class WordEditViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val store = FakeStore()
    private val ai = FakeAiAssistant()
    private val food = store.addDeck("Nourriture")
    private val cafe = store.addDeck("Café")
    private val kawa = store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN, gender = Gender.F), setOf(food.id))
    private val service = WordService(store.wordRepository, store.cardRepository, store.transactionRunner, store.clock, EmptyCoroutineContext)

    private fun vm(wordId: Long = NO_ID, deckId: Long = NO_ID, handle: SavedStateHandle = SavedStateHandle()) =
        main.adopt(WordEditViewModel(
            wordId = wordId,
            initialDeckId = deckId,
            words = store.wordRepository,
            decks = store.deckRepository,
            settings = store.settingsRepository,
            wordService = service,
            ai = ai,
            handle = handle,
        ))

    private suspend fun TestScope.awaitIdle() = advanceUntilIdle()

    @Test
    fun newWordPreselectsRouteDeckAndSavesWithCards() = runTest {
        val vm = vm(deckId = cafe.id)
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        assertTrue(vm.state.value.isNew)
        assertEquals(setOf(cafe.id), vm.state.value.form.deckIds)

        vm.onKindChange(WordKind.NOUN)
        vm.onPlChange("  herbata ")
        vm.onFrChange("le thé")
        vm.onGenderChange(Gender.F)
        awaitIdle()
        assertTrue(vm.state.value.duplicates.isClean)
        vm.save()
        awaitIdle()

        assertEquals(listOf(WordEditEvent.Saved), events)
        val saved = store.words.value.values.single { it.pl == "herbata" }
        assertEquals(Gender.F, saved.gender)
        assertEquals(WordSource.USER, saved.source)
        assertEquals(setOf(cafe.id), store.deckIdsOf(saved.id))
        val cards = store.cardRepository.getCardsForWord(saved.id)
        assertEquals(CardStatus.ACTIVE, cards.single { it.direction == Direction.PL_FR }.status)
        assertEquals(CardStatus.LOCKED, cards.single { it.direction == Direction.FR_PL }.status)
    }

    @Test
    fun leavingWithoutChangesGoesStraightBack() = runTest {
        val vm = vm(wordId = kawa.id)
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        vm.onNoteChange("  ")
        assertFalse("blank edits change nothing", vm.state.value.hasUnsavedChanges)
        vm.requestLeave(LeaveTarget.Back)
        awaitIdle()
        assertEquals(listOf<WordEditEvent>(WordEditEvent.Leave(LeaveTarget.Back)), events)
    }

    @Test
    fun leavingWithUnsavedChangesAsksFirst() = runTest {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        vm.onPlChange("kubek")
        assertTrue(vm.state.value.hasUnsavedChanges)

        vm.requestLeave(LeaveTarget.OpenWord(kawa.id))
        awaitIdle()
        assertEquals(LeaveTarget.OpenWord(kawa.id), vm.state.value.confirmLeave)
        assertTrue(events.isEmpty())
        vm.dismissLeave()
        assertNull(vm.state.value.confirmLeave)
        assertEquals("kubek", vm.state.value.form.pl)

        vm.requestLeave(LeaveTarget.Back)
        vm.confirmLeave()
        awaitIdle()
        assertEquals(listOf<WordEditEvent>(WordEditEvent.Leave(LeaveTarget.Back)), events)
        assertFalse(handle.contains("word_form"))
    }

    @Test
    fun missingFieldsShowErrorsInsteadOfSaving() = runTest {
        val vm = vm()
        awaitIdle()
        vm.onPlChange("dom")
        vm.save()
        awaitIdle()
        assertTrue(vm.state.value.showErrors)
        assertTrue(vm.state.value.frMissing)
        assertFalse(store.words.value.values.any { it.pl == "dom" })
    }

    @Test
    fun kindDependentFieldsAreOnlySavedWhenTheyApply() = runTest {
        val vm = vm()
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        vm.onKindChange(WordKind.NOUN)
        vm.onGenderChange(Gender.M)
        vm.onKindChange(WordKind.VERB)
        vm.onPlChange("pisać")
        vm.onPerfectiveChange("napisać")
        vm.onFrChange("écrire")
        vm.save()
        awaitIdle()
        val verb = store.words.value.values.single { it.pl == "pisać" }
        assertNull(verb.gender)
        assertEquals("napisać", verb.plPerfective)
        assertEquals("pisać / napisać", verb.plDisplay)
        assertEquals(emptySet<Long>(), store.deckIdsOf(verb.id))
    }

    @Test
    fun exactDuplicateBlocksSaveAndOffersAddingToTheDeck() = runTest {
        val vm = vm(deckId = cafe.id)
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        vm.onPlChange("Kawa ")
        vm.onFrChange("café")
        awaitIdle()

        val state = vm.state.value
        assertTrue(state.duplicates.isExact)
        assertFalse(state.saveEnabled)
        val exact = state.duplicates.exact.single()
        assertEquals(kawa.id, exact.existing.id)
        assertEquals(listOf(cafe), state.decksToAddTo(exact))

        vm.addExistingToDecks(exact)
        awaitIdle()
        assertEquals(setOf(food.id, cafe.id), store.deckIdsOf(kawa.id))
        val event = events.single() as WordEditEvent.AddedToDecks
        assertEquals(listOf("Café"), event.deckNames)
        assertEquals(1, store.words.value.values.count { it.pl.equals("kawa", ignoreCase = true) })
    }

    @Test
    fun exactDuplicateAlreadyInTheDeckOffersOnlyOpening() = runTest {
        val vm = vm(deckId = food.id)
        awaitIdle()
        vm.onPlChange("kawa")
        awaitIdle()
        val exact = vm.state.value.duplicates.exact.single()
        assertTrue(vm.state.value.decksToAddTo(exact).isEmpty())
    }

    @Test
    fun nearDuplicateWarnsLiveThenAsksBeforeSaving() = runTest {
        val vm = vm()
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        vm.onPlChange("kawka")
        vm.onFrChange("Le café")
        awaitIdle()
        val near = vm.state.value.duplicates.near.single()
        assertEquals(kawa.id, near.existing.id)
        assertEquals(setOf(NearReason.SAME_FRENCH_MEANING), near.reasons)
        assertTrue(vm.state.value.saveEnabled)

        vm.save()
        awaitIdle()
        assertNotNull(vm.state.value.nearConfirmation)
        assertTrue(events.isEmpty())

        vm.confirmNearDuplicate()
        awaitIdle()
        assertNull(vm.state.value.nearConfirmation)
        assertEquals(listOf(WordEditEvent.Saved), events)
        assertTrue(store.words.value.values.any { it.pl == "kawka" })
    }

    @Test
    fun editingLoadsTheWordKeepsItsIdAndDoesNotFlagItself() = runTest {
        val vm = vm(wordId = kawa.id)
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        val state = vm.state.value
        assertFalse(state.isNew)
        assertEquals("kawa", state.form.pl)
        assertEquals(Gender.F, state.form.gender)
        assertEquals(setOf(food.id), state.form.deckIds)
        assertTrue(state.duplicates.isClean)

        vm.onNoteChange("Napój")
        vm.onToggleDeck(cafe.id)
        vm.onToggleDeck(food.id)
        vm.save()
        awaitIdle()
        assertEquals(listOf(WordEditEvent.Saved), events)
        assertEquals("Napój", store.words.value.getValue(kawa.id).note)
        assertEquals(setOf(cafe.id), store.deckIdsOf(kawa.id))
        assertEquals(1, store.words.value.size)
    }

    @Test
    fun missingWordShowsNotFound() = runTest {
        val vm = vm(wordId = 424242)
        awaitIdle()
        assertTrue(vm.state.value.notFound)
        assertFalse(vm.state.value.saveEnabled)
    }

    @Test
    fun deleteAsksThenRemovesTheWordAndItsCards() = runTest {
        val vm = vm(wordId = kawa.id)
        val events = mutableListOf<WordEditEvent>()
        backgroundScope.launchCollect(vm, events)
        awaitIdle()
        vm.requestDelete()
        assertTrue(vm.state.value.confirmDelete)
        vm.confirmDelete()
        awaitIdle()
        assertEquals(listOf(WordEditEvent.Deleted), events)
        assertNull(store.words.value[kawa.id])
        assertTrue(store.cardRepository.getCardsForWord(kawa.id).isEmpty())
    }

    @Test
    fun aiExamplePreviewIsSavedRightAwayForAnExistingWord() = runTest {
        store.settingsRepository.setApiKey("sk-test")
        val vm = vm(wordId = kawa.id)
        awaitIdle()
        assertTrue(vm.state.value.hasApiKey)
        vm.requestExample()
        awaitIdle()
        val preview = vm.state.value.example as ExampleState.Preview
        assertEquals("Piję kawę.", preview.sentence.pl)
        assertEquals("kawa", ai.exampleRequests.single().pl)

        vm.acceptExample()
        awaitIdle()
        assertEquals(ExampleState.Idle, vm.state.value.example)
        assertEquals("Piję kawę.", vm.state.value.form.examplePl)
        assertEquals("Je bois du café.", store.words.value.getValue(kawa.id).exampleFr)
    }

    @Test
    fun aiExampleFailureIsShownAndChangesNothing() = runTest {
        ai.example = AiResult.Failure(AiError.Unauthorized)
        val vm = vm()
        awaitIdle()
        vm.onPlChange("herbata")
        vm.onFrChange("le thé")
        vm.requestExample()
        awaitIdle()
        assertEquals(ExampleState.Failed(AiError.Unauthorized), vm.state.value.example)
        vm.dismissExample()
        assertEquals("", vm.state.value.form.examplePl)
    }

    @Test
    fun formSurvivesProcessDeath() = runTest {
        val handle = SavedStateHandle()
        val first = vm(handle = handle)
        awaitIdle()
        first.onPlChange("chleb")
        first.onFrChange("le pain")
        first.onKindChange(WordKind.NOUN)
        first.onGenderChange(Gender.M)
        first.onToggleDeck(food.id)

        val restoredHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) })
        val restored = vm(handle = restoredHandle)
        awaitIdle()
        val form = restored.state.first { !it.loading }.form
        assertEquals("chleb", form.pl)
        assertEquals("le pain", form.fr)
        assertEquals(Gender.M, form.gender)
        assertEquals(setOf(food.id), form.deckIds)
    }
}

private fun CoroutineScope.launchCollect(vm: WordEditViewModel, into: MutableList<WordEditEvent>) {
    launch(Dispatchers.Main) { vm.eventFlow.collect { into += it } }
}
