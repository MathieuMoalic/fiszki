package pl.fiszki.app.data.repo

import java.text.Collator
import java.util.Locale
import pl.fiszki.app.data.db.CardEntity
import pl.fiszki.app.data.db.CardWithWordRelation
import pl.fiszki.app.data.db.DeckEntity
import pl.fiszki.app.data.db.DeckWithCountRow
import pl.fiszki.app.data.db.ReviewLogEntity
import pl.fiszki.app.data.db.WordEntity
import pl.fiszki.app.data.db.WordWithDeckIdsRelation
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordWithDecks

internal fun WordEntity.toDomain() = Word(
    id = id, pl = pl, fr = fr, kind = kind, gender = gender, plPerfective = plPerfective,
    examplePl = examplePl, exampleFr = exampleFr, note = note, source = source,
    builtinKey = builtinKey, createdAt = createdAt, updatedAt = updatedAt,
)

internal fun Word.toEntity() = WordEntity(
    id = id, pl = pl, fr = fr, kind = kind, gender = gender, plPerfective = plPerfective,
    examplePl = examplePl, exampleFr = exampleFr, note = note, source = source,
    builtinKey = builtinKey, createdAt = createdAt, updatedAt = updatedAt,
)

internal fun WordWithDeckIdsRelation.toDomain() = WordWithDecks(word = word.toDomain(), deckIds = deckIds.toSet())

internal fun DeckEntity.toDomain() = Deck(id = id, name = name, builtin = builtin, builtinKey = builtinKey, createdAt = createdAt)

internal fun Deck.toEntity() = DeckEntity(id = id, name = name, builtin = builtin, builtinKey = builtinKey, createdAt = createdAt)

internal fun DeckWithCountRow.toDomain() = DeckWithCount(
    deck = Deck(id = id, name = name, builtin = builtin, builtinKey = builtinKey, createdAt = createdAt),
    wordCount = wordCount,
)

internal fun CardEntity.toDomain() = Card(
    id = id, wordId = wordId, direction = direction, status = status, state = state, step = step,
    stability = stability, difficulty = difficulty, due = due, lastReview = lastReview, reps = reps,
    lapses = lapses, scheduledDays = scheduledDays, activatedByHandover = activatedByHandover,
)

internal fun Card.toEntity() = CardEntity(
    id = id, wordId = wordId, direction = direction, status = status, state = state, step = step,
    stability = stability, difficulty = difficulty, due = due, lastReview = lastReview, reps = reps,
    lapses = lapses, scheduledDays = scheduledDays, activatedByHandover = activatedByHandover,
)

internal fun CardWithWordRelation.toDomain() = CardWithWord(card = card.toDomain(), word = word.toDomain())

internal fun ReviewLogEntity.toDomain() = ReviewLog(
    id = id, cardId = cardId, rating = Rating.fromValue(rating), reviewedAt = reviewedAt,
    elapsedDays = elapsedDays, scheduledDays = scheduledDays, stateBefore = stateBefore,
    stabilityAfter = stabilityAfter, difficultyAfter = difficultyAfter, durationMs = durationMs,
)

internal fun ReviewLog.toEntity() = ReviewLogEntity(
    id = id, cardId = cardId, rating = rating.value, reviewedAt = reviewedAt,
    elapsedDays = elapsedDays, scheduledDays = scheduledDays, stateBefore = stateBefore,
    stabilityAfter = stabilityAfter, difficultyAfter = difficultyAfter, durationMs = durationMs,
)

/**
 * SQLite's NOCASE only folds ASCII, so "Łódź" or "École" would sort after "z"; sorting is done in
 * memory with a locale collator instead (secondary strength: case-insensitive, accent-aware).
 */
internal object Sorting {
    private fun collator(locale: Locale): Collator =
        Collator.getInstance(locale).apply { strength = Collator.SECONDARY }

    private val polish = collator(Locale.forLanguageTag("pl-PL"))
    private val french = collator(Locale.FRENCH)

    val wordsByPolish: Comparator<WordWithDecks> =
        Comparator<WordWithDecks> { a, b -> synchronized(polish) { polish.compare(a.word.pl, b.word.pl) } }
            .thenBy { it.word.id }

    val decksByName: Comparator<DeckWithCount> =
        Comparator<DeckWithCount> { a, b -> synchronized(french) { french.compare(a.deck.name, b.deck.name) } }
            .thenBy { it.deck.id }

    val plainDecksByName: Comparator<Deck> =
        Comparator<Deck> { a, b -> synchronized(french) { french.compare(a.name, b.name) } }
            .thenBy { it.id }
}
