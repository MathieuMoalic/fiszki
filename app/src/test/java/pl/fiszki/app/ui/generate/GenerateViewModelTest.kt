package pl.fiszki.app.ui.generate

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.words.ProposalImporter
import pl.fiszki.core.words.WordService

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class GenerateViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val store = FakeStore()
    private val ai = FakeAiAssistant()
    private val food = store.addDeck("Nourriture")
    private val travel = store.addDeck("Voyage")

    init {
        store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN, gender = Gender.F), setOf(food.id))
        store.addWord(Word(pl = "chleb", fr = "le pain", kind = WordKind.NOUN, gender = Gender.M), setOf(food.id))
        ai.cards = AiResult.Success(
            listOf(
                AiCardProposal(pl = "herbata", fr = "le thé", kind = WordKind.NOUN, gender = Gender.F),
                AiCardProposal(pl = "Kawa", fr = "café", kind = WordKind.NOUN, gender = Gender.F),
                AiCardProposal(pl = "pieczywo", fr = "le pain", kind = WordKind.NOUN, gender = Gender.N),
                AiCardProposal(pl = "gotować", fr = "cuisiner", kind = WordKind.VERB, plPerfective = "ugotować"),
            ),
        )
    }

    private fun vm(deckId: Long = food.id, handle: SavedStateHandle = SavedStateHandle()) = main.adopt(GenerateViewModel(
        initialDeckId = deckId,
        words = store.wordRepository,
        decks = store.deckRepository,
        settings = store.settingsRepository,
        ai = ai,
        importer = ProposalImporter(store.wordRepository, store.cardRepository, store.transactionRunner, store.clock, EmptyCoroutineContext),
        clock = store.clock,
        handle = handle,
    ))

    @Test
    fun preselectsTheRouteDeckOrANewDeckNamedAfterTheTopic() = runTest {
        assertEquals(DeckChoice.Existing(travel.id), vm(travel.id).state.value.deckChoice)
        val free = vm(NO_ID)
        assertEquals(DeckChoice.New, free.state.value.deckChoice)
        free.onTopicChange("la banque et les finances")
        assertEquals("La banque et les finances", free.state.value.newDeckName)
    }

    @Test
    fun topicIsRequired() = runTest {
        val vm = vm()
        vm.generate()
        assertEquals(GenerateFormError.TOPIC, vm.state.value.formError)
        assertTrue(ai.generateRequests.isEmpty())
    }

    @Test
    fun hidesExactDuplicatesAndFlagsNearOnes() = runTest {
        val vm = vm()
        vm.onTopicChange("la cuisine")
        vm.onCountChange(12)
        vm.generate()
        advanceUntilIdle()

        val request = ai.generateRequests.single()
        assertEquals("la cuisine", request.topic)
        assertEquals(12, request.count)
        assertEquals(setOf("kawa", "chleb"), request.avoidPl.toSet())

        val state = vm.state.value
        assertEquals(GeneratePhase.Results, state.phase)
        assertEquals(1, state.alreadyPresent)
        assertEquals(listOf("herbata", "pieczywo", "gotować"), state.items.map { it.proposal.pl })
        val pieczywo = state.items.single { it.proposal.pl == "pieczywo" }
        assertEquals("chleb", pieczywo.near.single().existing.pl)
        assertFalse(pieczywo.checked)
        assertEquals(2, state.selectedCount)
    }

    @Test
    fun savesTheTickedProposalsIntoTheDeck() = runTest {
        val vm = vm()
        val events = mutableListOf<GenerateEvent>()
        backgroundScope.launch(Dispatchers.Main) { vm.eventFlow.collect { events += it } }
        vm.onTopicChange("cuisine")
        vm.generate()
        advanceUntilIdle()
        val herbata = vm.state.value.items.first { it.proposal.pl == "herbata" }
        vm.toggle(herbata.id)
        vm.save()
        advanceUntilIdle()

        assertEquals(listOf(GenerateEvent.Saved(added = 1, skipped = 0, deckName = "Nourriture")), events)
        val saved = store.words.value.values.single { it.pl == "gotować" }
        assertEquals(WordSource.AI, saved.source)
        assertEquals("ugotować", saved.plPerfective)
        assertEquals(setOf(food.id), store.deckIdsOf(saved.id))
        assertFalse(store.words.value.values.any { it.pl == "herbata" })
    }

    @Test
    fun newDeckIsCreatedOnlyWhenSaving() = runTest {
        val vm = vm()
        val events = mutableListOf<GenerateEvent>()
        backgroundScope.launch(Dispatchers.Main) { vm.eventFlow.collect { events += it } }
        vm.onTopicChange("à la gare")
        vm.onDeckChoice(DeckChoice.New)
        assertEquals("À la gare", vm.state.value.newDeckName)
        vm.generate()
        advanceUntilIdle()
        assertEquals("a new deck still excludes the whole collection", setOf("kawa", "chleb"), ai.generateRequests.single().avoidPl.toSet())
        assertEquals(2, store.decks.value.size)

        vm.save()
        advanceUntilIdle()
        val deck = store.decks.value.values.single { it.name == "À la gare" }
        assertEquals(2, store.words.value.values.count { deck.id in store.deckIdsOf(it.id) })
        assertEquals("À la gare", (events.single() as GenerateEvent.Saved).deckName)
    }

    @Test
    fun aDeckMadeForTheProposalsJoinsTheHomeSelection() = runTest {
        store.settingsRepository.setDeckSelection(pl.fiszki.core.model.DeckSelection.Some(setOf(food.id)))
        val vm = vm(NO_ID)
        vm.onTopicChange("la banque")
        vm.generate()
        advanceUntilIdle()
        vm.save()
        advanceUntilIdle()
        val deck = store.decks.value.values.single { it.name == "La banque" }
        assertEquals(
            pl.fiszki.core.model.DeckSelection.Some(setOf(food.id, deck.id)),
            store.settingsRepository.deckSelection.first(),
        )
    }

    @Test
    fun aSelectionOfDeletedDecksStaysTousWhenADeckIsGenerated() = runTest {
        store.settingsRepository.setDeckSelection(pl.fiszki.core.model.DeckSelection.Some(setOf(9_999L)))
        val vm = vm(NO_ID)
        vm.onTopicChange("la banque")
        vm.generate()
        advanceUntilIdle()
        vm.save()
        advanceUntilIdle()
        assertEquals(pl.fiszki.core.model.DeckSelection.Some(setOf(9_999L)), store.settingsRepository.deckSelection.first())
    }

    @Test
    fun anEditIsCheckedAgainstTheOtherProposalsToo() = runTest {
        val vm = vm()
        vm.onTopicChange("cuisine")
        vm.generate()
        advanceUntilIdle()
        val herbata = vm.state.value.items.first { it.proposal.pl == "herbata" }
        val gotowac = vm.state.value.items.first { it.proposal.pl == "gotować" }
        vm.saveEdit(gotowac.id, gotowac.proposal.copy(pl = "herbata", kind = WordKind.NOUN, plPerfective = null, fr = "une tisane"))
        advanceUntilIdle()
        val edited = vm.state.value.items.first { it.id == gotowac.id }
        assertEquals("herbata", edited.exactOf?.pl)
        assertFalse(edited.selectable)

        vm.saveEdit(gotowac.id, gotowac.proposal.copy(pl = "herbatka", kind = WordKind.NOUN, plPerfective = null, fr = "le thé"))
        advanceUntilIdle()
        val near = vm.state.value.items.first { it.id == gotowac.id }
        assertNull(near.exactOf)
        assertEquals("same French meaning as an earlier proposal", "herbata", near.near.single().existing.pl)
        assertTrue(vm.state.value.items.first { it.id == herbata.id }.near.isEmpty())
    }

    @Test
    fun newDeckNeedsAName() = runTest {
        val vm = vm()
        vm.onTopicChange("x")
        vm.onDeckChoice(DeckChoice.New)
        vm.onNewDeckNameChange(" ")
        vm.generate()
        assertEquals(GenerateFormError.DECK_NAME, vm.state.value.formError)
    }

    @Test
    fun editingAProposalIntoAnExistingWordMakesItUnselectable() = runTest {
        val vm = vm()
        vm.onTopicChange("cuisine")
        vm.generate()
        advanceUntilIdle()
        val herbata = vm.state.value.items.first { it.proposal.pl == "herbata" }
        vm.startEdit(herbata.id)
        assertEquals(herbata, vm.state.value.editing)
        vm.saveEdit(herbata.id, herbata.proposal.copy(pl = " kawa "))
        advanceUntilIdle()
        val edited = vm.state.value.items.first { it.id == herbata.id }
        assertNull(vm.state.value.editing)
        assertEquals("kawa", edited.proposal.pl)
        assertEquals("kawa", edited.exactOf?.pl)
        assertFalse(edited.selectable)
        vm.setAllChecked(true)
        assertEquals(2, vm.state.value.selectedCount)
    }

    @Test
    fun aiErrorsAreShownAndKeepTheForm() = runTest {
        ai.cards = AiResult.Failure(AiError.RateLimited(30))
        val vm = vm()
        vm.onTopicChange("cuisine")
        vm.generate()
        advanceUntilIdle()
        assertEquals(AiError.RateLimited(30), vm.state.value.error)
        assertEquals(GeneratePhase.Form, vm.state.value.phase)
        assertEquals("cuisine", vm.state.value.topic)
        vm.dismissError()
        assertNull(vm.state.value.error)
    }

    @Test
    fun allProposalsAlreadyPresent() = runTest {
        ai.cards = AiResult.Success(listOf(AiCardProposal(pl = "kawa", fr = "le café", kind = WordKind.NOUN)))
        val vm = vm()
        vm.onTopicChange("café")
        vm.generate()
        advanceUntilIdle()
        assertTrue(vm.state.value.items.isEmpty())
        assertEquals(1, vm.state.value.alreadyPresent)
        assertTrue(vm.state.value.hasResults)
    }

    @Test
    fun proposalsTicksAndEditsSurviveProcessDeath() = runTest {
        val handle = SavedStateHandle()
        val first = vm(handle = handle)
        first.onTopicChange("cuisine")
        first.generate()
        advanceUntilIdle()
        val herbata = first.state.value.items.first { it.proposal.pl == "herbata" }
        val gotowac = first.state.value.items.first { it.proposal.pl == "gotować" }
        first.toggle(herbata.id)
        first.saveEdit(gotowac.id, gotowac.proposal.copy(fr = "faire la cuisine"))
        advanceUntilIdle()
        store.addWord(Word(pl = "pieczywo", fr = "le pain", kind = WordKind.NOUN), setOf(food.id))

        val restored = vm(handle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        advanceUntilIdle()
        val state = restored.state.value
        assertEquals(GeneratePhase.Results, state.phase)
        assertEquals("cuisine", state.topic)
        assertEquals(1, state.alreadyPresent)
        assertEquals(listOf("herbata", "pieczywo", "gotować"), state.items.map { it.proposal.pl })
        assertFalse(state.items.first { it.proposal.pl == "herbata" }.checked)
        assertEquals("faire la cuisine", state.items.first { it.proposal.pl == "gotować" }.proposal.fr)
        assertEquals("saved since: now already present", "pieczywo", state.items.first { it.proposal.pl == "pieczywo" }.exactOf?.pl)
        assertEquals(1, ai.generateRequests.size)
    }

    @Test
    fun topUpAsksForTheHiddenCountAndAppends() = runTest {
        val vm = vm()
        vm.onTopicChange("cuisine")
        vm.onCountChange(5)
        vm.generate()
        advanceUntilIdle()
        assertEquals(2, vm.state.value.topUpCount)

        ai.cards = AiResult.Success(
            listOf(
                AiCardProposal(pl = "Herbata", fr = "thé", kind = WordKind.NOUN),
                AiCardProposal(pl = "talerz", fr = "l’assiette", kind = WordKind.NOUN, gender = Gender.M),
            ),
        )
        vm.topUp()
        advanceUntilIdle()
        val request = ai.generateRequests.last()
        assertEquals(2, request.count)
        assertTrue("already shown proposals are excluded", "herbata" in request.avoidPl)
        val state = vm.state.value
        assertEquals(listOf("herbata", "pieczywo", "gotować", "talerz"), state.items.map { it.proposal.pl })
        assertEquals(2, state.alreadyPresent)
        assertEquals(1, state.topUpCount)
    }
}
