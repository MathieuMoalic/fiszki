package pl.fiszki.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.net.URI
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.fiszki.core.backup.BackupFile
import pl.fiszki.core.backup.BackupFormatException
import pl.fiszki.core.backup.BackupService
import pl.fiszki.core.backup.ImportMode
import pl.fiszki.core.backup.ImportResult
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.Speaker
import pl.fiszki.core.ports.SpeakerAvailability

sealed interface ConnectionTest {
    data object Idle : ConnectionTest
    data object Running : ConnectionTest
    data class Ok(val model: String) : ConnectionTest
    data class Failed(val error: AiError) : ConnectionTest
}

data class PendingImport(
    val uri: String,
    val file: BackupFile,
) {
    val wordCount: Int get() = file.words.size
    val deckCount: Int get() = file.decks.size
    val exportedAt: Long get() = file.exportedAt
}

enum class BackupError { READ, INVALID_FILE, WRITE, IMPORT }

data class SettingsUiState(
    val study: StudySettings = StudySettings(),
    val ai: AiSettings = AiSettings(),
    /** Endpoint fields as typed; saved with [SettingsViewModel.saveEndpoint] or before a connection test. */
    val baseUrlDraft: String = AiSettings.DEFAULT_BASE_URL,
    val modelDraft: String = AiSettings.DEFAULT_MODEL,
    val baseUrlInvalid: Boolean = false,
    /** Kept in memory only: never in the saved state, never logged. */
    val apiKeyDraft: String = "",
    val connection: ConnectionTest = ConnectionTest.Idle,
    val tts: SpeakerAvailability = SpeakerAvailability.INITIALIZING,
    val backupBusy: Boolean = false,
    val pendingImport: PendingImport? = null,
) {
    val endpointDirty: Boolean
        get() = baseUrlDraft.trim().trimEnd('/') != ai.baseUrl || modelDraft.trim() != ai.model
}

