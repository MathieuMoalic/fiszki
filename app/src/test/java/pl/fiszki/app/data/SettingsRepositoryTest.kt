package pl.fiszki.app.data

import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.app.data.settings.DataStoreSettingsRepository
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.StudySettings

@RunWith(AndroidJUnit4::class)
class SettingsRepositoryTest {
    private val h = DataTestHarness()
    private val repo = h.settings

    @After fun tearDown() = h.close()

    @Test
    fun defaultsBeforeAnyWrite() = runTest {
        assertEquals(StudySettings(), repo.getStudySettings())
        assertEquals(AiSettings(), repo.getAiSettings())
        assertNull(repo.getApiKey())
        assertEquals(DeckSelection.All, repo.deckSelection.first())
        assertEquals(0, repo.getSeededStarterVersion())
    }

    @Test
    fun keystoreWorkStaysOffTheCallersThread() {
        val caller = Thread.currentThread()
        kotlinx.coroutines.runBlocking {
            repo.setApiKey("sk-test-1")
            assertEquals("sk-test-1", repo.getApiKey())
        }
        assertEquals(2, h.cipher.threads.size)
        assertTrue("encrypt and decrypt never run on the caller (the main thread in the app)", h.cipher.threads.none { it == caller })
    }

    @Test
    fun studySettingsUpdateAndEmit() = runTest {
        repo.studySettings.test {
            assertEquals(StudySettings(), awaitItem())
            repo.updateStudySettings { it.copy(newPerDay = 20, handoverDays = 10, autoPlayAudio = false, desiredRetention = 0.85) }
            assertEquals(StudySettings(newPerDay = 20, handoverDays = 10, autoPlayAudio = false, desiredRetention = 0.85), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        repo.updateStudySettings { it.copy(reviewCap = 300) }
        assertEquals(StudySettings(newPerDay = 20, reviewCap = 300, handoverDays = 10, autoPlayAudio = false, desiredRetention = 0.85), repo.getStudySettings())
    }

    @Test
    fun outOfRangeStudySettingsAreClamped() = runTest {
        repo.updateStudySettings { it.copy(newPerDay = -5, reviewCap = 1_000_000, desiredRetention = 2.0, handoverDays = 0, dayStartHour = 30) }
        val s = repo.getStudySettings()
        assertEquals(StudySettings.NEW_PER_DAY_RANGE.first, s.newPerDay)
        assertEquals(StudySettings.REVIEW_CAP_RANGE.last, s.reviewCap)
        assertEquals(StudySettings.DESIRED_RETENTION_RANGE.endInclusive, s.desiredRetention, 0.0)
        assertEquals(StudySettings.HANDOVER_DAYS_RANGE.first, s.handoverDays)
        assertEquals(23, s.dayStartHour)
        repo.updateStudySettings { it.copy(desiredRetention = Double.NaN) }
        assertEquals(0.90, repo.getStudySettings().desiredRetention, 0.0)
    }

    @Test
    fun aiSettingsTrimAndFallBackToDefaults() = runTest {
        repo.updateAiSettings(" https://llm.example/v1 ", " some/model ")
        assertEquals(AiSettings(baseUrl = "https://llm.example/v1", model = "some/model"), repo.getAiSettings())
        repo.updateAiSettings("", "  ")
        assertEquals(AiSettings(), repo.getAiSettings())
    }

    @Test
    fun apiKeyIsStoredEncryptedAndNeverInTheFlow() = runTest {
        val secret = "sk-or-v1-test-0123456789"
        repo.aiSettings.test {
            assertFalse(awaitItem().hasApiKey)
            repo.setApiKey("  $secret \n")
            assertTrue(awaitItem().hasApiKey)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(secret, repo.getApiKey())

        val raw = h.dataStore.data.first().asMap().values.joinToString("|")
        assertFalse("plaintext key must not be on disk", raw.contains(secret))
        assertNotNull(h.dataStore.data.first()[stringPreferencesKey("ai.apiKey.encrypted")])

        repo.setApiKey("   ")
        assertNull(repo.getApiKey())
        assertFalse(repo.getAiSettings().hasApiKey)
        repo.setApiKey(secret)
        repo.setApiKey(null)
        assertNull(repo.getApiKey())
    }

    @Test
    fun undecryptableKeyIsDroppedInsteadOfCrashing() = runTest {
        repo.setApiKey("sk-test")
        h.cipher.rotateKey()
        assertNull(repo.getApiKey())
        assertFalse(repo.getAiSettings().hasApiKey)
    }

    @Test
    fun deckSelectionRoundTrips() = runTest {
        val some = DeckSelection.Some(setOf(3L, 1L), includeUnassigned = true)
        repo.deckSelection.test {
            assertEquals(DeckSelection.All, awaitItem())
            repo.setDeckSelection(some)
            assertEquals(some, awaitItem())
            repo.setDeckSelection(DeckSelection.Some(setOf(9L)))
            assertEquals(DeckSelection.Some(setOf(9L)), awaitItem())
            repo.setDeckSelection(DeckSelection.All)
            assertEquals(DeckSelection.All, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun selectionCodecIsTolerant() {
        assertEquals("1,3,u", DataStoreSettingsRepository.encodeSelection(DeckSelection.Some(setOf(3, 1), true)))
        assertEquals(DeckSelection.All, DataStoreSettingsRepository.decodeSelection(null))
        assertEquals(DeckSelection.All, DataStoreSettingsRepository.decodeSelection(""))
        assertEquals(DeckSelection.All, DataStoreSettingsRepository.decodeSelection("garbage"))
        assertEquals(DeckSelection.Some(setOf(2L)), DataStoreSettingsRepository.decodeSelection("2,x,"))
        assertEquals(DeckSelection.Some(emptySet(), true), DataStoreSettingsRepository.decodeSelection("u"))
    }

    @Test
    fun seededStarterVersionPersists() = runTest {
        repo.setSeededStarterVersion(3)
        assertEquals(3, repo.getSeededStarterVersion())
    }
}
