package pl.fiszki.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import pl.fiszki.app.data.backup.BackupDocuments
import pl.fiszki.app.data.db.FiszkiDatabase
import pl.fiszki.app.data.repo.RoomCardRepository
import pl.fiszki.app.data.repo.RoomDeckRepository
import pl.fiszki.app.data.repo.RoomDuplicateDismissalRepository
import pl.fiszki.app.data.repo.RoomReviewLogRepository
import pl.fiszki.app.data.repo.RoomTransactionRunner
import pl.fiszki.app.data.repo.RoomWordRepository
import pl.fiszki.app.data.settings.DataStoreSettingsRepository
import pl.fiszki.app.data.settings.KeystoreSecretCipher
import pl.fiszki.app.data.settings.SecretCipher
import pl.fiszki.app.data.starter.StarterDeckAsset
import pl.fiszki.app.data.starter.StarterSeeding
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
 * `pl.fiszki.app.data.settings`. Tests pass an in-memory [database], their own [dataStore] and a
 * software [cipher], since Robolectric has no Android Keystore.
 */
class DataModule(
    private val context: Context,
    scope: CoroutineScope,
    databaseFactory: () -> FiszkiDatabase = { FiszkiDatabase.build(context) },
    dataStoreFactory: () -> DataStore<Preferences> = {
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = CoroutineScope(scope.coroutineContext + Dispatchers.IO),
            produceFile = { context.preferencesDataStoreFile(SETTINGS_FILE) },
        )
    },
    cipherFactory: () -> SecretCipher = { KeystoreSecretCipher() },
    private val starterAsset: StarterDeckAsset = StarterDeckAsset(context.assets),
) {
    val database: FiszkiDatabase by lazy(databaseFactory)
    private val dataStore: DataStore<Preferences> by lazy(dataStoreFactory)
    private val cipher: SecretCipher by lazy(cipherFactory)

    val wordRepository: WordRepository by lazy { RoomWordRepository(database.wordDao()) }
    val deckRepository: DeckRepository by lazy { RoomDeckRepository(database.deckDao()) }
    val cardRepository: CardRepository by lazy { RoomCardRepository(database.cardDao()) }
    val reviewLogRepository: ReviewLogRepository by lazy { RoomReviewLogRepository(database.reviewLogDao()) }
    val duplicateDismissalRepository: DuplicateDismissalRepository by lazy {
        RoomDuplicateDismissalRepository(database.dismissalDao())
    }
    val transactionRunner: TransactionRunner by lazy { RoomTransactionRunner(database) }
    val settingsRepository: SettingsRepository by lazy { DataStoreSettingsRepository(dataStore, cipher) }

    val backupDocuments: BackupDocuments by lazy { BackupDocuments(context.contentResolver) }

    /** Seeds assets/starter_deck.json through [seeder]; called once per process start. */
    suspend fun runStartupTasks(seeder: () -> StarterDeckSeeder) {
        StarterSeeding(starterAsset, settingsRepository).run(seeder)
    }

    private companion object {
        const val SETTINGS_FILE = "fiszki_settings"
    }
}
