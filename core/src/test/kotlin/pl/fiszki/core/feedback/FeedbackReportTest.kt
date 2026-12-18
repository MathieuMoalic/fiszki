package pl.fiszki.core.feedback

import java.net.URI
import java.net.URLDecoder
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedbackReportTest {
    private val context = FeedbackContext(
        appVersion = "1.0 (1)",
        androidVersion = "15 (API 35)",
        device = "Google Pixel 7",
        date = LocalDate.of(2026, 12, 18),
    )

    private fun query(url: String): Map<String, String> =
        URI(url).rawQuery.split("&").associate {
            val (k, v) = it.split("=", limit = 2)
            k to URLDecoder.decode(v, Charsets.UTF_8)
        }

    @Test
    fun `title takes the first non-blank line after the kind prefix`() {
        assertEquals("[Bug] Le bouton plante", FeedbackReport.title(FeedbackKind.BUG, "\n  Le bouton plante \nDétails ici"))
        assertEquals("[Idée]", FeedbackReport.title(FeedbackKind.IDEA, "   "))
    }

    @Test
    fun `long titles are cut with an ellipsis`() {
        val title = FeedbackReport.title(FeedbackKind.CONTENT, "mot ".repeat(40))
        assertTrue(title.length <= FeedbackReport.MAX_TITLE_CHARS, title)
        assertTrue(title.startsWith("[Contenu] mot"))
        assertTrue(title.endsWith("…"))
    }

    @Test
    fun `url opens a new issue with title and body carrying the context`() {
        val url = FeedbackReport.newIssueUrl(
            "https://github.com/MathieuMoalic/fiszki/",
            FeedbackKind.CONTENT,
            "« zamówić » devrait être perfectif & imperfectif ?\nVoir la carte.",
            context,
        )
        assertTrue(url.startsWith("https://github.com/MathieuMoalic/fiszki/issues/new?title="), url)
        assertTrue(!url.contains('+') && !url.contains(' '), "spaces are %20, never + or raw: $url")
        val q = query(url)
        assertEquals("[Contenu] « zamówić » devrait être perfectif & imperfectif ?", q["title"])
        val body = q.getValue("body")
        assertTrue(body.startsWith("« zamówić » devrait être perfectif & imperfectif ?\nVoir la carte."))
        assertTrue("| Version | 1.0 (1) |" in body)
        assertTrue("| Android | 15 (API 35) |" in body)
        assertTrue("| Appareil | Google Pixel 7 |" in body)
        assertTrue("| Date | 2026-12-18 |" in body)
    }

    @Test
    fun `a very long message is truncated but keeps the context`() {
        val url = FeedbackReport.newIssueUrl("https://github.com/o/r", FeedbackKind.BUG, "ł".repeat(20_000), context)
        val encodedBody = url.substringAfter("&body=")
        assertTrue(encodedBody.length <= FeedbackReport.MAX_ENCODED_BODY_CHARS, "${encodedBody.length}")
        val body = query(url).getValue("body")
        assertTrue("[… message tronqué]" in body)
        assertTrue("| Date | 2026-12-18 |" in body)
    }
}
