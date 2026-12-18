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
