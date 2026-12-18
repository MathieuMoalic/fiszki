package pl.fiszki.core.model

enum class WordKind { NOUN, VERB, ADJ, PHRASE, OTHER }

/** Grammatical gender of a noun in the nominative singular. */
enum class Gender { M, F, N }

enum class WordSource { BUILTIN, USER, AI }

/**
 * A Polish word or phrase with its French meaning.
 *
 * For verbs [pl] is the imperfective form and [plPerfective] its perfective partner
 * (null when the verb has no aspect partner). [gender] is only set for nouns.
 * Times are epoch milliseconds. `id == 0` means "not stored yet".
 */
data class Word(
    val id: Long = 0,
    val pl: String,
    val fr: String,
    val kind: WordKind,
    val gender: Gender? = null,
    val plPerfective: String? = null,
    val examplePl: String? = null,
    val exampleFr: String? = null,
    val note: String? = null,
    val source: WordSource = WordSource.USER,
    val builtinKey: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
) {
    /** Every Polish form of this word: the form itself plus the perfective partner for verbs. */
    val plForms: List<String>
        get() = listOfNotNull(pl, plPerfective?.takeIf { kind == WordKind.VERB && it.isNotBlank() })

    /** "robić / zrobić" for aspect pairs, [pl] otherwise. */
    val plDisplay: String
        get() = plForms.joinToString(" / ")

    fun toCandidate(): WordCandidate = WordCandidate(pl = pl, fr = fr, kind = kind, plPerfective = plPerfective)
}

/** The fields duplicate detection looks at, for a word that may not be stored yet. */
data class WordCandidate(
    val pl: String,
    val fr: String,
    val kind: WordKind = WordKind.OTHER,
    val plPerfective: String? = null,
)

data class WordWithDecks(
    val word: Word,
    val deckIds: Set<Long>,
)
