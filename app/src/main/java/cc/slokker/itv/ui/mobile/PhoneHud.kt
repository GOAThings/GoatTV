package cc.slokker.itv.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.after
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.logoPlate
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.morph.BarHome
import cc.slokker.itv.ui.morph.BarMenus
import cc.slokker.itv.ui.morph.BarSizes
import cc.slokker.itv.ui.morph.ChannelPicker
import cc.slokker.itv.ui.morph.ForgetsWith
import cc.slokker.itv.ui.morph.GrowKind
import cc.slokker.itv.ui.morph.GrowMenu
import cc.slokker.itv.ui.morph.GrowSizes
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MorphAnchor
import cc.slokker.itv.ui.morph.RoomHome
import cc.slokker.itv.ui.morph.RoomMenu
import cc.slokker.itv.ui.morph.SHOVE
import cc.slokker.itv.ui.morph.StarMenu
import cc.slokker.itv.ui.morph.Waits
import cc.slokker.itv.ui.morph.audioPage
import cc.slokker.itv.ui.morph.picturePage
import cc.slokker.itv.ui.morph.rememberBarMenu
import cc.slokker.itv.ui.morph.rememberChannelPages
import cc.slokker.itv.ui.morph.rememberGrowMenu
import cc.slokker.itv.ui.morph.rememberRoomMenu
import cc.slokker.itv.ui.morph.subtitlesPage
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.tablet.ADD
import cc.slokker.itv.ui.tablet.ChannelStrip
import cc.slokker.itv.ui.tablet.EDGE
import cc.slokker.itv.ui.tablet.FromBackup
import cc.slokker.itv.ui.tablet.GLASS
import cc.slokker.itv.ui.tablet.Holding
import cc.slokker.itv.ui.tablet.HudItem
import cc.slokker.itv.ui.tablet.HudItemButton
import cc.slokker.itv.ui.tablet.MoreActions
import cc.slokker.itv.ui.tablet.ON_PLATE
import cc.slokker.itv.ui.tablet.OPENED_MS
import cc.slokker.itv.ui.tablet.PadLogo
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.tablet.WhileOpen
import cc.slokker.itv.ui.tablet.channelButtons
import cc.slokker.itv.ui.tablet.hasLogo
import cc.slokker.itv.ui.tablet.morePage
import cc.slokker.itv.ui.tablet.sinks
import cc.slokker.itv.ui.tablet.streamLine
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.delay

/** O que os botões do vídeo mudam fora dele (ver VideoArea). */
internal class PhoneHudActions(
    /** Ao alto, o canal passa ao mini-leitor; deitado, sai do ecrã inteiro. */
    val onBack: () -> Unit,
    val onFullscreen: () -> Unit,
    val onPip: (() -> Unit)?,
    val onGuide: () -> Unit,
    /** Ao alto, a lista por baixo do vídeo vai ao canal a dar. */
    val onChannels: () -> Unit,
    val onOption: (PlayerOption) -> Unit,
    /** A dar na TV: o canal sai daqui. */
    val onSent: () -> Unit,
    /** Fecha o segundo canal. */
    val onCloseSecond: () -> Unit,
)

/**
 * O HUD do telemóvel, o mesmo das outras apps (ver HudRules e StageHud), com os botões só com o ícone. Ao alto, por cima da imagem
 * pequena, a barra do programa e a de vidro com o essencial: o canal e o programa estão escritos por baixo dela (ver [PhoneNow]).
 * Deitado ([full]), tudo, e a fila dos canais por baixo dos botões. Em cima, sair e o que não cabe na barra. [second]: o
 * leitor do segundo canal, se o houver. Por cima do vídeo tudo é branco, em todas as cores da app. As legendas e a imagem afastam-na ([room]); o áudio é na
 * própria barra ou, ao alto, onde ela é estreita, num menu que sai do botão dele, como o "Mais".
 */
