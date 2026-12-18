package pl.fiszki.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import pl.fiszki.app.BuildConfig
import pl.fiszki.app.R
import pl.fiszki.core.feedback.FeedbackContext
import pl.fiszki.core.feedback.FeedbackKind
import pl.fiszki.core.feedback.FeedbackReport

@Composable
fun FeedbackDialog(onDismiss: () -> Unit, onSend: (FeedbackKind, String) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(FeedbackKind.BUG) }
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_feedback_title)) },
        text = { FeedbackForm(kind = kind, text = text, onKind = { kind = it }, onText = { text = it }) },
        confirmButton = {
            TextButton(
                onClick = { onSend(kind, text) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("feedback_send"),
            ) { Text(stringResource(R.string.settings_feedback_send)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedbackForm(kind: FeedbackKind, text: String, onKind: (FeedbackKind) -> Unit, onText: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeedbackKind.entries.forEach { k ->
                FilterChip(
                    selected = kind == k,
                    onClick = { onKind(k) },
                    label = { Text(stringResource(k.labelRes())) },
                    modifier = Modifier.testTag("feedback_kind_${k.name}"),
                )
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            label = { Text(stringResource(R.string.settings_feedback_text_label)) },
            placeholder = { Text(stringResource(kind.hintRes())) },
            minLines = 4,
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("feedback_text"),
        )
        Text(
            stringResource(R.string.settings_feedback_context_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun FeedbackKind.labelRes(): Int = when (this) {
    FeedbackKind.BUG -> R.string.settings_feedback_kind_bug
    FeedbackKind.IDEA -> R.string.settings_feedback_kind_idea
    FeedbackKind.CONTENT -> R.string.settings_feedback_kind_content
}

private fun FeedbackKind.hintRes(): Int = when (this) {
    FeedbackKind.BUG -> R.string.settings_feedback_hint_bug
    FeedbackKind.IDEA -> R.string.settings_feedback_hint_idea
    FeedbackKind.CONTENT -> R.string.settings_feedback_hint_content
}

object FeedbackSender {
    fun context(): FeedbackContext = FeedbackContext(
        appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        device = "${Build.MANUFACTURER} ${Build.MODEL}",
        date = LocalDate.now(),
    )

    /** Returns false when no app can open the link; the report is then on the clipboard instead. */
    fun send(context: Context, kind: FeedbackKind, text: String): Boolean {
        val info = context()
        val url = FeedbackReport.newIssueUrl(BuildConfig.FEEDBACK_REPO_URL, kind, text, info)
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val report = FeedbackReport.title(kind, text) + "\n\n" + FeedbackReport.body(text, info)
            clipboard?.setPrimaryClip(ClipData.newPlainText(FeedbackReport.title(kind, text), report))
            false
        }
    }
}
