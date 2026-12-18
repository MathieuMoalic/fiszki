package pl.fiszki.app.ui.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.SnackbarClearance
import pl.fiszki.app.data.backup.BackupDocuments
import pl.fiszki.app.tts.TtsInstall
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.generate.aiErrorText
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.backup.ImportMode
import pl.fiszki.core.feedback.FeedbackKind
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.ports.SpeakerAvailability

@Composable
fun SettingsScreen(
    onOpenDuplicates: () -> Unit,
    onOpenDecks: () -> Unit,
    onBack: (() -> Unit)? = null,
    scrollToAi: Boolean = false,
) {
    val context = LocalContext.current
    val vm = fiszkiViewModel { c, _ ->
        SettingsViewModel(
            settings = c.settingsRepository,
            ai = c.aiAssistant,
            speaker = c.speaker,
            backup = c.backupService,
            files = SafBackupFiles(c.backupDocuments),
            clock = c.clock,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val res = context.resources

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshTts() }

    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            val message = when (event) {
                is SettingsEvent.Exported -> res.getQuantityString(R.plurals.settings_exported, event.words, event.words)
                is SettingsEvent.Imported -> {
                    val r = event.result
                    val parts = mutableListOf(res.getQuantityString(R.plurals.settings_imported, r.wordsAdded, r.wordsAdded))
                    if (event.mode == ImportMode.MERGE && r.wordsAlreadyPresent > 0) {
                        parts += res.getQuantityString(R.plurals.settings_imported_present, r.wordsAlreadyPresent, r.wordsAlreadyPresent)
                    }
                    if (event.mode == ImportMode.MERGE && r.wordsProgressRestored > 0) {
                        parts += res.getQuantityString(R.plurals.settings_imported_progress, r.wordsProgressRestored, r.wordsProgressRestored)
                    }
                    if (event.mode == ImportMode.MERGE && r.wordsUpdated > 0) {
                        parts += res.getQuantityString(R.plurals.settings_imported_updated, r.wordsUpdated, r.wordsUpdated)
                    }
                    if (r.aiBaseUrlKept) parts += res.getString(R.string.settings_imported_ai_url_kept)
                    parts.joinToString(" ")
                }
                is SettingsEvent.Failed -> when (event.error) {
                    BackupError.READ -> res.getString(R.string.settings_backup_read_failed)
                    BackupError.INVALID_FILE -> res.getString(R.string.settings_backup_invalid)
                    BackupError.WRITE -> res.getString(R.string.settings_backup_write_failed)
                    BackupError.IMPORT -> res.getString(R.string.settings_backup_import_failed)
                }
                SettingsEvent.EndpointSaved -> res.getString(R.string.settings_ai_endpoint_saved)
                SettingsEvent.KeySaved -> res.getString(R.string.settings_ai_key_saved)
                SettingsEvent.KeyRemoved -> res.getString(R.string.settings_ai_key_removed)
                SettingsEvent.KeyClearedForNewHost -> res.getString(R.string.settings_ai_key_cleared_new_host)
                SettingsEvent.SaveFailed -> res.getString(R.string.settings_save_failed)
            }
            snackbar.showSnackbar(message)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupDocuments.MIME_TYPE)) { uri ->
        uri?.let { vm.export(it.toString()) }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.onImportFilePicked(it.toString()) }
    }
    val noTtsApp = stringResource(R.string.settings_tts_no_installer)

    SettingsContent(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        scrollToAi = scrollToAi,
        actions = SettingsActions(
            onNewPerDay = vm::setNewPerDay,
            onReviewCap = vm::setReviewCap,
            onRetention = vm::setDesiredRetention,
            onHandoverDays = vm::setHandoverDays,
            onAutoPlay = vm::setAutoPlayAudio,
            onResetStudy = vm::resetStudyDefaults,
            onOpenDecks = onOpenDecks,
            onOpenDuplicates = onOpenDuplicates,
            onBaseUrlChange = vm::onBaseUrlChange,
            onModelChange = vm::onModelChange,
            onApiKeyChange = vm::onApiKeyChange,
            onSaveEndpoint = vm::saveEndpoint,
            onResetEndpoint = vm::resetEndpointDefaults,
            onSaveKey = vm::saveApiKey,
            onRemoveKey = vm::removeApiKey,
            onTestConnection = vm::testConnection,
            onSpeakSample = vm::speakSample,
            onInstallVoice = {
                if (!TtsInstall.openInstaller(context)) scope.launch { snackbar.showSnackbar(noTtsApp) }
            },
            onExport = {
                try {
                    exportLauncher.launch(vm.exportFileName())
                } catch (e: ActivityNotFoundException) {
                    scope.launch { snackbar.showSnackbar(res.getString(R.string.settings_backup_no_picker)) }
                }
            },
            onImport = {
                try {
                    importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                } catch (e: ActivityNotFoundException) {
                    scope.launch { snackbar.showSnackbar(res.getString(R.string.settings_backup_no_picker)) }
                }
            },
            onConfirmImport = vm::confirmImport,
            onCancelImport = vm::cancelImport,
            onSendFeedback = { kind, text ->
                if (FeedbackSender.send(context, kind, text)) {
                    true
                } else {
                    scope.launch { snackbar.showSnackbar(res.getString(R.string.settings_feedback_no_browser)) }
                    false
                }
            },
        ),
    )
}

