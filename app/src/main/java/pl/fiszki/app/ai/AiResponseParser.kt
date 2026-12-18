package pl.fiszki.app.ai

import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.Confusable
import pl.fiszki.core.ports.ExampleSentence
import pl.fiszki.core.ports.MistakeExplanation

object AiJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    /**
     * Pulls the JSON value out of a model answer: strips Markdown code fences and any prose around
     * the outermost object or array. Null when nothing parses.
     */
    fun extract(content: String): JsonElement? {
        val text = content.trim().removePrefix("\uFEFF")
        candidates(text).forEach { candidate ->
            try {
                val element = json.parseToJsonElement(candidate)
                if (element is JsonObject || element is JsonArray) return element
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun candidates(text: String): Sequence<String> = sequence {
        yield(text)
        FENCE.findAll(text).forEach { yield(it.groupValues[1].trim()) }
        val start = text.indexOfFirst { it == '{' || it == '[' }
        if (start >= 0) {
            val close = if (text[start] == '{') '}' else ']'
            val end = text.lastIndexOf(close)
            if (end > start) yield(text.substring(start, end + 1))
        }
    }

    private val FENCE = Regex("```[a-zA-Z0-9_-]*\\s*\\n?([\\s\\S]*?)```")
}

/** Turns model answers into the :core types, dropping or fixing what does not fit the schema. */
object AiResponseParser {
    private const val MAX_FORM = 60
    private const val MAX_MEANING = 120
    private const val MAX_SENTENCE = 300
    private const val MAX_NOTE = 400
    private const val MAX_EXPLANATION = 1200
    private const val MAX_CONFUSABLES = 5
    private val POLISH = Locale("pl", "PL")

    fun parseCards(content: String, maxCount: Int): AiResult<List<AiCardProposal>> {
        val root = AiJson.extract(content) ?: return bad("JSON introuvable")
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> listOf("cards", "words", "fiches", "cartes", "items").firstNotNullOfOrNull { root[it] as? JsonArray }
                ?: return bad("liste « cards » absente")
            else -> return bad("JSON inattendu")
        }
        if (items.isEmpty()) return AiResult.Success(emptyList())
        val seen = HashSet<String>()
        val cards = items.mapNotNull { (it as? JsonObject)?.let(::parseCard) }
            .filter { seen.add(it.pl.lowercase(POLISH)) }
            .take(maxCount.coerceAtLeast(1))
        return if (cards.isEmpty()) bad("aucune carte valide") else AiResult.Success(cards)
    }

    fun parseExample(content: String): AiResult<ExampleSentence> {
        val root = AiJson.extract(content) as? JsonObject ?: return bad("JSON introuvable")
        val pl = sentence(root.text("pl", "examplePl", "polish", "zdanie"))
        val fr = sentence(root.text("fr", "exampleFr", "french", "traduction"))
        if (pl == null || fr == null) return bad("phrase ou traduction manquante")
        return AiResult.Success(ExampleSentence(pl = pl, fr = fr))
    }

    fun parseExplanation(content: String): AiResult<MistakeExplanation> {
        val root = AiJson.extract(content) as? JsonObject ?: return bad("JSON introuvable")
        val explanation = clean(root.text("explanation", "explication"), MAX_EXPLANATION)
            ?: return bad("explication manquante")
        val mnemonic = clean(root.text("mnemonic", "astuce", "mnemonique"), MAX_NOTE)
        val confusables = (root["confusables"] as? JsonArray ?: root["confusions"] as? JsonArray)
            .orEmpty()
            .mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val pl = clean(obj.text("pl", "polish"), MAX_FORM) ?: return@mapNotNull null
                val fr = clean(obj.text("fr", "french", "sens"), MAX_MEANING) ?: return@mapNotNull null
                Confusable(pl = pl, fr = fr)
            }
            .take(MAX_CONFUSABLES)
        return AiResult.Success(MistakeExplanation(explanation = explanation, mnemonic = mnemonic, confusables = confusables))
    }

    private fun parseCard(obj: JsonObject): AiCardProposal? {
        var pl = form(obj.text("pl", "polish", "polski", "word")) ?: return null
        val fr = clean(obj.text("fr", "french", "francais", "translation"), MAX_MEANING) ?: return null
        var perfective = form(obj.text("plPerfective", "perfective", "pl_perfective", "perfectif"))
        val gender = parseGender(obj.text("gender", "genre", "rodzaj"))
        var kind = parseKind(obj.text("kind", "type", "pos", "nature"))
            ?: when {
                perfective != null -> WordKind.VERB
                gender != null -> WordKind.NOUN
                else -> WordKind.OTHER
            }

        // Some models write a verb pair as one "robić / zrobić" string, with or without plPerfective too.
        if (pl.contains('/')) {
            val parts = pl.split('/').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size != 2) return null
            val stated = perfective
            if (stated != null && !stated.equals(parts[1], ignoreCase = true)) return null
            pl = parts[0]
            perfective = stated ?: parts[1]
            if (kind == WordKind.OTHER) kind = WordKind.VERB
        }
        if (perfective?.contains('/') == true) return null
        if (kind != WordKind.VERB || perfective.equals(pl, ignoreCase = true)) perfective = null

        val examplePl = sentence(obj.text("examplePl", "example_pl", "exemplePl", "example"))
        val exampleFr = sentence(obj.text("exampleFr", "example_fr", "exempleFr"))
        return AiCardProposal(
            pl = pl,
            fr = fr,
            kind = kind,
            gender = gender.takeIf { kind == WordKind.NOUN },
            plPerfective = perfective,
            examplePl = examplePl.takeIf { exampleFr != null },
            exampleFr = exampleFr.takeIf { examplePl != null },
            note = clean(obj.text("note", "remarque"), MAX_NOTE),
        )
    }

    fun parseKind(raw: String?): WordKind? {
        val k = raw?.let(::fold) ?: return null
        return when {
            k in setOf("noun", "nom", "n", "substantif", "rzeczownik") -> WordKind.NOUN
            k in setOf("verb", "verbe", "v", "czasownik") -> WordKind.VERB
            k in setOf("adj", "adjective", "adjectif", "przymiotnik") -> WordKind.ADJ
            k in setOf("phrase", "expression", "locution", "wyrazenie", "zwrot") -> WordKind.PHRASE
            k in setOf("other", "autre", "adverbe", "adverb", "adv", "inny") -> WordKind.OTHER
            else -> WordKind.entries.firstOrNull { it.name.equals(k, ignoreCase = true) }
        }
    }

    fun parseGender(raw: String?): Gender? {
        val g = raw?.let(::fold)?.trimEnd('.') ?: return null
        return when (g) {
            "m", "masc", "masculin", "masculine", "meski", "m1", "m2", "m3" -> Gender.M
            "f", "fem", "feminin", "feminine", "zenski", "z" -> Gender.F
            "n", "neutre", "neuter", "nijaki" -> Gender.N
            else -> null
        }
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('ł', 'l')
            .replace(Regex("\\s+"), " ")

    private fun JsonObject.text(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
        when (val value = this[key]) {
            null, JsonNull -> null
            is JsonPrimitive -> value.contentOrNull
            else -> null
        }
    }

    private fun clean(raw: String?, max: Int): String? {
        val s = raw?.replace(Regex("\\s+"), " ")?.trim() ?: return null
        if (s.isEmpty() || s.equals("null", ignoreCase = true) || s == "-" || s.length > max) return null
        return s
    }

    private fun form(raw: String?): String? = clean(raw, MAX_FORM)?.trim('"', '«', '»', ' ')?.takeIf { s ->
        s.any { it.isLetter() }
    }

    private fun sentence(raw: String?): String? =
        clean(raw, MAX_SENTENCE)?.trim('"', '«', '»', '„', '”', ' ')?.takeIf { s -> s.any { it.isLetter() } }

    private fun bad(detail: String): AiResult.Failure = AiResult.Failure(AiError.BadResponse(detail))
}