@Composable
internal fun PhoneHud(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, state: StageState, full: Boolean, second: Int?, room: RoomHome, actions: PhoneHudActions,
) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    // O relógio do que está por cima do vídeo (a hora, a barra), de segundo a segundo.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }
    val entry = if (catchup == null) seek.liveEntry(now) else null
    val cutouts = if (full) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)) else Modifier
    // A ilha a dizer alguma coisa fica por cima dos botões do meio: enquanto isso, eles saem. (E as pequenas dela voltam com os botões.)
    val island = LocalIsland.current
    val clear = full || island?.big == null
    LaunchedEffect(Unit) { island?.stir() }
    // Voltar fecha primeiro a fila dos canais.
    BackHandler(full && state.stripOpen) { state.stripOpen = false }
    val morph = LocalMorph.current
    val bar = remember { BarHome() }
    Holding(null, bar, room, state)
    val sound = playback.core
    val subtitles = rememberRoomMenu(room) { subtitlesPage(vm, sound) }
    val top = remember { MorphAnchor() }
    val more = rememberMore(vm, channel, playback, offLive = catchup != null || playback.timeshift.shifted, full, if (full) bar.anchor(HudButton.MORE) else top, room, second, actions)
    val audio: () -> Unit = if (full) {
        val menu = rememberBarMenu(bar, HudButton.AUDIO) { audioPage(vm, sound, it) }
        ({ bar.open(menu) })
    } else {
        val menu = rememberGrowMenu(bar.anchor(HudButton.AUDIO), GrowSizes.Phone, GrowKind.ICON, face = { BarFace(ItvIcons.Audio) }) { audioPage(vm, sound, it) }
        ({ morph?.open(menu) })
    }
    val open = { option: PlayerOption -> if (option == PlayerOption.AUDIO) audio() else if (option == PlayerOption.SUBTITLES) room.open(subtitles) else actions.onOption(option) }
    Box(Modifier.fillMaxSize()) {
        if (bar.busy) Spacer(Modifier.matchParentSize().pointerInput(bar) { detectTapGestures(onPress = { bar.current?.close() }) })
        Row(
            Modifier.align(Alignment.TopStart).then(Modifier.sinks(room::hud, up = true)).fillMaxWidth().background(TOP_SHADE).then(cutouts).padding(horizontal = if (full) 14.dp else 4.dp, vertical = if (full) 8.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopButton(ItvIcons.Back, if (full) s.leaveFullScreen else s.backKeyName, mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl, onClick = actions.onBack)
            Spacer(Modifier.weight(1f))
            if (full) PadText(formatTime(now), 14f, Modifier.padding(horizontal = 10.dp), weight = FontWeight.SemiBold, color = Color.White, digits = true)
            AnimatedVisibility(clear, enter = fadeIn(tween(200)), exit = fadeOut(tween(120))) {
                Row {
                    if (second != null) {
                        ChannelPicker(vm, second, s.changeSecond, ItvIcons.SwapPlaylist, GrowSizes.Phone, face = { BarFace(ItvIcons.SwapPlaylist) }) { modifier, open -> TopButton(ItvIcons.SwapPlaylist, s.changeSecond, modifier = modifier, onClick = open) }
                        TopButton(ItvIcons.Close, s.closeThisChannel, onClick = actions.onCloseSecond)
                    }
                    if (PlayerOption.SEND_TV in shownOptions(vm, playback)) SendMenu(vm, actions.onSent, GrowSizes.Phone, face = { BarFace(CastIcon) }) { modifier, open -> TopButton(CastIcon, s.sendToTv, modifier = modifier, onClick = open) }
                    actions.onPip?.let { TopButton(ItvIcons.Pip, s.pictureInPicture, onClick = it) }
                }
            }
            if (!full) TopButton(ItvIcons.More, s.more, modifier = Modifier.onPlaced { top.at = it }.focusRequester(top.focus)) { morph?.open(more) }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).then(Modifier.sinks(room::hud)).fillMaxWidth().background(BOTTOM_SHADE).then(cutouts)
                .padding(start = if (full) 24.dp else 10.dp, end = if (full) 24.dp else 10.dp, top = if (full) 60.dp else 30.dp, bottom = if (full) 14.dp else 8.dp),
        ) {
            if (full) OnPicture(vm, channel, playback, seek, catchup, entry, now)
            FromBackup(playback, state)
            if (seek.delta != 0L) {
                PadText(
                    seek.label(s), 13f, Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp),
                    weight = FontWeight.SemiBold, color = Color.White,
                )
            }
            SeekRow(vm, seek, playback, channel, catchup, entry, now, state::touch)
            val buttons = channelButtons(vm, channel, playback, catchup, entry, state, actions.onGuide, open) { morph?.open(more) }
            if (full) {
                Bar(buttons, bar, named = true)
            } else {
                // A lista está por baixo: o botão dela leva-a ao canal a dar. O ecrã inteiro vai no fim.
                val shown = buttons.filter { it.button in UPRIGHT }.map { if (it.button == HudButton.CHANNELS) HudItem(it.button, it.icon, it.title, onClick = actions.onChannels) else it }
                Bar(shown + HudItem(HudButton.LAYOUT, ItvIcons.Fullscreen, s.fullScreen, onClick = actions.onFullscreen), bar, named = false)
            }
            val data = content
            AnimatedVisibility(full && state.stripOpen && data != null, enter = fadeIn(tween(200)) + expandVertically(tween(240)), exit = fadeOut(tween(160)) + shrinkVertically(tween(220))) {
                if (data != null) ChannelStrip(vm, data, channel, state, card = 138.dp)
            }
        }
    }
}