class SettingsActions(
    val onNewPerDay: (Int) -> Unit = {},
    val onReviewCap: (Int) -> Unit = {},
    val onRetention: (Double) -> Unit = {},
    val onHandoverDays: (Int) -> Unit = {},
    val onAutoPlay: (Boolean) -> Unit = {},
    val onResetStudy: () -> Unit = {},
    val onOpenDecks: () -> Unit = {},
    val onOpenDuplicates: () -> Unit = {},
    val onBaseUrlChange: (String) -> Unit = {},
    val onModelChange: (String) -> Unit = {},
    val onApiKeyChange: (String) -> Unit = {},
    val onSaveEndpoint: () -> Unit = {},
    val onResetEndpoint: () -> Unit = {},
    val onSaveKey: () -> Unit = {},
    val onRemoveKey: () -> Unit = {},
    val onTestConnection: () -> Unit = {},
    val onSpeakSample: () -> Unit = {},
    val onInstallVoice: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onConfirmImport: (ImportMode) -> Unit = {},
    val onCancelImport: () -> Unit = {},
    val onSendFeedback: (FeedbackKind, String) -> Boolean = { _, _ -> true },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    state: SettingsUiState,
    actions: SettingsActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    onBack: (() -> Unit)? = null,
    scrollToAi: Boolean = false,
) {
    val scroll = rememberScrollState()
    var aiTop by remember { mutableStateOf<Int?>(null) }
    var scrolledToAi by rememberSaveable { mutableStateOf(false) }
    var feedbackOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(scrollToAi, aiTop) {
        val top = aiTop ?: return@LaunchedEffect
        if (scrollToAi && !scrolledToAi) {
            scrolledToAi = true
            scroll.animateScrollTo(top)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(scroll)
                .padding(bottom = SnackbarClearance),
        ) {
            StudySection(state.study, actions)
            SectionDivider()
            CollectionSection(actions)
            SectionDivider()
            Column(Modifier.onGloballyPositioned { aiTop = it.positionInParent().y.toInt() }) {
                AiSection(state, actions)
            }
            SectionDivider()
            TtsSection(state.tts, actions)
            SectionDivider()
            BackupSection(state, actions)
            SectionDivider()
            FeedbackSection(onOpen = { feedbackOpen = true })
        }
    }

    if (feedbackOpen) {
        FeedbackDialog(
            onDismiss = { feedbackOpen = false },
            onSend = { kind, text -> if (actions.onSendFeedback(kind, text)) feedbackOpen = false },
        )
    }

    state.pendingImport?.let { pending ->
        val date = remember(pending.exportedAt) {
            DateFormat.getDateInstance(DateFormat.LONG, Locale.FRENCH).format(Date(pending.exportedAt))
        }
        AlertDialog(
            onDismissRequest = actions.onCancelImport,
            title = { Text(stringResource(R.string.settings_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            R.string.settings_import_summary,
                            pluralStringResource(R.plurals.settings_import_summary_words, pending.wordCount, pending.wordCount),
                            pluralStringResource(R.plurals.settings_import_summary_decks, pending.deckCount, pending.deckCount),
                            date,
                        ),
                    )
                    Text(stringResource(R.string.settings_import_merge_desc), style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(R.string.settings_import_replace_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { actions.onConfirmImport(ImportMode.MERGE) }, modifier = Modifier.testTag("import_merge")) {
                    Text(stringResource(R.string.settings_import_merge))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = actions.onCancelImport) { Text(stringResource(R.string.common_cancel)) }
                    TextButton(onClick = { actions.onConfirmImport(ImportMode.REPLACE) }, modifier = Modifier.testTag("import_replace")) {
                        Text(stringResource(R.string.settings_import_replace), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
    }
}

@Composable
private fun StudySection(study: StudySettings, actions: SettingsActions) {
    SectionTitle(stringResource(R.string.settings_section_study))
    StepperRow(
        title = stringResource(R.string.settings_new_per_day),
        subtitle = stringResource(R.string.settings_new_per_day_desc),
        value = study.newPerDay,
        range = StudySettings.NEW_PER_DAY_RANGE,
        step = 1,
        onChange = actions.onNewPerDay,
        tag = "new_per_day",
    )
    StepperRow(
        title = stringResource(R.string.settings_review_cap),
        subtitle = stringResource(R.string.settings_review_cap_desc),
        value = study.reviewCap,
        range = StudySettings.REVIEW_CAP_RANGE,
        step = 10,
        onChange = actions.onReviewCap,
        tag = "review_cap",
    )
    StepperRow(
        title = stringResource(R.string.settings_handover_days),
        subtitle = stringResource(R.string.settings_handover_days_desc),
        value = study.handoverDays,
        range = StudySettings.HANDOVER_DAYS_RANGE,
        step = 1,
        onChange = actions.onHandoverDays,
        tag = "handover_days",
        format = { pluralStringResource(R.plurals.settings_days, it, it) },
    )
    RetentionRow(study.desiredRetention, actions.onRetention)
    SwitchRow(
        title = stringResource(R.string.settings_autoplay),
        subtitle = stringResource(R.string.settings_autoplay_desc),
        checked = study.autoPlayAudio,
        onChange = actions.onAutoPlay,
    )
    TextButton(onClick = actions.onResetStudy, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(stringResource(R.string.settings_reset_study))
    }
}

@Composable
private fun CollectionSection(actions: SettingsActions) {
    SectionTitle(stringResource(R.string.settings_section_collection))
    LinkRow(Icons.Filled.Folder, stringResource(R.string.settings_open_decks), actions.onOpenDecks)
    LinkRow(Icons.Filled.ContentCopy, stringResource(R.string.settings_open_duplicates), actions.onOpenDuplicates)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSection(state: SettingsUiState, actions: SettingsActions) {
    SectionTitle(stringResource(R.string.settings_section_ai))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.settings_ai_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = state.baseUrlDraft,
            onValueChange = actions.onBaseUrlChange,
            label = { Text(stringResource(R.string.settings_ai_base_url)) },
            isError = state.baseUrlInvalid,
            supportingText = when {
                state.baseUrlInvalid -> ({ Text(stringResource(R.string.ai_error_invalid_base_url)) })
                state.keyBelongsToOtherHost -> ({
                    Text(stringResource(R.string.settings_ai_key_other_host), color = MaterialTheme.colorScheme.tertiary)
                })
                else -> null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().testTag("ai_base_url"),
        )
        OutlinedTextField(
            value = state.modelDraft,
            onValueChange = actions.onModelChange,
            label = { Text(stringResource(R.string.settings_ai_model)) },
            supportingText = { Text(stringResource(R.string.settings_ai_model_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("ai_model"),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.onSaveEndpoint, enabled = state.endpointDirty) {
                Text(stringResource(R.string.common_save))
            }
            TextButton(onClick = actions.onResetEndpoint) { Text(stringResource(R.string.settings_ai_reset)) }
        }

        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (state.ai.hasApiKey) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = if (state.ai.hasApiKey) MaterialTheme.fiszki.success else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (state.ai.hasApiKey) R.string.settings_ai_key_stored else R.string.settings_ai_key_missing),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("ai_key_status"),
            )
        }
        OutlinedTextField(
            value = state.apiKeyDraft,
            onValueChange = actions.onApiKeyChange,
            label = {
                Text(stringResource(if (state.ai.hasApiKey) R.string.settings_ai_key_replace else R.string.settings_ai_key))
            },
            singleLine = true,
            isError = state.apiKeyInvalid,
            supportingText = if (state.apiKeyInvalid) ({ Text(stringResource(R.string.ai_error_invalid_api_key)) }) else null,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().testTag("ai_key"),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.onSaveKey, enabled = state.apiKeyDraft.isNotBlank()) {
                Text(stringResource(R.string.settings_ai_key_save))
            }
            if (state.ai.hasApiKey) {
                TextButton(onClick = actions.onRemoveKey) {
                    Text(stringResource(R.string.settings_ai_key_remove), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Button(
            onClick = actions.onTestConnection,
            enabled = state.connection != ConnectionTest.Running,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_test"),
        ) {
            if (state.connection == ConnectionTest.Running) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(R.string.settings_ai_test))
        }
        when (val c = state.connection) {
            is ConnectionTest.Ok -> Text(
                stringResource(R.string.settings_ai_test_ok, c.model),
                color = MaterialTheme.fiszki.success,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("ai_test_result"),
            )
            is ConnectionTest.Failed -> Text(
                aiErrorText(c.error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("ai_test_result"),
            )
            else -> Unit
        }
    }
}

@Composable
private fun TtsSection(tts: SpeakerAvailability, actions: SettingsActions) {
    SectionTitle(stringResource(R.string.settings_section_audio))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(
                when (tts) {
                    SpeakerAvailability.INITIALIZING -> R.string.settings_tts_checking
                    SpeakerAvailability.READY -> R.string.settings_tts_ready
                    SpeakerAvailability.MISSING_VOICE -> R.string.settings_tts_missing_voice
                    SpeakerAvailability.UNAVAILABLE -> R.string.settings_tts_unavailable
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("tts_status"),
        )
        when (tts) {
            SpeakerAvailability.READY -> OutlinedButton(onClick = actions.onSpeakSample) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_tts_sample))
            }
            SpeakerAvailability.MISSING_VOICE, SpeakerAvailability.UNAVAILABLE ->
                OutlinedButton(onClick = actions.onInstallVoice, modifier = Modifier.testTag("tts_install")) {
                    Text(stringResource(R.string.settings_tts_install))
                }
            SpeakerAvailability.INITIALIZING -> Unit
        }
    }
}

@Composable
private fun BackupSection(state: SettingsUiState, actions: SettingsActions) {
    SectionTitle(stringResource(R.string.settings_section_backup))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.settings_backup_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = actions.onExport, enabled = !state.backupBusy, modifier = Modifier.testTag("backup_export")) {
                Text(stringResource(R.string.settings_backup_export))
            }
            OutlinedButton(onClick = actions.onImport, enabled = !state.backupBusy, modifier = Modifier.testTag("backup_import")) {
                Text(stringResource(R.string.settings_backup_import))
            }
            if (state.backupBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun FeedbackSection(onOpen: () -> Unit) {
    SectionTitle(stringResource(R.string.settings_section_feedback))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.settings_feedback_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onOpen, modifier = Modifier.testTag("feedback_open")) {
            Text(stringResource(R.string.settings_feedback_open))
        }
    }
}

@Composable
private fun StepperRow(
    title: String,
    subtitle: String,
    value: Int,
    range: IntRange,
    step: Int,
    onChange: (Int) -> Unit,
    tag: String,
    format: @Composable (Int) -> String = { it.toString() },
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(
            onClick = { onChange((value - step).coerceAtLeast(range.first)) },
            enabled = value > range.first,
            modifier = Modifier.testTag("${tag}_minus"),
        ) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.settings_decrease, title))
        }
        Text(
            format(value),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 48.dp).testTag("${tag}_value"),
        )
        IconButton(
            onClick = { onChange((value + step).coerceAtMost(range.last)) },
            enabled = value < range.last,
            modifier = Modifier.testTag("${tag}_plus"),
        ) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.settings_increase, title))
        }
    }
}

@Composable
private fun RetentionRow(value: Double, onChange: (Double) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var draft by remember { mutableFloatStateOf(value.toFloat()) }
    val shown = if (dragging) draft else value.toFloat()
    val range = StudySettings.DESIRED_RETENTION_RANGE
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_retention), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_retention_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.settings_percent, Math.round(shown * 100)),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp).testTag("retention_value"),
            )
        }
        Slider(
            value = shown,
            onValueChange = {
                dragging = true
                draft = it
            },
            onValueChangeFinished = {
                dragging = false
                onChange(draft.toDouble())
            },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat(),
            steps = Math.round((range.endInclusive - range.start) * 100).toInt() - 1,
            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
        )
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!checked) }
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
