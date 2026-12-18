package pl.fiszki.core.duplicates

/** Text keys for duplicate detection and search. All functions are pure and null-safe on blanks. */
object TextNormalizer {
    /**
     * Unicode NFC, lowercase with the Polish locale, trimmed, internal whitespace collapsed to one
     * space, surrounding punctuation stripped ("  Kawa! " -> "kawa", "«dom»" -> "dom").
     */
    fun normalize(text: String): String = TODO("core agent")

    /** Removes Polish (and other Latin) diacritics: ą->a, ć->c, ę->e, ł->l, ń->n, ó->o, ś->s, ź->z, ż->z. */
    fun stripDiacritics(text: String): String = TODO("core agent")

    /** normalize + stripDiacritics: the near-duplicate key for Polish, and the search key. */
    fun foldedKey(text: String): String = TODO("core agent")

    /**
     * French meaning key: normalize, then drop a leading article (le, la, l', les, un, une) and a
     * leading reflexive "se " / "s'" ("la maison" -> "maison", "s'habiller" -> "habiller").
     */
    fun frenchMeaningKey(text: String): String = TODO("core agent")

    /** True when [query] (folded) is contained in the folded Polish forms or French of the word. */
    fun matchesSearch(query: String, pl: String, plPerfective: String?, fr: String): Boolean = TODO("core agent")
}
