package pl.fiszki.app.ui.study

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import pl.fiszki.app.R
import pl.fiszki.app.ui.theme.FiszkiTextStyles
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.model.Rating

/** End of the session, or the "nothing to do" state when the session never showed a card. */
@Composable
fun SessionSummary(
    finished: StudyContent.Finished,
    tally: SessionTally,
    onRefresh: () -> Unit,
    onFinish: () -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val studied = tally.total > 0
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (studied) Icons.Outlined.EmojiEvents else Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(44.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(if (studied) R.string.study_done_title else R.string.study_nothing_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        if (studied) {
            Text(
                pluralStringResource(R.plurals.study_done_cards, tally.total, tally.total),
                style = FiszkiTextStyles.Counter,
                color = MaterialTheme.colorScheme.primary,
            )
            tally.successRate?.let { rate ->
                Text(
                    stringResource(R.string.study_done_success, (rate * 100).roundToInt()),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
            RatingBreakdown(tally, Modifier.widthIn(max = 420.dp))
        } else if (finished.newHeldBack == 0) {
            Text(
                stringResource(R.string.study_nothing_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (finished.newHeldBack > 0) {
            if (studied) Spacer(Modifier.height(20.dp))
            Text(
                pluralStringResource(R.plurals.study_new_held_back, finished.newHeldBack, finished.newHeldBack),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            pluralStringResource(R.plurals.study_done_today, finished.today.totalReviews, finished.today.totalReviews),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        finished.nextDue?.let { due ->
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.study_next_due, formatClock(due, zone)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(32.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (finished.nextDue != null) {
                OutlinedButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.study_refresh))
                }
            } else if (finished.newHeldBack > 0) {
                OutlinedButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.study_change_new_limit))
                }
            }
            Button(onClick = onFinish, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.study_finish))
            }
        }
    }
}

@Composable
private fun RatingBreakdown(tally: SessionTally, modifier: Modifier = Modifier) {
    val max = Rating.entries.maxOf { tally.count(it) }.coerceAtLeast(1)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Rating.entries.forEach { rating ->
            val count = tally.count(rating)
            val color = MaterialTheme.fiszki.rating(rating)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(ratingLabel(rating)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(84.dp),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    if (count > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth(count.toFloat() / max)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(7.dp))
                                .background(color),
                        )
                    }
                }
                Text(
                    count.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(40.dp),
                )
            }
        }
    }
}

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun formatClock(millis: Long, zone: ZoneId): String =
    clockFormat.format(Instant.ofEpochMilli(millis).atZone(zone))
