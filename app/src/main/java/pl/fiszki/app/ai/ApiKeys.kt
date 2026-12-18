package pl.fiszki.app.ai

/**
 * A pasted API key often carries invisible characters (a zero-width space or soft hyphen from a web
 * page, a line break from a password manager). They are never part of a real key, and OkHttp throws
 * on any of them in a header, so they are removed before the key is stored or sent.
 */
object ApiKeys {
    private val INVISIBLE = Regex("[\\s\\p{Z}\\p{Cf}\\p{Cc}]")

    fun clean(raw: String?): String = raw.orEmpty().replace(INVISIBLE, "")

    /** True when every character can go into an HTTP header as is (printable ASCII, no space). */
    fun isValid(cleaned: String): Boolean = cleaned.isNotEmpty() && cleaned.all { it.code in 0x21..0x7E }
}
