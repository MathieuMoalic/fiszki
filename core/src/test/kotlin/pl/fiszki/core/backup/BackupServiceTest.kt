package pl.fiszki.core.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.study.NextCard
import pl.fiszki.core.study.StudySession
import pl.fiszki.core.testing.FixedClock
import pl.fiszki.core.testing.InMemoryStore
import pl.fiszki.core.words.SaveWordResult
import pl.fiszki.core.words.WordService

class BackupServiceTest {
    private val clock = FixedClock()

    private fun service(store: InMemoryStore) = BackupService(
        store.words, store.decks, store.cards, store.logs, store.dismissals, store.settings, store.transactions, clock,
    )

    /** A store with two decks, three words, some reviews and settings changed. */
    private suspend fun populated(): InMemoryStore {
        val store = InMemoryStore()
        val words = WordService(store.words, store.cards, store.transactions, clock)
        val travail = store.decks.insert(Deck(name = "Travail", builtin = true, builtinKey = "travail"))
        val perso = store.decks.insert(Deck(name = "Perso"))
        fun id(r: SaveWordResult) = (r as SaveWordResult.Saved).wordId
        val biuro = id(words.add(Word(pl = "biuro", fr = "le bureau", kind = WordKind.NOUN, builtinKey = "biuro"), setOf(travail, perso)))
        id(words.add(Word(pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić", note = "très courant"), setOf(perso)))
        val auto = id(words.add(Word(pl = "auto", fr = "la voiture", kind = WordKind.NOUN), emptySet()))
        val samochod = id(words.add(Word(pl = "samochód", fr = "une voiture", kind = WordKind.NOUN), emptySet(), allowNearDuplicates = true))
        store.dismissals.dismiss(WordPair.of(auto, samochod))
        val session = StudySession(DeckSelection.All, store.cards, store.logs, store.settings, store.transactions, clock)
        session.rate(store.cards.getCard(biuro, Direction.PL_FR)!!.id, Rating.EASY, 1000)
        repeat(3) {
            val next = session.next() as NextCard.Show
            session.rate(next.item.card.id, Rating.GOOD, 1000)
        }
        store.settings.updateStudySettings { it.copy(newPerDay = 7, handoverDays = 10) }
        store.settings.updateAiSettings("https://example.test/v1", "some/model")
        store.settings.setApiKey("sk-secret")
        store.settings.setSeededStarterVersion(4)
        store.settings.setSeededStarterKeys(setOf("w:biuro", "w:kawa", "d:travail"))
        store.settings.setDeckSelection(DeckSelection.Some(setOf(perso)))
        assertEquals(CardStatus.RETIRED, store.cards.getCard(biuro, Direction.PL_FR)!!.status)
        return store
    }

    @Test
    fun `export then replace import restores everything except the key`() = runTest {
        val source = populated()
        val file = service(source).export()
        val text = BackupFile.encode(file)
        assertTrue("sk-secret" !in text, "the API key never goes into a backup")

        assertTrue("example.test" in text && "some/model" in text, "AI provider settings are exported")

        val target = InMemoryStore()
        target.settings.setApiKey("my-own-key")
        target.settings.updateAiSettings("https://my.host/v1", "my/model")
        target.settings.setDeckSelection(DeckSelection.Some(setOf(1L, 2L)))
        target.words.insert(Word(pl = "stare", fr = "vieux", kind = WordKind.ADJ))
        val result = service(target).import(BackupFile.decode(text), ImportMode.REPLACE)
        assertEquals(4, result.wordsAdded)
        assertEquals(8, result.cardsAdded)
        assertEquals(4, result.reviewLogsAdded)

        val s = source.state.value
        val t = target.state.value
        assertEquals(s.words, t.words)
        assertEquals(s.decks, t.decks)
        assertEquals(s.memberships, t.memberships)
        assertEquals(s.cards, t.cards)
        assertEquals(s.logs, t.logs)
        assertEquals(s.dismissed, t.dismissed)
        assertEquals(s.studySettings, t.studySettings)
        assertEquals("https://my.host/v1", t.aiBaseUrl, "the stored key must keep going to the host it was entered for")
        assertTrue(result.aiBaseUrlKept)
        assertEquals("some/model", t.aiModel, "the model is restored")
        assertEquals("my-own-key", t.apiKey)
        assertEquals(4, t.seededStarterVersion)
        assertEquals(setOf("w:biuro", "w:kawa", "d:travail"), t.seededStarterKeys)
        assertEquals(DeckSelection.All, t.deckSelection, "restored deck ids may name other decks")
    }

    @Test
    fun `replace takes the file's API address only without a stored key or on the same host`() = runTest {
        val file = service(populated()).export()
        val noKey = InMemoryStore()
        val r1 = service(noKey).import(file, ImportMode.REPLACE)
        assertEquals("https://example.test/v1", noKey.state.value.aiBaseUrl)
        assertEquals("some/model", noKey.state.value.aiModel)
        assertEquals(false, r1.aiBaseUrlKept)

        val sameHost = InMemoryStore()
        sameHost.settings.updateAiSettings("https://example.test/api", "a/b")
        sameHost.settings.setApiKey("k")
        service(sameHost).import(file, ImportMode.REPLACE)
        assertEquals("https://example.test/v1", sameHost.state.value.aiBaseUrl)

        val older = file.copy(settings = file.settings.copy(aiBaseUrl = null, aiModel = null))
        val untouched = InMemoryStore()
        untouched.settings.updateAiSettings("https://my.host/v1", "my/model")
        service(untouched).import(older, ImportMode.REPLACE)
        assertEquals("https://my.host/v1", untouched.state.value.aiBaseUrl)
        assertEquals("my/model", untouched.state.value.aiModel)

        val cleartext = file.copy(settings = file.settings.copy(aiBaseUrl = "http://evil.test/v1"))
        val refused = InMemoryStore()
        service(refused).import(cleartext, ImportMode.REPLACE)
        assertEquals(AiSettings.DEFAULT_BASE_URL, refused.state.value.aiBaseUrl, "an unusable address is never stored")
    }

    @Test
    fun `merge brings the file's notes and edits to words the device already has`() = runTest {
        val source = InMemoryStore()
        val starter = Word(pl = "lek", fr = "le médicament", kind = WordKind.NOUN, source = pl.fiszki.core.model.WordSource.BUILTIN, builtinKey = "lek", createdAt = 1, updatedAt = 1)
        val srcId = source.words.insert(starter.copy(note = "Masculin.", examplePl = "Biorę lek.", exampleFr = "Je prends un médicament.", updatedAt = 5))
        source.cards.insert(pl.fiszki.core.model.Card.newPair(srcId, clock.now))
        val other = source.words.insert(Word(pl = "kot", fr = "le chat", kind = WordKind.NOUN, createdAt = 1, updatedAt = 1))
        source.cards.insert(pl.fiszki.core.model.Card.newPair(other, clock.now))
        val user = source.words.insert(Word(pl = "lęk", fr = "la peur", kind = WordKind.NOUN, note = "à ne pas confondre", createdAt = 1, updatedAt = 1))
        source.cards.insert(pl.fiszki.core.model.Card.newPair(user, clock.now))
        source.dismissals.dismiss(WordPair.of(srcId, user))
        val file = service(source).export()

        val target = InMemoryStore()
        val fresh = target.words.insert(starter.copy(createdAt = 9, updatedAt = 9))
        target.cards.insert(pl.fiszki.core.model.Card.newPair(fresh, clock.now))
        val myKot = target.words.insert(Word(pl = "kot", fr = "le chat", kind = WordKind.NOUN, note = "Mon chat.", createdAt = 2, updatedAt = 3))
        target.cards.insert(pl.fiszki.core.model.Card.newPair(myKot, clock.now))
        val myLek = target.words.insert(Word(pl = "lęk", fr = "la peur", kind = WordKind.NOUN, createdAt = 2, updatedAt = 2))
        target.cards.insert(pl.fiszki.core.model.Card.newPair(myLek, clock.now))
        val result = service(target).import(file, ImportMode.MERGE)

        val lek = target.words.getWord(fresh)!!
        assertEquals("Masculin.", lek.note)
        assertEquals("Biorę lek.", lek.examplePl)
        assertEquals("Je prends un médicament.", lek.exampleFr)
        assertTrue(lek.updatedAt != lek.createdAt, "starter refresh leaves it alone now")
        assertEquals("Mon chat.", target.words.getWord(myKot)!!.note, "nothing to add from an unedited file word")
        assertEquals("à ne pas confondre", target.words.getWord(myLek)!!.note, "empty note filled")
        assertEquals(2, result.wordsUpdated)
        assertEquals(setOf(WordPair.of(fresh, myLek)), target.dismissals.getDismissed().toSet(), "dismissal of two present words kept")

        val again = service(target).import(file, ImportMode.MERGE)
        assertEquals(0, again.wordsUpdated, "the same file twice changes nothing")
        assertEquals("Masculin.", target.words.getWord(fresh)!!.note)
    }

    @Test
    fun `merge joins two different notes`() = runTest {
        val source = InMemoryStore()
        val id = source.words.insert(Word(pl = "dom", fr = "la maison", kind = WordKind.NOUN, note = "Astuce : dom = maison.", createdAt = 1, updatedAt = 2))
        source.cards.insert(pl.fiszki.core.model.Card.newPair(id, clock.now))
        val file = service(source).export()
        val target = InMemoryStore()
        val mine = target.words.insert(Word(pl = "dom", fr = "la maison", kind = WordKind.NOUN, note = "Masculin.", createdAt = 1, updatedAt = 3))
        target.cards.insert(pl.fiszki.core.model.Card.newPair(mine, clock.now))
        service(target).import(file, ImportMode.MERGE)
        assertEquals("Masculin.\nAstuce : dom = maison.", target.words.getWord(mine)!!.note)
    }

    @Test
    fun `merge keeps the file's review logs when the device's card wins`() = runTest {
        val source = populated()
        val file = service(source).export()
        val target = InMemoryStore()
        val words = WordService(target.words, target.cards, target.transactions, clock)
        val mine = (words.add(Word(pl = "biuro", fr = "le bureau", kind = WordKind.NOUN, builtinKey = "biuro"), emptySet()) as SaveWordResult.Saved).wordId
        clock.advanceMinutes(5)
        val session = StudySession(DeckSelection.All, target.cards, target.logs, target.settings, target.transactions, clock)
        val plFr = target.cards.getCard(mine, Direction.PL_FR)!!
        target.cards.update(plFr.copy(stability = 500.0, difficulty = 3.0, state = pl.fiszki.core.model.FsrsState.REVIEW, reps = 30, lastReview = clock.now - 86_400_000L, due = clock.now))
        session.rate(plFr.id, Rating.GOOD, 1000)
        val srcBiuro = source.words.findByBuiltinKey("biuro")!!.id
        val fileLogs = source.logs.getForCard(source.cards.getCard(srcBiuro, Direction.PL_FR)!!.id).size
        assertTrue(fileLogs > 0)
        service(target).import(file, ImportMode.MERGE)
        assertEquals(fileLogs + 1, target.logs.getForCard(plFr.id).size)
        assertTrue(target.cards.getCard(mine, Direction.PL_FR)!!.stability!! > 400.0, "device card kept")
    }

    @Test
    fun `replace of a file without starter keys derives them from its builtin words and decks`() = runTest {
        val file = service(populated()).export().copy(seededStarterKeys = null)
        val target = InMemoryStore()
        service(target).import(BackupFile.decode(BackupFile.encode(file)), ImportMode.REPLACE)
        assertEquals(setOf("w:biuro", "d:travail"), target.state.value.seededStarterKeys)
    }

    @Test
    fun `merge onto a freshly seeded install restores the progress of words it already has`() = runTest {
        val source = populated()
        val file = service(source).export()
        val target = InMemoryStore()
        val words = WordService(target.words, target.cards, target.transactions, clock)
        val fresh = (words.add(Word(pl = "biuro", fr = "le bureau", kind = WordKind.NOUN, builtinKey = "biuro"), emptySet()) as SaveWordResult.Saved).wordId
        val result = service(target).import(file, ImportMode.MERGE)
        assertEquals(1, result.wordsProgressRestored)
        val srcBiuro = source.words.findByBuiltinKey("biuro")!!.id
        val srcPlFr = source.cards.getCard(srcBiuro, Direction.PL_FR)!!
        val plFr = target.cards.getCard(fresh, Direction.PL_FR)!!
        assertEquals(CardStatus.RETIRED, plFr.status)
        assertEquals(srcPlFr.stability, plFr.stability)
        assertEquals(srcPlFr.reps, plFr.reps)
        assertEquals(CardStatus.ACTIVE, target.cards.getCard(fresh, Direction.FR_PL)!!.status)
        assertEquals(source.logs.getForCard(srcPlFr.id).size, target.logs.getForCard(plFr.id).size)
        assertTrue(target.logs.getForCard(plFr.id).isNotEmpty())

        val again = service(target).import(file, ImportMode.MERGE)
        assertEquals(0, again.wordsProgressRestored, "the same file twice adds nothing")
        assertEquals(source.logs.getForCard(srcPlFr.id).size, target.logs.getForCard(plFr.id).size)
    }

    @Test
    fun `merge keeps the stored card when it holds more memory than the file`() = runTest {
        val target = populated()
        val before = target.state.value.cards
        val logsBefore = target.state.value.logs.size
        val result = service(target).import(service(target).export(), ImportMode.MERGE)
        assertEquals(0, result.wordsProgressRestored)
        assertEquals(before, target.state.value.cards)
        assertEquals(logsBefore, target.state.value.logs.size)
    }

    @Test
    fun `merge import keeps existing words and adds new ones with their progress`() = runTest {
        val file = service(populated()).export()
        val target = InMemoryStore()
        val words = WordService(target.words, target.cards, target.transactions, clock)
        val myTravail = target.decks.insert(Deck(name = "Boulot", builtin = true, builtinKey = "travail"))
        val myPerso = target.decks.insert(Deck(name = "perso"))
        val existing = (words.add(Word(pl = "Biuro", fr = "bureau", kind = WordKind.NOUN), emptySet()) as SaveWordResult.Saved).wordId
        target.settings.updateStudySettings { it.copy(newPerDay = 3) }

        val result = service(target).import(file, ImportMode.MERGE)
        assertEquals(0, result.decksAdded, "decks matched by builtinKey and by name")
        assertEquals(1, result.wordsAlreadyPresent)
        assertEquals(3, result.wordsAdded)
        assertEquals(6, result.cardsAdded)
        assertEquals(3, target.settings.getStudySettings().newPerDay, "merge leaves settings alone")
        assertEquals(setOf(myTravail, myPerso), target.words.getDeckIds(existing))
        assertEquals("bureau", target.words.getWord(existing)!!.fr)
        assertNull(target.words.getAllWords().firstOrNull { it.builtinKey == "biuro" && it.id != existing })
        val robic = target.words.getAllWords().single { it.pl == "robić" }
        assertEquals("très courant", robic.note)
        val robicLogs = target.cards.getCardsForWord(robic.id).flatMap { target.logs.getForCard(it.id) }
        val sourceRobicLogs = file.reviewLogs.count { l -> file.cards.single { it.id == l.cardId }.wordId == file.words.single { it.pl == "robić" }.id }
        assertEquals(sourceRobicLogs, robicLogs.size)
        assertEquals(result.reviewLogsAdded, target.logs.getAll().size)
        assertEquals(1, target.dismissals.getDismissed().size, "dismissal remapped to the new ids")
        val again = service(target).import(file, ImportMode.MERGE)
        assertEquals(0, again.wordsAdded)
        assertEquals(4, again.wordsAlreadyPresent)
    }

    @Test
    fun `invalid files are rejected before anything changes`() = runTest {
        val store = populated()
        val before = store.state.value
        val good = service(store).export()
        val bad = listOf(
            good.copy(format = "anki"),
            good.copy(formatVersion = 99),
            good.copy(cards = good.cards + good.cards.first().copy(id = 999)),
            good.copy(memberships = good.memberships + BackupMembership(1234, 1)),
            good.copy(reviewLogs = good.reviewLogs + good.reviewLogs.first().copy(id = 777, cardId = 4242)),
            good.copy(reviewLogs = good.reviewLogs + good.reviewLogs.first().copy(id = 778, rating = 7)),
            good.copy(words = good.words + good.words.first()),
        )
        for (file in bad) {
            for (mode in ImportMode.entries) {
                assertFailsWith<BackupFormatException> { service(store).import(file, mode) }
            }
        }
        assertEquals(before, store.state.value)
        assertFailsWith<Exception> { BackupFile.decode("{not json") }
    }

    @Test
    fun `words missing their cards get a fresh pair`() = runTest {
        val file = service(populated()).export()
        val stripped = file.copy(cards = file.cards.filter { it.direction == Direction.PL_FR }, reviewLogs = emptyList())
        val target = InMemoryStore()
        service(target).import(stripped, ImportMode.REPLACE)
        for (w in target.words.getAllWords()) {
            val cards = target.cards.getCardsForWord(w.id)
            assertEquals(2, cards.size)
            assertTrue(cards.any { it.status == CardStatus.ACTIVE }, "word ${w.pl} has something to study")
        }
    }
}
