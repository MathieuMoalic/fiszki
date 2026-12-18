package pl.fiszki.core.feedback

import java.net.URLEncoder
import java.time.LocalDate

enum class FeedbackKind(val titlePrefix: String) {
    BUG("[Bug]"),
    IDEA("[Idée]"),
    CONTENT("[Contenu]"),
}

data class FeedbackContext(
    val appVersion: String,
    val androidVersion: String,
    val device: String,
    val date: LocalDate,
)

object FeedbackReport {
    const val MAX_TITLE_CHARS = 72

    // Browsers and GitHub start failing on URLs past ~8 KB; the cap leaves room for the encoded title.
    const val MAX_ENCODED_BODY_CHARS = 6000

    fun title(kind: FeedbackKind, text: String): String {
        val firstLine = text.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val room = MAX_TITLE_CHARS - kind.titlePrefix.length - 1
        val shown = if (firstLine.length > room) firstLine.take(room - 1).trimEnd() + "…" else firstLine
        return if (shown.isEmpty()) kind.titlePrefix else "${kind.titlePrefix} $shown"
    }

    fun body(text: String, context: FeedbackContext): String = buildString {
        append(text.trim())
        append("\n\n---\n")
        append("| | |\n|---|---|\n")
        append("| Version | ${context.appVersion} |\n")
        append("| Android | ${context.androidVersion} |\n")
        append("| Appareil | ${context.device} |\n")
        append("| Date | ${context.date} |\n")
    }

    fun newIssueUrl(repoUrl: String, kind: FeedbackKind, text: String, context: FeedbackContext): String {
        val fullBody = body(text, context)
        var encodedBody = encode(fullBody)
        if (encodedBody.length > MAX_ENCODED_BODY_CHARS) {
            val marker = "\n\n[… message tronqué]"
            var keep = text.trim()
            while (keep.isNotEmpty() && encodedBody.length > MAX_ENCODED_BODY_CHARS) {
                keep = keep.dropLast(maxOf(1, keep.length / 10))
                encodedBody = encode(body(keep + marker, context))
            }
        }
        return "${repoUrl.trimEnd('/')}/issues/new?title=${encode(title(kind, text))}&body=$encodedBody"
    }

    private fun encode(s: String): String = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
}
