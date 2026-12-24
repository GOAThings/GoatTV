package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.mobile.shownOptions
import cc.slokker.itv.ui.player.PictureSaver
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.launch

/** O que os botões por baixo do vídeo mudam fora daqui (ver TabletMain). [heard]: o canal extra que se ouve; null = o principal. */
internal class WatchActions(
    val heard: PlaybackState.SecondView?,
    val extras: Int,
    val big: Boolean,
    val onBig: () -> Unit,
    /** Escolher um canal: para juntar (null) ou para o lugar de um extra. */
    val onPick: (engine: Int?) -> Unit,
    val onClose: (engine: Int?) -> Unit,
    val onOption: (PlayerOption) -> Unit,
    val onEpg: (Channel) -> Unit,
    val onPip: (() -> Unit)?,
)

/**
 * O canal em grande: por baixo do vídeo o programa, os botões e o que vem a seguir; ao lado (ou, ao alto, por baixo disso) a
 * lista dos canais ([channels]). O vídeo é do TabletStage, que o põe no espaço vazio daqui.
 */
@Composable
internal fun TabletWatch(vm: AppViewModel, data: PlaylistContent, current: Channel, playback: MobilePlayback, frame: TabletFrame, actions: WatchActions, channels: @Composable (Modifier) -> Unit) {
    val heard = actions.heard
    val now: @Composable () -> Unit = {
        if (heard == null) MainNow(vm, current, playback, roomy = frame.beside, actions) else ExtraNow(vm, heard, known = heard.content.playlist.id == data.playlist.id, roomy = frame.beside, actions)
    }
    if (frame.beside) {
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.padding(start = frame.insets.start.dp, top = frame.video.bottom.dp).width(frame.video.width.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 24.dp + frame.insets.bottom.dp),
            ) { now() }
            Spacer(Modifier.padding(top = if (LocalDesktop.current == null) 0.dp else frame.insets.top.dp).width(1.dp).fillMaxHeight().background(TabletColors.Line))
            // Num computador os botões da janela ficam por cima da lista, e não dentro dela.
            val top = Modifier.padding(top = frame.insets.top.dp)
            val panel = Modifier.weight(1f).fillMaxHeight()
            channels((if (LocalDesktop.current == null) panel.background(TabletColors.Side).then(top) else panel.then(top).background(TabletColors.Side)).padding(end = frame.insets.end.dp))
        }
    } else {
        Column(Modifier.fillMaxSize().padding(top = frame.video.bottom.dp)) {
            // Numa janela baixa o programa desliza: a lista fica sempre com umas linhas.
            val room = (frame.height - frame.video.bottom - frame.insets.bottom - LIST_ROOM).coerceAtLeast(110f)
            Column(
                Modifier.fillMaxWidth().heightIn(max = room.dp).verticalScroll(rememberScrollState())
                    .padding(start = 24.dp + frame.insets.start.dp, end = 24.dp + frame.insets.end.dp, top = 16.dp, bottom = 18.dp),
            ) { now() }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(TabletColors.Line))
            channels(Modifier.weight(1f).fillMaxWidth().background(TabletColors.Side).padding(start = frame.insets.start.dp, end = frame.insets.end.dp))
        }
    }
}

/** Ao alto, o que a lista dos canais tem de altura, pelo menos (o cabeçalho e umas linhas), em dp. */
private const val LIST_ROOM = 230f

