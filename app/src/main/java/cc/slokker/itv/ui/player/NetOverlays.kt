package cc.slokker.itv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.theme.GoatPalette
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.tabular

private val NetOk = Color(0xFF4CC38A)

/** A cor do veredicto: verde se aguenta, âmbar se há um problema, neutro enquanto mede. */
internal fun NetVerdict.tone(): Color = when (this) {
    NetVerdict.GOOD -> NetOk
    NetVerdict.SLOW, NetVerdict.GAPS, NetVerdict.SLOW_REPLY -> GoatPalette.Warning
    else -> ItvColors.TextDim
}

internal fun Strings.netTitle(st: NetState): String = when (st.verdict) {
    NetVerdict.MEASURING -> netMeasuring
    NetVerdict.GOOD -> netGood
    NetVerdict.SLOW -> if (st.link.wifi) netSlowWifi else netSlow
    NetVerdict.GAPS -> netGaps
    NetVerdict.SLOW_REPLY -> netSlowReply
}

internal fun Strings.netText(st: NetState): String = when (st.verdict) {
    NetVerdict.MEASURING -> netMeasuringSub
    NetVerdict.GOOD -> netGoodSub((st.bufferMs / 1_000).toInt())
    NetVerdict.SLOW -> netSlowSub(mbps(st.needsKbps ?: 0), mbps(st.gettingKbps ?: 0))
    NetVerdict.GAPS -> netGapsSub
    NetVerdict.SLOW_REPLY -> netSlowReplySub("%.1f".format((st.replyMs ?: 0) / 1_000f))
}

/** O veredicto numa palavra (valor da linha "Ligação" e cápsula do gráfico). */
internal fun Strings.netShort(verdict: NetVerdict): String = when (verdict) {
    NetVerdict.MEASURING -> netShortMeasuring
    NetVerdict.GOOD -> netShortGood
    NetVerdict.SLOW -> netShortSlow
    NetVerdict.GAPS -> netShortGaps
    NetVerdict.SLOW_REPLY -> netShortReply
}

internal fun Strings.netLink(link: NetLink): String = when {
    link.cable -> netCable
    link.wifi && link.band != null && link.signal != null -> netWifi(link.band, link.signal)
    link.wifi -> netWifiPlain
    else -> netUnknown
}

internal fun NetLink.icon(): ImageVector = if (cable) ItvIcons.Cable else ItvIcons.Wifi

/**
 * O veredicto no topo da página Ligação: o que se passa numa frase e, quando chega pouco, uma barra com o que
 * chega contra o que o canal precisa (o traço branco).
 */
@Composable
internal fun NetVerdictCard(st: NetState, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val tone = st.verdict.tone()
    val shape = ItvShapes.Side.Panel
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(tone.copy(alpha = 0.20f), tone.copy(alpha = 0.06f))))
            .border(1.dp, tone.copy(alpha = 0.35f), shape)
            .padding(16.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(ItvShapes.Side.Card).background(tone.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                when (st.verdict) {
                    NetVerdict.SLOW -> st.link.icon()
                    NetVerdict.GOOD -> ItvIcons.Check
                    else -> ItvIcons.Warning
                },
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = tone,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(s.netTitle(st), style = MaterialTheme.typography.titleSmall)
            Text(s.netText(st), style = MaterialTheme.typography.bodySmall, color = ItvColors.TextDim, modifier = Modifier.padding(top = 4.dp))
            val getting = st.gettingKbps
            val needs = st.needsKbps
            if (st.verdict == NetVerdict.SLOW && getting != null && needs != null) {
                // A escala vai até um terço acima do que o canal precisa: o traço fica a 3/4.
                val max = needs * 4f / 3f
                Spacer(Modifier.height(12.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
                    Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(8.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)))
                    Box(
                        Modifier.align(Alignment.CenterStart).fillMaxWidth((getting / max).coerceIn(0.02f, 1f)).height(8.dp)
                            .clip(CircleShape).background(tone),
                    )
                    Box(Modifier.offset(x = maxWidth * 0.75f - 1.dp).width(2.dp).fillMaxHeight().background(Color.White))
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(s.netBarGetting(mbps(getting)), style = MaterialTheme.typography.labelSmall.tabular, color = ItvColors.TextDim, modifier = Modifier.weight(1f))
                    Text(s.netBarNeeds(mbps(needs)), style = MaterialTheme.typography.labelSmall.tabular, color = ItvColors.TextDim)
                    Spacer(Modifier.fillMaxWidth(0.22f))
                }
            }
        }
    }
}
