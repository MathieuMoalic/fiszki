package pl.fiszki.app.ui.settings

import androidx.core.net.toUri
import pl.fiszki.app.data.backup.BackupDocuments
import pl.fiszki.core.backup.BackupFile

/** Reads and writes backups at the Storage Access Framework URIs the user picks. */
interface BackupFiles {
    /** @throws pl.fiszki.core.backup.BackupFormatException when the document is not a backup. */
    suspend fun read(uri: String): BackupFile

    suspend fun write(uri: String, file: BackupFile)
}

class SafBackupFiles(private val documents: BackupDocuments) : BackupFiles {
    override suspend fun read(uri: String): BackupFile = documents.read(uri.toUri())

    override suspend fun write(uri: String, file: BackupFile) = documents.write(uri.toUri(), file)
}
