package pl.fiszki.app.ui.generate

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.toRoute
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.navigation.GenerateRoute
import pl.fiszki.app.ui.words.GenderChip
import pl.fiszki.app.ui.words.KindChip
import pl.fiszki.app.ui.words.labelRes
import pl.fiszki.app.ui.words.longRes
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiCardProposal

@Composable
fun GenerateScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val vm = fiszkiViewModel { c, handle ->
        GenerateViewModel(
            initialDeckId = handle.toRoute<GenerateRoute>().deckId,
            words = c.wordRepository,
            decks = c.deckRepository,
            settings = c.settingsRepository,
            ai = c.aiAssistant,
            importer = c.proposalImporter,
            clock = c.clock,
            handle = handle,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            when (event) {
                is GenerateEvent.Saved -> {
                    val res = context.resources
                    var msg = res.getQuantityString(R.plurals.generate_saved, event.added, event.added, event.deckName)
                    if (event.skipped > 0) {
                        msg += " " + res.getQuantityString(R.plurals.generate_saved_skipped, event.skipped, event.skipped)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    onDone()
                }
            }
        }
    }
    GenerateContent(
        state = state,
        actions = GenerateActions(
            onBack = onBack,
            onTopicChange = vm::onTopicChange,
            onDeckChoice = vm::onDeckChoice,
            onNewDeckNameChange = vm::onNewDeckNameChange,
            onCountChange = vm::onCountChange,
            onGenerate = vm::generate,
            onCancelGeneration = vm::cancelGeneration,
            onDismissError = vm::dismissError,
            onToggle = vm::toggle,
            onSetAll = vm::setAllChecked,
            onStartEdit = vm::startEdit,
            onCancelEdit = vm::cancelEdit,
            onSaveEdit = vm::saveEdit,
            onSave = vm::save,
            onSaveFailureShown = vm::saveFailureShown,
            onTopUp = vm::topUp,
        ),
    )
}

