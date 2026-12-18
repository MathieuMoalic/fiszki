package pl.fiszki.core.text

import kotlin.test.Test
import kotlin.test.assertEquals

class FrenchTypographyTest {
    @Test
    fun `spaces next to French punctuation no longer break`() {
        assertEquals("Supprimer «\u00A0kawa\u00A0»\u202F?", FrenchTypography.apply("Supprimer « kawa » ?"))
        assertEquals("Astuce\u00A0: lek\u202F; lęk\u202F!", FrenchTypography.apply("Astuce : lek ; lęk !"))
        assertEquals("déjà\u00A0: oui", FrenchTypography.apply("déjà\u00A0: oui"), "already fine")
    }

    @Test
    fun `other spaces and text without spaces are left alone`() {
        assertEquals("le café, la maison", FrenchTypography.apply("le café, la maison"))
        assertEquals("https://x.test/a?b=1", FrenchTypography.apply("https://x.test/a?b=1"))
        assertEquals("Ça va?", FrenchTypography.apply("Ça va?"))
    }
}
