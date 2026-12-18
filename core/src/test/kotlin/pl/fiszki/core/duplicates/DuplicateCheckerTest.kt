package pl.fiszki.core.duplicates

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordCandidate
import pl.fiszki.core.model.WordKind

class DuplicateCheckerTest {
    private val kawa = Word(id = 1, pl = "kawa", fr = "le café", kind = WordKind.NOUN)
    private val robic = Word(id = 2, pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić")
    private val zolw = Word(id = 3, pl = "żółw", fr = "la tortue", kind = WordKind.NOUN)
    private val samochod = Word(id = 4, pl = "samochód", fr = "la voiture", kind = WordKind.NOUN)
    private val lyzka = Word(id = 5, pl = "łyżka", fr = "la cuillère", kind = WordKind.NOUN)
    private val ubierac = Word(id = 6, pl = "ubierać się", fr = "s'habiller", kind = WordKind.VERB, plPerfective = "ubrać się")
    private val checker = DuplicateChecker(listOf(kawa, robic, zolw, samochod, lyzka, ubierac))

    private fun noun(pl: String, fr: String) = WordCandidate(pl = pl, fr = fr, kind = WordKind.NOUN)

    @Test
    fun `exact on normalized pl`() {
        val r = checker.check(noun("  Kawa! ", "le moka"))
        assertTrue(r.isExact)
        assertEquals(listOf(kawa), r.exact.map { it.existing })
        assertEquals("kawa", r.exact.single().matchedForm)
        assertTrue(r.near.isEmpty(), "an exact match is not also near")
    }

    @Test
    fun `verbs match on either aspect of either word`() {
        fun verb(pl: String, perf: String?) = WordCandidate(pl, "fabriquer", WordKind.VERB, perf)
        assertEquals("zrobić", checker.check(verb("zrobić", null)).exact.single().matchedForm)
        assertEquals("robić", checker.check(verb("robić", null)).exact.single().matchedForm)
        assertEquals("zrobić", checker.check(verb("wyrabiać", "zrobić")).exact.single().matchedForm)
        assertTrue(checker.check(WordCandidate("zrobić", "x", WordKind.NOUN)).isExact, "a noun equal to an existing perfective is exact")
    }

    @Test
    fun `perfective of a non verb candidate is ignored`() {
        val r = checker.check(WordCandidate("coś", "quelque chose", WordKind.OTHER, plPerfective = "zrobić"))
        assertTrue(r.isClean)
    }

    @Test
    fun `missing diacritics is near not exact`() {
        val r = checker.check(noun("zolw", "la tortue de mer"))
        assertTrue(r.isNear)
        assertEquals(zolw, r.near.single().existing)
        assertEquals(setOf(NearReason.SAME_WITHOUT_DIACRITICS), r.near.single().reasons)
    }

    @Test
    fun `l without stroke is near`() {
        val r = checker.check(noun("lyzka", "la petite cuillère"))
        assertEquals(listOf(lyzka), r.near.map { it.existing })
    }

    @Test
    fun `same french meaning ignoring articles is near`() {
        val r = checker.check(noun("auto", "une voiture"))
        assertTrue(r.isNear)
        assertEquals(samochod, r.near.single().existing)
        assertEquals(setOf(NearReason.SAME_FRENCH_MEANING), r.near.single().reasons)
        assertEquals(listOf(ubierac), checker.check(WordCandidate("przebierać się", "S’habiller", WordKind.VERB)).near.map { it.existing })
        assertEquals(listOf(ubierac), checker.check(WordCandidate("przebierać", "habiller", WordKind.VERB)).near.map { it.existing })
    }

    @Test
    fun `a meaning inside a list or before a qualifier is near`() {
        val mowic = Word(id = 20, pl = "mówić", fr = "dire, parler", kind = WordKind.VERB, plPerfective = "powiedzieć")
        val kolacja = Word(id = 21, pl = "kolacja", fr = "le dîner (repas du soir)", kind = WordKind.NOUN)
        val c = DuplicateChecker(listOf(mowic, kolacja))

        assertEquals(listOf(mowic), c.check(WordCandidate("gadać", "parler", WordKind.VERB)).near.map { it.existing })
        assertEquals(listOf(kolacja), c.check(noun("obiad wieczorny", "Le dîner")).near.map { it.existing })
        assertEquals(listOf(mowic), c.check(WordCandidate("rzec", "dire ; affirmer", WordKind.VERB)).near.map { it.existing })
        assertTrue(c.check(noun("rozmowa", "la parole")).isClean)
        assertTrue(c.findPairs().isEmpty())
        c.add(Word(id = 22, pl = "gadać", fr = "parler", kind = WordKind.VERB))
        assertEquals(listOf(WordPair.of(20, 22)), c.findPairs().map { it.key }, "the Doublons screen sees it too")
    }

    @Test
    fun `both near reasons are reported together`() {
        val r = checker.check(noun("zółw", "tortue"))
        assertEquals(setOf(NearReason.SAME_WITHOUT_DIACRITICS, NearReason.SAME_FRENCH_MEANING), r.near.single().reasons)
    }

    @Test
    fun `exclude the edited word`() {
        assertTrue(checker.check(kawa.toCandidate(), excludeWordId = kawa.id).isClean)
        assertTrue(checker.check(robic.toCandidate(), excludeWordId = robic.id).isClean)
    }

    @Test
    fun `blank french never matches blank french`() {
        val c = DuplicateChecker(listOf(Word(id = 1, pl = "a", fr = "  ", kind = WordKind.OTHER)))
        assertTrue(c.check(WordCandidate("b", "", WordKind.OTHER)).isClean)
    }

    @Test
    fun `add grows the index and replaces an updated word`() {
        val c = DuplicateChecker()
        c.add(Word(id = -1, pl = "pies", fr = "le chien", kind = WordKind.NOUN))
        assertTrue(c.check(noun("pies", "x")).isExact)
        c.add(Word(id = -1, pl = "kot", fr = "le chat", kind = WordKind.NOUN))
        assertTrue(c.check(noun("pies", "x")).isClean, "old forms of a re-added word are forgotten")
        assertTrue(c.check(noun("kot", "x")).isExact)
        c.remove(-1)
        assertTrue(c.check(noun("kot", "x")).isClean)
    }

    @Test
    fun `find pairs lists each pair once, exact first, skipping dismissed`() {
        val words = listOf(
            kawa,
            Word(id = 10, pl = "Kawa", fr = "le café noir", kind = WordKind.NOUN),
            zolw,
            Word(id = 11, pl = "zolw", fr = "tortue", kind = WordKind.NOUN),
            samochod,
            Word(id = 12, pl = "auto", fr = "la voiture", kind = WordKind.NOUN),
            robic,
            Word(id = 13, pl = "zrobić", fr = "réaliser", kind = WordKind.VERB),
        )
        val pairs = DuplicateChecker(words).findPairs()
        assertEquals(
            listOf(
                Triple(1L, 10L, DuplicateKind.EXACT),
                Triple(2L, 13L, DuplicateKind.EXACT),
                Triple(4L, 12L, DuplicateKind.NEAR),
                Triple(3L, 11L, DuplicateKind.NEAR),
            ),
            pairs.map { Triple(it.first.id, it.second.id, it.kind) },
        )
        assertEquals(setOf(NearReason.SAME_WITHOUT_DIACRITICS, NearReason.SAME_FRENCH_MEANING), pairs.last().reasons)

        val filtered = DuplicateChecker(words).findPairs(setOf(WordPair.of(10, 1), WordPair.of(3, 11)))
        assertEquals(listOf(WordPair.of(2, 13), WordPair.of(4, 12)), filtered.map { it.key })
    }

    @Test
    fun `three way duplicates give every pair`() {
        val words = (1L..3L).map { Word(id = it, pl = "dom", fr = "maison $it", kind = WordKind.NOUN) }
        assertEquals(
            setOf(WordPair.of(1, 2), WordPair.of(1, 3), WordPair.of(2, 3)),
            DuplicateChecker(words).findPairs().map { it.key }.toSet(),
        )
    }
}
