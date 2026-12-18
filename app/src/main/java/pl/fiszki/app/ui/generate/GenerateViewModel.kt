package pl.fiszki.app.ui.generate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.fiszki.app.ui.navigation.NO_ID
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.GenerateCardsRequest
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.words.ProposalImporter
import pl.fiszki.core.words.WordService

/** One proposal in the review list. [exactOf] is set when an edit turned it into a word already stored. */
data class ProposalItem(
    val id: Int,
    val proposal: AiCardProposal,
    val near: List<NearDuplicate> = emptyList(),
    val exactOf: Word? = null,
    val checked: Boolean = near.isEmpty() && exactOf == null,
) {
    val selectable: Boolean get() = exactOf == null
}

sealed interface GeneratePhase {
    data object Form : GeneratePhase
    data object Loading : GeneratePhase
    data object Results : GeneratePhase
    data object Saving : GeneratePhase
}

/** Target deck: an existing one, or a new one created when saving. */
sealed interface DeckChoice {
    data class Existing(val deckId: Long) : DeckChoice
    data object New : DeckChoice
}

enum class GenerateFormError { TOPIC, DECK_NAME }

data class GenerateUiState(
    val topic: String = "",
    val deckChoice: DeckChoice? = null,
    val newDeckName: String = "",
    val count: Int = GenerateViewModel.DEFAULT_COUNT,
    val decks: List<Deck> = emptyList(),
    val hasApiKey: Boolean = false,
    val phase: GeneratePhase = GeneratePhase.Form,
    val error: AiError? = null,
    val formError: GenerateFormError? = null,
    val items: List<ProposalItem> = emptyList(),
    val alreadyPresent: Int = 0,
    /** Item whose edit dialog is open. */
    val editing: ProposalItem? = null,
    val saveFailed: Boolean = false,
) {
    val selectedCount: Int get() = items.count { it.checked && it.selectable }
    val hasResults: Boolean get() = items.isNotEmpty() || alreadyPresent > 0
    val targetDeckName: String?
        get() = when (val c = deckChoice) {
            is DeckChoice.Existing -> decks.firstOrNull { it.id == c.deckId }?.name
            DeckChoice.New -> newDeckName.trim().ifEmpty { null }
            null -> null
        }
}

sealed interface GenerateEvent {
    data class Saved(val added: Int, val skipped: Int, val deckName: String) : GenerateEvent
}

