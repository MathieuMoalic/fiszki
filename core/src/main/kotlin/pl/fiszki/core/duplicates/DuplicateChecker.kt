package pl.fiszki.core.duplicates

import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordCandidate
import pl.fiszki.core.model.WordKind

/**
 * The one duplicate detector used by manual add/edit, AI proposals, starter-deck seeding and import.
 *
 * EXACT: a normalized Polish form of the candidate (pl, and plPerfective for verbs) equals a
 * normalized Polish form of an existing word. Manual add blocks the save; AI/import hide it.
 * NEAR (not exact): the forms are equal after [TextNormalizer.foldedKey], or the French glosses share a
 * meaning by [TextNormalizer.frenchMeaningKeys] ("parler" and "dire, parler"). The UI warns "Doublon possible ?" but allows saving.
 *
 * Holds an index over the words given at construction; [add] grows it so a batch (AI proposals,
 * import) also catches duplicates within itself. Not thread-safe.
 */
class DuplicateChecker(existing: Collection<Word> = emptyList()) {
    private val wordsById = LinkedHashMap<Long, Word>()
    private val byExactForm = HashMap<String, MutableSet<Long>>()
    private val byFoldedForm = HashMap<String, MutableSet<Long>>()
    private val byFrenchKey = HashMap<String, MutableSet<Long>>()

    init {
        existing.forEach(::add)
    }

    /** @param excludeWordId the word being edited, so it is not reported as its own duplicate. */
    fun check(candidate: WordCandidate, excludeWordId: Long? = null): DuplicateCheckResult {
        val keys = Keys.of(candidate.pl, candidate.plPerfective.takeIf { candidate.kind == WordKind.VERB }, candidate.fr)
        return check(keys) { it != excludeWordId }
    }

    /** Adds [word] to the index (it must have its final id, or a temporary negative one). */
    fun add(word: Word) {
        remove(word.id)
        wordsById[word.id] = word
        val keys = keysOf(word)
        keys.exact.forEach { byExactForm.getOrPut(it) { LinkedHashSet() }.add(word.id) }
        keys.folded.forEach { byFoldedForm.getOrPut(it) { LinkedHashSet() }.add(word.id) }
        keys.french.forEach { byFrenchKey.getOrPut(it) { LinkedHashSet() }.add(word.id) }
    }

    /** Drops [wordId] from the index (no-op when absent). */
    fun remove(wordId: Long) {
        val old = wordsById.remove(wordId) ?: return
        val keys = keysOf(old)
        keys.exact.forEach { byExactForm.removeFrom(it, wordId) }
        keys.folded.forEach { byFoldedForm.removeFrom(it, wordId) }
        keys.french.forEach { byFrenchKey.removeFrom(it, wordId) }
    }

    /**
     * Every suspected pair in the indexed collection, exact pairs first, skipping [dismissed] ones.
     * Each unordered pair appears once, with [DuplicatePair.first] the word with the lower id.
     */
    fun findPairs(dismissed: Set<WordPair> = emptySet()): List<DuplicatePair> {
        val pairs = LinkedHashMap<WordPair, DuplicatePair>()
        for (word in wordsById.values) {
            val result = check(keysOf(word)) { it > word.id }
            for (e in result.exact) {
                val key = WordPair.of(word.id, e.existing.id)
                if (key !in dismissed) pairs[key] = DuplicatePair(word, e.existing, DuplicateKind.EXACT)
            }
            for (n in result.near) {
                val key = WordPair.of(word.id, n.existing.id)
                if (key !in dismissed) pairs[key] = DuplicatePair(word, n.existing, DuplicateKind.NEAR, n.reasons)
            }
        }
        return pairs.values.sortedWith(
            compareBy<DuplicatePair> { it.kind.ordinal }
                .thenBy { TextNormalizer.foldedKey(it.first.pl) }
                .thenBy { it.first.id }
                .thenBy { it.second.id },
        )
    }

    private fun check(keys: Keys, include: (Long) -> Boolean): DuplicateCheckResult {
        val exactIds = LinkedHashMap<Long, String>()
        for (form in keys.exact) {
            byExactForm[form]?.forEach { id -> if (include(id)) exactIds.putIfAbsent(id, form) }
        }
        val nearReasons = LinkedHashMap<Long, MutableSet<NearReason>>()
        for (form in keys.folded) {
            byFoldedForm[form]?.forEach { id ->
                if (include(id) && id !in exactIds) nearReasons.getOrPut(id) { LinkedHashSet() }.add(NearReason.SAME_WITHOUT_DIACRITICS)
            }
        }
        keys.french.forEach { fr ->
            byFrenchKey[fr]?.forEach { id ->
                if (include(id) && id !in exactIds) nearReasons.getOrPut(id) { LinkedHashSet() }.add(NearReason.SAME_FRENCH_MEANING)
            }
        }
        if (exactIds.isEmpty() && nearReasons.isEmpty()) return DuplicateCheckResult.CLEAN
        return DuplicateCheckResult(
            exact = exactIds.map { (id, form) -> ExactDuplicate(wordsById.getValue(id), form) },
            near = nearReasons.map { (id, reasons) -> NearDuplicate(wordsById.getValue(id), reasons) },
        )
    }

    private fun keysOf(word: Word): Keys = Keys.of(word.pl, word.plPerfective.takeIf { word.kind == WordKind.VERB }, word.fr)

    private fun HashMap<String, MutableSet<Long>>.removeFrom(key: String, id: Long) {
        val set = get(key) ?: return
        set.remove(id)
        if (set.isEmpty()) remove(key)
    }

    private class Keys(val exact: Set<String>, val folded: Set<String>, val french: Set<String>) {
        companion object {
            fun of(pl: String, plPerfective: String?, fr: String): Keys {
                val exact = listOfNotNull(pl, plPerfective).map(TextNormalizer::normalize).filter { it.isNotEmpty() }.toSet()
                return Keys(
                    exact = exact,
                    folded = exact.map(TextNormalizer::stripDiacritics).toSet(),
                    french = TextNormalizer.frenchMeaningKeys(fr),
                )
            }
        }
    }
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