class GenerateActions(
    val onBack: () -> Unit = {},
    val onTopicChange: (String) -> Unit = {},
    val onDeckChoice: (DeckChoice) -> Unit = {},
    val onNewDeckNameChange: (String) -> Unit = {},
    val onCountChange: (Int) -> Unit = {},
    val onGenerate: () -> Unit = {},
    val onCancelGeneration: () -> Unit = {},
    val onDismissError: () -> Unit = {},
    val onToggle: (Int) -> Unit = {},
    val onSetAll: (Boolean) -> Unit = {},
    val onStartEdit: (Int) -> Unit = {},
    val onCancelEdit: () -> Unit = {},
    val onSaveEdit: (Int, AiCardProposal) -> Unit = { _, _ -> },
    val onSave: () -> Unit = {},
    val onSaveFailureShown: () -> Unit = {},
    val onTopUp: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenerateContent(state: GenerateUiState, actions: GenerateActions) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val hasUnsaved = state.items.isNotEmpty()
    val back = { if (hasUnsaved) confirmDiscard = true else actions.onBack() }
    BackHandler(enabled = hasUnsaved) { confirmDiscard = true }

    val snackbar = remember { SnackbarHostState() }
    val saveFailedText = stringResource(R.string.generate_save_failed)
    LaunchedEffect(state.saveFailed) {
        if (state.saveFailed) {
            snackbar.showSnackbar(saveFailedText)
            actions.onSaveFailureShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.generate_title)) },
                navigationIcon = {
                    IconButton(onClick = back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
        bottomBar = {
            if (state.items.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
                    Button(
                        onClick = actions.onSave,
                        enabled = state.selectedCount > 0 && state.phase != GeneratePhase.Saving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .heightIn(min = 48.dp)
                            .testTag("generate_save"),
                    ) {
                        if (state.phase == GeneratePhase.Saving) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else if (state.selectedCount == 0) {
                            Text(stringResource(R.string.generate_no_selection))
                        } else {
                            Text(pluralStringResource(R.plurals.generate_save_selected, state.selectedCount, state.selectedCount))
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().testTag("generate_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "form") { GenerateForm(state, actions) }
            state.error?.let { error ->
                item(key = "error") {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("generate_error"),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(aiErrorText(error))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = actions.onDismissError) { Text(stringResource(R.string.common_close)) }
                                TextButton(onClick = actions.onGenerate) { Text(stringResource(R.string.common_retry)) }
                            }
                        }
                    }
                }
            }
            if (state.hasResults && state.phase != GeneratePhase.Loading) {
                item(key = "summary") { ResultsHeader(state, actions) }
                items(state.items, key = { it.id }) { item ->
                    ProposalRow(item = item, onToggle = { actions.onToggle(item.id) }, onEdit = { actions.onStartEdit(item.id) })
                }
            }
        }
    }

    state.editing?.let { item ->
        EditProposalDialog(item = item, onDismiss = actions.onCancelEdit, onSave = { actions.onSaveEdit(item.id, it) })
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.generate_discard_title)) },
            text = { Text(stringResource(R.string.generate_discard_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    actions.onBack()
                }) { Text(stringResource(R.string.generate_discard_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GenerateForm(state: GenerateUiState, actions: GenerateActions) {
    val loading = state.phase == GeneratePhase.Loading
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!state.hasApiKey) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.ai_needs_key), modifier = Modifier.padding(12.dp))
            }
        }
        if (!state.hasResults) {
            Text(
                stringResource(R.string.generate_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = state.topic,
            onValueChange = actions.onTopicChange,
            label = { Text(stringResource(R.string.generate_topic)) },
            placeholder = { Text(stringResource(R.string.generate_topic_hint)) },
            isError = state.formError == GenerateFormError.TOPIC,
            supportingText = if (state.formError == GenerateFormError.TOPIC) {
                { Text(stringResource(R.string.generate_topic_required)) }
            } else {
                null
            },
            singleLine = true,
            enabled = !loading,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().testTag("generate_topic"),
        )
        DeckPicker(state, actions, enabled = !loading)
        if (state.deckChoice == DeckChoice.New) {
            OutlinedTextField(
                value = state.newDeckName,
                onValueChange = actions.onNewDeckNameChange,
                label = { Text(stringResource(R.string.generate_new_deck_name)) },
                isError = state.formError == GenerateFormError.DECK_NAME,
                supportingText = if (state.formError == GenerateFormError.DECK_NAME) {
                    { Text(stringResource(R.string.generate_new_deck_required)) }
                } else {
                    null
                },
                singleLine = true,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(stringResource(R.string.generate_count, state.count), style = MaterialTheme.typography.labelLarge)
        Slider(
            value = state.count.toFloat(),
            onValueChange = { actions.onCountChange(Math.round(it)) },
            valueRange = GenerateViewModel.MIN_COUNT.toFloat()..GenerateViewModel.MAX_COUNT.toFloat(),
            steps = GenerateViewModel.MAX_COUNT - GenerateViewModel.MIN_COUNT - 1,
            enabled = !loading,
            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
        )
        if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.generate_loading), modifier = Modifier.weight(1f))
                TextButton(onClick = actions.onCancelGeneration) { Text(stringResource(R.string.common_cancel)) }
            }
        } else {
            Button(
                onClick = actions.onGenerate,
                enabled = state.hasApiKey && state.phase != GeneratePhase.Saving,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("generate_action"),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (state.hasResults) R.string.generate_again else R.string.generate_action))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckPicker(state: GenerateUiState, actions: GenerateActions, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val newLabel = stringResource(R.string.generate_new_deck)
    val selectedLabel = when (val c = state.deckChoice) {
        is DeckChoice.Existing -> state.decks.firstOrNull { it.id == c.deckId }?.name.orEmpty()
        DeckChoice.New -> newLabel
        null -> ""
    }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (enabled) expanded = it }) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(stringResource(R.string.generate_deck)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.decks.forEach { deck ->
                DropdownMenuItem(
                    text = { Text(deck.name) },
                    onClick = {
                        expanded = false
                        actions.onDeckChoice(DeckChoice.Existing(deck.id))
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(newLabel) },
                onClick = {
                    expanded = false
                    actions.onDeckChoice(DeckChoice.New)
                },
            )
        }
    }
}

