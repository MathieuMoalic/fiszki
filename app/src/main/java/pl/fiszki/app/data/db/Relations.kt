package pl.fiszki.app.data.db

import androidx.room.Embedded
import androidx.room.Relation

data class CardWithWordRelation(
    @Embedded val card: CardEntity,
    @Relation(parentColumn = "wordId", entityColumn = "id")
    val word: WordEntity,
)

data class WordWithDeckIdsRelation(
    @Embedded val word: WordEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "wordId",
        entity = WordDeckEntity::class,
        projection = ["deckId"],
    )
    val deckIds: List<Long>,
)
