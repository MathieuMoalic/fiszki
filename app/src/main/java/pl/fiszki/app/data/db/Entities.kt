package pl.fiszki.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource

@Entity(
    tableName = "words",
    indices = [Index("builtinKey")],
)
data class WordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pl: String,
    val fr: String,
    val kind: WordKind,
    val gender: Gender?,
    val plPerfective: String?,
    val examplePl: String?,
    val exampleFr: String?,
    val note: String?,
    val source: WordSource,
    // Not unique: a backup merge may bring a starter word whose existing copy the user has edited.
    val builtinKey: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "decks",
    indices = [Index("builtinKey")],
)
data class DeckEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val builtin: Boolean,
    val builtinKey: String?,
    val createdAt: Long,
)

@Entity(
    tableName = "word_deck",
    primaryKeys = ["wordId", "deckId"],
    foreignKeys = [
        ForeignKey(entity = WordEntity::class, parentColumns = ["id"], childColumns = ["wordId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = DeckEntity::class, parentColumns = ["id"], childColumns = ["deckId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("deckId")],
)
data class WordDeckEntity(
    val wordId: Long,
    val deckId: Long,
)

@Entity(
    tableName = "cards",
    foreignKeys = [
        ForeignKey(entity = WordEntity::class, parentColumns = ["id"], childColumns = ["wordId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["wordId", "direction"], unique = true),
        Index(value = ["status", "due"]),
    ],
)
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wordId: Long,
    val direction: Direction,
    val status: CardStatus,
    val state: FsrsState,
    val step: Int?,
    val stability: Double?,
    val difficulty: Double?,
    val due: Long,
    val lastReview: Long?,
    val reps: Int,
    val lapses: Int,
    val scheduledDays: Int,
    val activatedByHandover: Boolean,
)

@Entity(
    tableName = "review_logs",
    foreignKeys = [
        ForeignKey(entity = CardEntity::class, parentColumns = ["id"], childColumns = ["cardId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("cardId"), Index("reviewedAt")],
)
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    /** 1 = Encore .. 4 = Facile. */
    val rating: Int,
    val reviewedAt: Long,
    val elapsedDays: Int,
    val scheduledDays: Int,
    val stateBefore: FsrsState,
    val stabilityAfter: Double,
    val difficultyAfter: Double,
    val durationMs: Long,
)

/**
 * A pair the user marked "not a duplicate". No foreign keys, so a backup restore can write them in
 * any order; [WordDao.deleteWord] removes them with the word instead.
 */
@Entity(
    tableName = "duplicate_dismissals",
    primaryKeys = ["lowWordId", "highWordId"],
    indices = [Index("highWordId")],
)
data class DuplicateDismissalEntity(
    val lowWordId: Long,
    val highWordId: Long,
)

/** Row of the state-count aggregate in [CardDao.observeStateCounts]. */
data class StateCountsRow(
    @ColumnInfo(name = "newCount") val newCount: Int,
    @ColumnInfo(name = "learningCount") val learningCount: Int,
    @ColumnInfo(name = "reviewCount") val reviewCount: Int,
    @ColumnInfo(name = "relearningCount") val relearningCount: Int,
    @ColumnInfo(name = "lockedCount") val lockedCount: Int,
    @ColumnInfo(name = "retiredCount") val retiredCount: Int,
)

data class DeckWithCountRow(
    val id: Long,
    val name: String,
    val builtin: Boolean,
    val builtinKey: String?,
    val createdAt: Long,
    val wordCount: Int,
)
