package pl.fiszki.app.ai

import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.ExplainWordRequest
import pl.fiszki.core.ports.GenerateCardsRequest

/**
 * Prompts for the three AI features. They are written in French because the learner is French:
 * models answering in the prompt's language keeps English out of explanations and translations.
 */
object AiPrompts {
    const val MAX_AVOID = 300

    val SYSTEM: String = """
        Tu es un professeur de polonais expérimenté qui prépare du matériel pour un francophone de niveau B1+.
        Tu écris un polonais correct et naturel, avec tous les signes diacritiques (ą, ć, ę, ł, ń, ó, ś, ź, ż).
        Tout ce qui s'adresse à l'apprenant est en français ou en polonais, jamais en anglais.
        Tu réponds uniquement par un objet JSON valide, sans texte avant ou après et sans bloc de code Markdown.
    """.trimIndent()

    fun generateCards(request: GenerateCardsRequest): String {
        val count = request.count.coerceIn(1, 50)
        val avoid = request.avoidPl.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_AVOID)
        return buildString {
            appendLine("Propose $count mots ou expressions polonais utiles sur le thème : « ${request.topic.trim()} ».")
            appendLine("Niveau visé : ${request.level}. Évite les mots de niveau A1 (dom, kot, być, mama…) : vise le vocabulaire courant d'un B1-B2.")
            appendLine()
            appendLine("Règles :")
            appendLine("- Noms : toujours au nominatif singulier, avec leur genre dans \"gender\" (\"M\", \"F\" ou \"N\"). Pas de noms qui n'existent qu'au pluriel (drzwi, spodnie…).")
            appendLine("- Verbes : \"pl\" est TOUJOURS l'infinitif imperfectif et \"plPerfective\" l'infinitif perfectif correspondant (ex. robić / zrobić, kupować / kupić), même quand le perfectif est plus courant (dostawać / dostać, zdążać / zdążyć). \"plPerfective\" vaut null seulement pour un verbe sans partenaire (mieć, bać się) ou bi-aspectuel (awansować). Inclus au moins un tiers de verbes.")
            appendLine("- Adjectifs : au masculin singulier, nominatif.")
            appendLine("- Expressions (PHRASE) : courtes et figées, telles qu'on les dit.")
            appendLine("- \"fr\" : traduction française naturelle et concise, avec l'article défini pour les noms, qui montre le genre français (ex. « la réunion », « l'arrêt de bus ») ; infinitif pour les verbes. Pas d'anglais.")
            appendLine("- \"examplePl\" : une phrase courte (5 à 12 mots), naturelle, qui utilise le mot (forme fléchie permise) ; \"exampleFr\" : sa traduction française.")
            appendLine("- \"note\" : facultative, une remarque très courte en français vraiment utile (rection comme « + génitif », avec le nom français du cas, pluriel ou génitif irrégulier, autre sens fréquent), sinon null. Pas de remarque évidente ou douteuse.")
            appendLine("- Pas de doublons dans la liste, pas de noms propres.")
            if (avoid.isNotEmpty()) {
                appendLine("- L'apprenant connaît déjà ces mots, ne les propose pas : ${avoid.joinToString(", ")}.")
            }
            appendLine()
            appendLine("Format exact de la réponse :")
            append(
                """{"cards": [{"pl": "spotkanie", "fr": "la réunion", "kind": "NOUN", "gender": "N", "plPerfective": null, """ +
                    """"examplePl": "Spotkanie zaczyna się o dziewiątej.", "exampleFr": "La réunion commence à neuf heures.", "note": null}, """ +
                    """{"pl": "załatwiać", "fr": "régler (une affaire)", "kind": "VERB", "gender": null, "plPerfective": "załatwić", """ +
                    """"examplePl": "Muszę dziś załatwić sprawę w urzędzie.", "exampleFr": "Je dois régler une affaire à l'administration aujourd'hui.", "note": null}]}""",
            )
            appendLine()
            append("\"kind\" vaut NOUN, VERB, ADJ, PHRASE ou OTHER (adverbes, prépositions…). Ne reprends pas les deux exemples ci-dessus.")
        }
    }

    fun exampleSentence(word: Word): String = buildString {
        appendLine("Écris une phrase d'exemple en polonais pour ce mot, puis sa traduction en français.")
        appendLine(describe(word))
        appendLine()
        appendLine("Règles :")
        appendLine("- Phrase courte (5 à 12 mots), naturelle, de la vie courante, niveau B1.")
        appendLine("- Elle utilise le mot, éventuellement fléchi (cas, conjugaison). Pour un verbe à deux aspects, utilise l'une des deux formes.")
        appendLine("- Le contexte doit aider à deviner le sens du mot.")
        appendLine("- Traduction française fidèle et naturelle.")
        word.examplePl?.takeIf { it.isNotBlank() }?.let {
            appendLine("- Propose une phrase différente de celle-ci, déjà enregistrée : « $it ».")
        }
        appendLine()
        append("""Format exact de la réponse : {"pl": "…", "fr": "…"}""")
    }

    fun explainWord(request: ExplainWordRequest): String = buildString {
        val word = request.word
        when (request.direction) {
            Direction.PL_FR -> appendLine("L'apprenant révise une carte qui montre le polonais « ${word.plDisplay} » : il doit retrouver le sens français « ${word.fr} ».")
            Direction.FR_PL -> appendLine("L'apprenant révise une carte qui montre le français « ${word.fr} » : il doit retrouver le polonais « ${word.plDisplay} ».")
        }
        appendLine("Il a retourné la carte et demande une aide pour mieux retenir ce mot.")
        appendLine(describe(word))
        appendLine()
        appendLine("Aide-le à retenir ce mot :")
        appendLine("- \"explanation\" : 2 ou 3 phrases courtes en français (60 mots au plus), concrètes : formation du mot (racine, préfixe, suffixe), mots apparentés en polonais ou en français, et selon le cas le genre ou la différence entre les deux aspects.")
        appendLine("- \"mnemonic\" : une astuce mnémotechnique en une phrase (25 mots au plus), en français : association de sons ou image mentale. null si rien de bon ne vient.")
        appendLine("- \"confusables\" : jusqu'à 3 mots polonais réels qu'on confond facilement avec celui-ci (forme ou sens proche), chacun avec sa traduction française. Liste vide s'il n'y en a pas.")
        appendLine("Ne rappelle pas la consigne et n'invente rien : si tu n'es pas sûr d'une étymologie, n'en parle pas.")
        appendLine()
        append("""Format exact de la réponse : {"explanation": "…", "mnemonic": "…", "confusables": [{"pl": "…", "fr": "…"}]}""")
    }

    const val TEST_CONNECTION = "Réponds seulement : OK"

    private fun describe(word: Word): String = buildString {
        append("Mot : « ${word.plDisplay} » = « ${word.fr} » (")
        append(
            when (word.kind) {
                WordKind.NOUN -> "nom" + when (word.gender) {
                    Gender.M -> " masculin"
                    Gender.F -> " féminin"
                    Gender.N -> " neutre"
                    null -> ""
                }
                WordKind.VERB -> if (word.plPerfective.isNullOrBlank()) "verbe" else "verbe, imperfectif / perfectif"
                WordKind.ADJ -> "adjectif"
                WordKind.PHRASE -> "expression"
                WordKind.OTHER -> "autre"
            },
        )
        append(").")
        word.note?.takeIf { it.isNotBlank() }?.let { append(" Note de l'apprenant : ${it.take(300)}") }
    }
}
