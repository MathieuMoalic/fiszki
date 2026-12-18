package pl.fiszki.app.ui.wordedit

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.toRoute
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.SnackbarClearance
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.duplicates.nearReasonsText
import pl.fiszki.app.ui.generate.aiErrorText
import pl.fiszki.app.ui.navigation.WordEditRoute
import pl.fiszki.app.ui.words.GenderChip
import pl.fiszki.app.ui.words.KindChip
import pl.fiszki.app.ui.words.labelRes
import pl.fiszki.app.ui.words.longRes
import pl.fiszki.core.duplicates.ExactDuplicate
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind

@Composable
fun WordEditScreen(
    onDone: () -> Unit,
    onOpenWord: (wordId: Long) -> Unit,
) {
    val vm = fiszkiViewModel { c, handle ->
        val route = handle.toRoute<WordEditRoute>()
        WordEditViewModel(
            wordId = route.wordId,
            initialDeckId = route.deckId,
            words = c.wordRepository,
            decks = c.deckRepository,
            settings = c.settingsRepository,
            wordService = c.wordService,
            ai = c.aiAssistant,
            handle = handle,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            when (event) {
                is WordEditEvent.Leave -> when (val target = event.target) {
                    LeaveTarget.Back -> onDone()
                    is LeaveTarget.OpenWord -> onOpenWord(target.wordId)
                }
                WordEditEvent.Saved, WordEditEvent.Deleted -> onDone()
                is WordEditEvent.AddedToDecks -> {
                    val msg = context.getString(
                        R.string.word_added_to_decks,
                        event.word.plDisplay,
                        event.deckNames.joinToString(", "),
                    )
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }
        }
    }
    BackHandler(enabled = state.hasUnsavedChanges) { vm.requestLeave(LeaveTarget.Back) }
    WordEditContent(
        state = state,
        actions = WordEditActions(
            onBack = { vm.requestLeave(LeaveTarget.Back) },
            onPlChange = vm::onPlChange,
            onFrChange = vm::onFrChange,
            onKindChange = vm::onKindChange,
            onGenderChange = vm::onGenderChange,
            onPerfectiveChange = vm::onPerfectiveChange,
            onExamplePlChange = vm::onExamplePlChange,
            onExampleFrChange = vm::onExampleFrChange,
            onNoteChange = vm::onNoteChange,
            onToggleDeck = vm::onToggleDeck,
            onSave = { vm.save() },
            onConfirmNear = vm::confirmNearDuplicate,
            onDismissNear = vm::dismissNearConfirmation,
            onOpenWord = { vm.requestLeave(LeaveTarget.OpenWord(it)) },
            onAddExistingToDecks = vm::addExistingToDecks,
            onRequestDelete = vm::requestDelete,
            onConfirmDelete = vm::confirmDelete,
            onDismissDelete = vm::dismissDelete,
            onRequestExample = vm::requestExample,
            onAcceptExample = vm::acceptExample,
            onDismissExample = vm::dismissExample,
            onConfirmLeave = vm::confirmLeave,
            onDismissLeave = vm::dismissLeave,
        ),
    )
}

class WordEditActions(
    val onBack: () -> Unit = {},
    val onPlChange: (String) -> Unit = {},
    val onFrChange: (String) -> Unit = {},
    val onKindChange: (WordKind) -> Unit = {},
    val onGenderChange: (Gender?) -> Unit = {},
    val onPerfectiveChange: (String) -> Unit = {},
    val onExamplePlChange: (String) -> Unit = {},
    val onExampleFrChange: (String) -> Unit = {},
    val onNoteChange: (String) -> Unit = {},
    val onToggleDeck: (Long) -> Unit = {},
    val onSave: () -> Unit = {},
    val onConfirmNear: () -> Unit = {},
    val onDismissNear: () -> Unit = {},
    val onOpenWord: (Long) -> Unit = {},
    val onAddExistingToDecks: (ExactDuplicate) -> Unit = {},
    val onRequestDelete: () -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onRequestExample: () -> Unit = {},
    val onAcceptExample: () -> Unit = {},
    val onDismissExample: () -> Unit = {},
    val onConfirmLeave: () -> Unit = {},
    val onDismissLeave: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordEditContent(state: WordEditUiState, actions: WordEditActions) {
    val snackbar = remember { SnackbarHostState() }
    val errorText = stringResource(R.string.word_save_failed)
    LaunchedEffect(state.failed) {
        if (state.failed) snackbar.showSnackbar(errorText)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (state.isNew) R.string.word_add_title else R.string.word_edit_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    if (!state.isNew && !state.notFound && !state.loading) {
                        IconButton(onClick = actions.onRequestDelete) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete))
                        }
                    }
                    TextButton(onClick = actions.onSave, enabled = state.saveEnabled) {
                        Text(stringResource(R.string.common_save))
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
            state.notFound -> Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.word_not_found), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = actions.onBack) { Text(stringResource(R.string.common_back)) }
            }
            else -> WordForm(state = state, actions = actions, modifier = Modifier.padding(padding))
        }
    }

    state.nearConfirmation?.let { near ->
        AlertDialog(
            onDismissRequest = actions.onDismissNear,
            title = { Text(stringResource(R.string.word_near_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.word_near_confirm_body))
                    near.forEach { NearLine(it) }
                }
            },
            confirmButton = {
                TextButton(onClick = actions.onConfirmNear) { Text(stringResource(R.string.word_save_anyway)) }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissNear) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
    if (state.confirmLeave != null) {
        AlertDialog(
            onDismissRequest = actions.onDismissLeave,
            title = { Text(stringResource(R.string.word_discard_title)) },
            text = { Text(stringResource(R.string.word_discard_body)) },
            confirmButton = {
                TextButton(onClick = actions.onConfirmLeave) {
                    Text(stringResource(R.string.word_discard_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissLeave) { Text(stringResource(R.string.word_discard_keep)) }
            },
        )
    }
    if (state.confirmDelete) {
        AlertDialog(
            onDismissRequest = actions.onDismissDelete,
            title = { Text(stringResource(R.string.word_delete_title, state.form.pl.trim())) },
            text = { Text(stringResource(R.string.word_delete_body)) },
            confirmButton = {
                TextButton(onClick = actions.onConfirmDelete) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissDelete) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
    when (val example = state.example) {
        is ExampleState.Preview -> AlertDialog(
            onDismissRequest = actions.onDismissExample,
            title = { Text(stringResource(R.string.example_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(example.sentence.pl, style = MaterialTheme.typography.titleMedium)
                    Text(
                        example.sentence.fr,
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = actions.onAcceptExample) { Text(stringResource(R.string.example_use)) } },
            dismissButton = {
                Row {
                    TextButton(onClick = actions.onRequestExample) { Text(stringResource(R.string.example_another)) }
                    TextButton(onClick = actions.onDismissExample) { Text(stringResource(R.string.common_cancel)) }
                }
            },
        )
        is ExampleState.Failed -> AlertDialog(
            onDismissRequest = actions.onDismissExample,
            title = { Text(stringResource(R.string.example_failed_title)) },
            text = { Text(aiErrorText(example.error)) },
            confirmButton = { TextButton(onClick = actions.onRequestExample) { Text(stringResource(R.string.common_retry)) } },
            dismissButton = { TextButton(onClick = actions.onDismissExample) { Text(stringResource(R.string.common_close)) } },
        )
        else -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordForm(state: WordEditUiState, actions: WordEditActions, modifier: Modifier = Modifier) {
    val form = state.form
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionLabel(stringResource(R.string.word_kind))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WordKind.entries.forEach { kind ->
                FilterChip(
                    selected = form.kind == kind,
                    onClick = { actions.onKindChange(kind) },
                    label = { Text(stringResource(kind.labelRes())) },
                )
            }
        }

        OutlinedTextField(
            value = form.pl,
            onValueChange = actions.onPlChange,
            label = {
                Text(stringResource(if (form.kind == WordKind.VERB) R.string.word_pl_imperfective else R.string.word_pl))
            },
            supportingText = when {
                state.showErrors && state.plMissing -> ({ Text(stringResource(R.string.word_required)) })
                state.duplicates.isExact -> ({
                    val existing = state.duplicates.exact.first().existing
                    Text(stringResource(R.string.word_exact_inline, existing.plDisplay, existing.fr))
                })
                form.kind == WordKind.NOUN -> ({ Text(stringResource(R.string.word_pl_noun_hint)) })
                else -> null
            },
            isError = state.showErrors && state.plMissing || state.duplicates.isExact,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
            modifier = Modifier.fillMaxWidth().testTag("word_pl"),
        )

        if (form.kind == WordKind.VERB) {
            OutlinedTextField(
                value = form.plPerfective,
                onValueChange = actions.onPerfectiveChange,
                label = { Text(stringResource(R.string.word_pl_perfective)) },
                supportingText = { Text(stringResource(R.string.word_pl_perfective_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("word_perfective"),
            )
        }

        if (form.kind == WordKind.NOUN) {
            SectionLabel(stringResource(R.string.word_gender))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Gender.entries.forEach { gender ->
                    FilterChip(
                        selected = form.gender == gender,
                        onClick = { actions.onGenderChange(if (form.gender == gender) null else gender) },
                        label = { Text(stringResource(gender.longRes())) },
                    )
                }
            }
        }

        OutlinedTextField(
            value = form.fr,
            onValueChange = actions.onFrChange,
            label = { Text(stringResource(R.string.word_fr)) },
            supportingText = if (state.showErrors && state.frMissing) ({ Text(stringResource(R.string.word_required)) }) else null,
            isError = state.showErrors && state.frMissing,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("word_fr"),
        )

        // The card with "Ouvrir" / "Ajouter à ce paquet" appears below the keyboard otherwise.
        val duplicateCard = remember { BringIntoViewRequester() }
        LaunchedEffect(state.duplicates.isExact, state.duplicates.near.size) {
            if (!state.duplicates.isClean) duplicateCard.bringIntoView()
        }
        Box(Modifier.bringIntoViewRequester(duplicateCard)) {
            DuplicateFeedback(state = state, actions = actions)
        }

        SectionLabel(stringResource(R.string.word_decks))
        if (state.decks.isEmpty()) {
            Text(
                stringResource(R.string.word_no_decks),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.decks.forEach { deck ->
                    FilterChip(
                        selected = deck.id in form.deckIds,
                        onClick = { actions.onToggleDeck(deck.id) },
                        label = { Text(deck.name) },
                    )
                }
            }
            if (form.deckIds.isEmpty()) {
                Text(
                    stringResource(R.string.word_no_deck_selected),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(stringResource(R.string.word_example), Modifier.weight(1f))
            OutlinedButton(
                onClick = actions.onRequestExample,
                enabled = state.hasApiKey && state.canAskExample,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (state.example == ExampleState.Loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.example_ai))
            }
        }
        if (!state.hasApiKey) {
            Text(
                stringResource(R.string.ai_needs_key),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = form.examplePl,
            onValueChange = actions.onExamplePlChange,
            label = { Text(stringResource(R.string.word_example_pl)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = form.exampleFr,
            onValueChange = actions.onExampleFrChange,
            label = { Text(stringResource(R.string.word_example_fr)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = form.note,
            onValueChange = actions.onNoteChange,
            label = { Text(stringResource(R.string.word_note)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = actions.onSave,
            enabled = state.saveEnabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("word_save"),
        ) {
            if (state.saving) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text(stringResource(R.string.common_save))
            }
        }
        Spacer(Modifier.height(SnackbarClearance))
    }
}

@Composable
private fun DuplicateFeedback(state: WordEditUiState, actions: WordEditActions) {
    val dup = state.duplicates
    when {
        dup.isExact -> Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            modifier = Modifier.fillMaxWidth().testTag("duplicate_exact"),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.word_exact_title), style = MaterialTheme.typography.titleSmall)
                }
                dup.exact.forEach { exact ->
                    WordSummary(exact.existing)
                    val targets = state.decksToAddTo(exact)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { actions.onOpenWord(exact.existing.id) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current),
                            border = BorderStroke(1.dp, LocalContentColor.current.copy(alpha = 0.6f)),
                        ) {
                            Text(stringResource(R.string.word_open))
                        }
                        if (targets.isNotEmpty()) {
                            Button(onClick = { actions.onAddExistingToDecks(exact) }, enabled = !state.saving) {
                                Text(
                                    if (targets.size == 1) {
                                        stringResource(R.string.word_add_to_this_deck)
                                    } else {
                                        stringResource(R.string.word_add_to_these_decks)
                                    },
                                )
                            }
                        }
                    }
                    if (targets.size == 1) {
                        Text(
                            stringResource(R.string.word_add_to_deck_named, targets.single().name),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        dup.near.isNotEmpty() -> Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
            modifier = Modifier.fillMaxWidth().testTag("duplicate_near"),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.WarningAmber, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.word_near_title), style = MaterialTheme.typography.titleSmall)
                }
                dup.near.forEach { near ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { NearLine(near) }
                        TextButton(
                            onClick = { actions.onOpenWord(near.existing.id) },
                            colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                        ) {
                            Text(stringResource(R.string.word_open))
                        }
                    }
                }
                Text(stringResource(R.string.word_near_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun NearLine(near: NearDuplicate) {
    Column {
        WordSummary(near.existing)
        Text(
            nearReasonsText(near.reasons),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun WordSummary(word: Word) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(word.plDisplay, style = MaterialTheme.typography.titleSmall)
            word.gender?.let { GenderChip(it) }
            KindChip(word.kind)
        }
        Text(word.fr, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
