package pl.fiszki.app.ui.words

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pl.fiszki.app.MainActivity

/**
 * The real app (Room, DataStore, adapters) under Robolectric: walks through the screens of this
 * area to catch wiring and runtime crashes the ViewModel tests can't see. It opens no dialog with a
 * text field: under Robolectric an AlertDialog holding an OutlinedTextField never gets idle.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class WordsFlowSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MS)

    private fun awaitText(text: String) = await(hasText(text))

    @Test
    fun addWordBlockDuplicateAndOpenEveryScreen() {
        // The UI only appears once first-launch seeding has finished.
        awaitText("Mots")
        compose.onNodeWithText("Mots").performClick()
        await(hasTestTag("words_add"))
        compose.onNodeWithTag("words_add").performClick()
        awaitText("Ajouter un mot")
        compose.onNodeWithTag("word_pl").performTextInput("herbata")
        compose.onNodeWithTag("word_fr").performTextInput("le thé")
        compose.onNodeWithTag("word_save").performScrollTo().performClick()
        await(hasTestTag("words_list"))
        compose.onNodeWithTag("words_search").performTextInput("herbata")
        await(hasText("herbata") and hasText("le thé") and hasText("Nom"))

        compose.onNodeWithTag("words_add").performClick()
        awaitText("Ajouter un mot")
        compose.onNodeWithTag("word_pl").performTextInput("Herbata")
        awaitText("Ce mot existe déjà")
        compose.onNodeWithContentDescription("Retour").performClick()
        awaitText("Abandonner les modifications\u202F?")
        compose.onNodeWithText("Abandonner").performClick()

        await(hasTestTag("words_list"))
        compose.onNodeWithContentDescription("Paquets").performClick()
        awaitText("Émotions & caractère")
        await(hasTestTag("decks_add"))
        compose.onNodeWithContentDescription("Retour").performClick()

        await(hasTestTag("words_list"))
        compose.onNodeWithContentDescription("Générer avec l’IA").performClick()
        awaitText("Ajoutez une clé API dans Réglages pour utiliser l’IA.")
        compose.onNodeWithContentDescription("Retour").performClick()

        await(hasTestTag("words_list"))
        compose.onNodeWithText("Réglages").performClick()
        awaitText("Nouvelles cartes par jour")
        compose.onNodeWithText("Doublons").performScrollTo().performClick()
        // The bundled starter deck holds the lek / lęk pair on purpose, so the list is not empty.
        await(hasText("lek") or hasText("Aucun doublon détecté"))
    }

    @Test
    fun repeatedBackEventsFromALeavingScreenNeverEmptyTheStack() {
        awaitText("Mots")
        compose.onNodeWithText("Mots").performClick()
        await(hasTestTag("words_list"))
        compose.onNodeWithContentDescription("Paquets").performClick()
        await(hasTestTag("decks_add"))

        // Frozen clock: the screen stays on screen while it leaves, as during a transition.
        compose.mainClock.autoAdvance = false
        val back = compose.onNodeWithContentDescription("Retour")
        repeat(3) { back.performClick() }
        compose.mainClock.autoAdvance = true

        await(hasTestTag("words_list"))
        compose.onNodeWithContentDescription("Retour").assertDoesNotExist()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
