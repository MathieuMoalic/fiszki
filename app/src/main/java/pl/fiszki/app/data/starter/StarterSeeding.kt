package pl.fiszki.app.data.starter

import android.util.Log
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.starter.SeedResult
import pl.fiszki.core.starter.StarterDeckSeeder

/**
 * Seeds the starter deck when the bundled asset is newer than what was seeded. The version is
 * checked here first so an up-to-date install doesn't open a transaction on every start.
 */
class StarterSeeding(
    private val asset: StarterDeckAsset,
    private val settings: SettingsRepository,
) {
    suspend fun run(seeder: () -> StarterDeckSeeder): SeedResult? {
        val deck = asset.load()
        if (deck.version <= settings.getSeededStarterVersion()) return null
        val result = seeder().seedIfNeeded(deck)
        Log.i(TAG, "Starter deck v${deck.version}: $result")
        return result
    }

    private companion object {
        const val TAG = "FiszkiSeed"
    }
}
