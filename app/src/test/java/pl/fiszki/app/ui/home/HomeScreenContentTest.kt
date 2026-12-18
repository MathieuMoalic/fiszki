package pl.fiszki.app.ui.home

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.study.fakes.Samples
import pl.fiszki.app.ui.study.fakes.RegisterComponentActivityRule
import pl.fiszki.app.ui.theme.FiszkiTheme
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.study.DailyQueue
import pl.fiszki.core.study.SessionOverview
import pl.fiszki.core.study.TodayCounts

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class HomeScreenContentTest {
    @get:Rule(order = 0)
    val registerActivity = RegisterComponentActivityRule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val decks = listOf(
        DeckWithCount(Deck(id = 1, name = "Cuisine"), 25),
        DeckWithCount(Deck(id = 2, name = "Travail & bureau"), 40),
    )

    private fun ready(learning: Int = 1, review: Int = 4, new: Int = 6, streak: Int = 3) = HomeCounts.Ready(
        SessionOverview(
            queue = DailyQueue(
                items = if (learning + review + new > 0) listOf(Samples.card(1, Samples.kawa)) else emptyList(),
                learningCount = learning, reviewCount = review, newCount = new,
            ),
            today = TodayCounts(totalReviews = 9),
            streakDays = streak,
        ),
    )

    @Test
    fun showsCountsChipsAndStartsStudy() {
        var started = 0
        var toggled: Long? = null
        compose.setContent {
            FiszkiTheme {
                HomeScreenContent(
                    HomeUiState(decks = decks, unassignedCount = 2, selection = DeckSelection.Some(setOf(2)), totalWords = 67, counts = ready()),
                    HomeActions(onStartStudy = { started++ }, onToggleDeck = { toggled = it }),
                )
            }
        }
        compose.onNodeWithText("6").assertIsDisplayed()
        compose.onNodeWithText("3 jours de suite").assertIsDisplayed()
        compose.onNodeWithText("Tous").assertIsNotSelected()
        compose.onNode(hasText("Travail & bureau") and hasText("\u00A0· 40")).assertIsSelected()
        compose.onNode(hasText("Sans paquet") and hasText("\u00A0· 2")).assertIsDisplayed()
        compose.onNode(hasText("Cuisine") and hasText("\u00A0· 25")).performScrollTo().performClick()
        assertEquals(1L, toggled)
        compose.onNodeWithText("Réviser (11)").performScrollTo().performClick()
        assertEquals(1, started)
    }

    @Test
    fun theNewCardLimitIsNamedAndLeadsToTheSettings() {
        var opened = 0
        val held = HomeCounts.Ready(
            SessionOverview(
                queue = DailyQueue(items = emptyList(), learningCount = 0, reviewCount = 0, newCount = 0, newHeldBack = 12),
                today = TodayCounts(newIntroduced = 15, totalReviews = 21),
                streakDays = 1,
            ),
        )
        compose.setContent {
            FiszkiTheme {
                HomeScreenContent(
                    HomeUiState(decks = decks, selection = DeckSelection.Some(setOf(2)), totalWords = 67, counts = held),
                    HomeActions(onOpenSettings = { opened++ }),
                )
            }
        }
        compose.onNodeWithText("Limite du jour atteinte, 12 nouvelles en attente\u00A0: modifier").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun aLongDeckNameKeepsItsCountInView() {
        val long = DeckWithCount(Deck(id = 3, name = "Mes mots très importants pour le travail quotidien au bureau et ailleurs"), 12)
        compose.setContent {
            FiszkiTheme {
                HomeScreenContent(HomeUiState(decks = decks + long, totalWords = 79, counts = ready()), HomeActions())
            }
        }
        compose.onNodeWithText("\u00A0· 12", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun emptySelectedDecksSayWhyAndOfferAllDecks() {
        var all = 0
        val empty = DeckWithCount(Deck(id = 3, name = "Nouveau"), 0)
        compose.setContent {
            FiszkiTheme {
                HomeScreenContent(
                    HomeUiState(decks = decks + empty, selection = DeckSelection.Some(setOf(3)), totalWords = 65, counts = ready(0, 0, 0)),
                    HomeActions(onSelectAll = { all++ }),
                )
            }
        }
        compose.onNodeWithText("Tout est à jour. À demain\u202F!").assertDoesNotExist()
        compose.onNodeWithText("Paquets vides", substring = true).performClick()
        assertEquals(1, all)
    }

    @Test
    fun nothingDueDisablesStudy() {
        compose.setContent {
            FiszkiTheme {
                HomeScreenContent(
                    HomeUiState(decks = decks, totalWords = 67, counts = ready(0, 0, 0, streak = 0)),
                    HomeActions(),
                )
            }
        }
        compose.onNodeWithText("Tout est à jour. À demain\u202F!").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Réviser").assertDoesNotExist()
        compose.onNodeWithText("Tous").assertIsSelected()
    }

    @Test
    fun emptyCollectionInvitesToAddWords() {
        var added = 0
        compose.setContent {
            FiszkiTheme { HomeScreenContent(HomeUiState(totalWords = 0), HomeActions(onAddWord = { added++ })) }
        }
        compose.onNodeWithText("Votre collection est vide").assertIsDisplayed()
        compose.onNodeWithText("Réviser").assertDoesNotExist()
        compose.onAllNodesWithTextFirst("Ajouter un mot").performClick()
        assertEquals(1, added)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextFirst(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text))[0]
}
