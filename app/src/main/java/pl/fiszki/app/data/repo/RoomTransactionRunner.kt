package pl.fiszki.app.data.repo

import androidx.room.withTransaction
import pl.fiszki.app.data.db.FiszkiDatabase
import pl.fiszki.core.ports.TransactionRunner

class RoomTransactionRunner(private val db: FiszkiDatabase) : TransactionRunner {
    override suspend fun <T> inTransaction(block: suspend () -> T): T = db.withTransaction { block() }
}
