package cc.slokker.itv.ui.theme

import cc.slokker.itv.data.Prefs
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Immutable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import cc.slokker.itv.R

/** A palete comum às apps GOAT (tema escuro), usada pelo redesenho dos painéis. */
object GoatPalette {
    val Link = Color(0xFF7C92E0)
    val Live = Color(0xFFF2777E)
    val Warning = Color(0xFFE5B454)
}

object ItvColors {
    val Sky = Color(0xFF38BDF8)
    val Indigo = Color(0xFF818CF8)
    val Background = Color(0xFF05070D)

    // Cores de texto ao estilo Apple (label / secondaryLabel / tertiaryLabel).
    val Text = Color(0xFFF5F5F7)
    val TextDim = Color(0xD9EBEBF5)
    val TextFaint = Color(0x99EBEBF5)

    /** Elemento com foco: vidro claro, texto branco e contorno no gradiente da marca. */
    val Focus = Color(0x33FFFFFF)
    val OnFocus = Text

    val Error = Color(0xFFFF6961)

    val Accent = Brush.linearGradient(listOf(Sky, Indigo))
}

/** Cor de destaque (contorno de foco, interruptores, progresso). Escolhe-se em Aspeto → Cor de destaque. */
@Immutable
data class Accent(val id: String, val start: Color, val end: Color) {
    val brush: Brush get() = Brush.linearGradient(listOf(start, end))

    companion object {
        /** Uma por cada id de [Prefs.Accents.IDS], pela mesma ordem (o ThemeTest confere). */
        val ALL = listOf(
            Accent(Prefs.Accents.DEFAULT, ItvColors.Sky, ItvColors.Indigo),
            Accent("violet", Color(0xFFA78BFA), Color(0xFFF472B6)),
            Accent("mint", Color(0xFF34D399), Color(0xFF22D3EE)),
            Accent("sunset", Color(0xFFFB923C), Color(0xFFF43F5E)),
            Accent("gold", Color(0xFFFDE68A), Color(0xFFF59E0B)),
            Accent("white", Color(0xFFFFFFFF), Color(0xFFCBD5E1)),
        )

        fun byId(id: String) = ALL.firstOrNull { it.id == id } ?: ALL.first()
    }
}

val LocalAccent = compositionLocalOf { Accent.ALL.first() }

/** O pincel do contorno da linha com foco, para a cor escolhida ([accent] para "accent"). */
fun outlineBrush(id: String, accent: Accent): Brush = when (id) {
    "accent" -> accent.brush
    "blue" -> SolidColor(Color(0xFF7DD3FC))
    "violet" -> SolidColor(Color(0xFFC4B5FD))
    "pink" -> SolidColor(Color(0xFFF9A8D4))
    "red" -> SolidColor(Color(0xFFFCA5A5))
    "orange" -> SolidColor(Color(0xFFFDBA74))
    "yellow" -> SolidColor(Color(0xFFFDE047))
    "green" -> SolidColor(Color(0xFF86EFAC))
    else -> SolidColor(Color.White)
}

/** O contorno do seletor em uso (Definições → Aspeto → Cor do seletor). */
val LocalOutlineBrush = staticCompositionLocalOf<Brush> { SolidColor(Color.White) }

/** Goat blue: the light rail's default colour. */
val RailGoatBlue = Color(0xFF7A93F8)

/** The light rail's colour for the chosen selector colour ("default" = Goat blue; "accent" = the accent's first colour). */
fun railColor(id: String, accent: Accent): Color = when (id) {
    Prefs.OutlineColors.DEFAULT -> RailGoatBlue
    "accent" -> accent.start
    else -> (outlineBrush(id, accent) as? SolidColor)?.value ?: RailGoatBlue
}

/**
 * The light rail's colour when the lists use it (Settings → Appearance → Selector), or null for the old outline.
 * The Shadow theme has its own focus and always gets null.
 */
val LocalRail = staticCompositionLocalOf<Color?> { null }

/** The rail for these prefs, as [LocalRail] provides it. */
fun railFor(prefs: Prefs): Color? =
    if (prefs.selectorStyle == Prefs.SelectorStyles.RAIL && !Prefs.PanelStyles.isShadow(prefs.panelLook)) {
        railColor(prefs.outlineColor, Accent.byId(prefs.accent))
    } else {
        null
    }

/** The swatch of a selector colour: what the rail or the outline will look like with it. */
fun selectorSwatch(id: String, prefs: Prefs): Brush {
    val accent = Accent.byId(prefs.accent)
    return if (prefs.selectorStyle == Prefs.SelectorStyles.RAIL) SolidColor(railColor(id, accent)) else outlineBrush(id, accent)
}

