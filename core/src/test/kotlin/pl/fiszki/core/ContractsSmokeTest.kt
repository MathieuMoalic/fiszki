package pl.fiszki.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.time.StudyDay

class ContractsSmokeTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")

    @Test
    fun `study day starts at 4am local time`() {
        val lateNight = Instant.parse("2026-12-18T02:30:00Z").toEpochMilli()
        assertEquals(LocalDate.of(2026, 12, 17), StudyDay.dateOf(lateNight, warsaw))
        assertEquals(Instant.parse("2026-12-17T03:00:00Z").toEpochMilli(), StudyDay.startMillis(lateNight, warsaw))
        assertEquals(Instant.parse("2026-12-18T03:00:00Z").toEpochMilli(), StudyDay.endMillis(lateNight, warsaw))
    }

    @Test
    fun `new word gets an active PL_FR card and a locked FR_PL card`() {
        val cards = Card.newPair(wordId = 7, nowMillis = 1_000)
        assertEquals(listOf(Direction.PL_FR to CardStatus.ACTIVE, Direction.FR_PL to CardStatus.LOCKED), cards.map { it.direction to it.status })
    }

    @Test
    fun `verb shows both aspects`() {
        val word = Word(pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić")
        assertEquals("robić / zrobić", word.plDisplay)
        assertEquals("dom", Word(pl = "dom", fr = "maison", kind = WordKind.NOUN, plPerfective = "x").plDisplay)
    }

    @Test
    fun `word pair is unordered`() {
        assertEquals(WordPair.of(3, 9), WordPair.of(9, 3))
    }
}
