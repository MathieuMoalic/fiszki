package pl.fiszki.core.starter

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind

/** The bundled starter deck (app/src/main/assets/starter_deck.json). */
@Serializable
data class StarterDeck(
    val version: Int,
    val decks: List<StarterDeckInfo>,
    val words: List<StarterWord>,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): StarterDeck = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class StarterDeckInfo(
    /** Stable key, stored as [pl.fiszki.core.model.Deck.builtinKey]. */
    val id: String,
    val name: String,
)

@Serializable
data class StarterWord(
    /** Stable key = normalized pl, stored as [pl.fiszki.core.model.Word.builtinKey]. */
    val key: String,
    val pl: String,
    val fr: String,
    val kind: WordKind,
    val gender: Gender? = null,
    val plPerfective: String? = null,
    val examplePl: String? = null,
    val exampleFr: String? = null,
    val note: String? = null,
    /** [StarterDeckInfo.id]s. */
    val decks: List<String>,
)
