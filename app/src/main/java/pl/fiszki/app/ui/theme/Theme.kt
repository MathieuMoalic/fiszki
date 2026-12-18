package pl.fiszki.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Rating

private val FiszkiDarkColors = darkColorScheme(
    primary = Red400,
    onPrimary = Red950,
    primaryContainer = Red700,
    onPrimaryContainer = Red100,
    inversePrimary = PolishRed,
    secondary = Silver300,
    onSecondary = Silver950,
    secondaryContainer = Silver800,
    onSecondaryContainer = Silver100,
    tertiary = Amber300,
    onTertiary = Amber950,
    tertiaryContainer = Amber800,
    onTertiaryContainer = Amber100,
    error = ErrorRed,
    onError = OnErrorRed,
    errorContainer = ErrorContainer,
    onErrorContainer = OnErrorContainer,
    background = Navy850,
    onBackground = Snow100,
    surface = Navy850,
    onSurface = Snow100,
    surfaceVariant = Navy650,
    onSurfaceVariant = Slate300,
    surfaceTint = Red400,
    inverseSurface = Snow100,
    inverseOnSurface = Navy800,
    outline = Slate400,
    outlineVariant = Slate500,
    scrim = Color.Black,
    surfaceBright = Navy600,
    surfaceDim = Navy900,
    surfaceContainerLowest = Navy950,
    surfaceContainerLow = Navy800,
    surfaceContainer = Navy750,
    surfaceContainerHigh = Navy700,
    surfaceContainerHighest = Navy650,
)

private val FiszkiShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** App colours the Material scheme has no slot for. */
@Immutable
data class FiszkiExtraColors(
    val ratingAgain: Color = RatingAgain,
    val ratingHard: Color = RatingHard,
    val ratingGood: Color = RatingGood,
    val ratingEasy: Color = RatingEasy,
    val onRating: Color = Color(0xFF0B0F18),
    val genderMasculine: Color = GenderMasculine,
    val genderFeminine: Color = GenderFeminine,
    val genderNeuter: Color = GenderNeuter,
    val success: Color = RatingGood,
    val warning: Color = RatingHard,
    val cardSurface: Color = Navy700,
    val chartBar: Color = Red400,
    val chartBarMuted: Color = Slate500,
) {
    fun rating(rating: Rating): Color = when (rating) {
        Rating.AGAIN -> ratingAgain
        Rating.HARD -> ratingHard
        Rating.GOOD -> ratingGood
        Rating.EASY -> ratingEasy
    }

    fun gender(gender: Gender): Color = when (gender) {
        Gender.M -> genderMasculine
        Gender.F -> genderFeminine
        Gender.N -> genderNeuter
    }
}

private val LocalFiszkiColors = staticCompositionLocalOf { FiszkiExtraColors() }

/** Dark only: the app has no light scheme and no theme toggle. */
@Composable
fun FiszkiTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFiszkiColors provides FiszkiExtraColors()) {
        MaterialTheme(
            colorScheme = FiszkiDarkColors,
            typography = FiszkiTypography,
            shapes = FiszkiShapes,
            content = content,
        )
    }
}

/** `MaterialTheme.fiszki.ratingGood`, `MaterialTheme.fiszki.gender(Gender.F)`. */
val MaterialTheme.fiszki: FiszkiExtraColors
    @Composable
    @ReadOnlyComposable
    get() = LocalFiszkiColors.current
