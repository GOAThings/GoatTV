package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.logoPlate
import cc.slokker.itv.ui.common.menuClick
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerCorners
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.mobile.shownOptions
import cc.slokker.itv.ui.morph.ChannelPicker
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MorphAnchor
import cc.slokker.itv.ui.morph.StarMenu
import cc.slokker.itv.ui.morph.holdRing
import cc.slokker.itv.ui.morph.rememberChannelSpot
import cc.slokker.itv.ui.morph.rememberGrowMenu
import cc.slokker.itv.ui.morph.sleepPage
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/** O que os botões por baixo do vídeo mudam fora daqui (ver TabletMain). [heard]: o canal extra que se ouve; null = o principal. */
internal class WatchActions(
    val heard: PlaybackState.SecondView?,
    val extras: Int,
    val big: Boolean,
    val onBig: () -> Unit,
    val onClose: (engine: Int?) -> Unit,
    val onOption: (PlayerOption) -> Unit,
    /** A dar na TV: o canal sai daqui. */
    val onSent: () -> Unit,
    val onEpg: (Channel) -> Unit,
    val onPip: (() -> Unit)?,
)

/**
 * O canal em grande: a imagem encostada ao cimo da janela e ao menu (que fica só com os ícones), por baixo dela o canal, o
 * programa e o que vem a seguir, e ao lado a lista dos canais ([channels]; ao alto, por baixo). O vídeo é do TabletStage, que o
 * põe no espaço vazio.
 */
@Composable
internal fun TabletWatch(vm: AppViewModel, data: PlaylistContent, current: Channel, playback: MobilePlayback, frame: TabletFrame, actions: WatchActions, channels: @Composable (Modifier) -> Unit) {
    val heard = actions.heard
    val desktop = LocalDesktop.current
    // Num computador a imagem chega ao cimo da janela: os botões dela só não lhe ficam por cima com a lista ao lado.
    PictureOnTop(desktop != null && !frame.beside)
    val under: @Composable () -> Unit = {
        PlayerCorners { if (heard == null) MainChannel(vm, current, playback, actions) else ExtraChannel(vm, heard, known = heard.content.playlist.id == data.playlist.id, actions) }
    }
    if (frame.beside) {
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.padding(top = frame.video.bottom.dp).width(frame.video.width.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                    .padding(start = PAGE_SIDE, end = PAGE_SIDE, top = 22.dp, bottom = 24.dp),
            ) { under() }
            // (Os botões da janela, ou o relógio do Android, ficam por cima da lista, e não dentro dela.)
            channels(Modifier.weight(1f).fillMaxHeight().background(TabletColors.Side).padding(top = desktop?.caption ?: frame.insets.top.dp, end = frame.insets.end.dp))
        }
    } else {
        Column(Modifier.fillMaxSize().padding(top = frame.video.bottom.dp)) {
            Column(Modifier.fillMaxWidth().heightIn(max = frame.programme.dp).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp + frame.insets.end.dp, top = 16.dp, bottom = 18.dp)) { under() }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(TabletColors.Line))
            channels(Modifier.weight(1f).fillMaxWidth().background(TabletColors.Side).padding(end = frame.insets.end.dp))
        }
    }
}

/** O canal principal: o que está a dar (ou o programa em catch-up, ou a gravação, com o canal dela), os botões e os três programas seguintes. */
@Composable
private fun MainChannel(vm: AppViewModel, channel: Channel, playback: MobilePlayback, actions: WatchActions) {
    val s = LocalStrings.current
    val now = rememberNow()
    val said = playback.shown.channel
    val epg = rememberEpg(said.takeIf { it.listed }, vm::cachedEpg, vm::epgFor)
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val rows = rememberRowState(vm)
    val list = remember(epg, said, now) { vm.programmes(said, epg) }
    val live = list.at(now)
    val cu = catchup
    val shown = if (cu == null) live else list.firstOrNull { it.startMs == cu.startMs } ?: EpgEntry(cu.title, cu.startMs, cu.endMs)
    Heading(said, shown, now, behind = cu != null, rows) {
        BehindButtons(vm, playback, cu != null)
        SleepLeft(vm)
        if (said.listed) FavouriteButton(vm, said, rows)
        val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
        val ts = playback.timeshift
        // Gravar o programa a dar (pelo anel da pausa do direto), ou parar a gravação deste canal.
        if (recordings.isNotEmpty() && vm.recordingOf(channel) != null) {
            SquareButton(ItvIcons.Stop, s.stopRecording, PhoneColors.LiveRed, ICON) { vm.stopRecording(channel) }
        } else if (cu == null && ts.available) {
            SquareButton(ItvIcons.RecordSeries, s.record, size = ICON) { vm.recordNow(channel, ts.feed) }
        }
        if (actions.extras < PlaybackState.MAX_EXTRAS) PickerButton(vm, engine = null, s.addChannel, TabletIcons.Tiles)
        if (actions.extras > 0) SquareButton(if (actions.big) TabletIcons.Tiles else TabletIcons.BigTile, s.splitScreen, size = ICON, onClick = actions.onBig)
        if (PlayerOption.BACKUP in shownOptions(vm, playback)) SquareButton(ItvIcons.SwapPlaylist, if (vm.proMode) s.proSources else s.backupChannels, size = ICON) { actions.onOption(PlayerOption.BACKUP) }
        MoreButton(vm, channel, playback, actions, offLive = cu != null || ts.shifted)
    }
    val later = if (cu == null) list.asSequence().filter { it.startMs >= (live?.endMs ?: now) }.take(4).toList() else emptyList()
    NowAndLater(vm, said, shown, later, rows, now)
}

