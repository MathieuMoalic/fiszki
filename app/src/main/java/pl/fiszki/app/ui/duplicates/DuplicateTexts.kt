package pl.fiszki.app.ui.duplicates

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.core.duplicates.NearReason

/** "même mot sans accents · même sens en français". */
@Composable
fun nearReasonsText(reasons: Set<NearReason>): String {
    val diacritics = stringResource(R.string.duplicate_reason_diacritics)
    val meaning = stringResource(R.string.duplicate_reason_meaning)
    return reasons.sorted().joinToString(" · ") { reason ->
        when (reason) {
            NearReason.SAME_WITHOUT_DIACRITICS -> diacritics
            NearReason.SAME_FRENCH_MEANING -> meaning
        }
    }
}
