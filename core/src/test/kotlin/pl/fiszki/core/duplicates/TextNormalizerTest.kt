package pl.fiszki.core.duplicates

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class TextNormalizerTest {

    @ParameterizedTest(name = "normalize({0}) = {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "'  Kawa! '|kawa",
            "«dom»|dom",
            "ŻÓŁW|żółw",
            "'Dzień   dobry'|dzień dobry",
            "'Jak się masz?'|jak się masz",
            "'(robić)'|robić",
            "'...'|''",
            "'l’eau'|l'eau",
            "'  '|''",
        ],
    )
    fun normalize(input: String, expected: String) {
        assertEquals(expected, TextNormalizer.normalize(input))
    }

    @Test
    fun `normalize applies NFC so composed and decomposed forms match`() {
        val decomposed = "z\u0307o\u0301\u0142w"
        assertEquals("żółw", TextNormalizer.normalize(decomposed))
        assertEquals(TextNormalizer.normalize("żółw"), TextNormalizer.normalize(decomposed))
    }

    @Test
    fun `normalize collapses tabs newlines and no-break spaces`() {
        assertEquals("pan młody", TextNormalizer.normalize("pan\t\n młody"))
        assertEquals("le café", TextNormalizer.normalize("le\u00A0café"))
        assertEquals("le café", TextNormalizer.normalize("le\u202Fcafé"))
    }

    @Test
    fun `strip diacritics covers every Polish letter`() {
        assertEquals("acelnoszz", TextNormalizer.stripDiacritics("ąćęłńóśźż"))
        assertEquals("ACELNOSZZ", TextNormalizer.stripDiacritics("ĄĆĘŁŃÓŚŹŻ"))
        assertEquals("eleve coeur", TextNormalizer.stripDiacritics("élève cœur"))
    }

    @Test
    fun `l with stroke folds to l`() {
        assertEquals("lzka", TextNormalizer.foldedKey("Łżka"))
        assertEquals(TextNormalizer.foldedKey("łyżka"), TextNormalizer.foldedKey("lyzka"))
    }

    @ParameterizedTest(name = "frenchMeaningKey({0}) = {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "la maison|maison",
            "Le chien|chien",
            "les gens|gens",
            "un livre|livre",
            "une table|table",
            "l'eau|eau",
            "L’eau|eau",
            "s'habiller|habiller",
            "se laver|laver",
            "la|la",
            "lever|lever",
            "laver|laver",
            "sel|sel",
            "unité|unité",
            "le se|se",
        ],
    )
    fun frenchMeaningKey(input: String, expected: String) {
        assertEquals(expected, TextNormalizer.frenchMeaningKey(input))
    }

    @Test
    fun `french meaning keys split lists and drop qualifiers`() {
        assertEquals(setOf("dire, parler", "dire", "parler"), TextNormalizer.frenchMeaningKeys("dire, parler"))
        assertEquals(setOf(TextNormalizer.frenchMeaningKey("le dîner (repas du soir)"), "dîner"), TextNormalizer.frenchMeaningKeys("le dîner (repas du soir)"))
        assertEquals(setOf("rester ; devenir", "rester", "devenir"), TextNormalizer.frenchMeaningKeys("rester ; devenir"))
        assertEquals(setOf("habiller"), TextNormalizer.frenchMeaningKeys("s'habiller"))
        assertEquals(emptySet(), TextNormalizer.frenchMeaningKeys("  "))
    }

    @Test
    fun `search is diacritic and case insensitive across both aspects and french`() {
        assertTrue(TextNormalizer.matchesSearch("zolw", "żółw", null, "la tortue"))
        assertTrue(TextNormalizer.matchesSearch("ŻÓŁ", "żółw", null, "la tortue"))
        assertTrue(TextNormalizer.matchesSearch("zrob", "robić", "zrobić", "faire"))
        assertTrue(TextNormalizer.matchesSearch("tortue", "żółw", null, "la tortue"))
        assertTrue(TextNormalizer.matchesSearch("eleve", "uczeń", null, "l'élève"))
        assertTrue(TextNormalizer.matchesSearch("  ", "dom", null, "maison"))
        assertFalse(TextNormalizer.matchesSearch("kot", "pies", null, "le chien"))
    }
}
