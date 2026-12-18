package pl.fiszki.app.ui.wordedit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pl.fiszki.app.ui.navigation.NO_ID
import pl.fiszki.core.duplicates.DuplicateCheckResult
import pl.fiszki.core.duplicates.ExactDuplicate
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordCandidate
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.ExampleSentence
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.words.SaveWordResult
import pl.fiszki.core.words.WordService

/** What the user typed. Gender and perfective are kept when the kind changes, but only saved when they apply. */
@Serializable
data class WordForm(
    val pl: String = "",
    val fr: String = "",
    val kind: WordKind = WordKind.NOUN,
    val gender: Gender? = null,
    val plPerfective: String = "",
    val examplePl: String = "",
    val exampleFr: String = "",
    val note: String = "",
    val deckIds: Set<Long> = emptySet(),
) {
    fun toCandidate(): WordCandidate = WordCandidate(
        pl = pl.trim(),
        fr = fr.trim(),
        kind = kind,
        plPerfective = plPerfective.trim().takeIf { kind == WordKind.VERB && it.isNotEmpty() },
    )

    /** The word to store; [base] is the stored word when editing, so id, source and dates are kept. */
    fun toWord(base: Word?): Word {
        val fields = Word(
            pl = pl.trim(),
            fr = fr.trim(),
            kind = kind,
            gender = gender.takeIf { kind == WordKind.NOUN },
            plPerfective = plPerfective.trim().takeIf { kind == WordKind.VERB && it.isNotEmpty() },
            examplePl = examplePl.trim().ifEmpty { null },
            exampleFr = exampleFr.trim().ifEmpty { null },
            note = note.trim().ifEmpty { null },
        )
        return base?.copy(
            pl = fields.pl,
            fr = fields.fr,
            kind = fields.kind,
            gender = fields.gender,
            plPerfective = fields.plPerfective,
            examplePl = fields.examplePl,
            exampleFr = fields.exampleFr,
            note = fields.note,
        ) ?: fields.copy(source = WordSource.USER)
    }

    /** True when saving this form would store something different from [other]. */
    fun differsFrom(other: WordForm): Boolean = toWord(null) != other.toWord(null) || deckIds != other.deckIds

    companion object {
        fun from(word: Word, deckIds: Set<Long>) = WordForm(
            pl = word.pl,
            fr = word.fr,
            kind = word.kind,
            gender = word.gender,
            plPerfective = word.plPerfective.orEmpty(),
            examplePl = word.examplePl.orEmpty(),
            exampleFr = word.exampleFr.orEmpty(),
            note = word.note.orEmpty(),
            deckIds = deckIds,
        )
    }
}

sealed interface ExampleState {
    data object Idle : ExampleState
    data object Loading : ExampleState
    data class Preview(val sentence: ExampleSentence) : ExampleState
    data class Failed(val error: AiError) : ExampleState
}

data class WordEditUiState(
    val isNew: Boolean,
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val form: WordForm = WordForm(),
    val decks: List<Deck> = emptyList(),
    val duplicates: DuplicateCheckResult = DuplicateCheckResult.CLEAN,
    /** True once the user tried to save, so empty required fields are shown in error. */
    val showErrors: Boolean = false,
    val saving: Boolean = false,
    /** Non-null while the "Doublon possible ?" confirmation is open. */
    val nearConfirmation: List<NearDuplicate>? = null,
    val confirmDelete: Boolean = false,
    val example: ExampleState = ExampleState.Idle,
    val hasApiKey: Boolean = false,
    val failed: Boolean = false,
    val exactDeckIds: Map<Long, Set<Long>> = emptyMap(),
    /** The form as loaded (the stored word, or the blank new-word form), to tell unsaved changes. */
    val initialForm: WordForm? = null,
    /** Non-null while "Abandonner les modifications ?" is open: where to go if the user confirms. */
    val confirmLeave: LeaveTarget? = null,
) {
    val hasUnsavedChanges: Boolean get() = initialForm != null && form.differsFrom(initialForm)

    val plMissing: Boolean get() = form.pl.isBlank()
    val frMissing: Boolean get() = form.fr.isBlank()
    /** Missing fields don't disable saving: pressing it shows which ones are required. */
    val saveEnabled: Boolean get() = !loading && !notFound && !saving && !duplicates.isExact
    val canAskExample: Boolean get() = !plMissing && !frMissing && example != ExampleState.Loading

    /** Decks of the form that [existing] is not in yet, offered by "Ajouter à ce paquet". */
    fun decksToAddTo(existing: ExactDuplicate): List<Deck> {
        val already = exactDeckIds[existing.existing.id].orEmpty()
        return decks.filter { it.id in form.deckIds && it.id !in already }
    }
}