/** O canal principal: o que está a dar (ou o programa em catch-up), os botões e os três programas seguintes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainNow(vm: AppViewModel, channel: Channel, playback: MobilePlayback, roomy: Boolean, actions: WatchActions) {
    val s = LocalStrings.current
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val rows = rememberRowState(vm)
    val list = remember(epg, channel, now) { vm.programmes(channel, epg) }
    val live = list.at(now)
    val cu = catchup
    val shown = if (cu == null) live else list.firstOrNull { it.startMs == cu.startMs } ?: EpgEntry(cu.title, cu.startMs, cu.endMs)
    Heading(channel, shown, now, behind = cu != null, rows)
    LocalDesktop.current?.Tags(playback, Modifier.padding(top = 12.dp))
    Description(shown, roomy)
    Buttons(vm, channel, playback, rows, actions)
    val later = if (cu == null) list.asSequence().filter { it.startMs >= (live?.endMs ?: now) }.take(3).toList() else emptyList()
    if (later.isNotEmpty()) {
        PadCaption(s.searchLater, Modifier.padding(top = 20.dp, bottom = 9.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            later.forEach { e -> LaterCard(e, rows.reminded(channel, e), Modifier.weight(1f)) { vm.toggleReminder(channel, e) } }
        }
    }
}

/** Um canal extra, o que se ouve: o guia e os favoritos só se conhecem se for da lista aberta ([known]). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtraNow(vm: AppViewModel, view: PlaybackState.SecondView, known: Boolean, roomy: Boolean, actions: WatchActions) {
    val s = LocalStrings.current
    val channel = view.channel
    val now = rememberNow()
    val epg = rememberEpg(channel.takeIf { known }, vm::cachedEpg, vm::epgFor)
    val rows = rememberRowState(vm)
    val live = remember(epg, channel, now, known) { if (known) vm.programmes(channel, epg).at(now) else null }
    Heading(channel, live, now, behind = false, rows)
    Description(live, roomy)
    var more by remember { mutableStateOf(false) }
    PillRow {
        if (known) FavoritePill(vm, channel, rows)
        TrackPills(actions)
        if (actions.extras < PlaybackState.MAX_EXTRAS) PadPill(ItvIcons.Add, s.addChannel) { actions.onPick(null) }
        LayoutPill(actions)
        PadPill(ItvIcons.Close, s.closeThisChannel) { actions.onClose(view.engine) }
        // A lista ao lado muda-o por um da mesma lista; aqui também por um de outra.
        Box {
            PadIconPill(ItvIcons.More, s.changeThisChannel) { more = true }
            if (more) PadPopup({ more = false }) {
                PadMenuRow(s.changeThisChannel, ItvIcons.SwapPlaylist) {
                    more = false
                    actions.onPick(view.engine)
                }
            }
        }
    }
}

/** O logótipo, o título do programa e, por baixo, o número, o canal, as horas e quanto falta. */
@Composable
private fun Heading(channel: Channel, entry: EpgEntry?, now: Long, behind: Boolean, rows: RowState) {
    val s = LocalStrings.current
    val line = if (entry == null) {
        s.noGuideInfo
    } else {
        listOfNotNull(
            (if (rows.showNumbers) "${channel.num}  " else "") + channel.name,
            "${formatTime(entry.startMs)} – ${formatTime(entry.endMs)}",
            if (behind) null else s.minutesLeft(entry.minutesLeft(now)),
            EpgInfoRules.line(entry.info),
        ).joinToString(" · ")
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rows.showLogos) PadLogo(channel, 80.dp, 54.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PadText(entry?.title ?: channel.name, 25f, weight = FontWeight.ExtraBold)
            PadText(line, 14.5f, color = ItvColors.TextDim, digits = true)
        }
    }
}

