package pl.fiszki.app.ui.stats

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.study.fakes.RegisterComponentActivityRule
import pl.fiszki.app.ui.theme.FiszkiTheme
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.stats.DayCount
import pl.fiszki.core.stats.StudyStats

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class StatsScreenContentTest {
    @get:Rule(order = 0)
    val registerActivity = RegisterComponentActivityRule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun stats(perDay: (Int) -> Int) = StudyStats(
        reviewsPerDay = (0 until 30).map { DayCount(LocalDate.of(2026, 11, 19).plusDays(it.toLong()), perDay(it)) },
        knownWords = 42,
        masteredWords = 7,
        totalWords = 480,
        cardsByState = CardStateCounts(new = 400, learning = 5, review = 60, relearning = 2, locked = 430, retired = 41),
        retention = 0.873,
        streakDays = 5,
        reviewsToday = 23,
    )

    @Test
    fun showsTilesChartAndStates() {
        compose.setContent { FiszkiTheme { StatsScreenContent(StatsUiState.Loaded(stats { it % 3 })) } }
        compose.onNodeWithText("42").assertIsDisplayed()
        compose.onNodeWithText("sur 480").assertIsDisplayed()
        compose.onNodeWithText("87 %").assertIsDisplayed()
        compose.onNodeWithText("5 jours").assertIsDisplayed()
        compose.onNodeWithText("30 révisions au total · Moyenne\u00A0: 1 par jour").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Verrouillées (FR → PL à venir)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("430").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun emptyStatesWhenNothingWasStudied() {
        compose.setContent {
            FiszkiTheme {
                StatsScreenContent(
                    StatsUiState.Loaded(stats { 0 }.copy(retention = null, cardsByState = CardStateCounts())),
                )
            }
        }
        compose.onNodeWithText("Aucune révision ces 30 derniers jours.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Aucune carte pour l’instant.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun failureMessage() {
        compose.setContent { FiszkiTheme { StatsScreenContent(StatsUiState.Failed) } }
        compose.onNodeWithText("Impossible de calculer les statistiques.").assertIsDisplayed()
    }
}
