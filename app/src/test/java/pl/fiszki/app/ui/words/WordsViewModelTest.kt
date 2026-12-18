package pl.fiszki.app.ui.words

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.flow.first
import pl.fiszki.app.ui.testing.keepCollecting
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.navigation.NO_ID
import pl.fiszki.app.ui.navigation.WordsRoute
import pl.fiszki.app.ui.testing.FakeStore
import pl.fiszki.app.ui.testing.MainDispatcherRule
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class WordsViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val store = FakeStore()
    private val food = store.addDeck("Nourriture")
    private val animals = store.addDeck("Animaux")

    init {
        store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN, gender = Gender.F), setOf(food.id))
        store.addWord(Word(pl = "żółw", fr = "la tortue", kind = WordKind.NOUN, gender = Gender.M), setOf(animals.id))
        store.addWord(Word(pl = "jeść", plPerfective = "zjeść", fr = "manger", kind = WordKind.VERB), setOf(food.id, animals.id))
        store.addWord(Word(pl = "cześć", fr = "salut", kind = WordKind.PHRASE))
    }

    private fun vm(initialDeckId: Long = NO_ID, handle: SavedStateHandle = SavedStateHandle()) =
        main.adopt(WordsViewModel(store.wordRepository, store.deckRepository, handle, initialDeckId, EmptyCoroutineContext))

    @Test
    fun listsEveryWordWithDeckNames() = runTest {
        val vm = vm()
        keepCollecting(vm.state)
        val state = vm.state.first { !it.loading }
        assertEquals(listOf("cześć", "jeść", "kawa", "żółw"), state.items.map { it.word.pl })
        assertEquals(listOf("Animaux", "Nourriture"), state.items.first { it.word.pl == "jeść" }.deckNames)
        assertEquals(1, state.unassignedCount)
        assertEquals(4, state.totalInFilter)
    }

    @Test
    fun searchIgnoresDiacriticsAndCoversBothLanguagesAndAspects() = runTest {
        val vm = vm()
        keepCollecting(vm.state)
        vm.onQueryChange("zolw")
        assertEquals(listOf("żółw"), vm.state.value.items.map { it.word.pl })
        vm.onQueryChange("TORTUE")
        assertEquals(listOf("żółw"), vm.state.value.items.map { it.word.pl })
        vm.onQueryChange("zjesc")
        assertEquals(listOf("jeść"), vm.state.value.items.map { it.word.pl })
        assertEquals(4, vm.state.value.totalInFilter)
    }

    @Test
    fun filtersByDeckAndUnassigned() = runTest {
        val vm = vm(initialDeckId = food.id)
        keepCollecting(vm.state)
        assertEquals(WordsFilter.Deck(food.id), vm.state.value.filter)
        assertEquals(listOf("jeść", "kawa"), vm.state.value.items.map { it.word.pl })
        assertEquals(food.id, vm.state.value.filter.deckIdForNewWord)

        vm.onFilterChange(WordsFilter.Unassigned)
        assertEquals(listOf("cześć"), vm.state.value.items.map { it.word.pl })
        assertEquals(null, vm.state.value.filter.deckIdForNewWord)
    }

    @Test
    fun unassignedRouteIdOpensSansPaquet() = runTest {
        val vm = vm(initialDeckId = WordsRoute.UNASSIGNED_DECK_ID)
        keepCollecting(vm.state)
        assertEquals(WordsFilter.Unassigned, vm.state.value.filter)
        assertEquals(listOf("cześć"), vm.state.value.items.map { it.word.pl })
    }

    @Test
    fun deletedDeckFilterFallsBackToAllWords() = runTest {
        val vm = vm(initialDeckId = animals.id)
        keepCollecting(vm.state)
        assertEquals(2, vm.state.value.items.size)
        store.deckRepository.delete(animals.id)
        assertEquals(WordsFilter.All, vm.state.value.filter)
        assertEquals(4, vm.state.value.items.size)
    }

    @Test
    fun queryAndFilterSurviveProcessDeath() = runTest {
        val handle = SavedStateHandle()
        val first = vm(handle = handle)
        first.onQueryChange("kaw")
        first.onFilterChange(WordsFilter.Deck(food.id))

        val restored = vm(initialDeckId = NO_ID, handle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        keepCollecting(restored.state)
        assertEquals("kaw", restored.state.value.query)
        assertEquals(WordsFilter.Deck(food.id), restored.state.value.filter)
        assertEquals(listOf("kawa"), restored.state.value.items.map { it.word.pl })
        assertFalse(restored.state.value.loading)
    }
}
