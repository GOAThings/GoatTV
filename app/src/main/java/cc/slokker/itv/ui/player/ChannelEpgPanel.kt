package cc.slokker.itv.ui.player

import cc.slokker.itv.ui.theme.ItvShapes
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import cc.slokker.itv.ui.glass.fadeEdges
import androidx.compose.ui.layout.layout
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.ChannelLogo
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.SectionLabel
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.tabular
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.data.isOn

/**
 * EPG de um canal, ao lado da lista de canais (→ na lista): os programas por ordem, com o atual em foco.
 * OK: a dar agora vê o canal; já passou vê em catch-up (se houver); ainda vai dar marca um lembrete.
 * ← ou Voltar regressa à lista.
 */
@Composable
internal fun ChannelEpgPanel(
    channel: Channel,
    vm: AppViewModel,
    onPlay: (Channel) -> Unit,
    onCatchup: (Channel, EpgEntry) -> Unit,
    onBack: () -> Unit,
    onRecord: (EpgEntry) -> Unit = { vm.cycleRecording(channel, it) },
) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val version by vm.epgVersion.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val recordingNow by vm.activeRecordings.collectAsStateWithLifecycle()
    val now = rememberNow()
    val entries = remember(channel, version) { vm.guideEntries(channel) }
    // Sem guia completo deste canal: pede o EPG curto (Xtream).
    LaunchedEffect(channel.key) { if (entries.isEmpty()) vm.epgFor(channel) }
    val shown = remember(entries) {
        val from = System.currentTimeMillis() - PAST_SHOWN_MS
        entries.filter { it.endMs > from }
    }
    val current = remember(shown) { shown.indexOfFirst { it.endMs > System.currentTimeMillis() }.coerceAtLeast(0) }
    val state = remember(channel) { LazyListState((current - 1).coerceAtLeast(0)) }
    val focus = remember { FocusRequester() }
    // Gravar um canal com PIN pede-o por cima disto: ao fechar, o foco volta para o programa de onde se pediu.
    val pin by vm.channelPin.collectAsStateWithLifecycle()
    var asked by remember(channel) { mutableStateOf<Long?>(null) }
    LaunchedEffect(channel, shown.isNotEmpty(), pin == null) { if (pin == null) focusWithRetry(focus) }

    fun act(e: EpgEntry) {
        val t = System.currentTimeMillis()
        when {
            e.isOn(t) -> onPlay(channel)
            e.startMs > t -> vm.toggleReminder(channel, e)
            vm.canCatchup(channel, e) -> onCatchup(channel, e)
            else -> vm.showToast(s.noCatchup)
        }
    }

    val shape = ItvShapes.Panel
    Column(
        Modifier
            .padding(start = 12.dp, top = 27.dp, bottom = 27.dp)
            .width((prefs.panelWidth + 60).dp)
            .fillMaxHeight()
            .glass(shape)
            .clip(shape)
            .padding(horizontal = 8.dp, vertical = 12.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key.nativeKeyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT) {
                    onBack()
                    true
                } else {
                    false
                }
            },
    ) {
        Row(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (prefs.showLogos) {
                ChannelLogo(channel, 40.dp)
                Spacer(Modifier.width(12.dp))
            }
            Column {
                Text(channel.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.tvGuide, color = ItvColors.TextDim, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (shown.isEmpty()) {
            Text(s.noGuideInfo, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
            // Algo com foco, para as teclas continuarem a funcionar aqui.
            GlassRow(onClick = { onPlay(channel) }, modifier = Modifier.focusRequester(focus), title = s.watch)
            return@Column
        }
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(horizontal = LIST_BLEED, vertical = 4.dp),
            // O esbatido das pontas desenha a lista numa camada, que corta o que sai dela: a linha com foco cresce um
            // pouco, por isso a camada vai [LIST_BLEED] para cada lado, por cima da margem do painel.
            modifier = Modifier
                .layout { measurable, constraints ->
                    val bleed = LIST_BLEED.roundToPx() * 2
                    val p = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + bleed, minWidth = constraints.minWidth + bleed))
                    layout(constraints.maxWidth, p.height) { p.place(-bleed / 2, 0) }
                }
                .fadeEdges(state),
        ) {
            itemsIndexed(shown, key = { _, e -> e.startMs }) { i, e ->
                // Separador quando muda o dia (Hoje, Amanhã…).
                if (i == 0 || dayLabel(s, shown[i - 1].startMs) != dayLabel(s, e.startMs)) {
                    SectionLabel(dayLabel(s, e.startMs))
                }
                val live = e.isOn(now)
                val recordMark = remember(e, schedule, recordingNow) { if (e.endMs > now) vm.recordMark(channel, e) else AppViewModel.RecordMark.NONE }
                val icon = when {
                    recordMark == AppViewModel.RecordMark.SERIES -> ItvIcons.RecordSeries
                    recordMark == AppViewModel.RecordMark.ONE -> ItvIcons.Record
                    e.startMs > now && reminders.isNotEmpty() && vm.hasReminder(channel, e) -> ItvIcons.Bell
                    e.endMs <= now && vm.canCatchup(channel, e) -> ItvIcons.History
                    else -> null
                }
                GlassRow(
                    onClick = { act(e) },
                    // Menu (≡) ou a tecla de gravar: gravar → a série → desmarcar (como no guia).
                    modifier = (if (asked?.let { it == e.startMs } ?: (i == current)) Modifier.focusRequester(focus) else Modifier).onPreviewKeyEvent { k ->
                        val code = k.key.nativeKeyCode
                        val rec = (code == AndroidKeyEvent.KEYCODE_MENU || code == AndroidKeyEvent.KEYCODE_MEDIA_RECORD) && e.endMs > System.currentTimeMillis()
                        if (rec && k.type == KeyEventType.KeyUp) {
                            asked = e.startMs
                            onRecord(e)
                        }
                        rec
                    },
                    selected = live,
                    leading = {
                        // Da cor do texto da linha (escura na placa branca do foco), um pouco apagada.
                        Text(formatTime(e.startMs), Modifier.width(56.dp), color = LocalContentColor.current.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge.tabular)
                    },
                    trailing = icon?.let { ic -> { Icon(ic, contentDescription = null, modifier = Modifier.size(16.dp)) } },
                    title = e.title,
                    // A hora do fim (no que está a dar) e o episódio e o género que o guia disser.
                    subtitle = listOfNotNull(if (live) s.onNow(formatTime(e.endMs)) else null, EpgInfoRules.line(e.info)).joinToString(" · ").ifEmpty { null },
                )
            }
        }
    }
}

private val LIST_BLEED = 8.dp

/** Quanto do que já passou se mostra (para o catch-up). */
private const val PAST_SHOWN_MS = 6 * 3600_000L
