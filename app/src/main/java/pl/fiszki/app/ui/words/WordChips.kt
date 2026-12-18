package pl.fiszki.app.ui.words

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pl.fiszki.app.R
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind

@StringRes
fun WordKind.labelRes(): Int = when (this) {
    WordKind.NOUN -> R.string.kind_noun
    WordKind.VERB -> R.string.kind_verb
    WordKind.ADJ -> R.string.kind_adj
    WordKind.PHRASE -> R.string.kind_phrase
    WordKind.OTHER -> R.string.kind_other
}

@StringRes
fun Gender.shortRes(): Int = when (this) {
    Gender.M -> R.string.gender_m_short
    Gender.F -> R.string.gender_f_short
    Gender.N -> R.string.gender_n_short
}

@StringRes
fun Gender.longRes(): Int = when (this) {
    Gender.M -> R.string.gender_m
    Gender.F -> R.string.gender_f
    Gender.N -> R.string.gender_n
}

/** Small outlined label with the word kind ("Verbe"). */
@Composable
fun KindChip(kind: WordKind, modifier: Modifier = Modifier) {
    TagChip(
        text = stringResource(kind.labelRes()),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Gender chip "m." / "f." / "n." in the gender colour, read out as "masculin" etc. */
@Composable
fun GenderChip(gender: Gender, modifier: Modifier = Modifier) {
    val description = stringResource(gender.longRes())
    TagChip(
        text = stringResource(gender.shortRes()),
        color = MaterialTheme.fiszki.gender(gender),
        modifier = modifier.semantics { contentDescription = description },
    )
}

@Composable
fun TagChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(color.copy(alpha = 0.12f), MaterialTheme.shapes.extraSmall)
            .border(1.dp, color.copy(alpha = 0.5f), MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text = text, color = color, style = MaterialTheme.typography.labelSmall)
    }
}
