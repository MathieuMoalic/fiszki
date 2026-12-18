package pl.fiszki.core.words

import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiCardProposal

/** The field rules every save path applies (manual, AI, starter deck, import). */
object WordSanitizer {
    /**
     * Trims every text field and turns blank optional ones into null; drops plPerfective for
     * non-verbs and gender for non-nouns. [Word.pl] and [Word.fr] are only trimmed.
     */
    fun clean(word: Word): Word = word.copy(
        pl = word.pl.trim(),
        fr = word.fr.trim(),
        gender = word.gender.takeIf { word.kind == WordKind.NOUN },
        plPerfective = word.plPerfective.cleanOptional().takeIf { word.kind == WordKind.VERB },
        examplePl = word.examplePl.cleanOptional(),
        exampleFr = word.exampleFr.cleanOptional(),
        note = word.note.cleanOptional(),
    )

    fun clean(proposal: AiCardProposal): AiCardProposal = proposal.copy(
        pl = proposal.pl.trim(),
        fr = proposal.fr.trim(),
        gender = proposal.gender.takeIf { proposal.kind == WordKind.NOUN },
        plPerfective = proposal.plPerfective.cleanOptional().takeIf { proposal.kind == WordKind.VERB },
        examplePl = proposal.examplePl.cleanOptional(),
        exampleFr = proposal.exampleFr.cleanOptional(),
        note = proposal.note.cleanOptional(),
    )

    fun isComplete(word: Word): Boolean = word.pl.isNotBlank() && word.fr.isNotBlank()

    private fun String?.cleanOptional(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
