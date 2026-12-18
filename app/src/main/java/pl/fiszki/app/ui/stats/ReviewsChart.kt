package pl.fiszki.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.util.Locale
import pl.fiszki.app.R
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.stats.DayCount

private val dayLabel: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)

/** One bar per day, oldest left, today right and highlighted. Tap a bar to read its value. */
@Composable
fun ReviewsChart(days: List<DayCount>, modifier: Modifier = Modifier) {
    if (days.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val barColor = MaterialTheme.fiszki.chartBar
    val todayColor = MaterialTheme.colorScheme.secondary
    val selectedColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val emptyColor = MaterialTheme.fiszki.chartBarMuted

    val max = days.maxOf { it.reviews }
    val peak = days.maxBy { it.reviews }
    val today = days.last()
    var selected by remember(days) { mutableStateOf<Int?>(null) }
    val description = stringResource(
        R.string.stats_chart_description,
        max,
        dayLabel.format(peak.date),
        today.reviews,
    )

    Column(modifier) {
        val selectedDay = selected?.let { days.getOrNull(it) }
        Text(
            text = if (selectedDay != null) {
                pluralStringResource(
                    R.plurals.stats_reviews_on_day,
                    selectedDay.reviews,
                    selectedDay.reviews,
                    dayLabel.format(selectedDay.date),
                )
            } else {
                stringResource(R.string.stats_reviews_today, today.reviews)
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (selectedDay != null) selectedColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .semantics { contentDescription = description }
                .pointerInput(days) {
                    detectTapGestures { offset ->
                        val slot = size.width / days.size.toFloat()
                        val index = (offset.x / slot).toInt().coerceIn(0, days.lastIndex)
                        selected = if (selected == index) null else index
                    }
                },
        ) {
            val axisHeight = 20.dp.toPx()
            val topPad = 14.dp.toPx()
            val chartHeight = size.height - axisHeight - topPad
            val slot = size.width / days.size
            val barWidth = slot * 0.64f
            val scaleMax = niceCeiling(max)

            listOf(scaleMax, scaleMax / 2).filter { it > 0 }.forEach { value ->
                val y = topPad + chartHeight * (1f - value.toFloat() / scaleMax)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                )
                val layout = measurer.measure(value.toString(), labelStyle)
                drawText(layout, topLeft = Offset(0f, y - layout.size.height - 2f))
            }

            days.forEachIndexed { index, day ->
                val left = index * slot + (slot - barWidth) / 2
                val color = when {
                    index == selected -> selectedColor
                    index == days.lastIndex -> todayColor
                    else -> barColor
                }
                if (day.reviews == 0) {
                    drawRoundRect(
                        color = emptyColor,
                        topLeft = Offset(left, topPad + chartHeight - 2.dp.toPx()),
                        size = Size(barWidth, 2.dp.toPx()),
                        cornerRadius = CornerRadius(1.dp.toPx()),
                    )
                } else {
                    val h = (chartHeight * day.reviews / scaleMax).coerceAtLeast(3.dp.toPx())
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, topPad + chartHeight - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(barWidth / 3),
                    )
                }
            }

            listOf(0, days.size / 2, days.lastIndex).distinct().forEach { index ->
                val layout = measurer.measure(dayLabel.format(days[index].date), labelStyle)
                val center = index * slot + slot / 2
                val x = (center - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
                drawText(layout, topLeft = Offset(x, size.height - layout.size.height.toFloat()))
            }
        }
    }
}

/** Rounds the chart's top up to a round number (…, 25, 30, 40, 50, 60, 80, 100, 150…) for the grid labels. */
internal fun niceCeiling(value: Int): Int {
    if (value <= 5) return 5
    var magnitude = 1
    while (magnitude * 10 < value) magnitude *= 10
    return listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0).map { (it * magnitude).toInt() }.first { it >= value }
}
