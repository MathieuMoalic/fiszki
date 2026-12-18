package pl.fiszki.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.core.backup.BackupService
import pl.fiszki.core.backup.ImportMode
import pl.fiszki.core.duplicates.DuplicateKind
import pl.fiszki.core.duplicates.DuplicateService
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.starter.StarterDeck
import pl.fiszki.core.starter.StarterDeckSeeder
import pl.fiszki.core.study.NextCard
import pl.fiszki.core.study.StudySession

/**
 * The :core services running on the Room adapters: checks the SQL constraints (unique card per
 * direction, cascades, foreign keys) agree with what the services do inside their transactions.
 */
@RunWith(AndroidJUnit4::class)
class CoreIntegrationTest {
    private val h = DataTestHarness()

    @After fun tearDown() = h.close()

    private val seeder get() = StarterDeckSeeder(h.words, h.decks, h.cards, h.settings, h.dismissals, h.transactions, h.clock)
    private fun backup(of: DataTestHarness = h) = BackupService(
        of.words, of.decks, of.cards, of.logs, of.dismissals, of.settings, of.transactions, of.clock,
    )
    private val duplicates get() = DuplicateService(h.words, h.cards, h.logs, h.dismissals, h.transactions)
    private val v1 get() = StarterDeck.parse(resourceText("data/starter_deck_v1.json"))
    private val v2 get() = StarterDeck.parse(resourceText("data/starter_deck_v2.json"))

    @Test
    fun seedingCreatesDecksWordsAndCardPairs() = runTest {
        run {
            val result = seeder.seedIfNeeded(v1)
            assertTrue(result.seeded)
            assertEquals(6, result.wordsInserted)
            assertEquals(2, result.decksCreated)
        }
        assertEquals(1, h.settings.getSeededStarterVersion())
        val travail = requireNotNull(h.decks.findByBuiltinKey("travail"))
        val quotidien = requireNotNull(h.decks.findByBuiltinKey("quotidien"))
        assertEquals("Travail & bureau", travail.name)
        assertTrue(travail.builtin)

        val robic = requireNotNull(h.words.findByBuiltinKey("robić"))
        assertEquals("zrobić", robic.plPerfective)
        assertEquals(WordSource.BUILTIN, robic.source)
        assertEquals(setOf(travail.id, quotidien.id), h.words.getDeckIds(robic.id))
        val robicCards = h.cards.getCardsForWord(robic.id).associateBy { it.direction }
        assertEquals(CardStatus.ACTIVE, robicCards.getValue(Direction.PL_FR).status)
        assertEquals(CardStatus.LOCKED, robicCards.getValue(Direction.FR_PL).status)
        assertEquals(12, h.cards.getAllCards().size)
        assertEquals(6, h.cards.getActiveCards(DeckSelection.All).size)
        assertEquals(4, h.cards.getActiveCards(DeckSelection.Some(setOf(travail.id))).size)
    }

    @Test
    fun seedingIsIdempotentAndNeverTouchesProgressOrEdits() = runTest {
        run { seeder.seedIfNeeded(v1) }
        val travail = h.decks.findByBuiltinKey("travail")!!
        h.decks.rename(travail.id, "Boulot")
        val kawa = h.words.findByBuiltinKey("kawa")!!
        h.words.update(kawa.copy(fr = "un café", note = "ma note", updatedAt = kawa.createdAt + 1))
        val reviewed = h.card(kawa.id, Direction.PL_FR).copy(
            state = FsrsState.REVIEW, stability = 12.0, difficulty = 4.0, reps = 3, scheduledDays = 9, lastReview = h.clock.now,
        )
        h.cards.update(reviewed)
        h.logs.insert(h.log(reviewed.id, h.clock.now))
        val before = h.words.getAllWords().size

        val again = run { seeder.seedIfNeeded(v1) }
        assertFalse(again.seeded)
        assertEquals(before, h.words.getAllWords().size)

        val herbataByUser = h.addWord("Herbata", "le thé")
        val result = run { seeder.seedIfNeeded(v2) }
        assertTrue(result.seeded)
        assertEquals(2, result.wordsInserted)
        assertEquals(1, result.wordsAttachedToExisting)
        assertEquals(1, result.decksCreated)
        assertEquals(2, h.settings.getSeededStarterVersion())

        assertEquals("Boulot", h.decks.getDeck(travail.id)!!.name)
        assertEquals(1, h.decks.getDecks().count { it.builtinKey == "travail" })
        assertEquals(kawa.copy(fr = "un café", note = "ma note", updatedAt = kawa.createdAt + 1), h.words.getWord(kawa.id))
        assertEquals(reviewed, h.card(kawa.id, Direction.PL_FR))
        assertEquals(1, h.logs.getForCard(reviewed.id).size)

        val herbata = h.words.getWord(herbataByUser)!!
        assertEquals(WordSource.USER, herbata.source)
        assertEquals(1, h.words.getAllWords().count { it.pl.equals("herbata", ignoreCase = true) })
        val cuisine = h.decks.findByBuiltinKey("cuisine")!!
        val quotidien = h.decks.findByBuiltinKey("quotidien")!!
        assertEquals(setOf(quotidien.id, cuisine.id), h.words.getDeckIds(herbataByUser))
        assertEquals(before + 3, h.words.getAllWords().size)

        assertFalse(run { seeder.seedIfNeeded(v2) }.seeded)
        assertEquals(before + 3, h.words.getAllWords().size)
    }

