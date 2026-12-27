package pl.fiszki.app.ui.study

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.fiszki.app.R
import pl.fiszki.app.ui.theme.FiszkiTextStyles
import pl.fiszki.app.ui.theme.fiszki
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.text.FrenchTypography
import pl.fiszki.core.model.WordKind

/**
 * The flashcard. PL → FR shows the Polish form (both aspects for verbs, gender chip for nouns) and
 * reveals the French; FR → PL shows the French (with the aspect hint for verb pairs) and reveals the
 * Polish. The whole card is a tap target until it is revealed; the revealed side offers the AI
 * « Aide-mémoire » for that card.
 */
@Composable
fun FlashCard(
    item: CardWithWord,
    revealed: Boolean,
    audioAvailable: Boolean,
    onReveal: () -> Unit,
    onSpeak: (String) -> Unit,
    modifier: Modifier = Modifier,
    onExplain: () -> Unit = {},
) {
    val word = item.word
    val revealLabel = stringResource(R.string.study_show_answer)
    Card(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (revealed) Modifier
                else Modifier.clickable(onClickLabel = revealLabel, role = Role.Button, onClick = onReveal),
            ),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.fiszki.cardSurface),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
            CardHeader(item)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (item.card.direction) {
                        Direction.PL_FR -> PolishPrompt(word, audioAvailable, onSpeak)
                        Direction.FR_PL -> FrenchPrompt(word)
                    }
                    AnimatedVisibility(visible = revealed, enter = fadeIn() + expandVertically()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 20.dp).width(96.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                            when (item.card.direction) {
                                Direction.PL_FR -> FrenchAnswer(word)
                                Direction.FR_PL -> PolishAnswer(word, audioAvailable, onSpeak)
                            }
                            WordExtras(word, audioAvailable, onSpeak)
                            Spacer(Modifier.height(16.dp))
                            OutlinedButton(
                                onClick = onExplain,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("study_explain"),
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.study_explain))
                            }
                        }
                    }
                }
            }
            if (!revealed) {
                Text(
                    text = stringResource(R.string.study_tap_to_reveal),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun CardHeader(item: CardWithWord) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallTag(
            text = stringResource(
                if (item.card.direction == Direction.PL_FR) R.string.study_direction_pl_fr else R.string.study_direction_fr_pl,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.weight(1f))
        SmallTag(text = stringResource(stateLabel(item.card.state)), color = stateColor(item.card.state))
    }
}

@Composable
private fun PolishPrompt(word: Word, audioAvailable: Boolean, onSpeak: (String) -> Unit) {
    KindLine(word, showGender = true)
    Spacer(Modifier.height(12.dp))
    Text(
        text = word.plDisplay,
        style = promptStyle(word.plDisplay),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
    )
    if (audioAvailable) {
        SpeakButton(stringResource(R.string.study_play_word)) { onSpeak(StudyViewModel.spokenText(word)) }
    }
}

@Composable
private fun FrenchPrompt(word: Word) {
    KindLine(word, showGender = false)
    Spacer(Modifier.height(12.dp))
    Text(
        text = FrenchTypography.apply(word.fr),
        style = promptStyle(word.fr),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
    )
    if (word.kind == WordKind.VERB && word.plForms.size == 2) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.aspect_hint),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FrenchAnswer(word: Word) {
    Text(
        text = FrenchTypography.apply(word.fr),
        style = answerStyle(word.fr),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.secondary,
    )
}

@Composable
private fun PolishAnswer(word: Word, audioAvailable: Boolean, onSpeak: (String) -> Unit) {
    val forms = word.plForms
    if (word.kind == WordKind.VERB && forms.size == 2) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AspectLine(stringResource(R.string.study_aspect_imperfective_short), forms[0])
            AspectLine(stringResource(R.string.study_aspect_perfective_short), forms[1])
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = word.plDisplay,
                style = answerStyle(word.plDisplay),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (word.kind == WordKind.NOUN) word.gender?.let { GenderChip(it) }
        }
    }
    if (audioAvailable) {
        SpeakButton(stringResource(R.string.study_play_word)) { onSpeak(StudyViewModel.spokenText(word)) }
    }
}

