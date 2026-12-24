package cc.slokker.itv.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import cc.slokker.itv.R
import cc.slokker.itv.desktop.Looks
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.tablet.GUIDE_HALF_HOUR
import cc.slokker.itv.ui.tablet.GuideMenu
import cc.slokker.itv.ui.tablet.GuideOption
import cc.slokker.itv.ui.tablet.GuideScroll
import cc.slokker.itv.ui.tablet.GuideTab
import cc.slokker.itv.ui.tablet.PadMenuRow
import cc.slokker.itv.ui.tablet.PadPopup
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.QuickButton
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvFont
import cc.slokker.itv.ui.theme.tabular
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * O cimo do guia num computador: o grupo (carregar no nome dele mostra os outros), os dias, e uma linha com 24 horas em que a
 * parte clara são as que se veem na grelha: arrasta-se, e a grelha vai com ela.
 */
@Composable
internal fun GuideHead(tabs: List<GuideTab>, shown: String, scroll: GuideScroll, now: LongState, onRefresh: () -> Unit, onTab: (GuideTab) -> Unit, onGo: (Long) -> Unit) {
    val s = LocalStrings.current
    Column(Modifier.fillMaxWidth().padding(start = PAGE_SIDE, end = PAGE_SIDE, top = 8.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { GroupName(tabs, shown, onTab) }
            Days(scroll, now, onGo)
            QuickButton(ItvIcons.Replay, s.refreshEpg, onClick = onRefresh)
        }
        DayLine(scroll, now, Modifier.padding(top = 14.dp))
    }
}

@Composable
private fun GroupName(tabs: List<GuideTab>, shown: String, onTab: (GuideTab) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { open = true }.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        PadText(tabs.firstOrNull { it.id == shown }?.name.orEmpty(), 30f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold)
        Icon(ItvIcons.Chevron, null, tint = ItvColors.TextFaint, modifier = Modifier.padding(top = 4.dp).size(24.dp).rotate(90f))
    }
    if (!open) return
    PadPopup({ open = false }, width = 300.dp, height = 540.dp) {
        val first = tabs.indexOfFirst { it.id == shown }
        LazyColumn(Modifier.weight(1f, fill = false), rememberLazyListState((first - 4).coerceAtLeast(0))) {
            items(tabs, key = { it.id }) { tab ->
                PadMenuRow(tab.name, if (tab.locked) ItvIcons.Lock else null, checked = tab.id == shown) {
                    open = false
                    onTab(tab)
                }
            }
        }
    }
}

/** Agora, logo à noite, amanhã e o dia a seguir; os outros (também os que já passaram) numa lista. */
@Composable
private fun Days(scroll: GuideScroll, now: LongState, onGo: (Long) -> Unit) {
    val s = LocalStrings.current
    val zone = remember { ZoneId.systemDefault() }
    fun day(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    fun evening(days: Long) = day(now.longValue).plusDays(days).atTime(EVENING).atZone(zone).toInstant().toEpochMilli()
    val geometry = scroll.geometry
    val here by remember(scroll) { derivedStateOf { scroll.view == 0f || geometry.nowVisible(scroll.x, scroll.view, now.longValue) } }
    val shownTime by remember(scroll) { derivedStateOf { geometry.shownTime(scroll.x) / GUIDE_HALF_HOUR * GUIDE_HALF_HOUR } }
    val tonight = evening(0).takeIf { it > now.longValue + 2 * GUIDE_HALF_HOUR }
    val today = day(now.longValue)
    DayTab(s.guideNow, here) { onGo(System.currentTimeMillis()) }
    if (tonight != null) DayTab(desktopText(R.string.tonight), !here && day(shownTime) == today && shownTime >= tonight - 2 * GUIDE_HALF_HOUR) { onGo(tonight) }
    for (days in 1L..2L) {
        val time = evening(days)
        if (time < geometry.end) DayTab(dayLabel(s, time), !here && day(shownTime) == today.plusDays(days)) { onGo(time) }
    }
    GuideMenu(
        options = { geometry.days(System.currentTimeMillis()).map { time -> GuideOption(dayLabel(s, time), checked = day(time) == day(shownTime)) { onGo(if (day(time) == today) time else day(time).atTime(EVENING).atZone(zone).toInstant().toEpochMilli()) } } },
    ) { open -> QuickButton(ItvIcons.Calendar, s.tvGuide, onClick = open) }
}

@Composable
private fun DayTab(title: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(40.dp).clip(TAB).background(if (on) ItvColors.Solid else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 16.dp).widthIn(max = 180.dp),
        contentAlignment = Alignment.Center,
    ) { PadText(title.replaceFirstChar { it.titlecase() }, 16.5f, weight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) ItvColors.OnSolid else ItvColors.TextDim) }
}

