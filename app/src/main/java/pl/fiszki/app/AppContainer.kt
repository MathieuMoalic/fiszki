package pl.fiszki.app

import android.content.Context
import android.util.Log
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pl.fiszki.app.ai.AiModule
import pl.fiszki.app.data.DataModule
import pl.fiszki.app.data.backup.BackupDocuments
import pl.fiszki.app.tts.TtsModule
import pl.fiszki.core.backup.BackupService
import pl.fiszki.core.duplicates.DuplicateService
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.Speaker
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.starter.StarterDeckSeeder
import pl.fiszki.core.stats.StatsCalculator
import pl.fiszki.core.study.StudySession
import pl.fiszki.core.words.ProposalImporter
import pl.fiszki.core.words.WordService

/**
 * Manual DI. Adapters are built by their area's module ([DataModule], [AiModule], [TtsModule]) so
 * each area changes its own file; this class only wires ports into the :core services.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val clock: Clock = Clock.System

    private val data by lazy { DataModule(appContext, applicationScope) }
    private val ai by lazy { AiModule(appContext, settingsRepository) }
    private val tts by lazy { TtsModule(appContext) }

    val wordRepository: WordRepository get() = data.wordRepository
    val deckRepository: DeckRepository get() = data.deckRepository
    val cardRepository: CardRepository get() = data.cardRepository
    val reviewLogRepository: ReviewLogRepository get() = data.reviewLogRepository
    val settingsRepository: SettingsRepository get() = data.settingsRepository
    val duplicateDismissalRepository: DuplicateDismissalRepository get() = data.duplicateDismissalRepository
    val transactionRunner: TransactionRunner get() = data.transactionRunner
    val backupDocuments: BackupDocuments get() = data.backupDocuments

    val aiAssistant: AiAssistant get() = ai.assistant
    val speaker: Speaker get() = tts.speaker

    val wordService by lazy { WordService(wordRepository, cardRepository, transactionRunner, clock) }
    val proposalImporter by lazy { ProposalImporter(wordRepository, cardRepository, transactionRunner, clock) }
    val duplicateService by lazy {
        DuplicateService(wordRepository, cardRepository, reviewLogRepository, duplicateDismissalRepository, transactionRunner, clock)
    }
    val starterDeckSeeder by lazy {
        StarterDeckSeeder(wordRepository, deckRepository, cardRepository, settingsRepository, duplicateDismissalRepository, transactionRunner, clock)
    }
    val backupService by lazy {
        BackupService(
            wordRepository, deckRepository, cardRepository, reviewLogRepository,
            duplicateDismissalRepository, settingsRepository, transactionRunner, clock,
        )
    }
    val statsCalculator by lazy { StatsCalculator() }
    val studyMemory = pl.fiszki.app.ui.study.StudyMemory()

    fun newStudySession(selection: DeckSelection): StudySession = StudySession(
        selection = selection,
        cards = cardRepository,
        logs = reviewLogRepository,
        settings = settingsRepository,
        transactions = transactionRunner,
        clock = clock,
    )

    private val _startupFinished = MutableStateFlow(false)

    /**
     * The UI waits for this before observing the database: Room only notices writes once an
     * observer has installed its triggers, so a screen that subscribes while the first-launch
     * seeding transaction commits would keep showing an empty collection.
     */
    val startupFinished: StateFlow<Boolean> = _startupFinished.asStateFlow()

    /** Called once from [FiszkiApplication.onCreate] on [applicationScope]; a failure must not kill the app. */
    suspend fun runStartupTasks() {
        try {
            data.runStartupTasks { starterDeckSeeder }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Startup tasks failed", e)
        } finally {
            _startupFinished.value = true
        }
    }

    private companion object {
        const val TAG = "Fiszki"
    }
}
