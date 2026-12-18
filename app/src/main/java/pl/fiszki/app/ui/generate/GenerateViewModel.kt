package pl.fiszki.app.ui.generate

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pl.fiszki.app.ai.AiPrompts
import pl.fiszki.app.ui.navigation.NO_ID
import pl.fiszki.app.ui.home.DeckSelectionToggle
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Gender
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
import pl.fiszki.core.words.GenerationExclusions
import pl.fiszki.core.words.ProposalImporter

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
    /** The count asked for when the shown results were generated. */
    val requestedCount: Int = GenerateViewModel.DEFAULT_COUNT,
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
    /** How many more proposals would reach the requested count, after some were hidden as already present. */
    val topUpCount: Int
        get() = if (alreadyPresent > 0 && phase == GeneratePhase.Results) {
            (requestedCount - items.count { it.selectable }).coerceAtLeast(0)
        } else {
            0
        }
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
    private val settings: SettingsRepository,
    private val ai: AiAssistant,
    private val importer: ProposalImporter,
    private val clock: Clock,
    private val handle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val restored: SavedGenerate? = handle.get<String>(KEY_STATE)
        ?.let { runCatching { json.decodeFromString(SavedGenerate.serializer(), it) }.getOrNull() }

    private val _state = MutableStateFlow(restored?.toUiState() ?: GenerateUiState())
    val state: StateFlow<GenerateUiState> = _state.asStateFlow()

    private val events = Channel<GenerateEvent>(Channel.BUFFERED)
    val eventFlow: Flow<GenerateEvent> = events.receiveAsFlow()

    private var generateJob: Job? = null
    private var nextItemId = (restored?.items?.maxOfOrNull { it.id } ?: -1) + 1

    init {
        if (restored != null && restored.items.isNotEmpty()) viewModelScope.launch { recheckAll() }
        viewModelScope.launch {
            _state.map { SavedGenerate.of(it) }.distinctUntilChanged().collect {
                handle[KEY_STATE] = json.encodeToString(SavedGenerate.serializer(), it)
            }
        }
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

    /**
     * Without a deck to start from, a new deck named after the topic: preselecting an unrelated
     * existing deck would file "la banque" under whatever deck sorts first.
     */
    private fun defaultChoice(@Suppress("UNUSED_PARAMETER") decks: List<Deck>): DeckChoice = DeckChoice.New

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
        request(s, count = s.count, shown = emptyList())
    }

    /** Asks for as many proposals as were hidden as already present, and adds the new ones to the list. */
    fun topUp() {
        val s = _state.value
        val missing = s.topUpCount
        if (missing <= 0) return
        request(s, count = missing, shown = s.items.map { it.proposal })
    }

    private fun request(s: GenerateUiState, count: Int, shown: List<AiCardProposal>) {
        val append = shown.isNotEmpty()
        _state.update { it.copy(phase = GeneratePhase.Loading, error = null) }
        generateJob = viewModelScope.launch {
            val avoid = avoidList(s) + shown.flatMap { listOfNotNull(it.pl, it.plPerfective) }
            val result = try {
                ai.generateCards(GenerateCardsRequest(topic = s.topic.trim(), count = count, avoidPl = avoid.distinct()))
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
                        importer.screen(result.value, shown)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _state.update {
                            it.copy(phase = if (append) GeneratePhase.Results else GeneratePhase.Form, error = AiError.BadResponse(e.message))
                        }
                        return@launch
                    }
                    val items = screened.items.map { ProposalItem(id = nextItemId++, proposal = it.proposal, near = it.nearDuplicates) }
                    _state.update {
                        if (append) {
                            it.copy(
                                phase = GeneratePhase.Results,
                                items = it.items + items,
                                alreadyPresent = it.alreadyPresent + screened.alreadyPresent,
                                error = null,
                            )
                        } else {
                            it.copy(
                                phase = GeneratePhase.Results,
                                items = items,
                                alreadyPresent = screened.alreadyPresent,
                                requestedCount = s.count,
                                error = null,
                            )
                        }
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

    /**
     * Applies the edit, then re-checks the whole list: an edit can make this proposal, or one after
     * it, a duplicate of the collection or of another proposal.
     */
    fun saveEdit(itemId: Int, proposal: AiCardProposal) {
        val cleaned = proposal.cleaned()
        if (cleaned.pl.isBlank() || cleaned.fr.isBlank()) return
        _state.update { it.copy(editing = null) }
        updateItem(itemId) { it.copy(proposal = cleaned) }
        viewModelScope.launch { recheckAll() }
    }

    fun save() {
        val s = _state.value
        val selected = s.items.filter { it.checked && it.selectable }
        if (selected.isEmpty() || s.phase == GeneratePhase.Saving) return
        val choice = s.deckChoice ?: return
        _state.update { it.copy(phase = GeneratePhase.Saving, saveFailed = false) }
        viewModelScope.launch {
            try {
                val (deck, created) = resolveDeck(choice, s.newDeckName)
                val ids = importer.save(selected.map { it.proposal }, setOf(deck.id), WordSource.AI)
                if (created) addToHomeSelection(deck.id)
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

    /** The deck to save into, and whether it was created just now. */
    private suspend fun resolveDeck(choice: DeckChoice, newName: String): Pair<Deck, Boolean> = when (choice) {
        is DeckChoice.Existing -> (decks.getDeck(choice.deckId) ?: error("Deck ${choice.deckId} is gone")) to false
        DeckChoice.New -> {
            val name = newName.trim().replace(Regex("\\s+"), " ")
            decks.findByName(name)?.let { it to false }
                ?: (Deck(name = name, createdAt = clock.nowMillis()).let { it.copy(id = decks.insert(it)) } to true)
        }
    }

    /** A deck made for these words joins the Accueil selection, so "Réviser" includes them. */
    private suspend fun addToHomeSelection(deckId: Long) {
        try {
            // Read as Accueil shows it: a selection of decks deleted since means "Tous", which already has the deck.
            val existing = decks.getDecks().mapTo(HashSet()) { it.id }
            val current = DeckSelectionToggle.sanitize(settings.deckSelection.first(), existing - deckId)
            if (current is DeckSelection.Some) settings.setDeckSelection(current.copy(deckIds = current.deckIds + deckId))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun avoidList(s: GenerateUiState): List<String> {
        return try {
            GenerationExclusions.polishForms(
                words = words.observeWords(DeckSelection.All).first(),
                topic = s.topic,
                targetDeckId = (s.deckChoice as? DeckChoice.Existing)?.deckId,
                deckNames = s.decks.associate { it.id to it.name },
                limit = MAX_AVOID,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Each proposal against the collection and the proposals before it. After process death, words
     * saved since the list was shown now count as already present.
     */
    private suspend fun recheckAll() {
        val shown = _state.value.items
        val results = try {
            importer.recheck(shown.map { it.proposal })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        _state.update { s ->
            if (s.items.map { it.proposal } != shown.map { it.proposal }) return@update s
            s.copy(
                items = s.items.zip(results) { item, check ->
                    val exact = check.exact.firstOrNull()?.existing
                    item.copy(near = if (exact == null) check.near else emptyList(), exactOf = exact, checked = exact == null && item.checked)
                },
            )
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
        private const val MAX_AVOID = AiPrompts.MAX_AVOID
        private const val KEY_STATE = "generate_state"
        private val json = Json { ignoreUnknownKeys = true }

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


/**
 * What survives process death: the form and the proposals with their ticks and edits. Duplicate
 * flags are recomputed on restore, and an interrupted request or save restarts from the form or list.
 */
@Serializable
private data class SavedGenerate(
    val topic: String,
    val deckId: Long? = null,
    val newDeck: Boolean = false,
    val newDeckName: String = "",
    val count: Int = GenerateViewModel.DEFAULT_COUNT,
    val requestedCount: Int = GenerateViewModel.DEFAULT_COUNT,
    val results: Boolean = false,
    val alreadyPresent: Int = 0,
    val items: List<SavedProposal> = emptyList(),
) {
    fun toUiState() = GenerateUiState(
        topic = topic,
        deckChoice = when {
            newDeck -> DeckChoice.New
            deckId != null -> DeckChoice.Existing(deckId)
            else -> null
        },
        newDeckName = newDeckName,
        count = count,
        requestedCount = requestedCount,
        phase = if (results) GeneratePhase.Results else GeneratePhase.Form,
        items = items.map { ProposalItem(id = it.id, proposal = it.toProposal(), checked = it.checked) },
        alreadyPresent = alreadyPresent,
    )

    companion object {
        fun of(s: GenerateUiState) = SavedGenerate(
            topic = s.topic,
            deckId = (s.deckChoice as? DeckChoice.Existing)?.deckId,
            newDeck = s.deckChoice == DeckChoice.New,
            newDeckName = s.newDeckName,
            count = s.count,
            requestedCount = s.requestedCount,
            results = s.hasResults,
            alreadyPresent = s.alreadyPresent,
            items = s.items.map { SavedProposal.of(it) },
        )
    }
}

@Serializable
private data class SavedProposal(
    val id: Int,
    val pl: String,
    val fr: String,
    val kind: WordKind,
    val gender: Gender? = null,
    val plPerfective: String? = null,
    val examplePl: String? = null,
    val exampleFr: String? = null,
    val note: String? = null,
    val checked: Boolean = true,
) {
    fun toProposal() = AiCardProposal(pl, fr, kind, gender, plPerfective, examplePl, exampleFr, note)

    companion object {
        fun of(item: ProposalItem) = with(item.proposal) {
            SavedProposal(item.id, pl, fr, kind, gender, plPerfective, examplePl, exampleFr, note, item.checked)
        }
    }
}
