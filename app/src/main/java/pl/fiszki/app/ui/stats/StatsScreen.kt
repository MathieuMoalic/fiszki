package pl.fiszki.app.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.theme.FiszkiTextStyles
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.stats.StudyStats

@Composable
fun StatsScreen() {
    val viewModel = fiszkiViewModel { container, _ -> StatsViewModel.create(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    StatsScreenContent(state)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreenContent(state: StatsUiState) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            when (state) {
                StatsUiState.Loading -> CircularProgressIndicator(Modifier.padding(top = 48.dp))
                StatsUiState.Failed -> Text(
                    stringResource(R.string.stats_load_failed),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(24.dp),
                )
                is StatsUiState.Loaded -> StatsBody(state.stats)
            }
        }
    }
}

@Composable
private fun StatsBody(stats: StudyStats) {
    Column(
        Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(
                label = stringResource(R.string.stats_known_words),
                value = stats.knownWords.toString(),
                hint = stringResource(R.string.stats_known_words_of, stats.totalWords),
                accent = MaterialTheme.fiszki.ratingGood,
                modifier = Modifier.weight(1f),
            )
            Tile(
                label = stringResource(R.string.stats_mastered_words),
                value = stats.masteredWords.toString(),
                hint = stringResource(R.string.stats_mastered_hint),
                accent = MaterialTheme.fiszki.ratingEasy,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(
                label = stringResource(R.string.stats_retention),
                value = stats.retention?.let { stringResource(R.string.stats_retention_value, (it * 100).roundToInt()) }
                    ?: stringResource(R.string.stats_retention_none),
                hint = stringResource(R.string.stats_retention_hint),
                accent = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
            )
            Tile(
                label = stringResource(R.string.stats_streak),
                value = pluralStringResource(R.plurals.stats_streak_days, stats.streakDays, stats.streakDays),
                hint = stringResource(R.string.stats_reviews_today, stats.reviewsToday),
                accent = MaterialTheme.fiszki.warning,
                modifier = Modifier.weight(1f),
            )
        }
        ReviewsSection(stats)
        CardsByStateSection(stats.cardsByState)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Tile(label: String, value: String, hint: String, accent: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.fiszki.cardSurface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = FiszkiTextStyles.Counter, color = accent, maxLines = 1)
            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ReviewsSection(stats: StudyStats) {
    val total = stats.reviewsPerDay.sumOf { it.reviews }
    SectionCard(title = stringResource(R.string.stats_reviews_title)) {
        if (total == 0) {
            Text(
                stringResource(R.string.stats_chart_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val average = total.toDouble() / stats.reviewsPerDay.size.coerceAtLeast(1)
            Text(
                pluralStringResource(R.plurals.stats_reviews_total, total, total) + " · " +
                    stringResource(R.string.stats_reviews_average, averageFormat.format(average)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))
            ReviewsChart(stats.reviewsPerDay, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CardsByStateSection(counts: CardStateCounts) {
    val colors = MaterialTheme.fiszki
    val rows = listOf(
        Triple(R.string.stats_state_new, counts.new, colors.ratingEasy),
        Triple(R.string.stats_state_learning, counts.learning, colors.ratingHard),
        Triple(R.string.stats_state_relearning, counts.relearning, colors.ratingAgain),
        Triple(R.string.stats_state_review, counts.review, colors.ratingGood),
        Triple(R.string.stats_state_locked, counts.locked, MaterialTheme.colorScheme.outline),
        Triple(R.string.stats_state_retired, counts.retired, MaterialTheme.colorScheme.secondary),
    )
    val total = rows.sumOf { it.second }
    SectionCard(title = stringResource(R.string.stats_cards_title)) {
        if (total == 0) {
            Text(
                stringResource(R.string.stats_cards_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            StateBreakdown(rows)
        }
    }
}

@Composable
private fun StateBreakdown(rows: List<Triple<Int, Int, Color>>) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            rows.filter { it.second > 0 }.forEach { (_, count, color) ->
                Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(color))
            }
        }
        Spacer(Modifier.height(14.dp))
        rows.forEach { (label, count, color) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.fiszki.cardSurface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

private val averageFormat = DecimalFormat("0.#", DecimalFormatSymbols(Locale.FRANCE))