/** 24 horas numa linha. A parte clara são as que se veem na grelha: arrasta-se, e carregar noutro sítio leva-a para lá. */
@Composable
private fun DayLine(scroll: GuideScroll, now: LongState, modifier: Modifier) {
    val zone = remember { ZoneId.systemDefault() }
    val measurer = rememberTextMeasurer()
    val hours = remember { TextStyle(fontFamily = ItvFont, fontSize = 14.sp, fontWeight = FontWeight.Medium).tabular }
    val span = remember { TextStyle(fontFamily = ItvFont, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold).tabular }
    val geometry = scroll.geometry
    // As próximas 24 horas; noutro dia, esse dia inteiro.
    val from by remember(scroll) {
        derivedStateOf {
            val start = now.longValue / GUIDE_HALF_HOUR * GUIDE_HALF_HOUR
            val left = geometry.time(scroll.x)
            val right = geometry.time(scroll.x + scroll.view)
            if (left >= start - GUIDE_HALF_HOUR && right <= start + DAY + GUIDE_HALF_HOUR) start else Instant.ofEpochMilli((left + right) / 2).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        }
    }
    val rtl = scroll.rtl
    Spacer(
        modifier.fillMaxWidth().height(40.dp).clip(LINE).background(ItvColors.Ink.copy(alpha = 0.055f)).pointerHoverIcon(PointerIcon.Hand).pointerInput(scroll) {
            fun time(x: Float) = from + ((if (rtl) size.width - x else x) / size.width * DAY).toLong()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                // A arrastar, a linha não muda de dia por baixo do rato.
                val base = from
                fun timeAt(x: Float) = base + ((if (rtl) size.width - x else x) / size.width * DAY).toLong()
                val left = geometry.time(scroll.x)
                val right = geometry.time(scroll.x + scroll.view)
                val at = time(down.position.x)
                // Pega-se na parte clara por onde se carregou; fora dela, ela vem pôr-se ao meio do rato.
                val hold = if (at in left..right) at - left else (right - left) / 2
                if (at !in left..right) scroll.place(geometry.x(at - hold))
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    change.consume()
                    scroll.place(geometry.x(timeAt(change.position.x) - hold))
                }
            }
        }.drawBehind {
            fun x(time: Long) = (time - from).toFloat() / DAY * size.width
            fun put(x: Float, width: Float) = if (layoutDirection == LayoutDirection.Rtl) size.width - x - width else x
            val left = x(geometry.time(scroll.x)).coerceIn(0f, size.width)
            val right = x(geometry.time(scroll.x + scroll.view)).coerceIn(0f, size.width)
            // As horas, de três em três; por baixo da parte clara não se escreve nenhuma.
            val first = Instant.ofEpochMilli(from).atZone(zone).let { t -> t.toLocalDate().atStartOfDay(zone).plusHours(((t.hour + (if (t.minute > 0) 1 else 0) + 2) / 3 * 3).toLong()) }
            for (i in 0..7) {
                val time = first.plusHours(i * 3L).toInstant().toEpochMilli()
                val text = measurer.measure(formatTime(time), hours, maxLines = 1)
                val at = x(time) - text.size.width / 2
                if (at < 8.dp.toPx() || at + text.size.width > size.width - 8.dp.toPx() || at + text.size.width > left - 8.dp.toPx() && at < right + 8.dp.toPx()) continue
                drawText(text, ItvColors.TextFaint, Offset(put(at, text.size.width.toFloat()), (size.height - text.size.height) / 2))
            }
            val width = right - left
            if (width > 0f) {
                val round = CornerRadius(12.dp.toPx())
                drawRoundRect(if (Looks.now.light) Color.White else ItvColors.Ink.copy(alpha = 0.17f), Offset(put(left, width), 0f), Size(width, size.height), round)
                val line = 1.5.dp.toPx()
                drawRoundRect(ItvColors.Ink.copy(alpha = if (Looks.now.light) 0.3f else 0.42f), Offset(put(left, width) + line / 2, line / 2), Size(width - line, size.height - line), round, style = Stroke(line))
                val text = measurer.measure("${formatTime(fiveMinutes(geometry.time(scroll.x)))} – ${formatTime(fiveMinutes(geometry.time(scroll.x + scroll.view)))}", span, maxLines = 1)
                if (text.size.width + 16.dp.toPx() < width) drawText(text, ItvColors.Text, Offset(put(left + (width - text.size.width) / 2, text.size.width.toFloat()), (size.height - text.size.height) / 2))
            }
            val nowX = x(now.longValue)
            if (nowX in 0f..size.width) drawRoundRect(TabletColors.Now, Offset(put(nowX.coerceIn(3.dp.toPx(), size.width - 6.dp.toPx()), 2.5.dp.toPx()), size.height - 9.dp.toPx()), Size(2.5.dp.toPx(), 6.dp.toPx()), CornerRadius(2.dp.toPx()))
        },
    )
}

/** De cinco em cinco minutos: a arrastar, os minutos não correm. */
private fun fiveMinutes(time: Long): Long = (time + FIVE_MINUTES / 2) / FIVE_MINUTES * FIVE_MINUTES

private const val DAY = 24 * 3_600_000L
private const val FIVE_MINUTES = 300_000L

/** A que horas começa a noite na televisão. */
private val EVENING = LocalTime.of(20, 30)
private val TAB = RoundedCornerShape(12.dp)
private val LINE = RoundedCornerShape(12.dp)
