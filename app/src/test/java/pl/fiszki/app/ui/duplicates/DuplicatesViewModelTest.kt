package pl.fiszki.app.ui.duplicates

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import pl.fiszki.core.duplicates.DuplicateKind
import pl.fiszki.core.duplicates.DuplicateService
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class DuplicatesViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val store = FakeStore()
    private val food = store.addDeck("Nourriture")
    private val cafe = store.addDeck("Café")
    private val service = DuplicateService(
        store.wordRepository, store.cardRepository, store.reviewLogRepository,
        store.dismissalRepository, store.transactionRunner, store.clock,
    )

    private val older = store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN, createdAt = 1), setOf(food.id))
    private val learned = store.addWord(
        Word(pl = "Kawa", fr = "café", kind = WordKind.NOUN, createdAt = 2, note = "napój"),
        setOf(cafe.id),
        plFrStability = 12.0,
    )

    @Test
    fun predictsTheBetterLearnedWordAsKept() = runTest {
        val vm = main.adopt(DuplicatesViewModel(service, store.cardRepository))
        keepCollecting(vm.state)
        val item = vm.state.first { it.items.isNotEmpty() }.items.single()
        assertEquals(DuplicateKind.EXACT, item.pair.kind)
        assertEquals(learned.id, item.keep.id)
        assertEquals(older.id, item.drop.id)
    }

    @Test
    fun mergeKeepsTheLearnedWordWithBothDecks() = runTest {
        val vm = main.adopt(DuplicatesViewModel(service, store.cardRepository))
        keepCollecting(vm.state)
        vm.requestMerge(vm.state.first { it.items.isNotEmpty() }.items.single())
        vm.confirmMerge()
        vm.state.first { it.items.isEmpty() && it.lastMerge != null }
        assertEquals(learned.id, vm.state.value.lastMerge?.kept?.id)
        assertNull(store.words.value[older.id])
        assertEquals(setOf(food.id, cafe.id), store.deckIdsOf(learned.id))
        vm.messageShown()
        assertNull(vm.state.value.lastMerge)
    }

    @Test
    fun dismissedPairsStayHidden() = runTest {
        val vm = main.adopt(DuplicatesViewModel(service, store.cardRepository))
        keepCollecting(vm.state)
        vm.dismissPair(vm.state.first { it.items.isNotEmpty() }.items.single())
        vm.state.first { it.items.isEmpty() }
        assertEquals(setOf(WordPair.of(older.id, learned.id)), store.dismissed.value)

        val reopened = main.adopt(DuplicatesViewModel(service, store.cardRepository))
        keepCollecting(reopened.state)
        assertTrue(reopened.state.first { !it.loading }.items.isEmpty())
    }
}
