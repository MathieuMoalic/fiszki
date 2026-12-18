package pl.fiszki.core.ports

/** Runs [block] atomically against the store (Room `withTransaction` in the app). */
interface TransactionRunner {
    suspend fun <T> inTransaction(block: suspend () -> T): T
}
