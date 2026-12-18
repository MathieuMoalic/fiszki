package pl.fiszki.core.text

/**
 * French puts a space before ? ! ; : and inside « »; with a plain space a line can break there and
 * leave the mark alone at the start of the next line. These become no-break spaces: narrow before
 * ? ! ; (U+202F), regular before : and inside guillemets (U+00A0). Same rule as
 * scripts/build_starter_deck.py, for text typed by the user or written by the AI.
 */
object FrenchTypography {
    private val beforeHigh = Regex(" +([?!;])")
    private val beforeColon = Regex(" +:")
    private val afterOpening = Regex("« +")
    private val beforeClosing = Regex(" +»")

    fun apply(text: String): String {
        if (text.indexOf(' ') < 0) return text
        return text
            .replace(beforeHigh, "\u202F$1")
            .replace(beforeColon, "\u00A0:")
            .replace(afterOpening, "«\u00A0")
            .replace(beforeClosing, "\u00A0»")
    }
}
