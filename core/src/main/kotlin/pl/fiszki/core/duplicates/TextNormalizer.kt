package pl.fiszki.core.duplicates

import java.text.Normalizer
import java.util.Locale

/** Text keys for duplicate detection and search. All functions are pure and null-safe on blanks. */
object TextNormalizer {
    private val POLISH = Locale.forLanguageTag("pl-PL")

    /** \s misses the no-break spaces French text is full of (U+00A0, U+202F). */
    private val WHITESPACE = Regex("[\\s\\p{Z}]+")
    private val COMBINING_MARKS = Regex("\\p{Mn}+")

    private val APOSTROPHES = charArrayOf('\u2019', '\u2018', '\u02BC', '\u00B4', '`')

    /** Letters NFD does not decompose into base + combining mark. */
    private val SPECIAL_FOLDS = mapOf(
        'ł' to "l", 'Ł' to "L", 'đ' to "d", 'Đ' to "D", 'ø' to "o", 'Ø' to "O",
        'œ' to "oe", 'Œ' to "OE", 'æ' to "ae", 'Æ' to "AE", 'ß' to "ss",
    )

    private val FRENCH_ARTICLES = listOf("les ", "le ", "la ", "une ", "un ", "l'")
    private val FRENCH_REFLEXIVES = listOf("se ", "s'")
    private val QUALIFIERS = Regex("\\([^)]*\\)|\\[[^\\]]*]")
    private val MEANING_SEPARATORS = charArrayOf(',', ';', '/')

    /**
     * Unicode NFC, lowercase with the Polish locale, trimmed, internal whitespace collapsed to one
     * space, surrounding punctuation stripped ("  Kawa! " -> "kawa", "«dom»" -> "dom").
     * Typographic apostrophes become "'" so "l’eau" and "l'eau" match.
     */
    fun normalize(text: String): String {
        if (text.isEmpty()) return ""
        var s = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(POLISH)
        for (c in APOSTROPHES) s = s.replace(c, '\'')
        s = s.replace(WHITESPACE, " ")
        return s.trim { !it.isLetterOrDigit() }
    }

    /**
     * Removes Polish (and other Latin) diacritics: ą->a, ć->c, ę->e, ł->l, ń->n, ó->o, ś->s, ź->z, ż->z.
     * Also unfolds ligatures (œ->oe, æ->ae) so French search finds "coeur" for "cœur".
     */
    fun stripDiacritics(text: String): String {
        if (text.isEmpty()) return ""
        val unfolded = buildString(text.length) {
            for (c in text) append(SPECIAL_FOLDS[c] ?: c)
        }
        return Normalizer.normalize(unfolded, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .let { Normalizer.normalize(it, Normalizer.Form.NFC) }
    }

    /** normalize + stripDiacritics: the near-duplicate key for Polish, and the search key. */
    fun foldedKey(text: String): String = stripDiacritics(normalize(text))

    /**
     * French meaning key: normalize, then drop a leading article (le, la, l', les, un, une) and a
     * leading reflexive "se " / "s'" ("la maison" -> "maison", "s'habiller" -> "habiller").
     * A text that is only an article ("la") is kept as is.
     */
    fun frenchMeaningKey(text: String): String {
        var s = normalize(text)
        s = dropPrefix(s, FRENCH_ARTICLES)
        s = dropPrefix(s, FRENCH_REFLEXIVES)
        return s
    }

    /**
     * Every French meaning key of a gloss: the whole one, then each meaning of a list once
     * parenthesised qualifiers are dropped. "dire, parler" -> {"dire, parler", "dire", "parler"};
     * "le dîner (repas du soir)" -> {"dîner (repas du soir", "dîner"}. Two words share a meaning
     * when any of their keys match.
     */
    fun frenchMeaningKeys(text: String): Set<String> {
        val whole = frenchMeaningKey(text)
        if (whole.isEmpty()) return emptySet()
        val keys = LinkedHashSet<String>()
        keys += whole
        text.replace(QUALIFIERS, " ").split(*MEANING_SEPARATORS)
            .map(::frenchMeaningKey)
            .filterTo(keys) { it.isNotEmpty() }
        return keys
    }

    /** True when [query] (folded) is contained in the folded Polish forms or French of the word. */
    fun matchesSearch(query: String, pl: String, plPerfective: String?, fr: String): Boolean {
        val q = foldedKey(query)
        if (q.isEmpty()) return true
        return foldedKey(pl).contains(q) ||
            (plPerfective != null && foldedKey(plPerfective).contains(q)) ||
            foldedKey(fr).contains(q)
    }

    private fun dropPrefix(s: String, prefixes: List<String>): String {
        for (p in prefixes) {
            if (s.length > p.length && s.startsWith(p)) {
                return s.substring(p.length).trimStart()
            }
        }
        return s
    }
}
