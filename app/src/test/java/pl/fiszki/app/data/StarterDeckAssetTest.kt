package pl.fiszki.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.app.data.starter.StarterDeckAsset
import pl.fiszki.core.duplicates.DuplicateChecker
import pl.fiszki.core.duplicates.TextNormalizer
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.starter.StarterDeck

/** Structural checks on the bundled starter deck, so a content mistake fails the build, not the seeding. */
@RunWith(AndroidJUnit4::class)
class StarterDeckAssetTest {
    private val bundled: StarterDeck =
        StarterDeckAsset(ApplicationProvider.getApplicationContext<Context>().assets).load()

    @Test
    fun testAssetsParse() {
        val v1 = StarterDeckAsset { resourceText("data/starter_deck_v1.json").byteInputStream() }.load()
        assertEquals(1, v1.version)
        assertEquals(6, v1.words.size)
        assertEquals("zrobić", v1.words.single { it.key == "robić" }.plPerfective)
    }

    @Test
    fun versionIsReadFromTheHeadWithoutParsingTheWords() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(bundled.version, StarterDeckAsset(context.assets).version())
        var bytesRead = 0
        val counting = StarterDeckAsset {
            object : java.io.FilterInputStream(context.assets.open(StarterDeckAsset.DEFAULT_PATH)) {
                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) bytesRead += it }
            }
        }
        assertEquals(bundled.version, counting.version())
        assertTrue("read $bytesRead bytes", bytesRead <= 256)
        val oddLayout = StarterDeckAsset { """{"decks":[],"words":[],"version":7}""".byteInputStream() }
        assertEquals(7, oddLayout.version())
    }

    @Test
    fun frenchPromptsNeverContainTheirPolishAnswer() {
        val leaks = bundled.words.filter { w ->
            val fr = TextNormalizer.foldedKey(w.fr)
            listOfNotNull(w.pl, w.plPerfective).any { form ->
                TextNormalizer.foldedKey(form).split(' ').filter { it.length >= 4 }
                    .any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(fr) }
            }
        }.map { "${it.pl} -> ${it.fr}" }
        assertTrue("FR→PL prompts give the answer away: $leaks", leaks.isEmpty())
    }

    @Test
    fun nounTranslationsCarryAFrenchArticle() {
        val exceptions = setOf("północ", "południe")
        val missing = bundled.words.filter { it.kind == WordKind.NOUN && it.pl !in exceptions }
            .filterNot { Regex("^(le|la|les|l')\\s?", RegexOption.IGNORE_CASE).containsMatchIn(it.fr) }
            .map { "${it.pl} -> ${it.fr}" }
        assertTrue("nouns without article: $missing", missing.isEmpty())
    }

    @Test
    fun grammarNotesNameCasesInFrench() {
        val polish = Regex("\\b(biernik|dopełniacz|celownik|narzędnik|miejscownik|acc\\.|instr\\.)", RegexOption.IGNORE_CASE)
        val bad = bundled.words.filter { polish.containsMatchIn(it.note.orEmpty()) }.map { "${it.pl}: ${it.note}" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun notesAreSentencesInOneStyle() {
        val bad = bundled.words.mapNotNull { w -> w.note?.let { w.pl to it } }.filter { (_, note) ->
            val first = note.first()
            (first.isLetter() && !first.isUpperCase()) ||
                !note.trimEnd().let { it.endsWith('.') || it.endsWith('!') || it.endsWith('?') } ||
                Regex("\\. \\p{Ll}").containsMatchIn(note)
        }.map { (pl, note) -> "$pl: $note" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun sizeAndVerbPairsMatchTheSpec() {
        assertTrue("about 400-500 words: ${bundled.words.size}", bundled.words.size in 400..500)
        val pairs = bundled.words.count { it.kind == WordKind.VERB && it.plPerfective != null }
        assertTrue("about 80 verb aspect pairs: $pairs", pairs in 70..90)
    }

    @Test
    fun bundledAssetIsStructurallyValid() {
        assertTrue("the bundled deck must be built (scripts/build_starter_deck.py)", bundled.version >= 1)
        assertTrue("starter deck too small: ${bundled.words.size}", bundled.words.size >= 400)
        val deckIds = bundled.decks.map { it.id }
        assertEquals("duplicate deck ids", deckIds.size, deckIds.toSet().size)
        assertTrue("blank deck name", bundled.decks.all { it.name.isNotBlank() && it.id.isNotBlank() })
        val keys = bundled.words.map { it.key }
        assertEquals("duplicate word keys: ${keys.groupBy { it }.filterValues { it.size > 1 }.keys}", keys.size, keys.toSet().size)

        val problems = bundled.words.flatMap { w ->
            buildList {
                if (w.pl.isBlank() || w.fr.isBlank()) add("${w.key}: blank pl/fr")
                if (w.decks.isEmpty()) add("${w.key}: in no deck")
                w.decks.filterNot { it in deckIds }.forEach { add("${w.key}: unknown deck $it") }
                if (w.kind == WordKind.NOUN && w.gender == null) add("${w.key}: noun without gender")
                if (w.kind != WordKind.NOUN && w.gender != null) add("${w.key}: gender on a ${w.kind}")
                if (w.kind != WordKind.VERB && w.plPerfective != null) add("${w.key}: perfective on a ${w.kind}")
                if ((w.examplePl.isNullOrBlank()) != (w.exampleFr.isNullOrBlank())) add("${w.key}: half an example")
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun bundledKeysAreNormalizedPolishAndThereAreNoExactDuplicates() = run {
        val badKeys = bundled.words.filter { it.key != TextNormalizer.normalize(it.pl) }.map { "${it.key} vs ${it.pl}" }
        assertTrue("keys must be normalize(pl): $badKeys", badKeys.isEmpty())

        val checker = DuplicateChecker()
        val exact = bundled.words.mapIndexedNotNull { i, w ->
            val word = Word(id = -(i + 1L), pl = w.pl, fr = w.fr, kind = w.kind, gender = w.gender, plPerfective = w.plPerfective)
            val result = checker.check(word.toCandidate())
            checker.add(word)
            result.exact.takeIf { it.isNotEmpty() }?.let { "${w.pl} = ${it.first().existing.pl}" }
        }
        assertTrue("exact duplicates inside the starter deck: $exact", exact.isEmpty())
    }
}
