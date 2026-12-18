package pl.fiszki.core.ports

import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.duplicates.WordPair

/** Pairs the user marked "not a duplicate" on the Doublons screen, so they don't come back. */
interface DuplicateDismissalRepository {
    fun observeDismissed(): Flow<Set<WordPair>>

    suspend fun getDismissed(): Set<WordPair>

    suspend fun dismiss(pair: WordPair)

    /** Drops dismissals that mention [wordId] (after the word is deleted or merged away). */
    suspend fun forgetWord(wordId: Long)

    suspend fun deleteAll()
}
