package pl.fiszki.app.ui.study

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.model.Rating

@Composable
fun StudyScreen(
    onExit: () -> Unit,
    onEditWord: (wordId: Long) -> Unit,
    onOpenAiSettings: () -> Unit = {},
    onOpenStudySettings: () -> Unit = {},
) {
    val viewModel = fiszkiViewModel { container, handle -> StudyViewModel.create(container, handle) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Coming back from the word editor: show the edited word, not the stale copy.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    StudyScreenContent(
        state = state,
        actions = StudyActions(
            onExit = onExit,
            onEditWord = onEditWord,
            onReveal = viewModel::reveal,
            onRate = viewModel::rate,
            onUndo = viewModel::undo,
            onRefresh = viewModel::refresh,
            onSpeak = viewModel::speak,
            onExplain = viewModel::explainLastMistake,
            onRetryExplain = viewModel::retryExplain,
            onDismissExplain = viewModel::dismissExplain,
            onSaveExplanation = viewModel::saveExplanationToNote,
            onMessageShown = viewModel::consumeMessage,
            onOpenAiSettings = onOpenAiSettings,
            onOpenStudySettings = onOpenStudySettings,
        ),
    )
}

data class StudyActions(
    val onExit: () -> Unit = {},
    val onEditWord: (Long) -> Unit = {},
    val onReveal: () -> Unit = {},
    val onRate: (Rating) -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onSpeak: (String) -> Unit = {},
    val onExplain: () -> Unit = {},
    val onRetryExplain: () -> Unit = {},
    val onDismissExplain: () -> Unit = {},
    val onSaveExplanation: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
    val onOpenAiSettings: () -> Unit = {},
    val onOpenStudySettings: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreenContent(state: StudyUiState, actions: StudyActions) {
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val text = when (message) {
            is StudyMessage.HandedOver -> context.getString(R.string.study_msg_handed_over, message.word)
            is StudyMessage.Reactivated -> context.getString(R.string.study_msg_reactivated, message.word)
            is StudyMessage.Retired -> context.getString(R.string.study_msg_retired, message.word)
            StudyMessage.RateFailed -> context.getString(R.string.study_msg_rate_failed)
            StudyMessage.UndoFailed -> context.getString(R.string.study_msg_undo_failed)
        }
        // Consuming first would change the effect's key and cancel the snackbar before it shows.
        snackbarHostState.showSnackbar(text)
        actions.onMessageShown()
    }

    val reviewing = state.content as? StudyContent.Reviewing
    Scaffold(
        topBar = {
            TopAppBar(
                title = { if (reviewing != null) QueueCounters(reviewing.counts) },
                navigationIcon = {
                    IconButton(onClick = actions.onExit) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.study_close))
                    }
                },
                actions = {
                    IconButton(onClick = actions.onUndo, enabled = state.canUndo && !state.busy) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.study_undo))
                    }
                    if (reviewing != null) {
                        IconButton(onClick = { actions.onEditWord(reviewing.item.word.id) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.study_edit_word))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = { if (reviewing != null) ReviewActionBar(reviewing, state.busy, actions) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val done = state.tally.total
            if (reviewing != null) {
                val total = done + reviewing.remaining
                val progressDescription = stringResource(R.string.study_progress_description, done, total)
                LinearProgressIndicator(
                    progress = { if (total == 0) 0f else done.toFloat() / total },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .semantics { contentDescription = progressDescription },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    drawStopIndicator = {},
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (val content = state.content) {
                    StudyContent.Loading -> CircularProgressIndicator()
                    StudyContent.Failed -> LoadFailed(actions.onRefresh)
                    is StudyContent.Finished -> SessionSummary(
                        finished = content,
                        tally = state.tally,
                        onRefresh = actions.onRefresh,
                        onFinish = actions.onExit,
                        onOpenSettings = actions.onOpenStudySettings,
                    )
                    is StudyContent.Reviewing -> ReviewingPane(content, state, actions)
                }
            }
        }
    }

    state.explain?.let { explain ->
        ExplainSheet(
            state = explain,
            onDismiss = actions.onDismissExplain,
            onRetry = actions.onRetryExplain,
            onSave = actions.onSaveExplanation,
            onOpenSettings = actions.onOpenAiSettings,
        )
    }
}

@Composable
private fun ReviewingPane(reviewing: StudyContent.Reviewing, state: StudyUiState, actions: StudyActions) {
    Column(
        Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.lastFailed?.let { failed ->
            MissedBanner(word = failed.word.plDisplay, onExplain = actions.onExplain)
        }
        AnimatedContent(
            targetState = reviewing,
            contentKey = { it.item.card.id },
            transitionSpec = {
                (slideInHorizontally(tween(220)) { it / 6 } + fadeIn(tween(220))) togetherWith fadeOut(tween(120))
            },
            modifier = Modifier.weight(1f),
            label = "card",
        ) { shown ->
            FlashCard(
                item = shown.item,
                revealed = shown.revealed,
                audioAvailable = state.audioAvailable,
                onReveal = actions.onReveal,
                onSpeak = actions.onSpeak,
            )
        }
    }
}

// In the Scaffold's bottom bar rather than the content, so snackbars stack above the buttons instead of covering them.
@Composable
private fun ReviewActionBar(reviewing: StudyContent.Reviewing, busy: Boolean, actions: StudyActions) {
    Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
        Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            if (reviewing.revealed) {
                RatingBar(intervals = reviewing.intervals, enabled = !busy, onRate = actions.onRate)
            } else {
                Button(
                    onClick = actions.onReveal,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(stringResource(R.string.study_show_answer), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun MissedBanner(word: String, onExplain: () -> Unit) {
    Surface(
        color = MaterialTheme.fiszki.ratingAgain.copy(alpha = 0.12f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.study_missed, word),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onExplain, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.study_explain))
            }
        }
    }
}

@Composable
private fun QueueCounters(counts: QueueCounts) {
    val description = stringResource(
        R.string.study_counts_description,
        pluralStringResource(R.plurals.study_counts_new, counts.new, counts.new),
        pluralStringResource(R.plurals.study_counts_learning, counts.learning, counts.learning),
        pluralStringResource(R.plurals.study_counts_review, counts.review, counts.review),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        Counter(counts.new, MaterialTheme.fiszki.ratingEasy)
        Counter(counts.learning, MaterialTheme.fiszki.ratingAgain)
        Counter(counts.review, MaterialTheme.fiszki.ratingGood)
    }
}

@Composable
private fun Counter(value: Int, color: androidx.compose.ui.graphics.Color) {
    Text(value.toString(), style = MaterialTheme.typography.titleLarge, color = color)
}

@Composable
private fun LoadFailed(onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
        Text(
            stringResource(R.string.study_load_failed),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(16.dp))
        FilledTonalButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.common_retry))
        }
    }
}