    @Test
    fun backupReplaceRestoresEverythingWithIds() = runTest {
        val food = h.addDeck("Nourriture")
        val cafe = h.addDeck("Café", builtinKey = "cafe")
        val kawa = h.addWord("kawa", "le café", decks = setOf(food, cafe))
        val robic = h.addWord("robić", "faire", kind = pl.fiszki.core.model.WordKind.VERB, plPerfective = "zrobić")
        h.addWord("kot", "le chat", decks = setOf(food))
        val card = h.card(kawa, Direction.PL_FR).copy(state = FsrsState.REVIEW, stability = 4.2, difficulty = 5.5, reps = 2, scheduledDays = 4)
        h.cards.update(card)
        h.logs.insert(listOf(h.log(card.id, h.clock.now - 1000, FsrsState.NEW), h.log(card.id, h.clock.now)))
        h.dismissals.dismiss(pl.fiszki.core.duplicates.WordPair.of(kawa, robic))
        h.settings.updateStudySettings { it.copy(newPerDay = 25, handoverDays = 9) }
        h.settings.updateAiSettings("https://llm.example/v1", "x/y")
        h.settings.setApiKey("sk-secret")

        val file = run { backup().export() }
        assertFalse(pl.fiszki.core.backup.BackupFile.encode(file).contains("sk-secret"))
        val decoded = pl.fiszki.app.data.backup.BackupDocuments.readFrom(
            pl.fiszki.core.backup.BackupFile.encode(file).byteInputStream(),
        )

        DataTestHarness().use { other ->
            other.addWord("stale", "vieux")
            val result = run { backup(other).import(decoded, ImportMode.REPLACE) }
            assertEquals(3, result.wordsAdded)
            assertEquals(h.words.getAllWordsWithDecks().sortedBy { it.word.id }, other.words.getAllWordsWithDecks().sortedBy { it.word.id })
            assertEquals(h.decks.getDecks(), other.decks.getDecks())
            assertEquals(h.cards.getAllCards(), other.cards.getAllCards())
            assertEquals(h.logs.getAll(), other.logs.getAll())
            assertEquals(h.words.getAllMemberships(), other.words.getAllMemberships())
            assertEquals(h.dismissals.getDismissed(), other.dismissals.getDismissed())
            assertEquals(25, other.settings.getStudySettings().newPerDay)
            assertEquals("the model comes back", "x/y", other.settings.getAiSettings().model)
            assertEquals("no key stored here, so the address comes back too", "https://llm.example/v1", other.settings.getAiSettings().baseUrl)
            assertNull(other.settings.getApiKey())
        }
    }

    @Test
    fun backupMergeSkipsExactDuplicatesAndRemapsIds() = runTest {
        val food = h.addDeck("Nourriture")
        val kawa = h.addWord("kawa", "le café", decks = setOf(food))
        val chleb = h.addWord("chleb", "le pain", decks = setOf(food))
        h.logs.insert(h.log(h.card(chleb, Direction.PL_FR).id, h.clock.now))
        val file = run { backup().export() }

        DataTestHarness().use { other ->
            val otherCafe = other.addDeck("Café")
            val existingKawa = other.addWord("Kawa", "un café", decks = setOf(otherCafe))
            repeat(5) { other.addWord("filler$it", "remplissage$it") }
            val result = run { backup(other).import(file, ImportMode.MERGE) }
            assertEquals(1, result.wordsAdded)
            assertEquals(1, result.wordsAlreadyPresent)
            assertEquals(1, result.decksAdded)
            assertEquals(2, result.cardsAdded)
            assertEquals(1, result.reviewLogsAdded)

            val nourriture = other.decks.findByName("Nourriture")!!
            assertEquals(setOf(otherCafe, nourriture.id), other.words.getDeckIds(existingKawa))
            assertEquals("un café", other.words.getWord(existingKawa)!!.fr)
            val newChleb = other.words.getAllWords().single { it.pl == "chleb" }
            assertEquals(setOf(nourriture.id), other.words.getDeckIds(newChleb.id))
            val newCard = other.card(newChleb.id, Direction.PL_FR)
            assertEquals(1, other.logs.getForCard(newCard.id).size)
            assertEquals(1, other.words.getAllWords().count { it.pl.equals("kawa", ignoreCase = true) })
        }
        assertNotNull(h.words.getWord(kawa))
    }

