package cc.slokker.itv.ui.tablet

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.at
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.common.LogoTones
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.logoPlate
import cc.slokker.itv.ui.common.menuClick
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import java.util.Objects

/** O programa tocado, aberto em baixo. */
internal data class GuidePick(val channel: Channel, val entry: EpgEntry)

/** O que a grelha faz quando se toca nela. */
internal class GuideActions(val onPick: (GuidePick) -> Unit, val onWatch: (Channel) -> Unit, val onHold: (Channel) -> Unit, val onAgain: (GuidePick) -> Unit)

/**
 * A grelha do guia: as horas presas em cima, os canais presos à esquerda ([column] de largura) e os programas a deslizar
 * para todos os lados. As linhas são uma lista normal (só se montam as que se veem) e andam com o mesmo dedo que as horas;
 * para os lados não se monta nada, desenha-se outra vez. [bottom]: o espaço depois do último canal.
 */
@Composable
internal fun GuideGrid(
    vm: AppViewModel,
    channels: List<Channel>,
    current: Channel,
    scroll: GuideScroll,
    now: LongState,
    picked: State<GuidePick?>,
    actions: GuideActions,
    column: Dp,
    bottom: Dp,
    modifier: Modifier = Modifier,
    /** O programa por baixo do rato (só num computador). */
    hover: GuideHover? = null,
) {
    val pen = rememberGuidePen()
    val rows = rememberRowState(vm)
    val version by vm.epgVersion.collectAsStateWithLifecycle()
    // As marcas de gravação mudam com as marcadas e com as que estão a gravar.
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val recording by vm.activeRecordings.collectAsStateWithLifecycle()
    val recorded = remember(schedule, recording) { Objects.hash(schedule, recording.map { it.info.id }) }
    val anyRecorded = schedule.recordings.isNotEmpty() || schedule.series.isNotEmpty() || recording.isNotEmpty()
    // Um leitor de ecrã (TalkBack) precisa de mais do que o desenho.
    val context = LocalContext.current
    val reader = remember(context) { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    // O esticar das pontas é da lista, mas quem sabe do dedo é a grelha.
    val overscroll = rememberOverscrollEffect()
    Column(
        modifier.guideGestures(scroll, overscroll, mouse = hover != null).semantics {
            verticalScrollAxisRange = ScrollAxisRange({ scroll.rows.firstVisibleItemIndex.toFloat() }, { channels.size.toFloat() })
            horizontalScrollAxisRange = ScrollAxisRange({ scroll.x }, { scroll.geometry.maxScroll(scroll.view) })
        },
    ) {
        Row(Modifier.fillMaxWidth().height(GUIDE_HEAD)) {
            Spacer(Modifier.width(column))
            Spacer(
                Modifier.weight(1f).fillMaxHeight().onSizeChanged { scroll.resize(it.width) }.graphicsLayer { clip = true }
                    .drawBehind { with(pen) { hours(scroll, now.longValue) } },
            )
        }
        LazyColumn(
            state = scroll.rows,
            contentPadding = PaddingValues(bottom = bottom),
            userScrollEnabled = false,
            overscrollEffect = overscroll,
            modifier = Modifier.fillMaxSize(),
        ) {
            items(channels, key = { it.uid }, contentType = { 0 }) { channel ->
                Row(Modifier.fillMaxWidth().height(GUIDE_ROW)) {
                    GuideChannel(channel, column, rows, playing = channel.key == current.key, actions)
                    GuideProgrammes(vm, channel, version, pen, scroll, now, picked, rows, recorded.takeIf { anyRecorded }, actions, reader, hover, Modifier.weight(1f))
                }
            }
        }
    }
    LocalDesktop.current?.let { desktop -> hover?.open?.let { desktop.GuideBalloon(vm, hover, it, now, actions) } }
}

/** O canal, preso à esquerda. Tocar abre-o; manter o dedo mostra o guia dele. */
@Composable
private fun GuideChannel(channel: Channel, width: Dp, rows: RowState, playing: Boolean, actions: GuideActions) {
    val wide = width > WIDE_COLUMN
    Row(
        Modifier.width(width).fillMaxHeight().padding(start = 2.dp, end = 6.dp, top = 3.dp, bottom = 3.dp)
            .clip(ChannelShape).background(if (playing) TabletColors.Raised else Color.Transparent)
            .menuClick(onMenu = { actions.onHold(channel) }, indication = LocalDesktop.current?.onPage, onMenuLabel = LocalStrings.current.tvGuide) { actions.onWatch(channel) }
            .padding(start = if (wide) 14.dp else 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rows.showNumbers && width >= NUMBER_COLUMN) PadText("${channel.num}", if (channel.num > 9_999) 11.5f else 14f, Modifier.width(38.dp), color = ItvColors.TextFaint, digits = true)
        if (rows.showLogos) {
            Box(Modifier.clip(LogoShape).logoPlate(channel, TabletColors.LogoPlate).padding(4.dp)) { if (wide) GuideLogo(channel, 58.dp, 40.dp) else GuideLogo(channel, 46.dp, 32.dp) }
            Spacer(Modifier.width(if (wide) 12.dp else 9.dp))
        }
        Text(
            channel.name, color = if (playing) LocalAccent.current.start else ItvColors.Text, fontSize = if (wide) 15.sp else 13.sp,
            lineHeight = if (wide) 18.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )

        // Canal com PIN: o cadeado diz que vai pedi-lo antes de abrir.
        if (rows.isLocked(channel)) Icon(ItvIcons.Lock, null, tint = ItvColors.TextFaint, modifier = Modifier.size(13.dp))
    }
}

/**
 * Os programas de um canal, desenhados (ver [GuidePen]). [version]: muda quando chega guia novo. [recorded]: muda com as
 * gravações marcadas; null quando não há nenhuma.
 */
@Composable
private fun GuideProgrammes(
    vm: AppViewModel,
    channel: Channel,
    version: Int,
    pen: GuidePen,
    scroll: GuideScroll,
    now: LongState,
    picked: State<GuidePick?>,
    rows: RowState,
    recorded: Int?,
    actions: GuideActions,
    reader: Boolean,
    hover: GuideHover?,
    modifier: Modifier,
) {
    val entries = remember(channel.key, version) { vm.guideEntries(channel) }
    // Um canal que o guia da lista não tem: pede-se o curto ao fornecedor, se a linha ficar no ecrã.
    if (entries.isEmpty()) {
        LaunchedEffect(channel.key) {
            delay(SHORT_GUIDE_MS)
            vm.epgFor(channel)
        }
    }
    val cells = remember(channel.key, entries, pen, scroll) { GuideCells(entries).also { pen.prepare(it, scroll) } }
    val marks = remember(cells, rows, recorded) {
        GuideMarks(cells.entries.size) { index, mark ->
            val entry = cells.entries[index]
            when (mark) {
                GuideMark.RECORD -> recorded != null && vm.recordMark(channel, entry) != AppViewModel.RecordMark.NONE
                GuideMark.REMIND -> rows.reminded(channel, entry)
                GuideMark.AGAIN -> vm.canCatchup(channel, entry)
            }
        }
    }
    val touch by rememberUpdatedState<(Float, Float) -> Unit> { x, width ->
        val span = scroll.geometry.touched(cells.entries, scroll.x + x)
        val time = System.currentTimeMillis()
        when {
            span == null -> Unit
            span.index != GUIDE_NO_PROGRAMME -> actions.onPick(GuidePick(channel, cells.entries[span.index]))
            // Sem guia só se abre o canal onde se vê o agora: noutra hora ninguém está a pedir para o ver.
            time in span.from until span.to && scroll.geometry.nowVisible(scroll.x, width, time) -> actions.onWatch(channel)
        }
    }
    Spacer(
        modifier.fillMaxHeight().graphicsLayer { clip = true }
            .drawBehind {
                val start = picked.value?.takeIf { it.channel.uid == channel.uid }?.entry?.startMs
                with(pen) {
                    programmes(cells, marks, scroll, now.longValue, start)
                    hover?.lit(channel)?.let { outline(it, scroll) }
                }
            }
            .then(if (hover == null) Modifier else Modifier.guideHover(channel, cells.entries, scroll, hover))
            .pointerInput(channel.uid) { detectTapGestures { at -> touch(if (scroll.rtl) size.width - at.x else at.x, size.width.toFloat()) } }
            .then(if (reader) Modifier.guideSemantics(channel, cells.entries, scroll, now, actions, LocalStrings.current.noGuide) else Modifier),
    )
}

/**
 * Para o TalkBack os programas não são vistas: a linha diz o que está a dar no canal, e cada programa à vista é uma ação dela.
 * Só com ele ligado: isto refaz-se a cada imagem em que a grelha desliza.
 */
private fun Modifier.guideSemantics(channel: Channel, entries: List<EpgEntry>, scroll: GuideScroll, now: LongState, actions: GuideActions, noGuide: String) = semantics {
    val g = scroll.geometry
    contentDescription = "${channel.name}, ${entries.at(now.longValue)?.let { "${it.title}, ${formatTime(it.startMs)}" } ?: noGuide}"
    customActions = buildList {
        g.spans(entries, g.time(scroll.x), g.time(scroll.x + scroll.view)) { index, _, _ ->
            if (index != GUIDE_NO_PROGRAMME) {
                val entry = entries[index]
                add(CustomAccessibilityAction("${formatTime(entry.startMs)} ${entry.title}") { actions.onPick(GuidePick(channel, entry)); true })
            }
        }
    }
}

/** O logótipo de um canal numa caixa larga (os largos ficam largos, ao contrário do LogoImage); sem ele, as iniciais. */
@Composable
internal fun GuideLogo(channel: Channel, width: Dp, height: Dp) {
    val url = LocalChannelLogos.current[channel.key] ?: channel.logo
    var failed by remember(url) { mutableStateOf(url == null) }
    Box(Modifier.size(width, height), contentAlignment = Alignment.Center) {
        if (failed) {
            Text(channel.name.take(2).uppercase(), color = ItvColors.TextFaint, fontSize = (height.value * 0.36f).sp, fontWeight = FontWeight.Bold)
        } else {
            val context = LocalPlatformContext.current
            val density = LocalDensity.current
            val request = remember(url, width, height, density) {
                with(density) { ImageRequest.Builder(context).data(url).size(width.roundToPx(), height.roundToPx()).build() }
            }
            AsyncImage(request, null, contentScale = ContentScale.Fit, onSuccess = { LogoTones.seen(url!!, it.result.image) }, onError = { failed = true }, modifier = Modifier.size(width, height))
        }
    }
}

/** A partir desta largura a coluna dos canais tem espaço para os logótipos grandes (deitado). */
private val WIDE_COLUMN = 180.dp

/** A partir desta também para os números. */
private val NUMBER_COLUMN = 250.dp
private val ChannelShape = RoundedCornerShape(11.dp)
private val LogoShape = RoundedCornerShape(9.dp)

/** O guia curto só se pede das linhas em que se parou: a deslizar depressa eram centenas de pedidos. */
private const val SHORT_GUIDE_MS = 300L
