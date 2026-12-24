package cc.slokker.itv.ui.tablet

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.playback.HudRules
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.morph.BarHome
import cc.slokker.itv.ui.morph.BarMenus
import cc.slokker.itv.ui.morph.BarSizes
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MorphAnchor
import cc.slokker.itv.ui.morph.SHOVE
import cc.slokker.itv.ui.theme.ItvFont

/** Um botão da barra do HUD. [tint]: a cor do ícone (o da gravação a decorrer é vermelho). */
internal class HudItem(val button: HudButton, val icon: ImageVector, val title: String, val tint: Color = Color.White, val onClick: () -> Unit)

/**
 * A barra de vidro com os botões do canal, a mesma em todas as apps (ver HudRules): cabem sempre todos, e os que perdem o nome
 * dizem-no com o rato parado em cima. A pausa é a branca. À direita, depois de um traço, o volume (num computador), a janela
 * pequena e o ecrã inteiro ([end], com a largura [endWidth]). A própria barra passa a ser as escolhas do áudio, e é dos botões dela que saem
 * os outros menus ([home]).
 */
@Composable
internal fun HudBar(items: List<HudItem>, home: BarHome, endWidth: Dp, modifier: Modifier = Modifier, end: @Composable RowScope.() -> Unit) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shove = with(density) { SHOVE.toPx() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val names = remember(items.map { it.title }, density) {
            items.map { with(density) { measurer.measure(it.title, NAME, softWrap = false).size.width.toDp().value } + BESIDE_ICON.value }
        }
        val room = (maxWidth - endWidth - INSET * 2 - LINE).value
        val fit = remember(names, room) { HudRules.fit(items.map { it.button }, names, icon = ICON.value, width = room, roomy = ROOMY.value * 2 + GAP.value, tight = TIGHT.value * 2 + GAP.value, grows = false) }
        val side = if (fit.tight) TIGHT else ROOMY
        val shape = LocalCorners.current.bar
        SideEffect { items.forEachIndexed { i, item -> BarHome.Face(i, fit.named[i], side).let { if (home.faces[item.button] != it) home.faces[item.button] = it } } }
        Box(Modifier.fillMaxWidth().height(HEIGHT).clip(shape).background(GLASS).border(1.dp, EDGE, shape).onPlaced { home.bar = it }) {
            Row(Modifier.fillMaxSize().padding(horizontal = INSET), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
                items.forEachIndexed { i, item -> HudItemButton(item, named = fit.named[i], side, Modifier.graphicsLayer { home.run { away(i, rtl, shove) } }, home.anchor(item.button)) }
                Spacer(Modifier.weight(1f))
                Row(Modifier.graphicsLayer { home.run { away(items.size + 1, rtl, shove) } }, verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.padding(horizontal = 9.dp).width(1.dp).height(24.dp).background(EDGE))
                    end()
                }
            }
            BarMenus(home, BarSizes(), Modifier.matchParentSize())
        }
    }
}

/** Um botão da barra: com o nome ([named]), ou só o ícone. [side]: o espaço de cada lado. [anchor]: para os menus que saem dele. */
@Composable
internal fun HudItemButton(item: HudItem, named: Boolean, side: Dp, modifier: Modifier = Modifier, anchor: MorphAnchor? = null) {
    val main = item.button == HudButton.PAUSE
    val morph = LocalMorph.current
    val asked = LocalIsland.current?.big?.panel?.keys != null || morph?.numbers?.open == true
    val away = animateFloatAsState(if (asked && main) 1f else 0f, tween(180), label = "away")
    val taken = { maxOf(morph?.taken() ?: 0f, away.value) }
    val button: @Composable () -> Unit = {
        Box(
            modifier.then(if (anchor == null) Modifier else Modifier.onPlaced { anchor.at = it }.focusRequester(anchor.focus)).clip(LocalCorners.current.barButton)
                .then(if (main) Modifier.drawBehind { drawRect(Color.White, alpha = 1f - taken()) } else Modifier).clickable(onClick = item.onClick)
                .then(if (named) Modifier else Modifier.semantics { contentDescription = item.title }),
        ) {
            if (!main) return@Box HudItemFace(item, named, side)
            // Só há uma pílula branca: com um menu aberto, ou uma pergunta na ilha, está lá, e a pausa fica como os outros botões.
            HudItemFace(item, named, side, Modifier.graphicsLayer { alpha = 1f - taken() }, DARK)
            HudItemFace(item, named, side, Modifier.graphicsLayer { alpha = taken() }.clearAndSetSemantics { })
        }
    }
    if (named) button() else Tip(item.title, button)
}

/** O que está escrito num botão da barra. [ink]: a cor de tudo; sem ela, o branco (e a cor do ícone, se a tiver). */
@Composable
internal fun HudItemFace(item: HudItem, named: Boolean, side: Dp, modifier: Modifier = Modifier, ink: Color? = null) {
    Row(modifier.height(BUTTON).padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(BESIDE_ICON), verticalAlignment = Alignment.CenterVertically) {
        Icon(item.icon, null, tint = ink ?: item.tint, modifier = Modifier.size(ICON))
        if (named) PadText(item.title, 16f, weight = FontWeight.SemiBold, color = ink ?: Color.White)
    }
}

/** Um botão do fim da barra, só com o ícone. */
@Composable
internal fun BarButton(icon: ImageVector, title: String, tint: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    Tip(title) {
        Box(
            Modifier.size(BAR_BUTTON, 38.dp).clip(LocalCorners.current.barEnd).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = title },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(23.dp)) }
    }
}

/** A largura de um [BarButton]. */
internal val BAR_BUTTON = 42.dp

/** O vidro da barra e do que mais houver por cima da imagem. (A imagem está por baixo da app: não se pode desfocar daqui.) */
internal val GLASS = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.21f), Color.White.copy(alpha = 0.12f)))
internal val EDGE = Color.White.copy(alpha = 0.16f)
private val DARK = Color(0xFF0B0C10)

private val NAME = TextStyle(fontSize = 16.sp, fontFamily = ItvFont, fontWeight = FontWeight.SemiBold)
private val HEIGHT = 56.dp
internal val BUTTON = 44.dp
private val INSET = 6.dp
private val ICON = 21.dp
private val BESIDE_ICON = 9.dp
private val ROOMY = 17.dp
private val TIGHT = 11.dp
private val GAP = 2.dp

/** O traço antes do fim da barra, com as margens. */
private val LINE = 27.dp
