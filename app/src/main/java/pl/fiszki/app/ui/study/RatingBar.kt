package pl.fiszki.app.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.fiszki.app.R
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.model.Rating

/** Encore / Difficile / Bien / Facile, each with the interval it would schedule. */
@Composable
fun RatingBar(
    intervals: Map<Rating, IntervalLabel>,
    enabled: Boolean,
    onRate: (Rating) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Rating.entries.forEach { rating ->
            RatingButton(
                rating = rating,
                interval = intervals[rating]?.text(),
                enabled = enabled,
                onClick = { onRate(rating) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RatingButton(
    rating: Rating,
    interval: String?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.fiszki.rating(rating)
    val label = stringResource(ratingLabel(rating))
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 64.dp),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = MaterialTheme.fiszki.onRating,
            disabledContainerColor = color.copy(alpha = 0.35f),
            disabledContentColor = MaterialTheme.fiszki.onRating.copy(alpha = 0.7f),
        ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (interval != null) {
                Text(interval, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

internal fun ratingLabel(rating: Rating): Int = when (rating) {
    Rating.AGAIN -> R.string.rating_again
    Rating.HARD -> R.string.rating_hard
    Rating.GOOD -> R.string.rating_good
    Rating.EASY -> R.string.rating_easy
}
