package pl.fiszki.app.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlin.reflect.KClass
import pl.fiszki.app.R
import pl.fiszki.app.ui.decks.DecksScreen
import pl.fiszki.app.ui.duplicates.DuplicatesScreen
import pl.fiszki.app.ui.generate.GenerateScreen
import pl.fiszki.app.ui.home.HomeScreen
import pl.fiszki.app.ui.settings.SettingsScreen
import pl.fiszki.app.ui.stats.StatsScreen
import pl.fiszki.app.ui.study.StudyScreen
import pl.fiszki.app.ui.wordedit.WordEditScreen
import pl.fiszki.app.ui.words.WordsScreen

private data class TopLevelTab(
    val route: Any,
    val routeClass: KClass<*>,
    @param:StringRes val label: Int,
    val icon: ImageVector,
)

private val tabs = listOf(
    TopLevelTab(HomeRoute, HomeRoute::class, R.string.nav_home, Icons.Filled.Home),
    TopLevelTab(WordsRoute(), WordsRoute::class, R.string.nav_words, Icons.AutoMirrored.Filled.List),
    TopLevelTab(StatsRoute, StatsRoute::class, R.string.nav_stats, Icons.Filled.BarChart),
    TopLevelTab(SettingsRoute, SettingsRoute::class, R.string.nav_settings, Icons.Filled.Settings),
)

/**
 * The app shell: bottom navigation on the four top-level screens, every other screen pushed on top.
 * Screens own their Scaffold and top bar; this outer Scaffold only adds the bottom bar and consumes
 * its insets so inner Scaffolds don't pad twice.
 */
@Composable
fun FiszkiApp(navController: NavHostController = rememberNavController()) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val showBottomBar = destination == null || tabs.any { destination.isOn(it.routeClass) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = destination?.isOn(tab.routeClass) == true,
                            onClick = { navController.navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
        ) {
            composable<HomeRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                HomeScreen(
                    onStartStudy = { selection -> nav.navigate(StudyRoute.of(selection)) },
                    onOpenDecks = { nav.navigate(DecksRoute) },
                    onOpenGenerate = { nav.navigate(GenerateRoute()) },
                    onOpenDuplicates = { nav.navigate(DuplicatesRoute) },
                    onAddWord = { nav.navigate(WordEditRoute()) },
                    onOpenSettings = { navController.navigateToTab(SettingsRoute) },
                )
            }
            composable<WordsRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                WordsScreen(
                    onAddWord = { deckId -> nav.navigate(WordEditRoute(deckId = deckId ?: NO_ID)) },
                    onEditWord = { wordId -> nav.navigate(WordEditRoute(wordId = wordId)) },
                    onOpenDecks = { nav.navigate(DecksRoute) },
                    onOpenGenerate = { deckId -> nav.navigate(GenerateRoute(deckId = deckId ?: NO_ID)) },
                    onOpenDuplicates = { nav.navigate(DuplicatesRoute) },
                )
            }
            composable<StatsRoute> {
                StatsScreen()
            }
            composable<SettingsRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                SettingsScreen(
                    onOpenDuplicates = { nav.navigate(DuplicatesRoute) },
                    onOpenDecks = { nav.navigate(DecksRoute) },
                )
            }
            composable<StudyRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                StudyScreen(
                    onExit = { nav.back() },
                    onEditWord = { wordId -> nav.navigate(WordEditRoute(wordId = wordId)) },
                    onOpenAiSettings = { nav.navigate(PushedSettingsRoute(scrollToAi = true)) },
                    onOpenStudySettings = { nav.navigate(PushedSettingsRoute()) },
                )
            }
            composable<PushedSettingsRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                SettingsScreen(
                    onOpenDuplicates = { nav.navigate(DuplicatesRoute) },
                    onOpenDecks = { nav.navigate(DecksRoute) },
                    onBack = { nav.back() },
                    scrollToAi = entry.toRoute<PushedSettingsRoute>().scrollToAi,
                )
            }
            composable<WordEditRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                WordEditScreen(
                    onDone = { nav.back() },
                    onOpenWord = { wordId ->
                        nav.navigate(WordEditRoute(wordId = wordId)) {
                            popUpTo<WordEditRoute> { inclusive = true }
                        }
                    },
                )
            }
            composable<DecksRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                DecksScreen(
                    onBack = { nav.back() },
                    onOpenDeck = { deckId -> nav.navigate(WordsRoute(deckId = deckId)) },
                    onGenerate = { deckId -> nav.navigate(GenerateRoute(deckId = deckId)) },
                    onStudyDeck = { selection -> nav.navigate(StudyRoute.of(selection)) },
                )
            }
            composable<GenerateRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                GenerateScreen(
                    onBack = { nav.back() },
                    onDone = { nav.back() },
                )
            }
            composable<DuplicatesRoute> { entry ->
                val nav = ScreenNavigator(navController, entry)
                DuplicatesScreen(
                    onBack = { nav.back() },
                    onOpenWord = { wordId -> nav.navigate(WordEditRoute(wordId = wordId)) },
                )
            }
        }
    }
}

/**
 * Navigation requested by the screen of [entry]. It acts only while that screen is the top of the
 * stack: a second back event from a screen already leaving (a held key, a hardware keyboard, a
 * double tap) would otherwise pop the screen below it too, down to an empty stack and a blank page.
 */
private class ScreenNavigator(private val navController: NavHostController, private val entry: NavBackStackEntry) {
    private val active: Boolean get() = navController.currentBackStackEntry?.id == entry.id

    fun back() {
        if (active && navController.previousBackStackEntry != null) navController.popBackStack()
    }

    fun <T : Any> navigate(route: T, builder: NavOptionsBuilder.() -> Unit = {}) {
        if (active) navController.navigate(route, builder)
    }
}

private fun NavDestination.isOn(routeClass: KClass<*>): Boolean =
    hierarchy.any { it.hasRoute(routeClass) }

private fun NavHostController.navigateToTab(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
