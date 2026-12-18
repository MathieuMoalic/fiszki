package pl.fiszki.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.theme.FiszkiTextStyles
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.model.DeckSelection

@Composable
fun HomeScreen(
    onStartStudy: (DeckSelection) -> Unit,
    onOpenDecks: () -> Unit,
    onOpenGenerate: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onAddWord: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val viewModel = fiszkiViewModel { container, _ -> HomeViewModel.create(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    HomeScreenContent(
        state = state,
        actions = HomeActions(
            onStartStudy = { onStartStudy(state.selection) },
            onSelectAll = viewModel::selectAll,
            onToggleDeck = viewModel::toggleDeck,
            onToggleUnassigned = viewModel::toggleUnassigned,
            onOpenDecks = onOpenDecks,
            onOpenGenerate = onOpenGenerate,
            onOpenDuplicates = onOpenDuplicates,
            onAddWord = onAddWord,
            onOpenSettings = onOpenSettings,
        ),
    )
}

data class HomeActions(
    val onStartStudy: () -> Unit = {},
    val onSelectAll: () -> Unit = {},
    val onToggleDeck: (Long) -> Unit = {},
    val onToggleUnassigned: () -> Unit = {},
    val onOpenDecks: () -> Unit = {},
    val onOpenGenerate: () -> Unit = {},
    val onOpenDuplicates: () -> Unit = {},
    val onAddWord: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
)

@Composable
fun HomeScreenContent(
    state: HomeUiState,
    actions: HomeActions,
    zone: ZoneId = ZoneId.systemDefault(),
    nowMillis: Long = System.currentTimeMillis(),
) {
    // The insets go outside the scroll so content never slides under the status bar (no top bar here).
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Header(zone, nowMillis)
            if (state.isCollectionEmpty) {
                EmptyCollectionCard(actions)
            } else {
                TodayCard(state.counts, zone, state.isSelectionEmpty, actions)
                DeckPicker(state, actions)
            }
            Shortcuts(actions)
        }
    }
}

@Composable
private fun Header(zone: ZoneId, nowMillis: Long) {
    val date = remember(nowMillis, zone) {
        DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
            .format(Instant.ofEpochMilli(nowMillis).atZone(zone))
            .replaceFirstChar { it.titlecase(Locale.FRENCH) }
    }
    Column(Modifier.padding(top = 8.dp)) {
        Text(date, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.home_greeting),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun TodayCard(
    counts: HomeCounts,
    zone: ZoneId,
    selectionEmpty: Boolean,
    actions: HomeActions,
) {
    val ready = counts as? HomeCounts.Ready
    val limitReached = ready != null && !ready.canStudy && ready.nextDue == null && ready.newHeldBack > 0
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.fiszki.cardSurface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.home_today),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(Modifier.fillMaxWidth()) {
                Stat(R.string.home_due_label, ready?.due, MaterialTheme.fiszki.ratingGood, Modifier.weight(1f))
                Stat(R.string.home_new_label, ready?.new, MaterialTheme.fiszki.ratingEasy, Modifier.weight(1f))
                Stat(R.string.home_done_label, ready?.reviewsToday, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
            }
            StreakLine(ready?.streakDays)
            // Nothing due is said inside the button rather than in an extra line, so the card keeps
            // its height and the deck chips below don't move while the user taps them.
            Button(
                onClick = when {
                    selectionEmpty -> actions.onSelectAll
                    limitReached -> actions.onOpenSettings
                    else -> actions.onStartStudy
                },
                enabled = ready?.canStudy == true || selectionEmpty || limitReached,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                val total = ready?.let { it.due + it.new } ?: 0
                val label = when {
                    counts is HomeCounts.Failed -> stringResource(R.string.home_counts_failed)
                    selectionEmpty -> stringResource(R.string.home_selection_empty)
                    limitReached -> (ready?.newHeldBack ?: 0).let { pluralStringResource(R.plurals.home_new_limit_reached, it, it) }
                    ready != null && !ready.canStudy ->
                        ready.nextDue?.let { stringResource(R.string.home_next_due, clock(it, zone)) }
                            ?: stringResource(R.string.home_come_back_tomorrow)
                    total > 0 -> stringResource(R.string.home_start_study_count, total)
                    else -> stringResource(R.string.home_start_study)
                }
                if (ready?.canStudy == true && !selectionEmpty) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                }
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Stat(label: Int, value: Int?, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value?.toString() ?: stringResource(R.string.home_counts_unknown),
            style = FiszkiTextStyles.Counter,
            color = color,
        )
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StreakLine(streakDays: Int?) {
    if (streakDays == null) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            Icons.Outlined.LocalFireDepartment,
            contentDescription = null,
            tint = if (streakDays > 0) MaterialTheme.fiszki.warning else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(20.dp),
        )
        Text(
            if (streakDays > 0) pluralStringResource(R.plurals.home_streak, streakDays, streakDays)
            else stringResource(R.string.home_streak_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeckPicker(state: HomeUiState, actions: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.home_decks_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = actions.onOpenDecks) { Text(stringResource(R.string.home_manage_decks)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeckChip(
                name = stringResource(R.string.common_all_decks),
                count = null,
                selected = state.selection == DeckSelection.All,
                onClick = actions.onSelectAll,
            )
            state.decks.forEach { deckWithCount ->
                DeckChip(
                    name = deckWithCount.deck.name,
                    count = deckWithCount.wordCount,
                    selected = state.isDeckSelected(deckWithCount.deck.id),
                    onClick = { actions.onToggleDeck(deckWithCount.deck.id) },
                )
            }
            if (state.unassignedCount > 0 || state.isUnassignedSelected) {
                DeckChip(
                    name = stringResource(R.string.common_no_deck),
                    count = state.unassignedCount,
                    selected = state.isUnassignedSelected,
                    onClick = actions.onToggleUnassigned,
                )
            }
        }
        if (state.decks.isEmpty() && state.totalWords != null) {
            Text(
                stringResource(R.string.home_no_decks),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DeckChip(name: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        // Only the name is cut short: the word count is what tells the decks apart.
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (count != null) Text(stringResource(R.string.home_deck_chip_count, count), maxLines = 1, softWrap = false)
            }
        },
        // Always an icon, so selecting a chip never changes its width and reflows the chips after it.
        leadingIcon = {
            Icon(
                if (selected) Icons.Filled.Check else Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(FilterChipDefaults.IconSize),
            )
        },
        modifier = Modifier.heightIn(min = 40.dp),
    )
}

@Composable
private fun EmptyCollectionCard(actions: HomeActions) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.fiszki.cardSurface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.home_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.home_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = actions.onAddWord, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.home_add_word))
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = actions.onOpenGenerate, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.home_generate))
            }
        }
    }
}

@Composable
private fun Shortcuts(actions: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.home_shortcuts_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Shortcut(Icons.AutoMirrored.Filled.PlaylistAdd, R.string.home_add_word, actions.onAddWord, Modifier.weight(1f))
            Shortcut(Icons.Outlined.AutoAwesome, R.string.home_generate, actions.onOpenGenerate, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Shortcut(Icons.Outlined.Folder, R.string.home_decks, actions.onOpenDecks, Modifier.weight(1f))
            Shortcut(Icons.Outlined.ContentCopy, R.string.home_duplicates, actions.onOpenDuplicates, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Shortcut(icon: ImageVector, label: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.heightIn(min = 64.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun clock(millis: Long, zone: ZoneId): String = clockFormat.format(Instant.ofEpochMilli(millis).atZone(zone))
