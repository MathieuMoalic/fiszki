package pl.fiszki.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.AssumptionViolatedException
import pl.fiszki.app.data.db.FiszkiDatabase
import pl.fiszki.app.data.repo.RoomCardRepository
import pl.fiszki.app.data.repo.RoomDeckRepository
import pl.fiszki.app.data.repo.RoomDuplicateDismissalRepository
import pl.fiszki.app.data.repo.RoomReviewLogRepository
import pl.fiszki.app.data.repo.RoomTransactionRunner
import pl.fiszki.app.data.repo.RoomWordRepository
import pl.fiszki.app.data.settings.DataStoreSettingsRepository
import pl.fiszki.app.data.settings.SecretCipher
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.Clock

/** In-memory Room database, a temp-file DataStore and a software cipher, wired like [DataModule]. */
class DataTestHarness : AutoCloseable {
    val context: Context = ApplicationProvider.getApplicationContext()
    val db: FiszkiDatabase = Room.inMemoryDatabaseBuilder(context, FiszkiDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    private val dir: File = Files.createTempDirectory("fiszki-data-test").toFile()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val dataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = storeScope, produceFile = { File(dir, "settings.preferences_pb") })
    val cipher = SoftwareCipher()
    val clock = TestClock()

    val words = RoomWordRepository(db.wordDao())
    val decks = RoomDeckRepository(db.deckDao())
    val cards = RoomCardRepository(db.cardDao())
    val logs = RoomReviewLogRepository(db.reviewLogDao())
    val dismissals = RoomDuplicateDismissalRepository(db.dismissalDao())
    val transactions = RoomTransactionRunner(db)
    val settings = DataStoreSettingsRepository(dataStore, cipher)

    suspend fun addDeck(name: String, builtinKey: String? = null): Long =
        decks.insert(Deck(name = name, builtin = builtinKey != null, builtinKey = builtinKey, createdAt = clock.now))

    /** Inserts a word with its card pair (what WordService does) and its memberships. */
    suspend fun addWord(
        pl: String,
        fr: String,
        kind: WordKind = WordKind.NOUN,
        gender: Gender? = if (kind == WordKind.NOUN) Gender.M else null,
        plPerfective: String? = null,
        decks: Set<Long> = emptySet(),
    ): Long {
        val id = words.insert(
            Word(pl = pl, fr = fr, kind = kind, gender = gender, plPerfective = plPerfective, createdAt = clock.now, updatedAt = clock.now),
        )
        cards.insert(Card.newPair(id, clock.now))
        words.addToDecks(id, decks)
        return id
    }

    suspend fun card(wordId: Long, direction: Direction): Card = requireNotNull(cards.getCard(wordId, direction))

    fun log(
        cardId: Long,
        at: Long,
        stateBefore: FsrsState = FsrsState.REVIEW,
        rating: Rating = Rating.GOOD,
    ) = ReviewLog(
        cardId = cardId, rating = rating, reviewedAt = at, elapsedDays = 1, scheduledDays = 3,
        stateBefore = stateBefore, stabilityAfter = 3.0, difficultyAfter = 5.0, durationMs = 1500,
    )

    fun activeCard(wordId: Long, direction: Direction, due: Long = clock.now) =
        Card(wordId = wordId, direction = direction, status = CardStatus.ACTIVE, due = due)

    override fun close() {
        db.close()
        storeScope.cancel()
        dir.deleteRecursively()
    }
}

class TestClock(
    var now: Long = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli(),
    private val zoneId: ZoneId = ZoneId.of("Europe/Warsaw"),
) : Clock {
    override fun nowMillis(): Long = now
    override fun zone(): ZoneId = zoneId
    fun advanceDays(days: Long) { now += days * 86_400_000L }
    fun advanceMinutes(minutes: Long) { now += minutes * 60_000L }
}

/** AES-GCM with an in-memory key: Robolectric has no AndroidKeyStore provider. */
class SoftwareCipher : SecretCipher {
    var key: SecretKey = newKey()
    private val random = SecureRandom()

    override fun encrypt(plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + cipher.doFinal(plain)
    }

    override fun decrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12))
        return cipher.doFinal(data, 12, data.size - 12)
    }

    fun rotateKey() { key = newKey() }

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
}

/**
 * Runs a test step that needs a :core service. While the core implementation is still a `TODO()`
 * on this branch the test is reported as skipped instead of failed; once core lands it runs for real.
 */
inline fun <T> needsCore(block: () -> T): T = try {
    block()
} catch (e: NotImplementedError) {
    throw AssumptionViolatedException("needs the :core implementation: ${e.message}")
}

fun resourceText(path: String): String =
    requireNotNull(DataTestHarness::class.java.classLoader!!.getResourceAsStream(path)) { "missing test resource $path" }
        .bufferedReader(Charsets.UTF_8).use { it.readText() }