@Composable
private fun Description(entry: EpgEntry?, roomy: Boolean) {
    entry?.info?.summary?.let { PadText(it, 15f, Modifier.padding(top = 12.dp), color = ItvColors.TextDim, lines = if (roomy) 3 else 2) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PillRow(content: @Composable () -> Unit) {
    FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun FavoritePill(vm: AppViewModel, channel: Channel, rows: RowState) {
    val on = rows.isFavorite(channel)
    PadPill(if (on) ItvIcons.Star else ItvIcons.StarOutline, LocalStrings.current.favorite, tint = if (on) PhoneColors.FavoriteGold else ItvColors.Text) { vm.toggleFavorite(channel) }
}

/** Com vários canais: todos iguais, ou o que se ouve em grande e os outros por baixo. */
@Composable
private fun LayoutPill(actions: WatchActions) = PadIconPill(if (actions.big) TabletIcons.Tiles else TabletIcons.BigTile, LocalStrings.current.splitScreen, actions.onBig)

/** Os botões mais usados à vista; os outros no dos três pontos. */
@Composable
private fun Buttons(vm: AppViewModel, channel: Channel, playback: MobilePlayback, rows: RowState, actions: WatchActions) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val ts = playback.timeshift
    PillRow {
        // Atrás do direto (catch-up ou a pausa do direto): voltar a ele, e a velocidade.
        if (catchup != null || ts.shifted) {
            PadPill(TabletIcons.ToLive, s.playerGoLive + if (catchup == null) "  ${behindLabel(ts.behindMs)}" else "") { if (catchup != null) vm.exitCatchup() else ts.goLive(playback.player) }
            PadPill(ItvIcons.Replay, "${s.playbackSpeed} ${PlaybackSpeed.label(playback.speed, s)}") { playback.speed = PlaybackSpeed.next(playback.speed) }
        }
        FavoritePill(vm, channel, rows)
        // Gravar o programa a dar (pelo anel da pausa do direto), ou parar a gravação deste canal.
        if (recordings.isNotEmpty() && vm.recordingOf(channel) != null) {
            PadPill(ItvIcons.Stop, s.stopRecording, tint = PhoneColors.LiveRed) { vm.stopRecording(channel) }
        } else if (catchup == null && ts.available) {
            PadPill(ItvIcons.RecordSeries, s.record) { vm.recordNow(channel, ts.feed) }
        }
        TrackPills(actions)
        if (actions.extras < PlaybackState.MAX_EXTRAS) PadPill(if (actions.extras == 0) TabletIcons.Tiles else ItvIcons.Add, s.addChannel) { actions.onPick(null) }
        if (actions.extras > 0) LayoutPill(actions)
        LocalDesktop.current?.WatchPills(vm, channel, playback)
        SleepPill(vm, actions)
        MoreButton(vm, channel, playback, actions)
    }
}

/** O áudio e as legendas. (Num computador já estão nos botões do vídeo.) */
@Composable
private fun TrackPills(actions: WatchActions) {
    if (LocalDesktop.current != null) return
    val s = LocalStrings.current
    PadPill(ItvIcons.Audio, s.audio) { actions.onOption(PlayerOption.AUDIO) }
    PadPill(ItvIcons.Subtitles, s.subtitles) { actions.onOption(PlayerOption.SUBTITLES) }
}

/** Com o temporizador ligado, o botão diz quanto falta; desligado, está nos três pontos (num computador há lugar para ele). */
@Composable
private fun SleepPill(vm: AppViewModel, actions: WatchActions) {
    val at = vm.sleepAt.collectAsStateWithLifecycle().value
    if (at == null) {
        if (LocalDesktop.current != null) PadPill(ItvIcons.Sleep, LocalStrings.current.sleepTimer) { actions.onOption(PlayerOption.SLEEP) }
        return
    }
    PadPill(ItvIcons.Sleep, "${minutesLeft(at, rememberNow())} min", tint = LocalAccent.current.start) { actions.onOption(PlayerOption.SLEEP) }
}

/** Os três pontos: o guia do canal, o resto das opções, a imagem, a janela pequena e o PIN. */
@Composable
private fun MoreButton(vm: AppViewModel, channel: Channel, playback: MobilePlayback, actions: WatchActions) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Box {
        PadIconPill(ItvIcons.More, s.netOptions) { open = true }
        if (!open) return@Box
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        val options = shownOptions(vm, playback).filter { it != PlayerOption.AUDIO && it != PlayerOption.SUBTITLES }
        fun then(action: () -> Unit): () -> Unit = { open = false; action() }
        PadPopup({ open = false }, width = 290.dp, height = 620.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                PadMenuRow(s.tvGuide, ItvIcons.Calendar, onClick = then { actions.onEpg(channel) })
                options.forEach { o -> PadMenuRow(o.label(), o.icon, onClick = then { actions.onOption(o) }) }
                if (!playback.radio) {
                    PadMenuRow(s.savePicture, ItvIcons.Camera, onClick = then {
                        scope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, channel.name)) s.pictureSaved else s.pictureSaveFailed) }
                    })
                }
                actions.onPip?.let { PadMenuRow(s.pictureInPicture, ItvIcons.Pip, onClick = then(it)) }
                LocalDesktop.current?.MoreRows(vm, channel, playback) { open = false }
                // Com um PIN definido: este canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
                if (prefs.pinHash != null) {
                    val locked = vm.isChannelLockedSetting(channel)
                    PadMenuRow(s.lockChannel, ItvIcons.Lock, checked = locked, onClick = then { if (locked) vm.askToRemoveLock(channel) else vm.toggleChannelLock(channel) })
                }
            }
        }
    }
}

/** Um dos programas seguintes: tocar marca ou tira o lembrete (o sino). */
@Composable
private fun LaterCard(entry: EpgEntry, reminded: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(60.dp).clip(TabletShapes.Card).background(TabletColors.Card).clickable(onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PadText(formatTime(entry.startMs), 12.5f, weight = FontWeight.SemiBold, color = ItvColors.TextFaint, digits = true)
            PadText(entry.title, 15f, weight = FontWeight.SemiBold)
        }
        Icon(ItvIcons.Bell, LocalStrings.current.setReminder, tint = if (reminded) LocalAccent.current.start else ItvColors.TextFaint, modifier = Modifier.size(19.dp))
    }
}