@Composable
private fun AspectLine(label: String, form: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SmallTag(text = label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = form, style = answerStyle(form), color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun WordExtras(word: Word, audioAvailable: Boolean, onSpeak: (String) -> Unit) {
    val examplePl = word.examplePl?.takeIf { it.isNotBlank() }
    val exampleFr = word.exampleFr?.takeIf { it.isNotBlank() }?.let(FrenchTypography::apply)
    val note = word.note?.takeIf { it.isNotBlank() }?.let(FrenchTypography::apply)
    if (examplePl != null || exampleFr != null) {
        Spacer(Modifier.height(20.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.study_example),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    examplePl?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                    exampleFr?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (audioAvailable && examplePl != null) {
                    SpeakButton(stringResource(R.string.study_play_example)) { onSpeak(examplePl) }
                }
            }
        }
    }
    if (note != null) {
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                Icons.AutoMirrored.Outlined.StickyNote2,
                contentDescription = stringResource(R.string.study_note),
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp).padding(top = 2.dp),
            )
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun KindLine(word: Word, showGender: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(kindLabel(word.kind)),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showGender && word.kind == WordKind.NOUN) word.gender?.let { GenderChip(it) }
    }
}

@Composable
private fun SpeakButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** "m." / "f." / "n." pill in the gender's colour; read out as the full word. */
@Composable
fun GenderChip(gender: Gender, modifier: Modifier = Modifier) {
    val color = MaterialTheme.fiszki.gender(gender)
    val (short, long) = when (gender) {
        Gender.M -> R.string.gender_m_short to R.string.gender_m
        Gender.F -> R.string.gender_f_short to R.string.gender_f
        Gender.N -> R.string.gender_n_short to R.string.gender_n
    }
    val description = stringResource(long)
    Surface(
        color = color.copy(alpha = 0.18f),
        contentColor = color,
        shape = RoundedCornerShape(50),
        modifier = modifier.semantics { contentDescription = description },
    ) {
        Text(
            text = stringResource(short),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun SmallTag(text: String, color: androidx.compose.ui.graphics.Color) {
    Surface(color = color.copy(alpha = 0.14f), contentColor = color, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun stateColor(state: FsrsState) = when (state) {
    FsrsState.NEW -> MaterialTheme.fiszki.ratingEasy
    FsrsState.LEARNING, FsrsState.RELEARNING -> MaterialTheme.fiszki.ratingAgain
    FsrsState.REVIEW -> MaterialTheme.fiszki.ratingGood
}

private fun stateLabel(state: FsrsState): Int = when (state) {
    FsrsState.NEW -> R.string.study_state_new
    FsrsState.LEARNING -> R.string.study_state_learning
    FsrsState.REVIEW -> R.string.study_state_review
    FsrsState.RELEARNING -> R.string.study_state_relearning
}

internal fun kindLabel(kind: WordKind): Int = when (kind) {
    WordKind.NOUN -> R.string.kind_noun
    WordKind.VERB -> R.string.kind_verb
    WordKind.ADJ -> R.string.kind_adj
    WordKind.PHRASE -> R.string.kind_phrase
    WordKind.OTHER -> R.string.kind_other
}

// Phrases can be long: shrink them so a whole sentence still fits on the card.
private fun promptStyle(text: String): TextStyle = when {
    text.length > 40 -> FiszkiTextStyles.CardPrompt.copy(fontSize = 24.sp, lineHeight = 30.sp)
    text.length > 22 -> FiszkiTextStyles.CardPrompt.copy(fontSize = 30.sp, lineHeight = 37.sp)
    else -> FiszkiTextStyles.CardPrompt
}

private fun answerStyle(text: String): TextStyle = when {
    text.length > 40 -> FiszkiTextStyles.CardAnswer.copy(fontSize = 20.sp, lineHeight = 26.sp)
    text.length > 24 -> FiszkiTextStyles.CardAnswer.copy(fontSize = 24.sp, lineHeight = 30.sp)
    else -> FiszkiTextStyles.CardAnswer
}
