package pl.fiszki.app.data.db

import androidx.room.TypeConverter
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource

/** Enums are stored by name, so reordering an enum never corrupts stored rows. */
class Converters {
    @TypeConverter fun fromWordKind(value: WordKind): String = value.name
    @TypeConverter fun toWordKind(value: String): WordKind = WordKind.valueOf(value)

    @TypeConverter fun fromGender(value: Gender?): String? = value?.name
    @TypeConverter fun toGender(value: String?): Gender? = value?.let(Gender::valueOf)

    @TypeConverter fun fromWordSource(value: WordSource): String = value.name
    @TypeConverter fun toWordSource(value: String): WordSource = WordSource.valueOf(value)

    @TypeConverter fun fromDirection(value: Direction): String = value.name
    @TypeConverter fun toDirection(value: String): Direction = Direction.valueOf(value)

    @TypeConverter fun fromCardStatus(value: CardStatus): String = value.name
    @TypeConverter fun toCardStatus(value: String): CardStatus = CardStatus.valueOf(value)

    @TypeConverter fun fromFsrsState(value: FsrsState): String = value.name
    @TypeConverter fun toFsrsState(value: String): FsrsState = FsrsState.valueOf(value)
}
