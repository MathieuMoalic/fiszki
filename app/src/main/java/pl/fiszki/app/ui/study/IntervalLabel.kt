package pl.fiszki.app.ui.study

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import pl.fiszki.app.R

/** How long until a card comes back, rounded the way the rating buttons show it. */
sealed interface IntervalLabel {
    data object UnderAMinute : IntervalLabel
    data class Minutes(val value: Int) : IntervalLabel
    data class Hours(val value: Int) : IntervalLabel
    data class Days(val value: Int) : IntervalLabel
    /** [value] has at most one decimal. */
    data class Months(val value: Double) : IntervalLabel
    data class Years(val value: Double) : IntervalLabel

    companion object {
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val DAY = 24 * HOUR
        private const val DAYS_PER_MONTH = 30.4375
        private const val DAYS_PER_YEAR = 365.25

        fun of(intervalMillis: Long): IntervalLabel {
            if (intervalMillis < MINUTE) return UnderAMinute
            val minutes = (intervalMillis.toDouble() / MINUTE).roundToLong()
            if (minutes < 60) return Minutes(minutes.toInt())
            val hours = (intervalMillis.toDouble() / HOUR).roundToLong()
            if (hours < 24) return Hours(hours.toInt())
            val days = (intervalMillis.toDouble() / DAY).roundToLong()
            if (days < 30) return Days(days.toInt())
            val months = days / DAYS_PER_MONTH
            if (months < 12) return Months(oneDecimal(months))
            return Years(oneDecimal(days / DAYS_PER_YEAR))
        }

        private fun oneDecimal(value: Double): Double = (value * 10).roundToInt() / 10.0
    }
}

private val frenchDecimal = DecimalFormat("0.#", DecimalFormatSymbols(Locale.FRANCE))

internal fun formatFrenchDecimal(value: Double): String = frenchDecimal.format(value)

@Composable
fun IntervalLabel.text(): String = when (this) {
    IntervalLabel.UnderAMinute -> stringResource(R.string.study_interval_under_minute)
    is IntervalLabel.Minutes -> stringResource(R.string.study_interval_minutes, value)
    is IntervalLabel.Hours -> stringResource(R.string.study_interval_hours, value)
    is IntervalLabel.Days -> stringResource(R.string.study_interval_days, value)
    is IntervalLabel.Months -> stringResource(R.string.study_interval_months, formatFrenchDecimal(value))
    is IntervalLabel.Years -> pluralStringResource(R.plurals.study_interval_years, value.toInt(), formatFrenchDecimal(value))
}