/** Um canal extra, o que se ouve: o guia e os favoritos só se conhecem se for da lista aberta ([known]). */
@Composable
private fun ExtraChannel(vm: AppViewModel, view: PlaybackState.SecondView, known: Boolean, actions: WatchActions) {
    val s = LocalStrings.current
    val channel = view.channel
    val now = rememberNow()
    val epg = rememberEpg(channel.takeIf { known }, vm::cachedEpg, vm::epgFor)
    val rows = rememberRowState(vm)
    val list = remember(epg, channel, now, known) { if (known) vm.programmes(channel, epg) else emptyList() }
    val live = list.at(now)
    Heading(channel, live, now, behind = false, rows) {
        SleepLeft(vm)
        if (known) FavouriteButton(vm, channel, rows)
        if (actions.extras < PlaybackState.MAX_EXTRAS) PickerButton(vm, engine = null, s.addChannel, ItvIcons.Add)
        SquareButton(if (actions.big) TabletIcons.Tiles else TabletIcons.BigTile, s.splitScreen, size = ICON, onClick = actions.onBig)
        // (A lista ao lado muda-o por um da mesma lista; aqui também por um de outra.)
        PickerButton(vm, view.engine, s.changeThisChannel, ItvIcons.SwapPlaylist)
        SquareButton(ItvIcons.Close, s.closeThisChannel, size = ICON) { actions.onClose(view.engine) }
    }
    NowAndLater(vm, channel, live, if (known) list.asSequence().filter { it.startMs >= (live?.endMs ?: now) }.take(4).toList() else emptyList(), rows, now)
}

/**
 * O canal primeiro: a placa do logótipo e o nome em grande; por baixo o programa, as horas e quanto falta; à direita os botões (numa
 * janela estreita, por baixo).
 */
@Composable
private fun Heading(channel: Channel, entry: EpgEntry?, now: Long, behind: Boolean, rows: RowState, buttons: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    if (maxWidth >= 800.dp) return@BoxWithConstraints Title(channel, entry, now, behind, rows, buttons)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Title(channel, entry, now, behind, rows, null)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { buttons() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Title(channel: Channel, entry: EpgEntry?, now: Long, behind: Boolean, rows: RowState, buttons: (@Composable () -> Unit)?) {
    val s = LocalStrings.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rows.showLogos && channel.hasLogo()) {
            Box(Modifier.size(112.dp, 74.dp).clip(LocalCorners.current.plate).logoPlate(channel, TabletColors.Plate), contentAlignment = Alignment.Center) { PadLogo(channel, 82.dp, 46.dp, ink = ON_PLATE) }
        }
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (rows.showNumbers && channel.listed) PadText("${channel.num}", 25f, weight = FontWeight.Medium, color = ItvColors.TextFaint, digits = true)
                BigName(channel.name, 36f, Modifier.weight(1f, fill = false))
            }
            // (Não cabendo ao lado do título, as horas vão para a linha de baixo.)
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                if (entry == null) {
                    PadText(s.noGuideInfo, 17f, color = ItvColors.TextDim)
                } else {
                    PadText(entry.title, 17.5f, weight = FontWeight.SemiBold)
                    val left = if (behind) "" else " · ${s.minutesLeft(entry.minutesLeft(now))}"
                    PadText("${formatTime(entry.startMs)} – ${formatTime(entry.endMs)}$left", 17f, color = ItvColors.TextDim, digits = true)
                }
            }
        }
        if (buttons != null) Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { buttons() }
    }
}

