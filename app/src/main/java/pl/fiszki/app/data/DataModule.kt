package pl.fiszki.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.starter.StarterDeckSeeder

/**
 * Room + DataStore adapters for the :core ports. Room entities, DAOs and the database live in
 * `pl.fiszki.app.data.db`; DataStore settings and the Keystore-encrypted API key in
 * `pl.fiszki.app.data.settings`.
 */
class DataModule(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    val wordRepository: WordRepository by lazy { TODO("data agent: Room WordRepository") }
    val deckRepository: DeckRepository by lazy { TODO("data agent: Room DeckRepository") }
    val cardRepository: CardRepository by lazy { TODO("data agent: Room CardRepository") }
    val reviewLogRepository: ReviewLogRepository by lazy { TODO("data agent: Room ReviewLogRepository") }
    val duplicateDismissalRepository: DuplicateDismissalRepository by lazy { TODO("data agent: Room dismissals") }
    val transactionRunner: TransactionRunner by lazy { TODO("data agent: Room withTransaction") }
    val settingsRepository: SettingsRepository by lazy { TODO("data agent: DataStore + Keystore") }

    /** Seeds assets/starter_deck.json through [seeder]; called once per process start. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun runStartupTasks(seeder: () -> StarterDeckSeeder) {
        // Left empty until the Room adapters exist, so the skeleton app starts.
    }
}
