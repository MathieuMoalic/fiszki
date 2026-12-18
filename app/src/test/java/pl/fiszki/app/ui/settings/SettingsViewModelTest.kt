package pl.fiszki.app.ui.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import kotlin.test.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.testing.FakeAiAssistant
import pl.fiszki.app.ui.testing.FakeBackupFiles
import pl.fiszki.app.ui.testing.FakeSpeaker
import pl.fiszki.app.ui.testing.FakeStore
import pl.fiszki.app.ui.testing.MainDispatcherRule
import pl.fiszki.core.backup.BackupService
import pl.fiszki.core.backup.ImportMode
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.SpeakerAvailability

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class SettingsViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val store = FakeStore()
    private val ai = FakeAiAssistant()
    private val speaker = FakeSpeaker(SpeakerAvailability.MISSING_VOICE)
    private val files = FakeBackupFiles()
    private val backup = BackupService(
        store.wordRepository, store.deckRepository, store.cardRepository, store.reviewLogRepository,
        store.dismissalRepository, store.settingsRepository, store.transactionRunner, store.clock,
    )

    private fun vm() = main.adopt(SettingsViewModel(store.settingsRepository, ai, speaker, backup, files, store.clock))

    private fun events(vm: SettingsViewModel, scope: kotlinx.coroutines.CoroutineScope): List<SettingsEvent> {
        val list = mutableListOf<SettingsEvent>()
        scope.launch(Dispatchers.Main) { vm.eventFlow.collect { list += it } }
        return list
    }

    @Test
    fun studySettingsAreClampedToTheirRanges() = runTest {
        val vm = vm()
        vm.setNewPerDay(500)
        vm.setReviewCap(1)
        vm.setDesiredRetention(0.934)
        vm.setHandoverDays(0)
        vm.setAutoPlayAudio(false)
        advanceUntilIdle()
        val s = store.settingsRepository.getStudySettings()
        assertEquals(StudySettings.NEW_PER_DAY_RANGE.last, s.newPerDay)
        assertEquals(StudySettings.REVIEW_CAP_RANGE.first, s.reviewCap)
        assertEquals(0.93, s.desiredRetention, 1e-9)
        assertEquals(StudySettings.HANDOVER_DAYS_RANGE.first, s.handoverDays)
        assertFalse(s.autoPlayAudio)
        assertEquals(s, vm.state.value.study)

        vm.resetStudyDefaults()
        advanceUntilIdle()
        assertEquals(StudySettings(), store.settingsRepository.getStudySettings())
    }

    @Test
    fun endpointIsValidatedTrimmedAndSaved() = runTest {
        val vm = vm()
        val events = events(vm, backgroundScope)
        vm.onBaseUrlChange("openrouter.ai/api/v1")
        vm.saveEndpoint()
        advanceUntilIdle()
        assertTrue(vm.state.value.baseUrlInvalid)
        assertEquals(AiSettings.DEFAULT_BASE_URL, store.settingsRepository.getAiSettings().baseUrl)

        vm.onBaseUrlChange(" https://llm.example.com/v1/ ")
        vm.onModelChange("  ")
        assertTrue(vm.state.value.endpointDirty)
        vm.saveEndpoint()
        advanceUntilIdle()
        val saved = store.settingsRepository.getAiSettings()
        assertEquals("https://llm.example.com/v1", saved.baseUrl)
        assertEquals(AiSettings.DEFAULT_MODEL, saved.model)
        assertFalse(vm.state.value.endpointDirty)
        assertEquals(listOf(SettingsEvent.EndpointSaved), events)

        vm.resetEndpointDefaults()
        assertEquals(AiSettings.DEFAULT_BASE_URL, vm.state.value.baseUrlDraft)
    }

    @Test
    fun apiKeyIsStoredThenClearedFromTheForm() = runTest {
        val vm = vm()
        val events = events(vm, backgroundScope)
        vm.onApiKeyChange("  sk-secret  ")
        vm.saveApiKey()
        advanceUntilIdle()
        assertEquals("sk-secret", store.settingsRepository.storedApiKey)
        assertEquals("", vm.state.value.apiKeyDraft)
        assertTrue(vm.state.value.ai.hasApiKey)
        assertFalse(vm.state.value.toString().contains("sk-secret"))

        vm.removeApiKey()
        advanceUntilIdle()
        assertNull(store.settingsRepository.storedApiKey)
        assertFalse(vm.state.value.ai.hasApiKey)
        assertEquals(listOf(SettingsEvent.KeySaved, SettingsEvent.KeyRemoved), events)
    }

    @Test
    fun pastedKeyLosesInvisibleCharactersAndABadKeyIsRefused() = runTest {
        val vm = vm()
        vm.onApiKeyChange("sk-or\u200b-abc\u00ad123\n")
        vm.saveApiKey()
        advanceUntilIdle()
        assertEquals("sk-or-abc123", store.settingsRepository.storedApiKey)

        vm.onApiKeyChange("sk-clé")
        vm.saveApiKey()
        advanceUntilIdle()
        assertTrue(vm.state.value.apiKeyInvalid)
        assertEquals("sk-or-abc123", store.settingsRepository.storedApiKey)

        vm.testConnection()
        advanceUntilIdle()
        assertEquals(ConnectionTest.Failed(AiError.InvalidApiKey), vm.state.value.connection)
        assertEquals(0, ai.connectionTests)

        vm.onApiKeyChange("sk-ok")
        assertFalse(vm.state.value.apiKeyInvalid)
    }

    @Test
    fun connectionTestSavesWhatIsTypedFirst() = runTest {
        val vm = vm()
        vm.onModelChange("openai/gpt-4o-mini")
        vm.onApiKeyChange("sk-typed")
        vm.testConnection()
        advanceUntilIdle()
        assertEquals(ConnectionTest.Ok("test/model"), vm.state.value.connection)
        assertEquals("openai/gpt-4o-mini", store.settingsRepository.getAiSettings().model)
        assertEquals("sk-typed", store.settingsRepository.storedApiKey)
        assertEquals(1, ai.connectionTests)

        ai.connection = AiResult.Failure(AiError.Unauthorized)
        vm.testConnection()
        advanceUntilIdle()
        assertEquals(ConnectionTest.Failed(AiError.Unauthorized), vm.state.value.connection)
    }

    @Test
    fun connectionTestWithAnInvalidUrlNeverCallsTheApi() = runTest {
        val vm = vm()
        vm.onBaseUrlChange("ftp://nope")
        vm.testConnection()
        advanceUntilIdle()
        assertEquals(ConnectionTest.Failed(AiError.InvalidBaseUrl), vm.state.value.connection)
        assertEquals(0, ai.connectionTests)
    }

    @Test
    fun ttsStatusAndSample() = runTest {
        val vm = vm()
        assertEquals(SpeakerAvailability.MISSING_VOICE, vm.state.value.tts)
        assertTrue(speaker.warmUps >= 1)
        speaker.availability.value = SpeakerAvailability.READY
        assertEquals(SpeakerAvailability.READY, vm.state.value.tts)
        vm.speakSample()
        assertEquals(listOf(SettingsViewModel.TTS_SAMPLE), speaker.spoken)
    }

    @Test
    fun exportWritesTheBackupWithADatedName() = runTest {
        store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN))
        val vm = vm()
        val events = events(vm, backgroundScope)
        assertEquals("fiszki-2026-12-18.json", vm.exportFileName())
        vm.export("content://doc/1")
        advanceUntilIdle()
        assertEquals(listOf("kawa"), files.written.getValue("content://doc/1").words.map { it.pl })
        assertEquals(listOf(SettingsEvent.Exported(1)), events)
        assertFalse(vm.state.value.backupBusy)
    }

    @Test
    fun importAsksForAModeThenMerges() = runTest {
        store.addWord(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN))
        files.stored["content://doc/in"] = backup.export()
        store.wordRepository.deleteAll()
        store.addWord(Word(pl = "dom", fr = "la maison", kind = WordKind.NOUN))

        val vm = vm()
        val events = events(vm, backgroundScope)
        vm.onImportFilePicked("content://doc/in")
        advanceUntilIdle()
        val pending = assertNotNull(vm.state.value.pendingImport)
        assertEquals(1, pending.wordCount)
        assertEquals(setOf("dom"), store.words.value.values.map { it.pl }.toSet())

        vm.confirmImport(ImportMode.MERGE)
        advanceUntilIdle()
        assertNull(vm.state.value.pendingImport)
        assertEquals(setOf("dom", "kawa"), store.words.value.values.map { it.pl }.toSet())
        val imported = events.single() as SettingsEvent.Imported
        assertEquals(1, imported.result.wordsAdded)
        assertEquals(ImportMode.MERGE, imported.mode)
    }

    @Test
    fun anImportRefreshesTheAddressAndModelOnScreen() = runTest {
        store.settingsRepository.updateAiSettings("https://llm.example.com/v1", "file/model")
        files.stored["content://doc/in"] = backup.export()
        store.settingsRepository.updateAiSettings(AiSettings.DEFAULT_BASE_URL, AiSettings.DEFAULT_MODEL)

        val vm = vm()
        advanceUntilIdle()
        vm.onModelChange("half-typed")
        vm.onImportFilePicked("content://doc/in")
        advanceUntilIdle()
        vm.confirmImport(ImportMode.REPLACE)
        advanceUntilIdle()

        assertEquals("https://llm.example.com/v1", vm.state.value.baseUrlDraft)
        assertEquals("file/model", vm.state.value.modelDraft)
        assertFalse(vm.state.value.endpointDirty)

        vm.onApiKeyChange("sk-new")
        vm.testConnection()
        advanceUntilIdle()
        assertEquals("the test must not undo the import", "https://llm.example.com/v1", store.settingsRepository.getAiSettings().baseUrl)
    }

    @Test
    fun fieldsNotBeingEditedFollowTheStore() = runTest {
        val vm = vm()
        advanceUntilIdle()
        store.settingsRepository.updateAiSettings("https://other.example.com/v1", "x/y")
        advanceUntilIdle()
        assertEquals("https://other.example.com/v1", vm.state.value.baseUrlDraft)
        assertEquals("x/y", vm.state.value.modelDraft)
    }

    @Test
    fun movingTheAddressToAnotherHostRemovesTheStoredKey() = runTest {
        store.settingsRepository.setApiKey("sk-openrouter")
        val vm = vm()
        val events = events(vm, backgroundScope)
        advanceUntilIdle()

        vm.onBaseUrlChange("https://openrouter.ai/api/v2")
        assertFalse(vm.state.value.keyBelongsToOtherHost)
        vm.saveEndpoint()
        advanceUntilIdle()
        assertEquals("same host keeps the key", "sk-openrouter", store.settingsRepository.storedApiKey)

        vm.onBaseUrlChange("https://llm.example.com/v1")
        assertTrue(vm.state.value.keyBelongsToOtherHost)
        vm.testConnection()
        advanceUntilIdle()
        assertNull(store.settingsRepository.storedApiKey)
        assertEquals("https://llm.example.com/v1", store.settingsRepository.getAiSettings().baseUrl)
        assertEquals(listOf(SettingsEvent.EndpointSaved, SettingsEvent.KeyClearedForNewHost), events)
    }

    @Test
    fun aNewKeyTypedWithANewHostIsKeptAndSavedWithTheAddressOnScreen() = runTest {
        store.settingsRepository.setApiKey("sk-openrouter")
        val vm = vm()
        advanceUntilIdle()
        vm.onBaseUrlChange("https://llm.example.com/v1")
        vm.onApiKeyChange("sk-gateway")
        vm.saveApiKey()
        advanceUntilIdle()
        assertEquals("sk-gateway", store.settingsRepository.storedApiKey)
        assertEquals("https://llm.example.com/v1", store.settingsRepository.getAiSettings().baseUrl)

        vm.onBaseUrlChange("nope")
        vm.onApiKeyChange("sk-third")
        vm.saveApiKey()
        advanceUntilIdle()
        assertTrue(vm.state.value.baseUrlInvalid)
        assertEquals("sk-gateway", store.settingsRepository.storedApiKey)
    }

    @Test
    fun unreadableOrInvalidFilesAreReported() = runTest {
        val vm = vm()
        val events = events(vm, backgroundScope)
        vm.onImportFilePicked("content://missing")
        advanceUntilIdle()
        files.readError = IOException("gone")
        vm.onImportFilePicked("content://broken")
        advanceUntilIdle()
        assertEquals(
            listOf(SettingsEvent.Failed(BackupError.INVALID_FILE), SettingsEvent.Failed(BackupError.READ)),
            events,
        )
        assertNull(vm.state.value.pendingImport)
    }

    @Test
    fun baseUrlValidation() {
        assertTrue(SettingsViewModel.isValidBaseUrl("https://openrouter.ai/api/v1"))
        assertFalse("Android blocks cleartext", SettingsViewModel.isValidBaseUrl("http://10.0.2.2:4000/v1"))
        assertFalse(SettingsViewModel.isValidBaseUrl("openrouter.ai"))
        assertFalse(SettingsViewModel.isValidBaseUrl("https://"))
        assertFalse(SettingsViewModel.isValidBaseUrl("https://exa mple.com"))
    }
}