/** O estilo dos painéis (Definições → Aspeto; ver Prefs.PanelStyles): muda o vidro e o foco das listas. */
val LocalPanelStyle = staticCompositionLocalOf { cc.slokker.itv.data.Prefs.PanelStyles.SHADOW }

/** Margens de segurança de TV (overscan). */
val TvSafePadding = PaddingValues(horizontal = 48.dp, vertical = 27.dp)

/** Inter 4 (OFL): the free font closest to SF Pro, the font of every Goat app. */
private fun weight(w: Int) = Font(
    R.font.inter,
    weight = FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)

val ItvFont = FontFamily(weight(400), weight(500), weight(600), weight(700), weight(800))

/** Algarismos todos da mesma largura ("tnum"): para horas, contagens e números de canal, que mudam ou ficam em
 * coluna. No Inter o "1" é mais estreito e o texto à volta mexia-se a cada atualização. */
val TextStyle.tabular: TextStyle get() = copy(fontFeatureSettings = "tnum")

private fun TextStyle.apple(size: Int? = null, w: Int? = null, tracking: Float? = null) = copy(
    fontFamily = ItvFont,
    fontSize = size?.sp ?: fontSize,
    fontWeight = w?.let { FontWeight(it) } ?: fontWeight,
    letterSpacing = tracking?.sp ?: letterSpacing,
)

private val ItvTypography = Typography().run {
    copy(
        displayLarge = displayLarge.apple(w = 700, tracking = -1f),
        displayMedium = displayMedium.apple(w = 700, tracking = -0.8f),
        displaySmall = displaySmall.apple(w = 700, tracking = -0.5f),
        headlineLarge = headlineLarge.apple(w = 700, tracking = -0.5f),
        headlineMedium = headlineMedium.apple(w = 700, tracking = -0.4f),
        headlineSmall = headlineSmall.apple(w = 600, tracking = -0.3f),
        titleLarge = titleLarge.apple(w = 600, tracking = -0.2f),
        titleMedium = titleMedium.apple(w = 600, tracking = 0f),
        titleSmall = titleSmall.apple(w = 600, tracking = 0f),
        bodyLarge = bodyLarge.apple(w = 400, tracking = 0f),
        bodyMedium = bodyMedium.apple(w = 400, tracking = 0f),
        bodySmall = bodySmall.apple(w = 400, tracking = 0f),
        labelLarge = labelLarge.apple(w = 600, tracking = 0f),
        labelMedium = labelMedium.apple(w = 600, tracking = 0.2f),
        labelSmall = labelSmall.apple(w = 600, tracking = 0.4f),
    )
}

@Composable
fun ItvTheme(content: @Composable () -> Unit) {
    // Em árabe, o espaçamento entre letras parte as ligações da escrita: tira-se de toda a tipografia.
    val typography = if (LocalLayoutDirection.current == LayoutDirection.Rtl) ItvTypography.withoutTracking() else ItvTypography
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = ItvColors.Sky,
            onPrimary = ItvColors.OnFocus,
            secondary = ItvColors.Indigo,
            onSecondary = ItvColors.OnFocus,
            background = ItvColors.Background,
            onBackground = ItvColors.Text,
            surface = Color.Transparent,
            onSurface = ItvColors.Text,
            surfaceVariant = Color(0x1FFFFFFF),
            onSurfaceVariant = ItvColors.TextDim,
            inverseSurface = ItvColors.Focus,
            inverseOnSurface = ItvColors.OnFocus,
            error = ItvColors.Error,
            border = Color(0x33FFFFFF),
        ),
        typography = typography,
    ) {
        // Sem isto, o Text do tv-material fora de um Surface fica preto.
        CompositionLocalProvider(
            LocalContentColor provides ItvColors.Text,
            LocalTextStyle provides typography.bodyLarge,
            content = content,
        )
    }
}

private fun Typography.withoutTracking() = copy(
    displayLarge = displayLarge.copy(letterSpacing = 0.sp), displayMedium = displayMedium.copy(letterSpacing = 0.sp),
    displaySmall = displaySmall.copy(letterSpacing = 0.sp), headlineLarge = headlineLarge.copy(letterSpacing = 0.sp),
    headlineMedium = headlineMedium.copy(letterSpacing = 0.sp), headlineSmall = headlineSmall.copy(letterSpacing = 0.sp),
    titleLarge = titleLarge.copy(letterSpacing = 0.sp), titleMedium = titleMedium.copy(letterSpacing = 0.sp),
    titleSmall = titleSmall.copy(letterSpacing = 0.sp), labelLarge = labelLarge.copy(letterSpacing = 0.sp),
    labelMedium = labelMedium.copy(letterSpacing = 0.sp), labelSmall = labelSmall.copy(letterSpacing = 0.sp),
)
