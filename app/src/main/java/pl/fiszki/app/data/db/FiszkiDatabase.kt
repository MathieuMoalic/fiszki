package pl.fiszki.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        WordEntity::class,
        DeckEntity::class,
        WordDeckEntity::class,
        CardEntity::class,
        ReviewLogEntity::class,
        DuplicateDismissalEntity::class,
    ],
    version = FiszkiDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FiszkiDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao
    abstract fun deckDao(): DeckDao
    abstract fun cardDao(): CardDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun dismissalDao(): DismissalDao

    companion object {
        const val VERSION = 1
        const val NAME = "fiszki.db"

        /**
         * No destructive fallback: a schema change without a migration must fail loudly in testing
         * rather than wipe the learner's review history.
         */
        fun build(context: Context): FiszkiDatabase =
            Room.databaseBuilder(context.applicationContext, FiszkiDatabase::class.java, NAME).build()

        fun inMemory(context: Context): FiszkiDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, FiszkiDatabase::class.java).build()
    }
}
