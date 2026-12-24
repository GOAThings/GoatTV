package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.capitals
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.theme.Accent
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.tabular
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest

// As peças pequenas dos ecrãs dos tablets, com os tamanhos do iPad.

/** O fundo dos menus em balão e dos botões redondos por cima do vídeo. */
internal val PadRaised: Color get() = TabletColors.Balloon

/**
 * Um texto com [size] sp. A altura da linha acompanha o tamanho: a do tema é sempre 24 sp, e os títulos grandes em duas
 * linhas ficavam uns por cima dos outros. [digits]: algarismos todos da mesma largura.
 */
@Composable
internal fun PadText(
    text: String, size: Float, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Normal, color: Color = ItvColors.Text,
    lines: Int = 1, digits: Boolean = false,
) {
    val style = LocalTextStyle.current
    Text(
        text, modifier = modifier, color = color, fontSize = size.sp, lineHeight = 1.22.em, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis,
        style = if (digits) style.tabular else style,
    )
}

/** O título pequeno, em maiúsculas, por cima de um conjunto de linhas ou cartões. */
@Composable
internal fun PadCaption(text: String, modifier: Modifier = Modifier) = Text(
    text.capitals(), modifier = modifier, color = ItvColors.TextFaint, fontSize = 12.sp, lineHeight = 1.22.em, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
    maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/**
 * O logótipo do canal dentro de [width]×[height]: os largos enchem a largura, em vez de caberem num quadrado. Sem
 * logótipo (ou se falhar, ou com [initials]: os logótipos desligados, onde um buraco ficava mal), as iniciais do nome.
 */
@Composable
internal fun PadLogo(channel: Channel, width: Dp, height: Dp, modifier: Modifier = Modifier, initials: Boolean = false, ink: Color = ItvColors.TextFaint) {
    val url = if (initials) null else LocalChannelLogos.current[channel.key] ?: channel.logo
    var failed by remember(url) { mutableStateOf(url == null) }
    Box(modifier.size(width, height), contentAlignment = Alignment.Center) {
        if (failed) {
            val letters = remember(channel.name) { channel.name.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase() }
            PadText(letters, height.value * 0.36f, weight = FontWeight.Bold, color = ink)
        } else {
            val context = LocalPlatformContext.current
            val px = with(LocalDensity.current) { IntSize(width.roundToPx(), height.roundToPx()) }
            // Do tamanho a que se vê: o Coil descodifica fora da thread principal e guarda já assim.
            val request = remember(url, px) { ImageRequest.Builder(context).data(url).size(px.width, px.height).build() }
            AsyncImage(request, contentDescription = null, contentScale = ContentScale.Fit, onError = { failed = true }, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * A barra fina de quanto já passou ([value], 0–1), num só desenho: há uma por linha das listas. Com a cor de destaque
 * ([accent]) no canal a dar; nos outros, branca.
 */
@Composable
internal fun PadProgress(value: Float, accent: Accent?, modifier: Modifier = Modifier, height: Dp = 3.dp) {
    Spacer(
        modifier.fillMaxWidth().height(height).drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(ItvColors.Ink.copy(alpha = 0.1f), cornerRadius = round)
            val done = size.width * value.coerceIn(0f, 1f)
            if (done <= 0f) return@drawBehind
            // Em árabe a barra enche-se da direita.
            val from = if (layoutDirection == LayoutDirection.Rtl) size.width - done else 0f
            val fill = accent?.let { Brush.horizontalGradient(listOf(it.start, it.end), from, from + done) } ?: SolidColor(ItvColors.Ink.copy(alpha = 0.55f))
            drawRoundRect(fill, Offset(from, 0f), Size(done, size.height), round)
        },
    )
}

/** Um botão: branco (o principal) ou cinzento. */
@Composable
internal fun PadButton(icon: ImageVector, title: String, filled: Boolean = false, tint: Color? = null, onClick: () -> Unit) {
    val ink = if (filled) ItvColors.OnSolid else ItvColors.Text
    Row(
        Modifier.height(44.dp).clip(LocalCorners.current.button).background(if (filled) ItvColors.Solid else TabletColors.Pill).clickable(onClick = onClick).padding(start = 16.dp, end = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint ?: ink, modifier = Modifier.size(19.dp))
        PadText(title, 15f, weight = FontWeight.SemiBold, color = ink)
    }
}

/** Um botão em pílula, por baixo do vídeo. */
@Composable
internal fun PadPill(icon: ImageVector, title: String, modifier: Modifier = Modifier, tint: Color = ItvColors.Text, onClick: () -> Unit) {
    Box(modifier.clip(LocalCorners.current.pill).background(TabletColors.Pill).clickable(onClick = onClick)) { PadPillFace(icon, title, tint, ItvColors.Text) }
}

/** O que está escrito nele. */
@Composable
internal fun PadPillFace(icon: ImageVector, title: String, tint: Color, ink: Color) {
    Row(Modifier.height(40.dp).padding(start = 13.dp, end = 15.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        PadText(title, 14.5f, weight = FontWeight.SemiBold, color = ink, digits = true)
    }
}

/** O mesmo, só com o ícone ([title] é para os leitores de ecrã). */
@Composable
internal fun PadIconPill(icon: ImageVector, title: String, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp, 40.dp).clip(LocalCorners.current.pill).background(TabletColors.Pill).clickable(onClick = onClick).semantics { contentDescription = title },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = ItvColors.Text, modifier = Modifier.size(20.dp)) }
}

/** Um botão só com o ícone, com a forma dos das páginas; num computador, o rato parado em cima dele mostra o que faz. */
@Composable
internal fun SquareButton(icon: ImageVector, title: String, tint: Color = ItvColors.Text, size: Dp = 42.dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Tip(title) {
        Box(modifier.clip(LocalCorners.current.pill).background(TabletColors.Pill).clickable(onClick = onClick).semantics { contentDescription = title }) { SquareFace(icon, size, tint) }
    }
}

/** O ícone dele. */
@Composable
internal fun SquareFace(icon: ImageVector, size: Dp, tint: Color) = Box(Modifier.size(size), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.46f)) }

