package pl.fiszki.core.words

import pl.fiszki.core.duplicates.TextNormalizer
import pl.fiszki.core.model.WordWithDecks

/**
 * The Polish forms the model is told not to propose. Every word counts, not only the target deck's:
 * a new deck would otherwise get no exclusions and the model would mostly repeat starter words, which
 * the duplicate check then hides. When the collection is larger than [limit], the words most likely
 * to come up for the topic go first: the target deck, then words whose text or deck name shares a
 * word with the topic, then the rest.
 */
object GenerationExclusions {
    fun polishForms(
        words: List<WordWithDecks>,
        topic: String,
        targetDeckId: Long?,
        deckNames: Map<Long, String>,
        limit: Int,
    ): List<String> {
        val topicTokens = tokens(topic)
        val deckMatches = deckNames.filterValues { name -> tokens(name).any { it in topicTokens } }.keys
        fun rank(w: WordWithDecks): Int = when {
            targetDeckId != null && targetDeckId in w.deckIds -> 0
            w.deckIds.any { it in deckMatches } -> 1
            topicTokens.isNotEmpty() && w.word.let { listOfNotNull(it.fr, it.note, it.exampleFr) }
                .any { text -> tokens(text).any { it in topicTokens } } -> 1
            else -> 2
        }
        return words
            .sortedBy(::rank)
            .flatMap { it.word.plForms }
            .distinct()
            .take(limit)
    }

    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

    /** Folded words of 4+ letters: skips articles and prepositions ("à la", "au", "des"). */
    private fun tokens(text: String): Set<String> =
        TextNormalizer.foldedKey(text).split(SEPARATORS).filter { it.length >= MIN_TOKEN }.toSet()

    private const val MIN_TOKEN = 4
}