    @Test
    fun mergingDuplicatesKeepsTheStrongerWordAndEveryLog() = runTest {
        val a = h.addDeck("A")
        val b = h.addDeck("B")
        val weak = h.addWord("kot", "le chat", decks = setOf(a))
        h.clock.advanceMinutes(1)
        val strong = h.addWord("Kot", "le chat", decks = setOf(b))
        val weakPl = h.card(weak, Direction.PL_FR).copy(state = FsrsState.REVIEW, stability = 2.0, difficulty = 5.0)
        val strongPl = h.card(strong, Direction.PL_FR).copy(
            status = CardStatus.RETIRED, state = FsrsState.REVIEW, stability = 20.0, difficulty = 4.0,
        )
        val strongFr = h.card(strong, Direction.FR_PL).copy(status = CardStatus.ACTIVE, state = FsrsState.REVIEW, stability = 3.0, difficulty = 6.0)
        val weakFr = h.card(weak, Direction.FR_PL)
        h.cards.update(listOf(weakPl, strongPl, strongFr))
        h.logs.insert(listOf(h.log(weakPl.id, 1), h.log(strongPl.id, 2), h.log(strongFr.id, 3), h.log(weakPl.id, 4)))

        val pair = run {
            var found: pl.fiszki.core.duplicates.DuplicatePair? = null
            duplicates.observePairs().test {
                found = awaitItem().single()
                cancelAndIgnoreRemainingEvents()
            }
            found!!
        }
        assertEquals(DuplicateKind.EXACT, pair.kind)

        val result = run { duplicates.merge(pair) }
        assertEquals(strong, result.keptWordId)
        assertEquals(weak, result.removedWordId)
        assertNull(h.words.getWord(weak))
        assertEquals(setOf(a, b), h.words.getDeckIds(strong))
        val kept = h.cards.getCardsForWord(strong)
        assertEquals(2, kept.size)
        assertEquals(4, kept.sumOf { h.logs.getForCard(it.id).size })
        assertEquals(4, h.logs.getAll().size)
        assertTrue(h.cards.getCardsForWord(weak).isEmpty())
        assertFalse(kept.all { it.status == CardStatus.LOCKED })
        assertTrue(weakFr.id !in kept.map { it.id } || kept.single { it.id == weakFr.id }.wordId == strong)

        run {
            duplicates.observePairs().test {
                assertTrue(awaitItem().isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun dismissedPairsStayHidden() = runTest {
        h.addWord("samochód", "la voiture")
        h.addWord("auto", "la voiture")
        run {
            duplicates.observePairs().test {
                val pair = awaitItem().single()
                assertEquals(DuplicateKind.NEAR, pair.kind)
                duplicates.dismiss(pair)
                assertTrue(awaitItem().isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }
        assertEquals(1, h.dismissals.getDismissed().size)
    }

    @Test
    fun ratingsSurviveANewSession() = runTest {
        val deck = h.addDeck("A")
        val words = (1..3).map { h.addWord("słowo$it", "mot$it", decks = setOf(deck)) }
        val selection = DeckSelection.Some(setOf(deck))
        val session = StudySession(selection, h.cards, h.logs, h.settings, h.transactions, h.clock)

        val shown = run { session.next() } as NextCard.Show
        run { session.rate(shown.item.card.id, Rating.GOOD, durationMs = 1200) }

        val stored = h.cards.getCard(shown.item.card.id)!!
        assertEquals(FsrsState.LEARNING, stored.state)
        assertEquals(1, h.logs.getForCard(stored.id).size)

        val afterRestart = StudySession(selection, h.cards, h.logs, h.settings, h.transactions, h.clock)
        val overview = run { afterRestart.overview() }
        assertEquals(1, overview.today.newIntroduced)
        assertEquals(1, overview.today.totalReviews)
        assertEquals(words.size, h.cards.getActiveCards(selection).size)
    }
}
