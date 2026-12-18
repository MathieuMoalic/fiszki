package pl.fiszki.app.ui.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import pl.fiszki.app.ui.settings.BackupFiles
import pl.fiszki.core.backup.BackupFile
import pl.fiszki.core.backup.BackupFormatException
import pl.fiszki.core.model.Word
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.ExampleSentence
import pl.fiszki.core.ports.ExplainMistakeRequest
import pl.fiszki.core.ports.GenerateCardsRequest
import pl.fiszki.core.ports.MistakeExplanation
import pl.fiszki.core.ports.Speaker
import pl.fiszki.core.ports.SpeakerAvailability

/**
 * viewModelScope runs on Dispatchers.Main; tests replace it with a test dispatcher sharing runTest's
 * scheduler. ViewModels passed to [adopt] are cleared before Main is reset, so their collectors
 * (e.g. a stateIn lingering for its stop timeout) can't touch Main while the next test sets it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    val viewModels = ViewModelStore()

    inline fun <reified VM : ViewModel> adopt(vm: VM): VM =
        ViewModelProvider.create(viewModels, viewModelFactory { initializer { vm } })[UUID.randomUUID().toString(), VM::class]

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) {
        viewModels.clear()
        Dispatchers.resetMain()
    }
}

class FakeAiAssistant : AiAssistant {
    var cards: AiResult<List<AiCardProposal>> = AiResult.Success(emptyList())
    var example: AiResult<ExampleSentence> = AiResult.Success(ExampleSentence("Piję kawę.", "Je bois du café."))
    var connection: AiResult<String> = AiResult.Success("test/model")
    val generateRequests = mutableListOf<GenerateCardsRequest>()
    val exampleRequests = mutableListOf<Word>()
    var connectionTests = 0

    override suspend fun generateCards(request: GenerateCardsRequest): AiResult<List<AiCardProposal>> {
        generateRequests += request
        return cards
    }

    override suspend fun exampleSentence(word: Word): AiResult<ExampleSentence> {
        exampleRequests += word
        return example
    }

    override suspend fun explainMistake(request: ExplainMistakeRequest): AiResult<MistakeExplanation> =
        AiResult.Failure(AiError.BadResponse())

    override suspend fun testConnection(): AiResult<String> {
        connectionTests++
        return connection
    }
}

class FakeSpeaker(initial: SpeakerAvailability = SpeakerAvailability.READY) : Speaker {
    override val availability = MutableStateFlow(initial)
    val spoken = mutableListOf<String>()
    var warmUps = 0

    override fun warmUp() {
        warmUps++
    }

    override fun speak(text: String) {
        spoken += text
    }

    override fun stop() = Unit
    override fun shutdown() = Unit
}

class FakeBackupFiles : BackupFiles {
    val written = mutableMapOf<String, BackupFile>()
    val stored = mutableMapOf<String, BackupFile>()
    var readError: Exception? = null

    override suspend fun read(uri: String): BackupFile {
        readError?.let { throw it }
        return stored[uri] ?: throw BackupFormatException("missing")
    }

    override suspend fun write(uri: String, file: BackupFile) {
        written[uri] = file
    }
}

/** Keeps a WhileSubscribed state flow hot for the whole test, running its upstream eagerly. */
@OptIn(ExperimentalCoroutinesApi::class)
fun kotlinx.coroutines.test.TestScope.keepCollecting(flow: kotlinx.coroutines.flow.Flow<*>) {
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect {} }
}

/**
 * Registers ComponentActivity with Robolectric's package manager. The compose test manifest only
 * comes with debugImplementation, so without this createComposeRule cannot start in release unit tests.
 */
class ComposeHostActivityRule : TestWatcher() {
    override fun starting(description: Description) {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val component = android.content.ComponentName(app, androidx.activity.ComponentActivity::class.java)
        val pm = org.robolectric.Shadows.shadowOf(app.packageManager)
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(
            component,
            android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply {
                addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            },
        )
    }
}
