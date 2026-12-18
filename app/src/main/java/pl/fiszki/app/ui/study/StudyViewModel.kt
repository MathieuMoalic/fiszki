package pl.fiszki.app.ui.study

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.fiszki.app.AppContainer
import pl.fiszki.app.ui.navigation.StudyRoute
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.model.Word
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.ExplainMistakeRequest
import pl.fiszki.core.ports.Speaker
import pl.fiszki.core.ports.SpeakerAvailability
import pl.fiszki.core.study.HandoverEvent
import pl.fiszki.core.study.NextCard

/**
 * Drives one review session. Ratings are persisted by the [ReviewSession] as soon as they are given;
 * the [SavedStateHandle] only keeps what the screen needs to look the same after a process death:
 * the card shown, whether it was revealed, when it was shown, this session's ratings, and the last
 * rating's undo data and failed card. [memory] keeps those two across sessions in one process, so
 * leaving Révision and coming back still offers "Annuler" and "Expliquer".
 */
class StudyViewModel(
    private val session: ReviewSession,
    private val speaker: Speaker,
    private val ai: AiAssistant,
    private val appendToNote: suspend (wordId: Long, text: String) -> Unit,
    studySettings: Flow<StudySettings>,
    private val clock: Clock,
    private val handle: SavedStateHandle,
    private val memory: StudyMemory = StudyMemory(),
    private val selection: DeckSelection = DeckSelection.All,
) : ViewModel() {

    private val _state = MutableStateFlow(
        StudyUiState(tally = SessionTally(handle.get<ArrayList<Int>>(KEY_RATINGS).orEmpty().map(Rating::fromValue))),
    )
    val state: StateFlow<StudyUiState> = _state.asStateFlow()

    private var autoPlay: Boolean? = null
    private var lastAutoPlayKey: String? = null
    private var wakeJob: Job? = null
    private var explainJob: Job? = null

    init {
        safely { speaker.warmUp() }
        viewModelScope.launch {
            speaker.availability.collect { availability ->
                _state.update { it.copy(audioAvailable = availability == SpeakerAvailability.READY) }
                maybeAutoPlay()
            }
        }
        viewModelScope.launch {
            try {
                studySettings.collect {
                    autoPlay = it.autoPlayAudio
                    maybeAutoPlay()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                autoPlay = StudySettings().autoPlayAudio
                maybeAutoPlay()
            }
        }
        handle.get<Long>(KEY_CARD_ID)?.let { safely { session.showFirst(it) } }
        launchBusy {
            restoreLastRating()
            loadNext()
        }
    }

    fun reveal() {
        val reviewing = _state.value.content as? StudyContent.Reviewing ?: return
        if (reviewing.revealed) return
        handle[KEY_REVEALED] = true
        _state.update { it.copy(content = reviewing.copy(revealed = true)) }
        maybeAutoPlay()
    }

    fun rate(rating: Rating) {
        val current = _state.value
        val reviewing = current.content as? StudyContent.Reviewing ?: return
        if (current.busy || !reviewing.revealed) return
        launchBusy {
            val item = reviewing.item
            val shownAt = handle.get<Long>(KEY_SHOWN_AT) ?: clock.nowMillis()
            val duration = (clock.nowMillis() - shownAt).coerceIn(0L, MAX_ANSWER_MILLIS)
            val outcome = try {
                session.rate(item.card.id, rating, duration)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(message = StudyMessage.RateFailed) }
                return@launchBusy
            }
            val ratings = _state.value.tally.ratings + rating
            handle[KEY_RATINGS] = ArrayList(ratings.map { it.value })
            handle.remove<Long>(KEY_CARD_ID)
            rememberLastRating(if (rating == Rating.AGAIN) item.card.id else null)
            lastAutoPlayKey = null
            _state.update {
                it.copy(
                    tally = SessionTally(ratings),
                    lastFailed = if (rating == Rating.AGAIN) item else null,
                    message = outcome.event?.let { event -> handoverMessage(event, item.word) } ?: it.message,
                )
            }
            loadNext()
        }
    }

    fun undo() {
        val current = _state.value
        if (current.busy || !current.canUndo) return
        launchBusy {
            val restored = try {
                session.undo()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(message = StudyMessage.UndoFailed) }
                return@launchBusy
            }
            if (restored != null) {
                val ratings = _state.value.tally.ratings.dropLast(1)
                handle[KEY_RATINGS] = ArrayList(ratings.map { it.value })
                _state.update { it.copy(tally = SessionTally(ratings), lastFailed = null) }
                rememberLastRating(failedCardId = null)
            }
            handle.remove<Long>(KEY_CARD_ID)
            lastAutoPlayKey = null
            loadNext()
        }
    }

    /** Reloads the current card, e.g. after the user edited its word; keeps it revealed if it was. */
    fun refresh() {
        val current = _state.value
        if (current.busy) return
        // A learning card that fell due meanwhile must not take the place of the card on screen.
        handle.get<Long>(KEY_CARD_ID)?.let { safely { session.showFirst(it) } }
        launchBusy { loadNext() }
    }

    fun speakCurrent() {
        val reviewing = _state.value.content as? StudyContent.Reviewing ?: return
        safely { speaker.speak(spokenText(reviewing.item.word)) }
    }

    fun speak(text: String) {
        if (text.isNotBlank()) safely { speaker.speak(text) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun explainLastMistake() {
        val item = _state.value.lastFailed ?: return
        startExplain(item)
    }

    fun retryExplain() {
        val item = _state.value.explain?.item ?: return
        startExplain(item)
    }

    fun dismissExplain() {
        explainJob?.cancel()
        _state.update { it.copy(explain = null) }
    }

    fun saveExplanationToNote() {
        val explain = _state.value.explain ?: return
        val ready = explain.status as? ExplainStatus.Ready ?: return
        if (ready.save == NoteSaveState.Saving || ready.save == NoteSaveState.Saved) return
        setSaveState(NoteSaveState.Saving)
        viewModelScope.launch {
            val text = ready.explanation.toNoteText()
            val ok = try {
                appendToNote(explain.item.word.id, text)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            setSaveState(if (ok) NoteSaveState.Saved else NoteSaveState.Failed)
            if (ok) {
                _state.update { state ->
                    val reviewing = state.content as? StudyContent.Reviewing
                    if (reviewing == null || reviewing.item.word.id != explain.item.word.id) return@update state
                    val word = reviewing.item.word
                    val note = listOfNotNull(word.note?.takeIf { it.isNotBlank() }, text).joinToString("\n\n")
                    state.copy(content = reviewing.copy(item = reviewing.item.copy(word = word.copy(note = note))))
                }
            }
        }
    }

    override fun onCleared() {
        safely { speaker.stop() }
    }

    private fun startExplain(item: CardWithWord) {
        explainJob?.cancel()
        _state.update { it.copy(explain = ExplainState(item, ExplainStatus.Loading)) }
        explainJob = viewModelScope.launch {
            val result = try {
                ai.explainMistake(ExplainMistakeRequest(word = item.word, direction = item.card.direction))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiResult.Failure(AiError.Network(e.message))
            }
            val status = when (result) {
                is AiResult.Success -> ExplainStatus.Ready(result.value)
                is AiResult.Failure -> ExplainStatus.Error(result.error)
            }
            _state.update { state ->
                if (state.explain?.item?.card?.id != item.card.id) state
                else state.copy(explain = ExplainState(item, status))
            }
        }
    }

    private fun rememberLastRating(failedCardId: Long?) {
        val token = try {
            session.undoToken()
        } catch (_: Exception) {
            null
        }
        handle[KEY_UNDO] = token
        handle[KEY_LAST_FAILED] = failedCardId
        memory.last = token?.let { StudyMemory.LastRating(it, failedCardId, selection) }
    }

    /** After a process death or a new visit: the last rating can still be undone and explained. */
    private suspend fun restoreLastRating() {
        if (session.canUndo) return
        val fromHandle = handle.contains(KEY_UNDO)
        val remembered = memory.last?.takeIf { it.selection == selection }
        val token = if (fromHandle) handle.get<String>(KEY_UNDO) else remembered?.undoToken
        val failedId = if (fromHandle) handle.get<Long>(KEY_LAST_FAILED) else remembered?.failedCardId
        if (token == null) return
        val restored = try {
            session.restoreUndo(token)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!restored) {
            handle.remove<String>(KEY_UNDO)
            handle.remove<Long>(KEY_LAST_FAILED)
            if (memory.last?.undoToken == token) memory.last = null
            return
        }
        handle[KEY_UNDO] = token
        handle[KEY_LAST_FAILED] = failedId
        val failed = failedId?.let {
            try {
                session.cardWithWord(it)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (failed != null) _state.update { it.copy(lastFailed = failed) }
    }

    private fun setSaveState(save: NoteSaveState) {
        _state.update { state ->
            val explain = state.explain ?: return@update state
            val ready = explain.status as? ExplainStatus.Ready ?: return@update state
            state.copy(explain = explain.copy(status = ready.copy(save = save)))
        }
    }

    private suspend fun loadNext() {
        wakeJob?.cancel()
        val next = try {
            session.next()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(content = StudyContent.Failed, canUndo = safeCanUndo()) }
            return
        }
        when (next) {
            is NextCard.Show -> show(next)
            is NextCard.Finished -> {
                handle.remove<Long>(KEY_CARD_ID)
                _state.update {
                    it.copy(content = StudyContent.Finished(next.today, next.nextDue, next.newHeldBack), canUndo = safeCanUndo())
                }
                scheduleWake(next.nextDue)
            }
        }
    }

    private fun show(next: NextCard.Show) {
        val id = next.item.card.id
        val now = clock.nowMillis()
        val sameCard = handle.get<Long>(KEY_CARD_ID) == id
        val revealed = sameCard && handle.get<Boolean>(KEY_REVEALED) == true
        val shownAt = if (sameCard) handle.get<Long>(KEY_SHOWN_AT) ?: now else now
        handle[KEY_CARD_ID] = id
        handle[KEY_REVEALED] = revealed
        handle[KEY_SHOWN_AT] = shownAt

        val queue = next.remaining
        val remaining = queue.size + if (queue.items.none { it.card.id == id }) 1 else 0
        _state.update {
            it.copy(
                content = StudyContent.Reviewing(
                    item = next.item,
                    revealed = revealed,
                    intervals = next.previews.mapValues { (_, review) -> IntervalLabel.of(review.intervalMillis) },
                    counts = QueueCounts(new = queue.newCount, learning = queue.learningCount, review = queue.reviewCount),
                    remaining = remaining,
                ),
                canUndo = safeCanUndo(),
            )
        }
        maybeAutoPlay()
    }

    private fun scheduleWake(nextDue: Long?) {
        if (nextDue == null) return
        val wait = nextDue - clock.nowMillis()
        if (wait <= 0 || wait > MAX_WAKE_WAIT_MILLIS) return
        wakeJob = viewModelScope.launch {
            delay(wait + WAKE_MARGIN_MILLIS)
            if (!_state.value.busy && _state.value.content is StudyContent.Finished) launchBusy { loadNext() }
        }
    }

    private fun maybeAutoPlay() {
        if (autoPlay != true || speaker.availability.value != SpeakerAvailability.READY) return
        val reviewing = _state.value.content as? StudyContent.Reviewing ?: return
        val direction = reviewing.item.card.direction
        val polishVisible = (direction == Direction.PL_FR && !reviewing.revealed) ||
            (direction == Direction.FR_PL && reviewing.revealed)
        if (!polishVisible) return
        val key = "${reviewing.item.card.id}:${reviewing.revealed}"
        if (key == lastAutoPlayKey) return
        lastAutoPlayKey = key
        safely { speaker.speak(spokenText(reviewing.item.word)) }
    }

    private fun launchBusy(block: suspend () -> Unit) {
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                _state.update { it.copy(busy = false, canUndo = safeCanUndo()) }
            }
        }
    }

    private fun safeCanUndo(): Boolean = try {
        session.canUndo
    } catch (_: Exception) {
        false
    }

    private fun handoverMessage(event: HandoverEvent, word: Word): StudyMessage = when (event) {
        HandoverEvent.HANDED_OVER -> StudyMessage.HandedOver(word.plDisplay)
        HandoverEvent.PL_FR_REACTIVATED -> StudyMessage.Reactivated(word.plDisplay)
        HandoverEvent.PL_FR_RETIRED -> StudyMessage.Retired(word.plDisplay)
    }

    // The TTS adapter promises not to throw, but audio is never worth crashing a review for.
    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
        }
    }

    companion object {
        internal const val KEY_CARD_ID = "study.cardId"
        internal const val KEY_REVEALED = "study.revealed"
        internal const val KEY_SHOWN_AT = "study.shownAt"
        internal const val KEY_RATINGS = "study.ratings"
        internal const val KEY_UNDO = "study.undo"
        internal const val KEY_LAST_FAILED = "study.lastFailed"

        /** A card left on screen while the user is away should not log hours of "thinking time". */
        internal const val MAX_ANSWER_MILLIS = 60_000L

        private const val MAX_WAKE_WAIT_MILLIS = 60 * 60_000L
        private const val WAKE_MARGIN_MILLIS = 1_000L

        /** "robić, zrobić": the comma makes the TTS pause between the two aspects. */
        fun spokenText(word: Word): String = word.plForms.joinToString(", ")

        fun create(container: AppContainer, handle: SavedStateHandle): StudyViewModel {
            val selection = handle.toRoute<StudyRoute>().selection
            return StudyViewModel(
                session = StudySessionReviewSession(container.newStudySession(selection)),
                speaker = container.speaker,
                ai = container.aiAssistant,
                appendToNote = container.wordService::appendToNote,
                studySettings = container.settingsRepository.studySettings,
                clock = container.clock,
                handle = handle,
                memory = container.studyMemory,
                selection = selection,
            )
        }
    }
}