sealed interface SettingsEvent {
    data class Exported(val words: Int) : SettingsEvent
    data class Imported(val result: ImportResult, val mode: ImportMode) : SettingsEvent
    data class Failed(val error: BackupError, val detail: String? = null) : SettingsEvent
    data object EndpointSaved : SettingsEvent
    data object KeySaved : SettingsEvent
    data object KeyRemoved : SettingsEvent
    data object SaveFailed : SettingsEvent
}

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val ai: AiAssistant,
    private val speaker: Speaker,
    private val backup: BackupService,
    private val documents: DocumentIo,
    private val clock: Clock,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private val events = Channel<SettingsEvent>(Channel.BUFFERED)
    val eventFlow: Flow<SettingsEvent> = events.receiveAsFlow()

    private var draftsInitialised = false

    init {
        viewModelScope.launch {
            settings.studySettings.collect { s -> _state.update { it.copy(study = s) } }
        }
        viewModelScope.launch {
            settings.aiSettings.collect { a ->
                _state.update {
                    if (draftsInitialised) {
                        it.copy(ai = a)
                    } else {
                        draftsInitialised = true
                        it.copy(ai = a, baseUrlDraft = a.baseUrl, modelDraft = a.model)
                    }
                }
            }
        }
        viewModelScope.launch {
            speaker.availability.collect { a -> _state.update { it.copy(tts = a) } }
        }
        safely { speaker.warmUp() }
    }

    // Study settings

    fun setNewPerDay(value: Int) = updateStudy { it.copy(newPerDay = value.coerceIn(StudySettings.NEW_PER_DAY_RANGE)) }

    fun setReviewCap(value: Int) = updateStudy { it.copy(reviewCap = value.coerceIn(StudySettings.REVIEW_CAP_RANGE)) }

    fun setDesiredRetention(value: Double) = updateStudy {
        val range = StudySettings.DESIRED_RETENTION_RANGE
        val rounded = Math.round(value * 100) / 100.0
        it.copy(desiredRetention = rounded.coerceIn(range.start, range.endInclusive))
    }

    fun setHandoverDays(value: Int) = updateStudy { it.copy(handoverDays = value.coerceIn(StudySettings.HANDOVER_DAYS_RANGE)) }

    fun setAutoPlayAudio(value: Boolean) = updateStudy { it.copy(autoPlayAudio = value) }

    fun resetStudyDefaults() = updateStudy { StudySettings(dayStartHour = it.dayStartHour) }

    private fun updateStudy(transform: (StudySettings) -> StudySettings) {
        viewModelScope.launch { runCatchingIo { settings.updateStudySettings(transform) } }
    }

    // AI settings

    fun onBaseUrlChange(value: String) = _state.update {
        it.copy(baseUrlDraft = value, baseUrlInvalid = false, connection = ConnectionTest.Idle)
    }

    fun onModelChange(value: String) = _state.update { it.copy(modelDraft = value, connection = ConnectionTest.Idle) }

    fun onApiKeyChange(value: String) = _state.update { it.copy(apiKeyDraft = value, connection = ConnectionTest.Idle) }

    fun resetEndpointDefaults() = _state.update {
        it.copy(
            baseUrlDraft = AiSettings.DEFAULT_BASE_URL,
            modelDraft = AiSettings.DEFAULT_MODEL,
            baseUrlInvalid = false,
            connection = ConnectionTest.Idle,
        )
    }

    fun saveEndpoint() {
        viewModelScope.launch {
            runCatchingIo { if (persistEndpoint()) events.send(SettingsEvent.EndpointSaved) }
        }
    }

    /** Returns false when the URL is invalid (the field is then shown in error). */
    private suspend fun persistEndpoint(): Boolean {
        val s = _state.value
        val baseUrl = s.baseUrlDraft.trim().trimEnd('/')
        if (!isValidBaseUrl(baseUrl)) {
            _state.update { it.copy(baseUrlInvalid = true) }
            return false
        }
        val model = s.modelDraft.trim().ifEmpty { AiSettings.DEFAULT_MODEL }
        _state.update { it.copy(baseUrlDraft = baseUrl, modelDraft = model) }
        if (baseUrl != s.ai.baseUrl || model != s.ai.model) {
            settings.updateAiSettings(baseUrl, model)
        }
        return true
    }

    fun saveApiKey() {
        val key = _state.value.apiKeyDraft.trim()
        if (key.isEmpty()) return
        viewModelScope.launch {
            runCatchingIo {
                settings.setApiKey(key)
                _state.update { it.copy(apiKeyDraft = "", connection = ConnectionTest.Idle) }
                events.send(SettingsEvent.KeySaved)
            }
        }
    }

    fun removeApiKey() {
        viewModelScope.launch {
            runCatchingIo {
                settings.setApiKey(null)
                _state.update { it.copy(apiKeyDraft = "", connection = ConnectionTest.Idle) }
                events.send(SettingsEvent.KeyRemoved)
            }
        }
    }

    /** Saves what is typed (endpoint and a pending key) first, so the test checks exactly that. */
    fun testConnection() {
        if (_state.value.connection == ConnectionTest.Running) return
        _state.update { it.copy(connection = ConnectionTest.Running) }
        viewModelScope.launch {
            val result = try {
                if (!persistEndpoint()) {
                    AiResult.Failure(AiError.InvalidBaseUrl)
                } else {
                    val key = _state.value.apiKeyDraft.trim()
                    if (key.isNotEmpty()) {
                        settings.setApiKey(key)
                        _state.update { it.copy(apiKeyDraft = "") }
                    }
                    ai.testConnection()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiResult.Failure(AiError.Network(e.message))
            }
            _state.update {
                it.copy(
                    connection = when (result) {
                        is AiResult.Success -> ConnectionTest.Ok(result.value)
                        is AiResult.Failure -> ConnectionTest.Failed(result.error)
                    },
                )
            }
        }
    }

    // TTS

    fun speakSample() = safely { speaker.speak(TTS_SAMPLE) }

    fun refreshTts() = safely { speaker.warmUp() }

    // Backup

    fun exportFileName(): String {
        val date = DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.ofEpochMilli(clock.nowMillis()).atZone(clock.zone()))
        return "fiszki-$date.json"
    }

    fun export(uri: String) {
        if (_state.value.backupBusy) return
        _state.update { it.copy(backupBusy = true) }
        viewModelScope.launch {
            try {
                val file = backup.export()
                val text = withContext(work) { BackupFile.encode(file) }
                try {
                    documents.writeText(uri, text)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    events.send(SettingsEvent.Failed(BackupError.WRITE))
                    return@launch
                }
                events.send(SettingsEvent.Exported(file.words.size))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                events.send(SettingsEvent.Failed(BackupError.WRITE))
            } finally {
                _state.update { it.copy(backupBusy = false) }
            }
        }
    }

    fun onImportFilePicked(uri: String) {
        if (_state.value.backupBusy) return
        _state.update { it.copy(backupBusy = true) }
        viewModelScope.launch {
            try {
                val text = try {
                    documents.readText(uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    events.send(SettingsEvent.Failed(BackupError.READ))
                    return@launch
                }
                val file = try {
                    withContext(work) { BackupFile.decode(text) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    events.send(SettingsEvent.Failed(BackupError.INVALID_FILE))
                    return@launch
                }
                if (file.format != BackupFile.FORMAT) {
                    events.send(SettingsEvent.Failed(BackupError.INVALID_FILE))
                    return@launch
                }
                _state.update { it.copy(pendingImport = PendingImport(uri, file)) }
            } finally {
                _state.update { it.copy(backupBusy = false) }
            }
        }
    }

    fun cancelImport() = _state.update { it.copy(pendingImport = null) }

    fun confirmImport(mode: ImportMode) {
        val pending = _state.value.pendingImport ?: return
        if (_state.value.backupBusy) return
        _state.update { it.copy(pendingImport = null, backupBusy = true) }
        viewModelScope.launch {
            try {
                val result = backup.import(pending.file, mode)
                events.send(SettingsEvent.Imported(result, mode))
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupFormatException) {
                events.send(SettingsEvent.Failed(BackupError.INVALID_FILE, e.message))
            } catch (e: Exception) {
                events.send(SettingsEvent.Failed(BackupError.IMPORT))
            } finally {
                _state.update { it.copy(backupBusy = false) }
            }
        }
    }

    private suspend fun runCatchingIo(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            events.send(SettingsEvent.SaveFailed)
        }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            _state.update { it.copy(tts = SpeakerAvailability.UNAVAILABLE) }
        }
    }

    companion object {
        const val TTS_SAMPLE = "Dzień dobry! Miło mi cię poznać."

        fun isValidBaseUrl(url: String): Boolean = try {
            val uri = URI(url)
            (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
        } catch (e: Exception) {
            false
        }
    }
}
