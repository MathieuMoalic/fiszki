package pl.fiszki.app.ui.settings

import android.content.ContentResolver
import androidx.core.net.toUri
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads and writes the documents the user picks through the Storage Access Framework. */
interface DocumentIo {
    suspend fun readText(uri: String): String

    suspend fun writeText(uri: String, text: String)
}

class ContentResolverDocumentIo(private val resolver: ContentResolver) : DocumentIo {
    override suspend fun readText(uri: String): String = withContext(Dispatchers.IO) {
        val stream = resolver.openInputStream(uri.toUri()) ?: throw IOException("Cannot open $uri")
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    override suspend fun writeText(uri: String, text: String) = withContext(Dispatchers.IO) {
        // "wt" truncates: plain "w" leaves trailing bytes when overwriting a longer file on some providers.
        val stream = resolver.openOutputStream(uri.toUri(), "wt") ?: throw IOException("Cannot open $uri")
        stream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
    }
}