sealed interface LeaveTarget {
    data object Back : LeaveTarget
    data class OpenWord(val wordId: Long) : LeaveTarget
}

sealed interface WordEditEvent {
    data class Leave(val target: LeaveTarget) : WordEditEvent
    data object Saved : WordEditEvent
    data object Deleted : WordEditEvent
    data class AddedToDecks(val word: Word, val deckNames: List<String>) : WordEditEvent
}

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WordEditViewModel(
    private val wordId: Long,
    initialDeckId: Long,
    private val words: WordRepository,
    decks: DeckRepository,
    settings: SettingsRepository,
    private val wordService: WordService,
    private val ai: AiAssistant,
    private val handle: SavedStateHandle,
) : ViewModel() {
    private val isNew = wordId == NO_ID
    private var stored: Word? = null

    private val _state = MutableStateFlow(WordEditUiState(isNew = isNew))
    val state: StateFlow<WordEditUiState> = _state.asStateFlow()

    private val events = Channel<WordEditEvent>(Channel.BUFFERED)
    val eventFlow: Flow<WordEditEvent> = events.receiveAsFlow()

    init {
        viewModelScope.launch {
            decks.observeDecks().collect { list -> _state.update { it.copy(decks = list.map { d -> d.deck }) } }
        }
        viewModelScope.launch {
            settings.aiSettings.collect { ai -> _state.update { it.copy(hasApiKey = ai.hasApiKey) } }
        }
        viewModelScope.launch { load(initialDeckId) }
        viewModelScope.launch {
            _state.map { it.form.toCandidate() to it.loading }
                .distinctUntilChanged()
                .debounce(DUPLICATE_DEBOUNCE_MS)
                .mapLatest { (candidate, loading) ->
                    val result = if (loading) DuplicateCheckResult.CLEAN else check(candidate)
                    result to exactDecks(result)
                }
                .collect { (result, deckIds) -> _state.update { it.copy(duplicates = result, exactDeckIds = deckIds) } }
        }
    }

    private suspend fun load(initialDeckId: Long) {
        val restored = handle.get<String>(KEY_FORM)?.let { runCatching { json.decodeFromString<WordForm>(it) }.getOrNull() }
        if (isNew) {
            val blank = WordForm(deckIds = if (initialDeckId > 0) setOf(initialDeckId) else emptySet())
            _state.update { it.copy(loading = false, form = restored ?: blank, initialForm = blank) }
            return
        }
        val existing = try {
            words.getWordWithDecks(wordId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (existing == null) {
            _state.update { it.copy(loading = false, notFound = true) }
            return
        }
        stored = existing.word
        val loaded = WordForm.from(existing.word, existing.deckIds)
        _state.update { it.copy(loading = false, form = restored ?: loaded, initialForm = loaded) }
    }

    private suspend fun check(candidate: WordCandidate): DuplicateCheckResult {
        if (candidate.pl.isBlank() && candidate.fr.isBlank()) return DuplicateCheckResult.CLEAN
        return try {
            wordService.checkDuplicates(candidate, editingWordId = wordId.takeIf { !isNew })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DuplicateCheckResult.CLEAN
        }
    }

    private suspend fun exactDecks(result: DuplicateCheckResult): Map<Long, Set<Long>> =
        result.exact.associate { dup ->
            val ids = try {
                words.getDeckIds(dup.existing.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptySet()
            }
            dup.existing.id to ids
        }

    fun updateForm(transform: (WordForm) -> WordForm) {
        _state.update { it.copy(form = transform(it.form), failed = false) }
        handle[KEY_FORM] = json.encodeToString(WordForm.serializer(), _state.value.form)
    }

    fun onPlChange(value: String) = updateForm { it.copy(pl = value) }
    fun onFrChange(value: String) = updateForm { it.copy(fr = value) }
    fun onKindChange(kind: WordKind) = updateForm { it.copy(kind = kind) }
    fun onGenderChange(gender: Gender?) = updateForm { it.copy(gender = gender) }
    fun onPerfectiveChange(value: String) = updateForm { it.copy(plPerfective = value) }
    fun onExamplePlChange(value: String) = updateForm { it.copy(examplePl = value) }
    fun onExampleFrChange(value: String) = updateForm { it.copy(exampleFr = value) }
    fun onNoteChange(value: String) = updateForm { it.copy(note = value) }
    fun onToggleDeck(deckId: Long) = updateForm {
        it.copy(deckIds = if (deckId in it.deckIds) it.deckIds - deckId else it.deckIds + deckId)
    }

    fun save(allowNearDuplicates: Boolean = false) {
        val current = _state.value
        if (current.plMissing || current.frMissing) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        if (current.saving || current.loading || current.notFound) return
        _state.update { it.copy(saving = true, nearConfirmation = null, failed = false) }
        viewModelScope.launch {
            val word = current.form.toWord(stored)
            val result = try {
                if (isNew) {
                    wordService.add(word, current.form.deckIds, allowNearDuplicates)
                } else {
                    wordService.update(word, current.form.deckIds, allowNearDuplicates)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, failed = true) }
                return@launch
            }
            when (result) {
                is SaveWordResult.Saved -> {
                    handle.remove<String>(KEY_FORM)
                    _state.update { it.copy(saving = false) }
                    events.send(WordEditEvent.Saved)
                }
                is SaveWordResult.BlockedExact -> {
                    val dup = DuplicateCheckResult(exact = result.duplicates)
                    val deckIds = exactDecks(dup)
                    _state.update { it.copy(saving = false, duplicates = dup, exactDeckIds = deckIds) }
                }
                is SaveWordResult.NeedsConfirmation ->
                    _state.update { it.copy(saving = false, nearConfirmation = result.duplicates) }
            }
        }
    }

    fun confirmNearDuplicate() = save(allowNearDuplicates = true)

    fun dismissNearConfirmation() = _state.update { it.copy(nearConfirmation = null) }

    /** "Ajouter à ce paquet": the existing word joins the form's decks instead of creating a copy. */
    fun addExistingToDecks(existing: ExactDuplicate) {
        val current = _state.value
        val targets = current.decksToAddTo(existing)
        if (targets.isEmpty() || current.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                targets.forEach { wordService.addExistingToDeck(existing.existing.id, it.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, failed = true) }
                return@launch
            }
            handle.remove<String>(KEY_FORM)
            _state.update { it.copy(saving = false) }
            events.send(WordEditEvent.AddedToDecks(existing.existing, targets.map { it.name }))
        }
    }

    /** Leaves right away when nothing would be lost, otherwise asks first. */
    fun requestLeave(target: LeaveTarget) {
        if (_state.value.hasUnsavedChanges) {
            _state.update { it.copy(confirmLeave = target) }
        } else {
            leave(target)
        }
    }

    fun confirmLeave() {
        val target = _state.value.confirmLeave ?: return
        _state.update { it.copy(confirmLeave = null) }
        leave(target)
    }

    fun dismissLeave() = _state.update { it.copy(confirmLeave = null) }

    private fun leave(target: LeaveTarget) {
        handle.remove<String>(KEY_FORM)
        viewModelScope.launch { events.send(WordEditEvent.Leave(target)) }
    }

    fun requestDelete() = _state.update { it.copy(confirmDelete = !isNew && stored != null) }

    fun dismissDelete() = _state.update { it.copy(confirmDelete = false) }

    fun confirmDelete() {
        val id = stored?.id ?: return
        _state.update { it.copy(confirmDelete = false, saving = true) }
        viewModelScope.launch {
            try {
                wordService.delete(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, failed = true) }
                return@launch
            }
            handle.remove<String>(KEY_FORM)
            events.send(WordEditEvent.Deleted)
        }
    }

    fun requestExample() {
        val current = _state.value
        if (!current.canAskExample) return
        _state.update { it.copy(example = ExampleState.Loading) }
        viewModelScope.launch {
            val word = current.form.toWord(stored)
            val result = try {
                ai.exampleSentence(word)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiResult.Failure(AiError.Network(e.message))
            }
            _state.update {
                it.copy(
                    example = when (result) {
                        is AiResult.Success -> ExampleState.Preview(result.value)
                        is AiResult.Failure -> ExampleState.Failed(result.error)
                    },
                )
            }
        }
    }

    /** Puts the example in the form; an existing word also gets it saved right away. */
    fun acceptExample() {
        val preview = _state.value.example as? ExampleState.Preview ?: return
        updateForm { it.copy(examplePl = preview.sentence.pl, exampleFr = preview.sentence.fr) }
        _state.update { it.copy(example = ExampleState.Idle) }
        val id = stored?.id ?: return
        _state.update {
            it.copy(initialForm = it.initialForm?.copy(examplePl = preview.sentence.pl, exampleFr = preview.sentence.fr))
        }
        viewModelScope.launch {
            try {
                wordService.setExample(id, preview.sentence.pl, preview.sentence.fr)
                stored = stored?.copy(examplePl = preview.sentence.pl, exampleFr = preview.sentence.fr)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(failed = true) }
            }
        }
    }

    fun dismissExample() = _state.update { it.copy(example = ExampleState.Idle) }

    private companion object {
        const val KEY_FORM = "word_form"
        const val DUPLICATE_DEBOUNCE_MS = 250L
        val json = Json { ignoreUnknownKeys = true }
    }
}