/** O menu do "Mais": o que não cabe na barra. Abre-se do botão dele ([anchor]), que deitado ([full]) é da barra e ao alto está em cima. */
@Composable
private fun rememberMore(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, offLive: Boolean, full: Boolean, anchor: MorphAnchor, room: RoomHome, second: Int?, actions: PhoneHudActions,
): GrowMenu {
    val s = LocalStrings.current
    val act by rememberUpdatedState(actions)
    val picture = remember(room) { RoomMenu { picturePage(vm) } }
    val pip = actions.onPip != null
    val title = if (second != null) s.changeSecond else s.secondChannel
    val pages = rememberChannelPages(vm, ADD, second)
    val rows = remember(pip, title, picture, pages, full) {
        MoreActions(
            { act.onOption(it) }, add = pages, addTitle = title, record = !full, onPicture = { room.open(picture) }, onGuide = if (full) null else ({ act.onGuide() }),
            onPip = if (pip) ({ act.onPip?.invoke() }) else null, lock = true,
        )
    }
    val menu = rememberGrowMenu(anchor, GrowSizes.Phone, GrowKind.ICON, face = { BarFace(ItvIcons.More) }) { at -> morePage(vm, channel, playback, offLive, rows, at) }
    pages.ForgetsWith(menu)
    WhileOpen(menu) { if (!playback.radio) Waits(room, picture, OPENED_MS) }
    return menu
}

/** O ícone de um botão, na forma que cresce dele. */
@Composable
private fun BarFace(icon: ImageVector) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp)) }

/** A barra de vidro, com os botões a toda a largura; deitado, a pausa tem o nome ([named]). Os menus que saem dela são de [home]. */
@Composable
private fun Bar(items: List<HudItem>, home: BarHome, named: Boolean) {
    val shape = LocalCorners.current.bar
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shove = with(LocalDensity.current) { SHOVE.toPx() }
    val side = 13.dp
    SideEffect { items.forEachIndexed { i, item -> BarHome.Face(i, named && item.button == HudButton.PAUSE, side).let { if (home.faces[item.button] != it) home.faces[item.button] = it } } }
    Box(Modifier.fillMaxWidth().height(50.dp).clip(shape).background(GLASS).border(1.dp, EDGE, shape).onPlaced { home.bar = it }) {
        Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, it -> HudItemButton(it, named = named && it.button == HudButton.PAUSE, side, Modifier.graphicsLayer { home.run { away(i, rtl, shove) } }, home.anchor(it.button)) }
        }
        BarMenus(home, BarSizes(), Modifier.matchParentSize())
    }
}

@Composable
private fun TopButton(icon: ImageVector, title: String, mirrored: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = title }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(23.dp).rotate(if (mirrored) 180f else 0f))
    }
}

