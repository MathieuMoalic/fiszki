package pl.fiszki.core.duplicates

import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordCandidate

/**
 * The one duplicate detector used by manual add/edit, AI proposals, starter-deck seeding and import.
 *
 * EXACT: a normalized Polish form of the candidate (pl, and plPerfective for verbs) equals a
 * normalized Polish form of an existing word. Manual add blocks the save; AI/import hide it.
 * NEAR (not exact): the forms are equal after [TextNormalizer.foldedKey], or the French meanings are
 * equal by [TextNormalizer.frenchMeaningKey]. The UI warns "Doublon possible ?" but allows saving.
 *
 * Holds an index over the words given at construction; [add] grows it so a batch (AI proposals,
 * import) also catches duplicates within itself. Not thread-safe.
 */
class DuplicateChecker(existing: Collection<Word> = emptyList()) {

    /** @param excludeWordId the word being edited, so it is not reported as its own duplicate. */
    fun check(candidate: WordCandidate, excludeWordId: Long? = null): DuplicateCheckResult = TODO("core agent")

    /** Adds [word] to the index (it must have its final id, or a temporary negative one). */
    fun add(word: Word): Unit = TODO("core agent")

    /**
     * Every suspected pair in the indexed collection, exact pairs first, skipping [dismissed] ones.
     * Each unordered pair appears once.
     */
    fun findPairs(dismissed: Set<WordPair> = emptySet()): List<DuplicatePair> = TODO("core agent")
}

data class DuplicateCheckResult(
    val exact: List<ExactDuplicate> = emptyList(),
    val near: List<NearDuplicate> = emptyList(),
) {
    val isExact: Boolean get() = exact.isNotEmpty()
    val isNear: Boolean get() = !isExact && near.isNotEmpty()
    val isClean: Boolean get() = exact.isEmpty() && near.isEmpty()

    companion object {
        val CLEAN = DuplicateCheckResult()
    }
}

/** [matchedForm] is the normalized Polish form both words share. */
data class ExactDuplicate(
    val existing: Word,
    val matchedForm: String,
)

data class NearDuplicate(
    val existing: Word,
    val reasons: Set<NearReason>,
)

enum class NearReason {
    /** Same Polish once diacritics are removed (e.g. "zolw" vs "żółw"). */
    SAME_WITHOUT_DIACRITICS,
    /** Same French meaning (e.g. two Polish words for "la voiture"). */
    SAME_FRENCH_MEANING,
}

enum class DuplicateKind { EXACT, NEAR }

data class DuplicatePair(
    val first: Word,
    val second: Word,
    val kind: DuplicateKind,
    /** Empty for EXACT. */
    val reasons: Set<NearReason> = emptySet(),
) {
    val key: WordPair get() = WordPair.of(first.id, second.id)
}

/** An unordered pair of word ids, stored as (smaller, larger). */
@ConsistentCopyVisibility
data class WordPair private constructor(val lowId: Long, val highId: Long) {
    fun contains(wordId: Long): Boolean = lowId == wordId || highId == wordId

    companion object {
        fun of(a: Long, b: Long): WordPair = if (a <= b) WordPair(a, b) else WordPair(b, a)
    }
}
