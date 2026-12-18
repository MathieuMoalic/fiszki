package pl.fiszki.app.ui.decks

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.testing.FakeStore
import pl.fiszki.app.ui.testing.MainDispatcherRule
import pl.fiszki.app.ui.testing.keepCollecting
import kotlinx.coroutines.flow.first
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class DecksViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val store = FakeStore()
    private val food = store.addDeck("Nourriture")
    private val travel = store.addDeck("Voyage")
    private val vm by lazy { main.adopt(DecksViewModel(store.deckRepository, store.clock, store.settingsRepository)) }

    @Test
    fun listsDecksWithCountsAndUnassigned() = runTest {
        store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN), setOf(food.id, travel.id))
        store.addWord(Word(pl = "dom", fr = "la maison", kind = WordKind.NOUN))
        keepCollecting(vm.state)
        val state = vm.state.value
        assertEquals(listOf("Nourriture" to 1, "Voyage" to 1), state.decks.map { it.deck.name to it.wordCount })
        assertEquals(1, state.unassignedCount)
    }

    @Test
    fun createsADeckWithATidyName() = runTest {
        keepCollecting(vm.state)
        vm.startCreate()
        vm.onNameChange("  Café   et  bar ")
        vm.confirmDialog()
        assertNull(vm.state.value.dialog)
        val created = store.decks.value.values.single { it.name == "Café et bar" }
        assertEquals(store.clock.now, created.createdAt)
    }

    @Test
    fun rejectsBlankAndExistingNames() = runTest {
        keepCollecting(vm.state)
        vm.startCreate()
        vm.onNameChange("   ")
        vm.confirmDialog()
        assertEquals(DeckNameError.BLANK, (vm.state.value.dialog as DeckDialog.Create).error)
        vm.onNameChange("voyage")
        vm.confirmDialog()
        assertEquals(DeckNameError.EXISTS, (vm.state.value.dialog as DeckDialog.Create).error)
        vm.onNameChange("x".repeat(DecksViewModel.MAX_NAME_LENGTH + 1))
        vm.confirmDialog()
        assertEquals(DeckNameError.TOO_LONG, (vm.state.value.dialog as DeckDialog.Create).error)
        assertEquals(2, store.decks.value.size)
    }

    @Test
    fun renamesIncludingACaseOnlyChange() = runTest {
        keepCollecting(vm.state)
        vm.startRename(food)
        vm.onNameChange("Voyage")
        vm.confirmDialog()
        assertEquals(DeckNameError.EXISTS, (vm.state.value.dialog as DeckDialog.Rename).error)
        vm.onNameChange("NOURRITURE")
        vm.confirmDialog()
        assertNull(vm.state.value.dialog)
        assertEquals("NOURRITURE", store.decks.value.getValue(food.id).name)
    }

    @Test
    fun deletingADeckKeepsItsWords() = runTest {
        val kawa = store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN), setOf(food.id))
        keepCollecting(vm.state)
        vm.startDelete(vm.state.value.decks.first { it.deck.id == food.id })
        vm.confirmDialog()
        assertNull(store.decks.value[food.id])
        assertTrue(kawa.id in store.words.value)
        assertEquals(1, vm.state.value.unassignedCount)
    }

    @Test
    fun deletingADeckRemovesItFromTheHomeSelection() = runTest {
        store.settingsRepository.setDeckSelection(DeckSelection.Some(setOf(food.id, travel.id)))
        keepCollecting(vm.state)
        vm.startDelete(vm.state.value.decks.first { it.deck.id == food.id })
        vm.confirmDialog()
        assertEquals(DeckSelection.Some(setOf(travel.id)), store.settingsRepository.deckSelection.first())

        vm.startDelete(vm.state.value.decks.first { it.deck.id == travel.id })
        vm.confirmDialog()
        assertEquals("the only selected deck gone means Tous", DeckSelection.All, store.settingsRepository.deckSelection.first())
    }
}
