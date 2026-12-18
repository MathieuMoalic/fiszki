package pl.fiszki.app.data

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.app.data.backup.BackupDocuments
import pl.fiszki.core.backup.BackupCard
import pl.fiszki.core.backup.BackupDeck
import pl.fiszki.core.backup.BackupFile
import pl.fiszki.core.backup.BackupFormatException
import pl.fiszki.core.backup.BackupMembership
import pl.fiszki.core.backup.BackupSettings
import pl.fiszki.core.backup.BackupWord
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource

@RunWith(AndroidJUnit4::class)
class BackupDocumentsTest {
    private val sample = BackupFile(
        exportedAt = 1_766_000_000_000,
        settings = BackupSettings(15, 200, 0.9, 7, true, 4, "https://openrouter.ai/api/v1", "anthropic/claude-sonnet-4.5"),
        decks = listOf(BackupDeck(1, "Café", builtin = false)),
        words = listOf(BackupWord(1, "żółw", "la tortue", WordKind.NOUN, Gender.M, source = WordSource.USER, createdAt = 1, updatedAt = 2)),
        memberships = listOf(BackupMembership(1, 1)),
        cards = listOf(BackupCard(1, 1, Direction.PL_FR, CardStatus.ACTIVE, FsrsState.NEW, due = 5, reps = 0, lapses = 0, scheduledDays = 0)),
        reviewLogs = emptyList(),
    )

    @Test
    fun streamsRoundTripWithPolishCharacters() {
        val out = ByteArrayOutputStream()
        BackupDocuments.writeTo(out, sample)
        assertEquals(true, out.toString(Charsets.UTF_8.name()).contains("żółw"))
        assertEquals(sample, BackupDocuments.readFrom(out.toByteArray().inputStream()))
    }

    @Test
    fun garbageIsAFormatError() {
        assertThrows(BackupFormatException::class.java) { BackupDocuments.readFrom("not json".byteInputStream()) }
        assertThrows(BackupFormatException::class.java) { BackupDocuments.readFrom("{\"format\":\"x\"}".byteInputStream()) }
    }

    @Test
    fun writesAndReadsThroughTheContentResolverAndTruncates() = runTest {
        val file = File.createTempFile("fiszki-backup", ".json").apply { writeText("x".repeat(100_000)) }
        try {
            val docs = BackupDocuments(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver)
            val uri = Uri.fromFile(file)
            docs.write(uri, sample)
            assertEquals(sample, docs.read(uri))
        } finally {
            file.delete()
        }
    }

    @Test
    fun suggestedNameHasTheDate() {
        assertEquals("fiszki-2026-12-18.json", BackupDocuments.suggestedFileName(LocalDate.of(2026, 12, 18)))
    }
}