/** Deitado: o logótipo, o canal em grande com o programa por baixo, e à direita os dados da imagem e o que vem a seguir. */
@Composable
private fun OnPicture(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, catchup: Catchup?, entry: EpgEntry?, now: Long) {
    val s = LocalStrings.current
    val rows = rememberRowState(vm)
    val programme = catchup?.let { EpgEntry(it.title, it.startMs, it.endMs) } ?: entry
    val next = if (catchup == null) vm.programmes(channel, seek.epg).after(entry, now) else null
    val shown = playback.shown.channel
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
        if (rows.showLogos && shown.hasLogo()) HudLogo(shown, Modifier.size(92.dp, 50.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                if (rows.showNumbers && shown.listed) PadText("${shown.num}", 23f, weight = FontWeight.Medium, color = DIM, digits = true)
                PadText(shown.name, 24f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold, color = Color.White)
                if (rows.isFavorite(shown)) Icon(ItvIcons.Star, null, tint = PhoneColors.FavoriteGold, modifier = Modifier.size(16.dp))
            }
            Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                if (programme == null) {
                    PadText(s.noGuideInfo, 14f, color = DIM)
                } else {
                    PadText(programme.title, 15f, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold, color = Color.White)
                    val left = if (catchup == null) " · " + s.minutesLeft(programme.minutesLeft(now)) else ""
                    PadText("${formatTime(programme.startMs)} – ${formatTime(programme.endMs)}$left", 13.5f, color = DIM, digits = true)
                }
            }
        }
        Column(Modifier.widthIn(max = 200.dp), horizontalAlignment = Alignment.End) {
            val stream = streamLine(playback)
            if (stream.isNotEmpty()) PadText(stream, 12f, color = DIM, digits = true)
            if (next != null) {
                PadText("${s.columnNext} ${formatTime(next.startMs)}", 12f, Modifier.padding(top = 3.dp), color = DIM, digits = true)
                PadText(next.title, 14f, weight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

/**
 * Por baixo da imagem, ao alto: o canal primeiro (o da gravação, se é uma, ver NowShown), o que está a dar nele, de que trata, e o que vem a
 * seguir com o sino do lembrete. Tocar no canal abre o guia dele ([onGuide]).
 */
@Composable
internal fun PhoneNow(vm: AppViewModel, channel: Channel, onGuide: () -> Unit) {
    val s = LocalStrings.current
    val now = rememberNow()
    val epg = rememberEpg(channel.takeIf { it.listed }, vm::cachedEpg, vm::epgFor)
    val entries = remember(epg, channel.key) { vm.programmes(channel, epg) }
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val rows = rememberRowState(vm)
    val live = entries.at(now)
    val shown = catchup?.let { cu -> entries.firstOrNull { it.startMs == cu.startMs } ?: EpgEntry(cu.title, cu.startMs, cu.endMs) } ?: live
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(PhoneShapes.List).clickable(enabled = channel.listed, onClick = onGuide), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (rows.showLogos && channel.hasLogo()) {
                    Box(Modifier.size(68.dp, 48.dp).clip(LocalCorners.current.smallPlate).logoPlate(channel, TabletColors.Plate), contentAlignment = Alignment.Center) { PadLogo(channel, 52.dp, 30.dp, ink = ON_PLATE) }
                }
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (rows.showNumbers && channel.listed) PadText("${channel.num}", 19f, weight = FontWeight.Medium, color = ItvColors.TextFaint, digits = true)
                        PadText(channel.name, 21f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold)
                    }
                    if (shown == null) PadText(s.noGuideInfo, 14.5f, color = ItvColors.TextFaint) else PadText(shown.title, 15f, color = ItvColors.TextDim)
                }
            }
            if (channel.listed) PhoneStar(vm, channel, rows.isFavorite(channel), 48.dp)
        }
        val about = EpgInfoRules.text(shown?.info)
        if (about != null) {
            Text(about, Modifier.padding(top = 9.dp, end = 10.dp), color = ItvColors.TextFaint, fontSize = 13.5.sp, lineHeight = 1.42.em, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val next = entries.after(live, now)
        if (next != null && catchup == null) {
            val reminded = rows.reminded(channel, next)
            Row(Modifier.fillMaxWidth().clip(PhoneShapes.List).clickable { vm.toggleReminder(channel, next) }, horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                PadText("${s.columnNext} ${formatTime(next.startMs)}", 13.5f, color = ItvColors.TextFaint, digits = true)
                PadText(next.title, 14.5f, Modifier.weight(1f), weight = FontWeight.SemiBold, color = ItvColors.TextDim)
                Box(Modifier.size(48.dp, 40.dp), contentAlignment = Alignment.Center) {
                    Icon(ItvIcons.Bell, if (reminded) s.removeReminder else s.setReminder, tint = if (reminded) LocalAccent.current.start else ItvColors.TextFaint, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Os botões ao alto (o resto está no "Mais"). */
private val UPRIGHT = setOf(HudButton.PAUSE, HudButton.START_OVER, HudButton.GO_LIVE, HudButton.CHANNELS, HudButton.AUDIO, HudButton.SUBTITLES)

private val DIM = Color.White.copy(alpha = 0.72f)
private val TOP_SHADE = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))
private val BOTTOM_SHADE = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.5f), 1f to Color.Black.copy(alpha = 0.88f))

/** A estrela de um canal, num botão para o dedo; com listas de favoritos, elas saem dela. */
@Composable
internal fun PhoneStar(vm: AppViewModel, channel: Channel, on: Boolean, size: Dp, off: Color = ItvColors.TextDim) {
    val s = LocalStrings.current
    val star = if (on) ItvIcons.Star else ItvIcons.StarOutline
    StarMenu(vm, channel, GrowSizes.Phone, face = { Box(Modifier.size(size), contentAlignment = Alignment.Center) { Icon(star, null, tint = if (on) PhoneColors.FavoriteGold else Color.White, modifier = Modifier.size(22.dp)) } }) { modifier, click ->
        ControlButton(star, modifier.size(size).semantics { contentDescription = if (on) s.removeFavorite else s.addFavorite }, tint = if (on) PhoneColors.FavoriteGold else off, onClick = click)
    }
}
