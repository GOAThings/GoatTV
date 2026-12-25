package cc.slokker.itv.ui.morph

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.island.IslandPanel
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.IslandSpring
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.mobile.focusOnOpen
import cc.slokker.itv.ui.player.Lasting

/** Um cartão com botões no meio da imagem: em qual se está. Para o comando: as teclas de [PopupKeys]. */
@Stable
internal open class CardKeys(override val all: Boolean = false, override val writes: Boolean = false) : PopupKeys {
    val choice = PopupChoice()

    override fun move(dx: Int, dy: Int): Boolean = choice.move(dx, dy)
    override fun ok() = choice.pick()
}

/** O desenho de todos: um anel ou um símbolo à esquerda ([lead], do tamanho que lhe derem), o título, o que explica ([body]) e os botões. */
@Composable
internal fun MiddleCard(title: String, choice: PopupChoice, buttons: List<PopupButton>, lead: @Composable (Dp) -> Unit, body: @Composable ColumnScope.() -> Unit) {
    val narrow = LocalConfiguration.current.screenWidthDp < 600
    val side = if (narrow) 20.dp else 27.dp
    Column(Modifier.width(if (buttons.size > 3) 600.dp else 510.dp).verticalScroll(rememberScrollState()).padding(side)) {
        Row(horizontalArrangement = Arrangement.spacedBy(if (narrow) 16.dp else 22.dp)) {
            lead(if (narrow) 48.dp else 63.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, style = islandType(18.5f, FontWeight.Bold), maxLines = 3, overflow = TextOverflow.Ellipsis)
                body()
            }
        }
        if (buttons.isNotEmpty()) PopupButtons(buttons, choice, Modifier.padding(top = 20.dp))
    }
}

/** O que explica, por baixo do título. */
@Composable
internal fun CardText(text: String, first: Boolean = false) =
    Text(text, Modifier.padding(top = if (first) 5.dp else 0.dp), color = Color.White.copy(alpha = 0.72f), style = islandType(13.5f, FontWeight.Normal), lineHeight = 1.42.em)

/** O que se pode fazer, um passo em cada linha. */
@Composable
internal fun CardPoint(text: String) = Text("• $text", Modifier.padding(top = 5.dp), color = Color.White, style = islandType(13.5f, FontWeight.Normal), lineHeight = 1.36.em)

/** O que só serve a quem ajuda: o código do erro. */
@Composable
internal fun CardDetail(text: String) = Text(text, Modifier.padding(top = 8.dp), color = Color.White.copy(alpha = 0.5f), style = islandType(11.5f, FontWeight.Normal))

/** Um símbolo grande, sobre um fundo leve da cor dele. */
@Composable
internal fun CardMark(icon: ImageVector, color: Color, size: Dp) =
    Box(Modifier.size(size).background(color.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(size * 0.5f), tint = color) }

/**
 * Uma pergunta da app no meio da imagem ("ainda estás a ver?", a app fechou-se sozinha, a lista não carrega), enquanto estiver no ecrã. [shade]:
 * quanto escurece o que está por trás (null: não espera por ela). [onBack]: Voltar, ou tocar fora. [field]: o que há a escrever.
 */
@Composable
internal fun MiddleNotice(
    key: String, title: String, icon: ImageVector, color: Color, buttons: List<PopupButton>, text: List<String> = emptyList(), points: List<String> = emptyList(), detail: String? = null,
    shade: Float? = null, onBack: (() -> Unit)? = null, kind: IslandKind = IslandKind.QUESTION, field: PopupField? = null,
) {
    val island = LocalIsland.current ?: return
    val says by rememberUpdatedState(Says(title, buttons, text, points, detail, field))
    val back by rememberUpdatedState(onBack)
    val keys = remember { CardKeys(all = shade != null, writes = field != null) }
    val panel = remember(shade, onBack == null) {
        IslandPanel(key, middle = true, round = 31.5.dp, keys = keys, onBack = if (onBack == null) null else ({ back?.invoke() }), shade = shade) {
            MiddleCard(says.title, keys.choice, says.buttons, { CardMark(icon, color, it) }) {
                says.text.forEachIndexed { i, line -> CardText(line, first = i == 0) }
                says.points.forEach { CardPoint(it) }
                says.field?.let { PopupInput(it, Modifier.focusOnOpen().padding(top = 12.dp), onDone = { keys.choice.pick() }) }
                says.detail?.let { CardDetail(it) }
            }
        }
    }
    Lasting(island, key, IslandPart(key, title, text.firstOrNull(), panel = panel, spring = IslandSpring(0.54f, 0.80f)), kind)
}

private class Says(val title: String, val buttons: List<PopupButton>, val text: List<String>, val points: List<String>, val detail: String?, val field: PopupField?)
