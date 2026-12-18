package pl.fiszki.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.app.data.starter.StarterDeckAsset
import pl.fiszki.core.starter.StarterDeckSeeder

@RunWith(AndroidJUnit4::class)
class DataModuleTest {
    private val h = DataTestHarness()

    @After fun tearDown() = h.close()

    private fun module(assetPath: String?) = DataModule(
        context = h.context,
        scope = CoroutineScope(Dispatchers.Unconfined),
        databaseFactory = { h.db },
        dataStoreFactory = { h.dataStore },
        cipherFactory = { h.cipher },
        starterAsset = if (assetPath == null) StarterDeckAsset(h.context.assets) else StarterDeckAsset { resourceText(assetPath).byteInputStream() },
    )

    private fun DataModule.seeder() = StarterDeckSeeder(wordRepository, deckRepository, cardRepository, settingsRepository, duplicateDismissalRepository, transactionRunner, h.clock)

    @Test
    fun upToDateStarterDeckDoesNotRunTheSeeder() = runTest {
        val module = module("data/starter_deck_v1.json")
        module.settingsRepository.setSeededStarterVersion(1)
        var built = false
        module.runStartupTasks { built = true; module.seeder() }
        assertFalse(built)
        assertEquals(0, module.wordRepository.getAllWords().size)
    }

    @Test
    fun bundledAssetLoadsAndStartupIsSafeToRepeat() = runTest {
        val module = module(null)
        run {
            module.runStartupTasks { module.seeder() }
            val afterFirst = module.wordRepository.getAllWords().size
            module.runStartupTasks { module.seeder() }
            assertEquals(afterFirst, module.wordRepository.getAllWords().size)
        }
    }

    @Test
    fun startupSeedsANewerAsset() = runTest {
        val module = module("data/starter_deck_v1.json")
        run {
            module.runStartupTasks { module.seeder() }
            assertEquals(6, module.wordRepository.getAllWords().size)
            assertEquals(1, module.settingsRepository.getSeededStarterVersion())
        }
    }
}