/** Num computador, o rato parado em cima de [content] mostra o que faz ([title]). */
@Composable
internal fun Tip(title: String, content: @Composable () -> Unit) {
    val desktop = LocalDesktop.current
    if (desktop == null) content() else desktop.Tip(title, content)
}

/** Os botões que aparecem com o rato em cima de uma linha ([row]) contam como ela: ir até eles não os esconde. */
@Composable
internal fun Modifier.keepsHover(row: MutableInteractionSource): Modifier = hoverable(row)

/** Vê-se onde está o foco: num computador, só depois de se andar com o teclado (com o rato era um contorno a mais). */
internal val Desktop?.showsFocus: Boolean get() = this == null || keyboard

// ---- Menus em balão ----

/**
 * Um menu num balão, junto de quem o abre (chama-se dentro da Box dele): por baixo, ou por cima se não couber. Fecha-se ao
 * tocar fora e com o Voltar. Um conteúdo mais alto do que [height] tem de deslizar.
 */
@Composable
internal fun PadPopup(onClose: () -> Unit, width: Dp = 260.dp, height: Dp = 480.dp, content: @Composable ColumnScope.() -> Unit) {
    val margin = with(LocalDensity.current) { 8.dp.roundToPx() }
    // Aberto com o botão direito do rato, o menu fica onde ele está.
    val desktop = LocalDesktop.current
    val place = remember(margin) { PopupPlace(margin, desktop?.menuAt) }
    val shape = LocalCorners.current.menu
    DisposableEffect(desktop) {
        if (desktop != null) desktop.menus++
        onDispose { if (desktop != null) desktop.menus-- }
    }
    CoversWindow()
    Popup(popupPositionProvider = place, onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        // A margem à volta é para a sombra (o balão é uma janela do tamanho do que tem dentro).
        Column(
            Modifier.padding(14.dp).width(width).heightIn(max = height).shadow(14.dp, shape).clip(shape).background(PadRaised)
                .border(1.dp, TabletColors.Line, shape).then(if (desktop == null) Modifier else Modifier.arrowsMove()),
            content = content,
        )
    }
}

/** As setas do teclado andam pelas linhas de um menu. */
@Composable
private fun Modifier.arrowsMove(): Modifier {
    val focus = LocalFocusManager.current
    val input = LocalInputModeManager.current
    val menu = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { menu.requestFocus() } }
    return onPreviewKeyEvent { e ->
        val to = when (e.key) {
            Key.DirectionDown -> FocusDirection.Next
            Key.DirectionUp -> FocusDirection.Previous
            else -> return@onPreviewKeyEvent false
        }
        if (e.type == KeyEventType.KeyDown) {
            input.requestInputMode(InputMode.Keyboard)
            focus.moveFocus(to)
        }
        true
    }.focusRequester(menu).focusable()
}


/** Onde abre o balão: alinhado com o princípio de quem o abriu (ou em [at]), por baixo ou por cima, e sempre dentro da janela. */
private class PopupPlace(private val margin: Int, private val at: IntOffset?) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        // A margem da sombra (14 dp) desconta-se, para o balão ficar mesmo encostado.
        val inset = margin * 14 / 8
        val anchor = at?.let { IntRect(it.x, it.y - margin, it.x, it.y + margin) } ?: anchorBounds
        val x = if (layoutDirection == LayoutDirection.Rtl) anchor.right - popupContentSize.width + inset else anchor.left - inset
        val below = anchor.bottom - inset + (if (at == null) margin else -margin)
        val above = anchor.top - popupContentSize.height + inset - (if (at == null) margin else -margin)
        val fits = below + popupContentSize.height <= windowSize.height
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            (if (fits || above < 0) below else above).coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}

/** Uma linha de um menu em balão. */
@Composable
internal fun PadMenuRow(title: String, icon: ImageVector? = null, checked: Boolean = false, tint: Color = ItvColors.TextDim, onClick: () -> Unit) {
    val corners = LocalCorners.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = corners.rowInset).height(46.dp).clip(corners.row).clickable(onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        PadText(title, 15.5f, Modifier.weight(1f), weight = FontWeight.Medium)
        if (checked) Icon(ItvIcons.Check, null, tint = LocalAccent.current.start, modifier = Modifier.size(19.dp))
    }
}

/** O traço entre as partes de um menu. */
@Composable
internal fun PadMenuLine() = Spacer(Modifier.fillMaxWidth().height(1.dp).background(TabletColors.Line))
