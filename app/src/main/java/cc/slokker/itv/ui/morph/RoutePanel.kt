package cc.slokker.itv.ui.morph

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandInk
import cc.slokker.itv.ui.island.IslandPanel
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.player.engine.BackupOrigin
import cc.slokker.itv.ui.player.engine.BackupStream

/** Uma das fontes de um canal: como se chama lá, e em que lista está. */
@Immutable
internal data class RouteStop(val name: String, val list: String) {
    val label: String get() = if (list.isEmpty()) name else "$name · $list"
}

/** O caminho de fonte em fonte, enquanto se procura uma que dê: por onde já se passou, e onde se está. */
@Stable
internal class RouteShow {
    val clock = FrameClock()
    val route = SourceRoute()
    var stops by mutableStateOf(emptyList<RouteStop>())
        private set
    var marks by mutableStateOf(emptyList<SourceMark>())
        private set

    /** A fonte em que se está. */
    val at: Int get() = marks.indexOfLast { it == SourceMark.TRYING || it == SourceMark.ON }.coerceAtLeast(0)

    /** A tentar a de [origin] ou, com [on], já a dar dela. */
    fun follow(origin: BackupOrigin, on: Boolean, s: Strings) {
        fun stop(b: BackupStream) = RouteStop(b.request.channel.name, if (b.sameList) s.backupThisPlaylist else b.backupName)
        // (Escolhida à mão, a do canal não falhou: não está no caminho.)
        val main = if (origin.mainError == null && origin.tried.isEmpty()) emptyList() else listOf(RouteStop(origin.main.channel.name, origin.mainName))
        val next = main + origin.tried.map(::stop) + stop(origin.stream) + origin.rest.map(::stop)
        val gone = main.size + origin.tried.size
        show(next, next.indices.map { if (it < gone) SourceMark.FAILED else if (it > gone) SourceMark.WAITING else if (on) SourceMark.ON else SourceMark.TRYING })
    }

    fun show(next: List<RouteStop>, now: List<SourceMark>) {
        if (next == stops && now == marks) return
        stops = next
        marks = now
        route.mark(now, clock.start())
    }
}

/** A linha alargada com o caminho por baixo: uma pílula para cada fonte, e uma luz a correr da que falhou para a seguinte. */
internal fun routePanel(show: RouteShow, channel: Channel) = IslandPanel(ROUTE, round = 31.5.dp) { Route(show, channel, it) }

internal const val ROUTE = "route"

@Composable
private fun Route(show: RouteShow, channel: Channel, ink: IslandInk) {
    val s = LocalStrings.current
    LaunchedEffect(show) { show.clock.run { !show.route.rests(it) } }
    Column(Modifier.width(IntrinsicSize.Max).widthIn(min = 330.dp)) {
        val on = show.marks.getOrNull(show.at) == SourceMark.ON
        ink.Line(IslandPart(ROUTE, if (on) s.sourceOn(channel.name) else s.backupConnecting.trimEnd('…', '.'), show.stops.getOrNull(show.at)?.label, channel))
        Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false).padding(start = 21.dp, end = 21.dp, top = 6.dp, bottom = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            show.stops.forEachIndexed { k, stop ->
                if (k > 0) Way(show, k - 1)
                Stop(show, k, stop)
            }
        }
    }
}

@Composable
private fun Stop(show: RouteShow, k: Int, stop: RouteStop) {
    val seen = remember { BringIntoViewRequester() }
    if (show.at == k) LaunchedEffect(Unit) { seen.bringIntoView() }
    // (Só muda quando a luz chega a ela, e não em cada frame.)
    val mark by remember(show, k) { derivedStateOf { show.route.shown(k, show.clock.now).takeIf { show.marks.isNotEmpty() } ?: SourceMark.WAITING } }
    val lit = mark == SourceMark.TRYING || mark == SourceMark.ON
    Row(
        Modifier.bringIntoViewRequester(seen).height(34.5.dp).clip(CircleShape).background(Color.White.copy(alpha = if (lit) 0.16f else 0.075f)).padding(start = 7.5.dp, end = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(7.5.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            val pop = Modifier.graphicsLayer { show.route.pop(k, show.clock.now).coerceAtLeast(0.01f).let { scaleX = it; scaleY = it } }
            when (mark) {
                SourceMark.WAITING -> Spacer(Modifier.size(8.dp).background(Color.White.copy(alpha = 0.34f), CircleShape))
                SourceMark.TRYING -> Spinning(IslandColors.Blue, 20.dp, 0.09f)
                SourceMark.FAILED -> Sign(ItvIcons.Close, FAILED, pop)
                SourceMark.ON -> Sign(ItvIcons.Check, IslandColors.Green, pop)
            }
        }
        Text(
            stop.name, Modifier.widthIn(max = 120.dp), color = Color.White.copy(alpha = if (lit) 1f else if (mark == SourceMark.FAILED) 0.52f else 0.62f),
            style = islandType(12.75f, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Sign(icon: ImageVector, color: Color, modifier: Modifier) =
    Box(modifier.size(20.dp).background(color.copy(alpha = 0.21f), CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(12.dp), tint = color) }

/** Entre duas fontes: a luz que corre da que falhou para a seguinte. */
@Composable
private fun Way(show: RouteShow, k: Int) = Spacer(
    Modifier.padding(horizontal = 6.dp).width(23.dp).height(2.25.dp).drawBehind {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(Color.White, cornerRadius = round, alpha = 0.16f)
        val long = size.width * show.route.light(k, show.clock.now)
        if (long > 0f) drawRoundRect(IslandColors.Blue, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - long else 0f, 0f), Size(long, size.height), round)
    },
)