@Composable
private fun ResultsHeader(state: GenerateUiState, actions: GenerateActions) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            state.items.isEmpty() && state.alreadyPresent > 0 -> Text(stringResource(R.string.generate_all_present))
            state.items.isEmpty() -> Text(stringResource(R.string.generate_none))
            state.alreadyPresent > 0 -> Text(
                pluralStringResource(R.plurals.generate_already_present, state.alreadyPresent, state.alreadyPresent),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("generate_already_present"),
            )
        }
        if (state.topUpCount > 0) {
            OutlinedButton(
                onClick = actions.onTopUp,
                modifier = Modifier.heightIn(min = 48.dp).testTag("generate_top_up"),
            ) {
                Text(pluralStringResource(R.plurals.generate_top_up, state.topUpCount, state.topUpCount))
            }
        }
        if (state.items.isNotEmpty()) {
            val allChecked = state.items.filter { it.selectable }.all { it.checked }
            Row(verticalAlignment = Alignment.CenterVertically) {
                state.targetDeckName?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                } ?: Spacer(Modifier.weight(1f))
                TextButton(onClick = { actions.onSetAll(!allChecked) }) {
                    Text(stringResource(if (allChecked) R.string.generate_select_none else R.string.generate_select_all))
                }
            }
        }
    }
}

@Composable
private fun ProposalRow(item: ProposalItem, onToggle: () -> Unit, onEdit: () -> Unit) {
    val p = item.proposal
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = item.selectable, onClick = onToggle)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = item.checked && item.selectable, onCheckedChange = { onToggle() }, enabled = item.selectable)
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        listOfNotNull(p.pl, p.plPerfective?.takeIf { p.kind == WordKind.VERB && it.isNotBlank() })
                            .joinToString(" / "),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    p.gender?.takeIf { p.kind == WordKind.NOUN }?.let { GenderChip(it) }
                    KindChip(p.kind)
                }
                Text(p.fr, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!p.examplePl.isNullOrBlank()) {
                    Text(
                        listOfNotNull(p.examplePl, p.exampleFr).joinToString(" — "),
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                item.exactOf?.let { existing ->
                    Text(
                        // Proposals checked against earlier ones in the list carry negative ids.
                        stringResource(
                            if (existing.id < 0) R.string.generate_exact_in_list else R.string.generate_exact_flag,
                            existing.plDisplay,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (item.near.isNotEmpty()) {
                    Text(
                        stringResource(R.string.generate_near_flag) + " " + stringResource(
                            R.string.generate_near_with,
                            item.near.joinToString(", ") { "${it.existing.plDisplay} (${it.existing.fr})" },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.testTag("generate_near_${item.id}"),
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.generate_edit_item))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditProposalDialog(item: ProposalItem, onDismiss: () -> Unit, onSave: (AiCardProposal) -> Unit) {
    val p = item.proposal
    var pl by rememberSaveable(item.id) { mutableStateOf(p.pl) }
    var fr by rememberSaveable(item.id) { mutableStateOf(p.fr) }
    var kind by rememberSaveable(item.id) { mutableStateOf(p.kind) }
    var gender by rememberSaveable(item.id) { mutableStateOf(p.gender) }
    var perfective by rememberSaveable(item.id) { mutableStateOf(p.plPerfective.orEmpty()) }
    var examplePl by rememberSaveable(item.id) { mutableStateOf(p.examplePl.orEmpty()) }
    var exampleFr by rememberSaveable(item.id) { mutableStateOf(p.exampleFr.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.generate_edit_item)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WordKind.entries.forEach { k ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(stringResource(k.labelRes())) })
                    }
                }
                OutlinedTextField(
                    value = pl,
                    onValueChange = { pl = it },
                    label = {
                        Text(stringResource(if (kind == WordKind.VERB) R.string.word_pl_imperfective else R.string.word_pl))
                    },
                    isError = pl.isBlank(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (kind == WordKind.VERB) {
                    OutlinedTextField(
                        value = perfective,
                        onValueChange = { perfective = it },
                        label = { Text(stringResource(R.string.word_pl_perfective)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (kind == WordKind.NOUN) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Gender.entries.forEach { g ->
                            FilterChip(
                                selected = gender == g,
                                onClick = { gender = if (gender == g) null else g },
                                label = { Text(stringResource(g.longRes())) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = fr,
                    onValueChange = { fr = it },
                    label = { Text(stringResource(R.string.word_fr)) },
                    isError = fr.isBlank(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = examplePl,
                    onValueChange = { examplePl = it },
                    label = { Text(stringResource(R.string.word_example_pl)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = exampleFr,
                    onValueChange = { exampleFr = it },
                    label = { Text(stringResource(R.string.word_example_fr)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = pl.isNotBlank() && fr.isNotBlank(),
                onClick = {
                    onSave(
                        p.copy(
                            pl = pl,
                            fr = fr,
                            kind = kind,
                            gender = gender,
                            plPerfective = perfective,
                            examplePl = examplePl,
                            exampleFr = exampleFr,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.common_ok)) }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
