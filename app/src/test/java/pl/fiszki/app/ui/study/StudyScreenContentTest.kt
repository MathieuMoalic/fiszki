package pl.fiszki.app.ui.study

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.study.fakes.Samples
import pl.fiszki.app.ui.study.fakes.RegisterComponentActivityRule
import pl.fiszki.app.ui.theme.FiszkiTheme
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.Confusable
import pl.fiszki.core.ports.WordExplanation
import pl.fiszki.core.study.TodayCounts

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class StudyScreenContentTest {
    @get:Rule(order = 0)
    val registerActivity = RegisterComponentActivityRule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val intervals = mapOf(
        Rating.AGAIN to IntervalLabel.Minutes(1),
        Rating.HARD to IntervalLabel.Minutes(6),
        Rating.GOOD to IntervalLabel.Minutes(10),
        Rating.EASY to IntervalLabel.Days(8),
    )

    private fun reviewing(item: pl.fiszki.core.model.CardWithWord, revealed: Boolean) = StudyContent.Reviewing(
        item = item,
        revealed = revealed,
        intervals = intervals,
        counts = QueueCounts(new = 3, learning = 1, review = 4),
        remaining = 8,
    )

    private fun setContent(state: StudyUiState, actions: StudyActions = StudyActions()) {
        compose.setContent { FiszkiTheme { StudyScreenContent(state, actions) } }
    }

    @Test
    fun plFrVerbShowsBothAspectsAndRevealsOnTap() {
        var revealed = 0
        setContent(
            StudyUiState(content = reviewing(Samples.card(1, Samples.robic), revealed = false), audioAvailable = true),
            StudyActions(onReveal = { revealed++ }),
        )

        compose.onNodeWithText("robić / zrobić").assertIsDisplayed()
        compose.onNodeWithText("PL → FR").assertIsDisplayed()
        compose.onNodeWithText("faire").assertDoesNotExist()
        compose.onNodeWithContentDescription("Écouter le mot").assertIsDisplayed()
        compose.onNodeWithText("Afficher la réponse").performClick()
        assertEquals(1, revealed)
    }

    @Test
    fun plFrNounShowsItsGenderChip() {
        setContent(StudyUiState(content = reviewing(Samples.card(1, Samples.kawa), revealed = false)))
        compose.onNodeWithText("kawa").assertIsDisplayed()
        compose.onNodeWithContentDescription("féminin").assertIsDisplayed()
    }

    @Test
    fun frPlVerbHintsTheAspects() {
        val item = Samples.card(2, Samples.robic, Direction.FR_PL, FsrsState.REVIEW)
        setContent(StudyUiState(content = reviewing(item, revealed = false)))
        compose.onNodeWithText("faire").assertIsDisplayed()
        compose.onNodeWithText("(imperfectif / perfectif)").assertIsDisplayed()
        compose.onNodeWithText("robić").assertDoesNotExist()
    }

    @Test
    fun revealedCardShowsAnswerExampleAndRatingButtons() {
        var rated: Rating? = null
        val item = Samples.card(2, Samples.robic, Direction.FR_PL, FsrsState.REVIEW)
        setContent(
            StudyUiState(content = reviewing(item, revealed = true)),
            StudyActions(onRate = { rated = it }),
        )

        compose.onNodeWithText("imperf.").assertIsDisplayed()
        compose.onNodeWithText("robić").assertIsDisplayed()
        compose.onNodeWithText("perf.").assertIsDisplayed()
        compose.onNodeWithText("zrobić").assertIsDisplayed()
        compose.onNodeWithText("Encore").assertIsDisplayed()
        compose.onNodeWithText("Difficile").assertIsDisplayed()
        compose.onNodeWithText("8 j").assertIsDisplayed()
        compose.onNodeWithText("Bien").performClick()
        assertEquals(Rating.GOOD, rated)
    }

    @Test
    fun revealedNounShowsTheExample() {
        setContent(StudyUiState(content = reviewing(Samples.card(1, Samples.kawa), revealed = true)))
        compose.onNodeWithText("le café").assertIsDisplayed()
        compose.onNodeWithText("Piję kawę rano.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Je bois du café le matin.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun noSpeakerButtonsWithoutAVoice() {
        setContent(StudyUiState(content = reviewing(Samples.card(1, Samples.kawa), revealed = true), audioAvailable = false))
        compose.onNodeWithContentDescription("Écouter le mot").assertDoesNotExist()
        compose.onNodeWithContentDescription("Écouter l’exemple").assertDoesNotExist()
    }

    @Test
    fun busyDisablesRatingsAndUndoFollowsCanUndo() {
        setContent(
            StudyUiState(content = reviewing(Samples.card(1, Samples.kawa), revealed = true), busy = true, canUndo = true),
        )
        compose.onNodeWithText("Bien").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Annuler la dernière note").assertIsNotEnabled()
    }

    @Test
    fun undoIsEnabledWhenPossible() {
        var undone = 0
        setContent(
            StudyUiState(content = reviewing(Samples.card(1, Samples.kawa), revealed = false), canUndo = true),
            StudyActions(onUndo = { undone++ }),
        )
        compose.onNodeWithContentDescription("Annuler la dernière note").assertIsEnabled().performClick()
        assertEquals(1, undone)
    }

    @Test
    fun theRevealedSideOffersAnAideMemoire() {
        var explained = 0
        setContent(
            StudyUiState(content = reviewing(Samples.card(1, Samples.kawa), revealed = true)),
            StudyActions(onExplain = { explained++ }),
        )
        compose.onNodeWithTag("study_explain").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Aide-mémoire").performClick()
        assertEquals(1, explained)
    }

    @Test
    fun theFrontSideHasNoAideMemoire() {
        setContent(StudyUiState(content = reviewing(Samples.card(1, Samples.kawa), revealed = false)))
        compose.onNodeWithTag("study_explain").assertDoesNotExist()
        compose.onNodeWithText("Aide-mémoire").assertDoesNotExist()
    }

    @Test
    fun summaryAfterASession() {
        var finished = 0
        setContent(
            StudyUiState(
                content = StudyContent.Finished(TodayCounts(totalReviews = 12), nextDue = null),
                tally = SessionTally(listOf(Rating.GOOD, Rating.AGAIN, Rating.GOOD, Rating.EASY)),
            ),
            StudyActions(onExit = { finished++ }),
        )
        compose.onNodeWithText("Séance terminée\u202F!").assertIsDisplayed()
        compose.onNodeWithText("4 cartes révisées").assertIsDisplayed()
        compose.onNodeWithText("75 % de réussite").assertIsDisplayed()
        compose.onNodeWithText("Aujourd’hui\u00A0: 12 révisions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Actualiser").assertDoesNotExist()
        compose.onNodeWithText("Terminer").performScrollTo().performClick()
        assertEquals(1, finished)
    }

    @Test
    fun nothingToDoState() {
        setContent(StudyUiState(content = StudyContent.Finished(TodayCounts(), nextDue = 1_000L)))
        compose.onNodeWithText("Rien à réviser pour l’instant").assertIsDisplayed()
        compose.onNodeWithText("Actualiser").assertIsDisplayed()
    }

    @Test
    fun loadFailureOffersRetry() {
        var retried = 0
        setContent(StudyUiState(content = StudyContent.Failed), StudyActions(onRefresh = { retried++ }))
        compose.onNodeWithText("Impossible de charger les cartes.").assertIsDisplayed()
        compose.onNodeWithText("Réessayer").performClick()
        assertEquals(1, retried)
    }

    @Test
    fun explanationContentShowsMnemonicConfusablesAndSave() {
        var saved = 0
        val explain = ExplainState(
            item = Samples.card(1, Samples.kawa),
            status = ExplainStatus.Ready(
                WordExplanation("«\u00A0Kawa\u00A0» est féminin.", "Une kawa bien chaude.", listOf(Confusable("kawał", "la blague"))),
            ),
        )
        compose.setContent { FiszkiTheme { ExplainSheetContent(explain, onRetry = {}, onSave = { saved++ }) } }
        compose.onNodeWithText("«\u00A0Kawa\u00A0» est féminin.").assertIsDisplayed()
        compose.onNodeWithText("Une kawa bien chaude.").assertIsDisplayed()
        compose.onNodeWithText("kawał").assertIsDisplayed()
        compose.onNodeWithText("Enregistrer dans la note").performClick()
        assertEquals(1, saved)
    }

    @Test
    fun aHandoverMessageNeverCoversTheRatingButtons() {
        setContent(
            StudyUiState(
                content = reviewing(Samples.card(1, Samples.kawa), revealed = true),
                message = StudyMessage.HandedOver("kawa"),
            ),
        )
        val snackbar = compose.onNodeWithText("Bravo\u202F! «\u00A0kawa\u00A0» passe en FR → PL").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        listOf("Encore", "Difficile", "Bien", "Facile").forEach { label ->
            val button = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(snackbar.bottom <= button.top, "snackbar $snackbar overlaps « $label » $button")
        }
    }

    @Test
    fun aHandoverMessageIsShownBeforeItIsConsumed() {
        var state by mutableStateOf(
            StudyUiState(
                content = reviewing(Samples.card(1, Samples.kawa), revealed = false),
                message = StudyMessage.HandedOver("kawa"),
            ),
        )
        compose.setContent {
            FiszkiTheme { StudyScreenContent(state, StudyActions(onMessageShown = { state = state.copy(message = null) })) }
        }
        compose.onNodeWithText("Bravo\u202F! «\u00A0kawa\u00A0» passe en FR → PL").assertIsDisplayed()
    }

    @Test
    fun explanationErrorsAreInFrench() {
        val explain = ExplainState(Samples.card(1, Samples.kawa), ExplainStatus.Error(AiError.NoApiKey))
        compose.setContent { FiszkiTheme { ExplainSheetContent(explain, onRetry = {}, onSave = {}) } }
        compose.onNodeWithText("Aucune clé API\u00A0: ajoutez-la dans Réglages › Intelligence artificielle.").assertIsDisplayed()
        compose.onNodeWithText("Réessayer").assertIsDisplayed()
    }

    @Test
    fun aMissingKeyOffersTheWayToTheSettings() {
        var opened = 0
        val explain = ExplainState(Samples.card(1, Samples.kawa), ExplainStatus.Error(AiError.NoApiKey))
        compose.setContent { FiszkiTheme { ExplainSheetContent(explain, onRetry = {}, onSave = {}, onOpenSettings = { opened++ }) } }
        compose.onNodeWithText("Ouvrir les réglages").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun aSelectionHeldBackByTheNewCardLimitSaysSo() {
        var opened = 0
        setContent(
            StudyUiState(content = StudyContent.Finished(TodayCounts(totalReviews = 15), nextDue = null, newHeldBack = 12)),
            StudyActions(onOpenStudySettings = { opened++ }),
        )
        compose.onNodeWithText("Limite de nouvelles cartes du jour atteinte\u00A0: 12 mots attendent demain.").assertIsDisplayed()
        compose.onNodeWithText("Modifier la limite").performClick()
        assertEquals(1, opened)
    }
}