class GenerateViewModel(
    initialDeckId: Long,
    private val words: WordRepository,
    private val decks: DeckRepository,
    settings: SettingsRepository,
    private val ai: AiAssistant,
    private val importer: ProposalImporter,
    private val wordService: WordService,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(GenerateUiState())
    val state: StateFlow<GenerateUiState> = _state.asStateFlow()

    private val events = Channel<GenerateEvent>(Channel.BUFFERED)
    val eventFlow: Flow<GenerateEvent> = events.receiveAsFlow()

    private var generateJob: Job? = null
    private var nextItemId = 0

    init {
        viewModelScope.launch {
            decks.observeDecks().collect { list ->
                val deckList = list.map { it.deck }
                _state.update { s ->
                    val choice = s.deckChoice
                    val resolved = when {
                        choice is DeckChoice.Existing && deckList.none { it.id == choice.deckId } -> defaultChoice(deckList)
                        choice == null -> deckList.firstOrNull { it.id == initialDeckId && initialDeckId != NO_ID }
                            ?.let { DeckChoice.Existing(it.id) } ?: defaultChoice(deckList)
                        else -> choice
                    }
                    s.copy(decks = deckList, deckChoice = resolved)
                }
            }
        }
        viewModelScope.launch {
            settings.aiSettings.collect { ai -> _state.update { it.copy(hasApiKey = ai.hasApiKey) } }
        }
    }

    private fun defaultChoice(decks: List<Deck>): DeckChoice =
        decks.firstOrNull()?.let { DeckChoice.Existing(it.id) } ?: DeckChoice.New

    fun onTopicChange(value: String) = _state.update {
        it.copy(
            topic = value,
            formError = it.formError.takeIf { e -> e != GenerateFormError.TOPIC },
            newDeckName = if (it.deckChoice == DeckChoice.New && it.newDeckName == suggestedDeckName(it.topic)) {
                suggestedDeckName(value)
            } else {
                it.newDeckName
            },
        )
    }

    fun onDeckChoice(choice: DeckChoice) = _state.update {
        it.copy(
            deckChoice = choice,
            formError = null,
            newDeckName = if (choice == DeckChoice.New && it.newDeckName.isBlank()) suggestedDeckName(it.topic) else it.newDeckName,
        )
    }

    fun onNewDeckNameChange(value: String) = _state.update { it.copy(newDeckName = value, formError = null) }

    fun onCountChange(value: Int) = _state.update { it.copy(count = value.coerceIn(MIN_COUNT, MAX_COUNT)) }

    fun generate() {
        val s = _state.value
        val formError = when {
            s.topic.isBlank() -> GenerateFormError.TOPIC
            s.deckChoice == DeckChoice.New && s.newDeckName.isBlank() -> GenerateFormError.DECK_NAME
            else -> null
        }
        if (formError != null) {
            _state.update { it.copy(formError = formError) }
            return
        }
        if (s.phase == GeneratePhase.Loading || s.phase == GeneratePhase.Saving) return
        _state.update { it.copy(phase = GeneratePhase.Loading, error = null) }
        generateJob = viewModelScope.launch {
            val avoid = avoidList(s.deckChoice)
            val result = try {
                ai.generateCards(GenerateCardsRequest(topic = s.topic.trim(), count = s.count, avoidPl = avoid))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiResult.Failure(AiError.Network(e.message))
            }
            when (result) {
                is AiResult.Failure -> _state.update {
                    it.copy(phase = if (it.hasResults) GeneratePhase.Results else GeneratePhase.Form, error = result.error)
                }
                is AiResult.Success -> {
                    val screened = try {
                        importer.screen(result.value)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _state.update { it.copy(phase = GeneratePhase.Form, error = AiError.BadResponse(e.message)) }
                        return@launch
                    }
                    val items = screened.items.map { ProposalItem(id = nextItemId++, proposal = it.proposal, near = it.nearDuplicates) }
                    _state.update {
                        it.copy(phase = GeneratePhase.Results, items = items, alreadyPresent = screened.alreadyPresent, error = null)
                    }
                }
            }
        }
    }

    fun cancelGeneration() {
        generateJob?.cancel()
        _state.update { it.copy(phase = if (it.hasResults) GeneratePhase.Results else GeneratePhase.Form) }
    }

    /** Back to the form, dropping the proposals. */
    fun discardResults() = _state.update {
        it.copy(phase = GeneratePhase.Form, items = emptyList(), alreadyPresent = 0, error = null, editing = null)
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun toggle(itemId: Int) = updateItem(itemId) { if (it.selectable) it.copy(checked = !it.checked) else it }

    fun setAllChecked(checked: Boolean) = _state.update { s ->
        s.copy(items = s.items.map { if (it.selectable) it.copy(checked = checked) else it })
    }

    fun startEdit(itemId: Int) = _state.update { s -> s.copy(editing = s.items.firstOrNull { it.id == itemId }) }

    fun cancelEdit() = _state.update { it.copy(editing = null) }

    /** Applies the edit, then re-checks the edited proposal against the collection. */
    fun saveEdit(itemId: Int, proposal: AiCardProposal) {
        val cleaned = proposal.cleaned()
        if (cleaned.pl.isBlank() || cleaned.fr.isBlank()) return
        _state.update { it.copy(editing = null) }
        updateItem(itemId) { it.copy(proposal = cleaned) }
        viewModelScope.launch {
            val check = try {
                wordService.checkDuplicates(cleaned.toCandidate())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            updateItem(itemId) {
                if (it.proposal != cleaned) {
                    it
                } else {
                    val exact = check.exact.firstOrNull()?.existing
                    it.copy(
                        near = if (exact == null) check.near else emptyList(),
                        exactOf = exact,
                        checked = exact == null && it.checked,
                    )
                }
            }
        }
    }

    fun save() {
        val s = _state.value
        val selected = s.items.filter { it.checked && it.selectable }
        if (selected.isEmpty() || s.phase == GeneratePhase.Saving) return
        val choice = s.deckChoice ?: return
        _state.update { it.copy(phase = GeneratePhase.Saving, saveFailed = false) }
        viewModelScope.launch {
            try {
                val deck = resolveDeck(choice, s.newDeckName)
                val ids = importer.save(selected.map { it.proposal }, setOf(deck.id), WordSource.AI)
                _state.update { it.copy(phase = GeneratePhase.Results) }
                events.send(GenerateEvent.Saved(added = ids.size, skipped = selected.size - ids.size, deckName = deck.name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(phase = GeneratePhase.Results, saveFailed = true) }
            }
        }
    }

    fun saveFailureShown() = _state.update { it.copy(saveFailed = false) }

    private suspend fun resolveDeck(choice: DeckChoice, newName: String): Deck = when (choice) {
        is DeckChoice.Existing -> decks.getDeck(choice.deckId) ?: error("Deck ${choice.deckId} is gone")
        DeckChoice.New -> {
            val name = newName.trim().replace(Regex("\\s+"), " ")
            decks.findByName(name) ?: Deck(name = name, createdAt = clock.nowMillis()).let { it.copy(id = decks.insert(it)) }
        }
    }

    private suspend fun avoidList(choice: DeckChoice?): List<String> {
        if (choice !is DeckChoice.Existing) return emptyList()
        return try {
            words.observeWords(DeckSelection.Some(setOf(choice.deckId))).first()
                .flatMap { it.word.plForms }
                .take(MAX_AVOID)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun updateItem(itemId: Int, transform: (ProposalItem) -> ProposalItem) = _state.update { s ->
        s.copy(items = s.items.map { if (it.id == itemId) transform(it) else it })
    }

    companion object {
        const val DEFAULT_COUNT = 15
        const val MIN_COUNT = 5
        const val MAX_COUNT = 30
        /** Keeps the prompt short; the duplicate check catches whatever the model repeats anyway. */
        private const val MAX_AVOID = 150

        fun suggestedDeckName(topic: String): String = topic.trim().replaceFirstChar { it.titlecase() }.take(60)
    }
}

private fun AiCardProposal.cleaned(): AiCardProposal = copy(
    pl = pl.trim(),
    fr = fr.trim(),
    gender = gender.takeIf { kind == WordKind.NOUN },
    plPerfective = plPerfective?.trim()?.takeIf { kind == WordKind.VERB && it.isNotEmpty() },
    examplePl = examplePl?.trim()?.ifEmpty { null },
    exampleFr = exampleFr?.trim()?.ifEmpty { null },
)

