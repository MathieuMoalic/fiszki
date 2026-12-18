package pl.fiszki.app.ui.decks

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.navigation.WordsRoute
import pl.fiszki.app.ui.words.TagChip
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.DeckWithCount

@Composable
fun DecksScreen(
    onBack: () -> Unit,
    onOpenDeck: (deckId: Long) -> Unit,
    onGenerate: (deckId: Long) -> Unit,
    onStudyDeck: (DeckSelection) -> Unit,
) {
    val vm = fiszkiViewModel { c, _ -> DecksViewModel(c.deckRepository, c.clock) }
    val state by vm.state.collectAsStateWithLifecycle()
    DecksContent(
        state = state,
        onBack = onBack,
        onOpenDeck = onOpenDeck,
        onGenerate = onGenerate,
        onStudy = onStudyDeck,
        onCreate = vm::startCreate,
        onRename = vm::startRename,
        onDelete = vm::startDelete,
        onNameChange = vm::onNameChange,
        onConfirmDialog = vm::confirmDialog,
        onDismissDialog = vm::dismissDialog,
        onFailureShown = vm::clearFailure,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecksContent(
    state: DecksUiState,
    onBack: () -> Unit = {},
    onOpenDeck: (Long) -> Unit = {},
    onGenerate: (Long) -> Unit = {},
    onStudy: (DeckSelection) -> Unit = {},
    onCreate: () -> Unit = {},
    onRename: (Deck) -> Unit = {},
    onDelete: (DeckWithCount) -> Unit = {},
    onNameChange: (String) -> Unit = {},
    onConfirmDialog: () -> Unit = {},
    onDismissDialog: () -> Unit = {},
    onFailureShown: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    val failedText = stringResource(R.string.decks_failed)
    LaunchedEffect(state.failed) {
        if (state.failed) {
            snackbar.showSnackbar(failedText)
            onFailureShown()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.decks_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onCreate,
                modifier = Modifier.testTag("decks_add"),
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.decks_new)) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.decks.isEmpty() && state.unassignedCount == 0 -> Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.decks_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.decks_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).testTag("decks_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.decks, key = { it.deck.id }) { deck ->
                    DeckCard(
                        name = deck.deck.name,
                        count = deck.wordCount,
                        builtin = deck.deck.builtin,
                        onOpen = { onOpenDeck(deck.deck.id) },
                        onStudy = { onStudy(DeckSelection.Some(setOf(deck.deck.id))) },
                        menu = { close ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.decks_rename)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = { close(); onRename(deck.deck) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.decks_generate)) },
                                leadingIcon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null) },
                                onClick = { close(); onGenerate(deck.deck.id) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_delete)) },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = { close(); onDelete(deck) },
                            )
                        },
                    )
                }
                if (state.unassignedCount > 0) {
                    item(key = "unassigned") {
                        DeckCard(
                            name = stringResource(R.string.common_no_deck),
                            count = state.unassignedCount,
                            builtin = false,
                            onOpen = { onOpenDeck(WordsRoute.UNASSIGNED_DECK_ID) },
                            onStudy = { onStudy(DeckSelection.Some(emptySet(), includeUnassigned = true)) },
                            menu = null,
                        )
                    }
                }
            }
        }
    }

    when (val dialog = state.dialog) {
        is DeckDialog.Create -> NameDialog(
            title = stringResource(R.string.decks_new),
            name = dialog.name,
            error = dialog.error,
            busy = state.busy,
            onNameChange = onNameChange,
            onConfirm = onConfirmDialog,
            onDismiss = onDismissDialog,
            confirmLabel = stringResource(R.string.decks_create),
        )
        is DeckDialog.Rename -> NameDialog(
            title = stringResource(R.string.decks_rename_title),
            name = dialog.name,
            error = dialog.error,
            busy = state.busy,
            onNameChange = onNameChange,
            onConfirm = onConfirmDialog,
            onDismiss = onDismissDialog,
            confirmLabel = stringResource(R.string.common_save),
        )
        is DeckDialog.Delete -> AlertDialog(
            onDismissRequest = onDismissDialog,
            title = { Text(stringResource(R.string.decks_delete_title, dialog.deck.deck.name)) },
            text = { Text(stringResource(R.string.decks_delete_body)) },
            confirmButton = {
                TextButton(onClick = onConfirmDialog, enabled = !state.busy) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismissDialog) { Text(stringResource(R.string.common_cancel)) } },
        )
        null -> Unit
    }
}

@Composable
private fun DeckCard(
    name: String,
    count: Int,
    builtin: Boolean,
    onOpen: () -> Unit,
    onStudy: () -> Unit,
    menu: (@Composable (close: () -> Unit) -> Unit)?,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (builtin) {
                        TagChip(stringResource(R.string.decks_builtin), MaterialTheme.colorScheme.secondary)
                    }
                }
                Text(
                    pluralStringResource(R.plurals.decks_word_count, count, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onStudy, enabled = count > 0) {
                Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.decks_study, name))
            }
            if (menu != null) {
                var open by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { open = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.decks_actions, name))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        menu { open = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun NameDialog(
    title: String,
    name: String,
    error: DeckNameError?,
    busy: Boolean,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.decks_name)) },
                isError = error != null,
                supportingText = error?.let { e ->
                    {
                        Text(
                            when (e) {
                                DeckNameError.BLANK -> stringResource(R.string.decks_name_blank)
                                DeckNameError.TOO_LONG -> stringResource(R.string.decks_name_too_long, DecksViewModel.MAX_NAME_LENGTH)
                                DeckNameError.EXISTS -> stringResource(R.string.decks_name_exists)
                            },
                        )
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onConfirm() }),
                modifier = Modifier.fillMaxWidth().testTag("deck_name"),
            )
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = !busy) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
