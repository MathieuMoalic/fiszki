package pl.fiszki.app.ui.duplicates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.fiszki.core.duplicates.DuplicatePair
import pl.fiszki.core.duplicates.DuplicateService
import pl.fiszki.core.duplicates.MergePlanner
import pl.fiszki.core.duplicates.MergeSide
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.Word
import pl.fiszki.core.ports.CardRepository

/** One suspected pair, with the word [DuplicateService.merge] would keep (same rule: [MergePlanner.rank]). */
data class DuplicatePairItem(
    val pair: DuplicatePair,
    val keep: Word,
    val drop: Word,
    val keepReviews: Int,
    val dropReviews: Int,
    /** The kept word has more memory; false when the tie-break (the older word) decided. */
    val keepIsAhead: Boolean = false,
) {
    val key: WordPair get() = pair.key
}

data class DuplicatesUiState(
    val loading: Boolean = true,
    val items: List<DuplicatePairItem> = emptyList(),
    /** The pair whose merge confirmation is open. */
    val confirmMerge: DuplicatePairItem? = null,
    val busy: Set<WordPair> = emptySet(),
    val failed: Boolean = false,
    val lastMerge: MergeDone? = null,
)

data class MergeDone(val kept: Word, val removed: Word)

class DuplicatesViewModel(
    private val duplicates: DuplicateService,
    cards: CardRepository,
) : ViewModel() {
    private val ui = MutableStateFlow(DuplicatesUiState())

    val state: StateFlow<DuplicatesUiState> = combine(
        duplicates.observePairs().catch {
            ui.update { s -> s.copy(failed = true) }
            emit(emptyList())
        },
        cards.observeAllCards(),
        ui,
    ) { pairs, allCards, local ->
        val byWord = allCards.groupBy { it.wordId }
        local.copy(loading = false, items = pairs.map { it.toItem(byWord) })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DuplicatesUiState())

    fun requestMerge(item: DuplicatePairItem) = ui.update { it.copy(confirmMerge = item) }

    fun dismissMerge() = ui.update { it.copy(confirmMerge = null) }

    fun confirmMerge() {
        val item = ui.value.confirmMerge ?: return
        ui.update { it.copy(confirmMerge = null, busy = it.busy + item.key) }
        viewModelScope.launch {
            try {
                val result = duplicates.merge(item.pair)
                val keptFirst = result.keptWordId == item.keep.id
                val (kept, removed) = if (keptFirst) item.keep to item.drop else item.drop to item.keep
                ui.update { it.copy(lastMerge = MergeDone(kept, removed)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(failed = true) }
            } finally {
                ui.update { it.copy(busy = it.busy - item.key) }
            }
        }
    }

    fun dismissPair(item: DuplicatePairItem) {
        ui.update { it.copy(busy = it.busy + item.key) }
        viewModelScope.launch {
            try {
                duplicates.dismiss(item.pair)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(failed = true) }
            } finally {
                ui.update { it.copy(busy = it.busy - item.key) }
            }
        }
    }

    fun messageShown() = ui.update { it.copy(failed = false, lastMerge = null) }

    private fun DuplicatePair.toItem(cardsByWord: Map<Long, List<Card>>): DuplicatePairItem {
        val (keep, drop) = MergePlanner.rank(
            MergeSide(first, cardsByWord[first.id].orEmpty(), emptySet()),
            MergeSide(second, cardsByWord[second.id].orEmpty(), emptySet()),
        )
        return DuplicatePairItem(
            pair = this,
            keep = keep.word,
            drop = drop.word,
            keepReviews = keep.cards.sumOf { it.reps },
            dropReviews = drop.cards.sumOf { it.reps },
            keepIsAhead = keep.totalStability > drop.totalStability,
        )
    }
}