/** O que é o programa a dar, e os seguintes com um sino para o lembrete, em colunas. */
@Composable
private fun NowAndLater(vm: AppViewModel, channel: Channel, shown: EpgEntry?, later: List<EpgEntry>, rows: RowState, now: Long) {
    val s = LocalStrings.current
    val about = EpgInfoRules.text(shown?.info)
    val kind = EpgInfoRules.line(shown?.info)
    if (about == null && kind == null && later.isEmpty()) return
    BoxWithConstraints(Modifier.padding(top = 24.dp)) {
        val room = when {
            maxWidth < 620.dp -> 2
            maxWidth < 860.dp -> 3
            else -> 4
        }
        val first = about != null || kind != null
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            if (first) {
                Column(Modifier.weight(1.5f)) {
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(TabletColors.Line))
                    PadText(s.guideNow, 15f, Modifier.padding(top = 13.dp), weight = FontWeight.SemiBold, color = ItvColors.TextFaint)
                    if (kind != null) PadText(kind, 15.5f, Modifier.padding(top = 7.dp), color = ItvColors.TextDim)
                    if (about != null) Text(about, Modifier.padding(top = 7.dp), color = ItvColors.TextDim, fontSize = 15.5.sp, lineHeight = 1.45.em, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
            }
            later.take(if (first) room - 1 else room).forEach { e ->
                Column(Modifier.weight(1f).clip(LATER).clickable { vm.toggleReminder(channel, e) }) {
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(TabletColors.Line))
                    PadText(formatTime(e.startMs), 15f, Modifier.padding(top = 13.dp), weight = FontWeight.SemiBold, color = ItvColors.TextFaint, digits = true)
                    Row(Modifier.padding(top = 7.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        PadText(e.title, 17f, Modifier.weight(1f), weight = FontWeight.SemiBold, lines = 2)
                        val reminded = rows.reminded(channel, e)
                        Icon(if (reminded) ItvIcons.Bell else BellOutline, s.setReminder, tint = if (reminded) LocalAccent.current.start else ItvColors.TextFaint, modifier = Modifier.padding(top = 1.dp).size(19.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FavouriteButton(vm: AppViewModel, channel: Channel, rows: RowState) {
    val s = LocalStrings.current
    val on = rows.isFavorite(channel)
    val star = if (on) ItvIcons.Star else ItvIcons.StarOutline
    StarMenu(vm, channel, face = { SquareFace(star, ICON, if (on) PhoneColors.FavoriteGold else Color.White) }) { modifier, click ->
        SquareButton(star, if (on) s.removeFavorite else s.addFavorite, if (on) PhoneColors.FavoriteGold else ItvColors.Text, ICON, modifier, click)
    }
}

/** Juntar um canal, ou mudar o do extra [engine]: os canais saem do botão. */
@Composable
private fun PickerButton(vm: AppViewModel, engine: Int?, title: String, icon: ImageVector) =
    ChannelPicker(vm, engine, title, icon, face = { SquareFace(icon, ICON, Color.White) }) { modifier, open -> SquareButton(icon, title, size = ICON, modifier = modifier, onClick = open) }

/** Atrás do direto (catch-up ou a pausa do direto): voltar a ele, e a velocidade. */
@Composable
private fun BehindButtons(vm: AppViewModel, playback: MobilePlayback, catchup: Boolean) {
    val s = LocalStrings.current
    val ts = playback.timeshift
    if (!catchup && !ts.shifted) return
    PadPill(TabletIcons.ToLive, s.playerGoLive + if (!catchup) "  ${behindLabel(ts.behindMs)}" else "") { if (catchup) vm.exitCatchup() else ts.goLive(playback.player) }
    PadPill(ItvIcons.Replay, PlaybackSpeed.label(playback.speed, s)) { playback.speed = PlaybackSpeed.next(playback.speed) }
}

/** Com o temporizador ligado, quanto falta; desligado, está nos três pontos. */
@Composable
private fun SleepLeft(vm: AppViewModel) {
    val at = vm.sleepAt.collectAsStateWithLifecycle().value ?: return
    val morph = LocalMorph.current
    val anchor = remember { MorphAnchor() }
    val left = LocalStrings.current.minutes(minutesLeft(at, rememberNow()))
    val menu = rememberGrowMenu(anchor, face = { PadPillFace(ItvIcons.Sleep, left, Color.White, Color.White) }) { sleepPage(vm) }
    PadPill(ItvIcons.Sleep, left, Modifier.onPlaced { anchor.at = it }.focusRequester(anchor.focus), LocalAccent.current.start) { morph?.open(menu) }
}

/** Os três pontos: o guia do canal, o resto das opções, a imagem, a janela pequena e o PIN. */
@Composable
private fun MoreButton(vm: AppViewModel, channel: Channel, playback: MobilePlayback, actions: WatchActions, offLive: Boolean) {
    val morph = LocalMorph.current
    val anchor = remember { MorphAnchor() }
    val shown by rememberUpdatedState(playback.guided(channel))
    val act by rememberUpdatedState(actions)
    val pip = actions.onPip != null
    val rows = remember(pip) { MoreActions({ act.onOption(it) }, onSent = { act.onSent() }, onGuide = { act.onEpg(shown) }, onPip = if (pip) ({ act.onPip?.invoke() }) else null, lock = true) }
    val menu = rememberGrowMenu(anchor, face = { SquareFace(ItvIcons.More, ICON, Color.White) }) { at -> morePage(vm, channel, playback, offLive, rows, at) }
    SquareButton(ItvIcons.More, LocalStrings.current.more, size = ICON, modifier = Modifier.onPlaced { anchor.at = it }.focusRequester(anchor.focus)) { morph?.open(menu) }
}

/** Um canal na lista ao lado da imagem: a placa do logótipo, o número e o nome, o que está a dar e quanto já passou. */
@Composable
internal fun SideChannel(vm: AppViewModel, channel: Channel, on: Boolean, rows: RowState, menu: ChannelMenu, group: () -> String, onClick: () -> Unit) {
    val now = rememberNow()
    val entry = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)?.takeIf { rows.epgInList }
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    // (A sair dela, o menu tem-na no cimo: igual, mas branca sobre preto.)
    val spot = rememberChannelSpot(channel, menu, source, group) { SideFace(channel, entry, now, rows, on, source = null) }
    Box {
        Box(
            // Com o programa ainda por chegar, a linha já tem a altura dele: a lista não salta.
            Modifier.fillMaxWidth().height(if (rows.epgInList) 84.dp else 70.dp).onPlaced { spot.at = it }.clip(SIDE_ROW).background(if (on) TabletColors.Raised else Color.Transparent)
                .menuClick(onMenu = { menu.open(spot) }, interactionSource = source, onClick = onClick),
        ) { SideFace(channel, entry, now, rows, on, source) }
        if (over) {
            Row(Modifier.align(Alignment.CenterEnd).padding(end = 9.dp).clip(SIDE_PLATE).background(TabletColors.Balloon).padding(3.dp).keepsHover(source)) { menu.Quick(channel, group, rows) }
        }
    }
}

/** O que está escrito na linha; [source]: a carregar nela, uma linha corre à volta do logótipo (null: é o cimo do menu). */
@Composable
private fun SideFace(channel: Channel, entry: EpgEntry?, now: Long, rows: RowState, on: Boolean, source: MutableInteractionSource?) {
    val ink = RowInk.of(source == null)
    Row(Modifier.fillMaxSize().padding(start = 9.dp, end = 13.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rows.showLogos) {
            Box((if (source == null) Modifier else Modifier.holdRing(source, 12.dp)).size(84.dp, 58.dp).clip(SIDE_PLATE).logoPlate(channel, TabletColors.Plate), contentAlignment = Alignment.Center) { PadLogo(channel, 60.dp, 36.dp, ink = ON_PLATE) }
        }
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (rows.showNumbers) PadText("${channel.num}", 16f, weight = FontWeight.Medium, color = ink.faint, digits = true)
                PadText(channel.name, 16.5f, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold, color = ink.text)
                if (rows.isFavorite(channel)) Icon(ItvIcons.Star, null, tint = PhoneColors.FavoriteGold, modifier = Modifier.size(14.dp))
                // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                if (rows.isLocked(channel)) Icon(ItvIcons.Lock, null, tint = ink.faint, modifier = Modifier.size(13.dp))
            }
            if (entry != null) {
                PadText(entry.title, 14.5f, Modifier.padding(top = 2.dp), color = ink.dim)
                PadProgress(entry.progress(now), LocalAccent.current.takeIf { on }, Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** As cores do que está escrito numa linha: as da página, ou, no cimo do menu que sai dela, branco sobre preto. */
@Immutable
internal class RowInk(val text: Color, val dim: Color, val faint: Color) {
    companion object {
        private val BLACK = RowInk(Color.White, Color.White.copy(alpha = 0.72f), Color.White.copy(alpha = 0.5f))

        @Composable
        fun of(menu: Boolean): RowInk = if (menu) BLACK else RowInk(ItvColors.Text, ItvColors.TextDim, ItvColors.TextFaint)
    }
}

private val ICON = 50.dp
private val LATER = RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp, bottomStart = 10.dp, bottomEnd = 10.dp)
private val SIDE_ROW = RoundedCornerShape(16.dp)
private val SIDE_PLATE = RoundedCornerShape(12.dp)
