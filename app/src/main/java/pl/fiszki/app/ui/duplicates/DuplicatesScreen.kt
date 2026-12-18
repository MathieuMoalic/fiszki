package pl.fiszki.app.ui.duplicates

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.SnackbarClearance
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.app.ui.words.GenderChip
import pl.fiszki.app.ui.words.KindChip
import pl.fiszki.app.ui.words.TagChip
import pl.fiszki.core.duplicates.DuplicateKind
import pl.fiszki.core.model.Word

@Composable
fun DuplicatesScreen(
    onBack: () -> Unit,
    onOpenWord: (wordId: Long) -> Unit,
) {
    val vm = fiszkiViewModel { c, _ -> DuplicatesViewModel(c.duplicateService, c.cardRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    DuplicatesContent(
        state = state,
        onBack = onBack,
        onOpenWord = onOpenWord,
        onMerge = vm::requestMerge,
        onConfirmMerge = vm::confirmMerge,
        onDismissMerge = vm::dismissMerge,
        onDismissPair = vm::dismissPair,
        onMessageShown = vm::messageShown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesContent(
    state: DuplicatesUiState,
    onBack: () -> Unit = {},
    onOpenWord: (Long) -> Unit = {},
    onMerge: (DuplicatePairItem) -> Unit = {},
    onConfirmMerge: () -> Unit = {},
    onDismissMerge: () -> Unit = {},
    onDismissPair: (DuplicatePairItem) -> Unit = {},
    onMessageShown: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    val failedText = stringResource(R.string.duplicates_failed)
    val mergedText = state.lastMerge?.let { stringResource(R.string.duplicates_merged, it.kept.plDisplay) }
    LaunchedEffect(state.failed, state.lastMerge) {
        when {
            state.failed -> snackbar.showSnackbar(failedText)
            mergedText != null -> snackbar.showSnackbar(mergedText)
            else -> return@LaunchedEffect
        }
        onMessageShown()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.duplicates_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.items.isEmpty() -> Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.fiszki.success,
                    modifier = Modifier.size(48.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.duplicates_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.duplicates_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).testTag("duplicates_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = SnackbarClearance),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        pluralStringResource(R.plurals.duplicates_count, state.items.size, state.items.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(state.items, key = { "${it.key.lowId}-${it.key.highId}" }) { item ->
                    PairCard(
                        item = item,
                        busy = item.key in state.busy,
                        onOpenWord = onOpenWord,
                        onMerge = { onMerge(item) },
                        onDismiss = { onDismissPair(item) },
                    )
                }
            }
        }
    }

    state.confirmMerge?.let { item ->
        AlertDialog(
            onDismissRequest = onDismissMerge,
            title = { Text(stringResource(R.string.duplicates_merge_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.duplicates_merge_keep, item.keep.plDisplay, item.drop.plDisplay))
                    Text(stringResource(R.string.duplicates_merge_rule_decks))
                    Text(stringResource(R.string.duplicates_merge_rule_cards))
                    Text(stringResource(R.string.duplicates_merge_rule_history))
                    Text(stringResource(R.string.duplicates_merge_rule_fields, item.keep.plDisplay))
                }
            },
            confirmButton = { TextButton(onClick = onConfirmMerge) { Text(stringResource(R.string.duplicates_merge)) } },
            dismissButton = { TextButton(onClick = onDismissMerge) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun PairCard(
    item: DuplicatePairItem,
    busy: Boolean,
    onOpenWord: (Long) -> Unit,
    onMerge: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Row(
                Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.pair.kind == DuplicateKind.EXACT) {
                    TagChip(stringResource(R.string.duplicates_kind_exact), MaterialTheme.colorScheme.error)
                } else {
                    TagChip(stringResource(R.string.duplicates_kind_near), MaterialTheme.colorScheme.tertiary)
                    Text(
                        nearReasonsText(item.pair.reasons),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            PairWord(item.keep, kept = true, reviews = item.keepReviews, onClick = { onOpenWord(item.keep.id) })
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            PairWord(item.drop, kept = false, reviews = item.dropReviews, onClick = { onOpenWord(item.drop.id) })
            Text(
                stringResource(
                    if (item.keepIsAhead) R.string.duplicates_keep_hint else R.string.duplicates_keep_hint_older,
                    item.keep.plDisplay,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(12.dp))
                }
                // A near pair is often two real words (lek / lęk): merging is not offered as the default there.
                if (item.pair.kind == DuplicateKind.EXACT) {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.duplicates_dismiss)) }
                    Button(onClick = onMerge, enabled = !busy) { Text(stringResource(R.string.duplicates_merge)) }
                } else {
                    OutlinedButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.duplicates_dismiss)) }
                    Spacer(Modifier.size(8.dp))
                    OutlinedButton(onClick = onMerge, enabled = !busy) { Text(stringResource(R.string.duplicates_merge)) }
                }
            }
        }
    }
}

@Composable
private fun PairWord(word: Word, kept: Boolean, reviews: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(word.plDisplay, style = MaterialTheme.typography.titleMedium)
                word.gender?.let { GenderChip(it) }
                KindChip(word.kind)
            }
            Text(word.fr, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                pluralStringResource(R.plurals.duplicates_reviews, reviews, reviews),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        if (kept) {
            TagChip(stringResource(R.string.duplicates_kept), MaterialTheme.fiszki.success)
        }
    }
}
