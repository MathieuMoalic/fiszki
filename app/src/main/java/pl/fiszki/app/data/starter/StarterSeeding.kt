package pl.fiszki.app.data.starter

import android.util.Log
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.starter.SeedResult
import pl.fiszki.core.starter.StarterDeckSeeder

/**
 * Seeds the starter deck when the bundled asset is newer than what was seeded. Only the asset's
 * version is read on an up-to-date install: no full decode and no transaction on every cold start.
 */
class StarterSeeding(
    private val asset: StarterDeckAsset,
    private val settings: SettingsRepository,
) {
    suspend fun run(seeder: () -> StarterDeckSeeder): SeedResult? {
        if (asset.version() <= settings.getSeededStarterVersion()) return null
        val deck = asset.load()
        val result = seeder().seedIfNeeded(deck)
        Log.i(TAG, "Starter deck v${deck.version}: $result")
        return result
    }

    private companion object {
        const val TAG = "FiszkiSeed"
    }
}
