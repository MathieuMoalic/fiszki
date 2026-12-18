package pl.fiszki.app.data.backup

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import pl.fiszki.core.backup.BackupFile
import pl.fiszki.core.backup.BackupFormatException

/**
 * Reads and writes [BackupFile]s at Storage Access Framework URIs (ACTION_CREATE_DOCUMENT /
 * ACTION_OPEN_DOCUMENT). Content-level validation (format name, version) stays in BackupService.
 */
class BackupDocuments(private val resolver: ContentResolver) {

    suspend fun write(uri: Uri, file: BackupFile) = withContext(Dispatchers.IO) {
        // "wt" truncates: overwriting a longer previous backup must not leave trailing bytes.
        val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open $uri for writing")
        out.use { writeTo(it, file) }
    }

    /** @throws BackupFormatException when the document is not a backup JSON. */
    suspend fun read(uri: Uri): BackupFile = withContext(Dispatchers.IO) {
        val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri for reading")
        input.use { readFrom(it) }
    }

    companion object {
        /** Suggested name for ACTION_CREATE_DOCUMENT, e.g. "fiszki-2026-12-18.json". */
        fun suggestedFileName(date: LocalDate): String = "fiszki-$date.json"

        const val MIME_TYPE = "application/json"

        fun writeTo(out: OutputStream, file: BackupFile) {
            out.bufferedWriter(Charsets.UTF_8).let { writer ->
                writer.write(BackupFile.encode(file))
                writer.flush()
            }
        }

        fun readFrom(input: InputStream): BackupFile {
            val text = input.bufferedReader(Charsets.UTF_8).readText()
            return try {
                BackupFile.decode(text)
            } catch (e: SerializationException) {
                throw BackupFormatException("Not a Fiszki backup: ${e.message?.take(200)}")
            } catch (e: IllegalArgumentException) {
                throw BackupFormatException("Not a Fiszki backup: ${e.message?.take(200)}")
            }
        }
    }
}
