package pl.fiszki.app.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.fiszki.app.R
import pl.fiszki.app.ui.generate.aiErrorText
import pl.fiszki.core.ports.MistakeExplanation
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.text.FrenchTypography

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplainSheet(
    state: ExplainState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onSave: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        ExplainSheetContent(state, onRetry, onSave, onOpenSettings)
    }
}

@Composable
fun ExplainSheetContent(
    state: ExplainState,
    onRetry: () -> Unit,
    onSave: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val word = state.item.word
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp)
            .navigationBarsPadding(),
    ) {
        Text(
            stringResource(R.string.study_explain_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "${word.plDisplay} — ${word.fr}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.secondary,
        )
        Spacer(Modifier.height(16.dp))
        when (val status = state.status) {
            ExplainStatus.Loading -> Row(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Text(
                    stringResource(R.string.study_explain_loading),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is ExplainStatus.Ready -> ExplanationBody(status, onSave)
            is ExplainStatus.Error -> {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(aiErrorText(status.error), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.height(16.dp))
                if (status.error.isFixedInSettings()) {
                    // Retrying is only useful once the key is fixed, so the way there comes first.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.study_explain_open_settings))
                        }
                        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.common_retry))
                        }
                    }
                } else {
                    FilledTonalButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.common_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplanationBody(status: ExplainStatus.Ready, onSave: () -> Unit) {
    val explanation: MistakeExplanation = status.explanation
    Text(FrenchTypography.apply(explanation.explanation), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    explanation.mnemonic?.takeIf { it.isNotBlank() }?.let { mnemonic ->
        Spacer(Modifier.height(16.dp))
        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Lightbulb, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                Column {
                    Text(stringResource(R.string.study_explain_mnemonic), style = MaterialTheme.typography.labelLarge)
                    Text(FrenchTypography.apply(mnemonic), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (explanation.confusables.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.study_explain_confusables),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        explanation.confusables.forEach { confusable ->
            Row(Modifier.padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(confusable.pl, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.secondary)
                Text("— ${confusable.fr}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(
        stringResource(R.string.study_explain_disclaimer),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.outline,
    )
    Spacer(Modifier.height(16.dp))
    when (status.save) {
        NoteSaveState.Saved -> FilledTonalButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Filled.Check, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.study_explain_saved))
        }
        NoteSaveState.Saving -> Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        NoteSaveState.NotSaved, NoteSaveState.Failed -> Button(onClick = onSave, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(
                stringResource(
                    if (status.save == NoteSaveState.Failed) R.string.study_explain_save_failed else R.string.study_explain_save,
                ),
            )
        }
    }
}

private fun AiError.isFixedInSettings(): Boolean =
    this == AiError.NoApiKey || this == AiError.Unauthorized || this == AiError.InvalidApiKey
