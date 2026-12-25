package androidx.tv.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp

// O que os ecrãs partilhados usam da biblioteca de TV do Android (que só há para lá): os textos, os ícones e o botão, com os
// mesmos nomes e medidas.

@Immutable
class ColorScheme(
    val primary: Color, val onPrimary: Color, val secondary: Color, val onSecondary: Color, val background: Color, val onBackground: Color,
    val surface: Color, val onSurface: Color, val surfaceVariant: Color, val onSurfaceVariant: Color, val inverseSurface: Color, val inverseOnSurface: Color,
    val error: Color, val border: Color,
)

fun darkColorScheme(
    primary: Color = Color.White, onPrimary: Color = Color.Black, secondary: Color = Color.White, onSecondary: Color = Color.Black,
    background: Color = Color.Black, onBackground: Color = Color.White, surface: Color = Color.Black, onSurface: Color = Color.White,
    surfaceVariant: Color = Color.DarkGray, onSurfaceVariant: Color = Color.White, inverseSurface: Color = Color.White, inverseOnSurface: Color = Color.Black,
    error: Color = Color.Red, border: Color = Color.Gray,
) = ColorScheme(
    primary, onPrimary, secondary, onSecondary, background, onBackground, surface, onSurface, surfaceVariant, onSurfaceVariant, inverseSurface, inverseOnSurface,
    error, border,
)

private val centred = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private fun style(size: Int, line: Int, weight: Int, tracking: Float) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = tracking.sp, lineHeightStyle = centred)

@Immutable
data class Typography(
    val displayLarge: TextStyle = style(57, 64, 400, -0.25f),
    val displayMedium: TextStyle = style(45, 52, 400, 0f),
    val displaySmall: TextStyle = style(36, 44, 400, 0f),
    val headlineLarge: TextStyle = style(32, 40, 400, 0f),
    val headlineMedium: TextStyle = style(28, 36, 400, 0f),
    val headlineSmall: TextStyle = style(24, 32, 400, 0f),
    val titleLarge: TextStyle = style(22, 28, 400, 0f),
    val titleMedium: TextStyle = style(16, 24, 500, 0.15f),
    val titleSmall: TextStyle = style(14, 20, 500, 0.1f),
    val labelLarge: TextStyle = style(14, 20, 500, 0.1f),
    val labelMedium: TextStyle = style(12, 16, 500, 0.25f),
    val labelSmall: TextStyle = style(11, 16, 500, 0.1f),
    val bodyLarge: TextStyle = style(16, 24, 400, 0.5f),
    val bodyMedium: TextStyle = style(14, 20, 400, 0.25f),
    val bodySmall: TextStyle = style(12, 16, 400, 0.2f),
)

private val LocalColorScheme = staticCompositionLocalOf { darkColorScheme() }
private val LocalTypography = staticCompositionLocalOf { Typography() }
val LocalContentColor = compositionLocalOf { Color.Black }
val LocalTextStyle = compositionLocalOf(structuralEqualityPolicy()) { TextStyle.Default }

object MaterialTheme {
    val colorScheme: ColorScheme @Composable @ReadOnlyComposable get() = LocalColorScheme.current
    val typography: Typography @Composable @ReadOnlyComposable get() = LocalTypography.current
}

@Composable
fun MaterialTheme(colorScheme: ColorScheme = MaterialTheme.colorScheme, typography: Typography = MaterialTheme.typography, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalColorScheme provides colorScheme, LocalTypography provides typography, LocalTextStyle provides typography.bodyLarge, content = content)
}
