package pl.fiszki.app.ui.decks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.fiszki.app.ui.home.DeckSelectionToggle
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.SettingsRepository

enum class DeckNameError { BLANK, TOO_LONG, EXISTS }

sealed interface DeckDialog {
    data class Create(val name: String = "", val error: DeckNameError? = null) : DeckDialog
    data class Rename(val deck: Deck, val name: String, val error: DeckNameError? = null) : DeckDialog
    data class Delete(val deck: DeckWithCount) : DeckDialog
}

data class DecksUiState(
    val loading: Boolean = true,
    val decks: List<DeckWithCount> = emptyList(),
    val unassignedCount: Int = 0,
    val dialog: DeckDialog? = null,
    val busy: Boolean = false,
    val failed: Boolean = false,
)

class DecksViewModel(
    private val decks: DeckRepository,
    private val clock: Clock,
    private val settings: SettingsRepository? = null,
) : ViewModel() {
    private val dialog = MutableStateFlow<DeckDialog?>(null)
    private val busy = MutableStateFlow(false)
    private val failed = MutableStateFlow(false)

    val state: StateFlow<DecksUiState> = combine(
        decks.observeDecks(),
        decks.observeUnassignedCount(),
        dialog,
        busy,
        failed,
    ) { list, unassigned, d, b, f ->
        DecksUiState(loading = false, decks = list, unassignedCount = unassigned, dialog = d, busy = b, failed = f)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DecksUiState())

    fun startCreate() {
        dialog.value = DeckDialog.Create()
    }

    fun startRename(deck: Deck) {
        dialog.value = DeckDialog.Rename(deck, deck.name)
    }

    fun startDelete(deck: DeckWithCount) {
        dialog.value = DeckDialog.Delete(deck)
    }

    fun dismissDialog() {
        if (!busy.value) dialog.value = null
    }

    fun onNameChange(name: String) {
        dialog.update { d ->
            when (d) {
                is DeckDialog.Create -> d.copy(name = name, error = null)
                is DeckDialog.Rename -> d.copy(name = name, error = null)
                else -> d
            }
        }
    }

    fun confirmDialog() {
        val d = dialog.value ?: return
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            failed.value = false
            try {
                when (d) {
                    is DeckDialog.Create -> {
                        val name = d.name.normalizedName()
                        val error = validate(name, currentId = null)
                        if (error != null) {
                            dialog.value = d.copy(error = error)
                        } else {
                            decks.insert(Deck(name = name, createdAt = clock.nowMillis()))
                            dialog.value = null
                        }
                    }
                    is DeckDialog.Rename -> {
                        val name = d.name.normalizedName()
                        val error = if (name == d.deck.name) null else validate(name, currentId = d.deck.id)
                        if (error != null) {
                            dialog.value = d.copy(error = error)
                        } else {
                            if (name != d.deck.name) decks.rename(d.deck.id, name)
                            dialog.value = null
                        }
                    }
                    is DeckDialog.Delete -> {
                        decks.delete(d.deck.deck.id)
                        forgetInHomeSelection(d.deck.deck.id)
                        dialog.value = null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed.value = true
                dialog.value = null
            } finally {
                busy.value = false
            }
        }
    }

    /** A deleted deck leaves the Accueil selection; when it was the only one, that is "Tous" again. */
    private suspend fun forgetInHomeSelection(deckId: Long) {
        val store = settings ?: return
        val current = store.deckSelection.first()
        val next = DeckSelectionToggle.sanitize(current, decks.getDecks().mapTo(HashSet()) { it.id } - deckId)
        if (next != current) store.setDeckSelection(next)
    }

    fun clearFailure() {
        failed.value = false
    }

    private suspend fun validate(name: String, currentId: Long?): DeckNameError? {
        if (name.isEmpty()) return DeckNameError.BLANK
        if (name.length > MAX_NAME_LENGTH) return DeckNameError.TOO_LONG
        val existing = decks.findByName(name)
        return if (existing != null && existing.id != currentId) DeckNameError.EXISTS else null
    }

    private fun String.normalizedName(): String = trim().replace(Regex("\\s+"), " ")

    companion object {
        const val MAX_NAME_LENGTH = 60
    }
}
