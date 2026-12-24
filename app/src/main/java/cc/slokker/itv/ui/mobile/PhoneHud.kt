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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.player.PictureSaver
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.tablet.ChannelStrip
import cc.slokker.itv.ui.tablet.CoversWindow
import cc.slokker.itv.ui.tablet.EDGE
import cc.slokker.itv.ui.tablet.FromBackup
import cc.slokker.itv.ui.tablet.GLASS
import cc.slokker.itv.ui.tablet.HudItem
import cc.slokker.itv.ui.tablet.HudItemButton
import cc.slokker.itv.ui.tablet.ON_PLATE
import cc.slokker.itv.ui.tablet.PadLogo
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.tablet.channelButtons
import cc.slokker.itv.ui.tablet.hasLogo
import cc.slokker.itv.ui.tablet.streamLine
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val onMore: () -> Unit,
    /** Escolher o segundo canal (ou mudá-lo), e fechá-lo. */
    val onSecond: () -> Unit,
    val onCloseSecond: () -> Unit,
)

/**
 * O HUD do telemóvel, o mesmo das outras apps (ver HudRules e StageHud), com os botões só com o ícone. Ao alto, por cima da imagem
 * pequena, a barra do programa e a de vidro com o essencial: o canal e o programa estão escritos por baixo dela (ver [PhoneNow]).
 * Deitado ([full]), tudo, e a fila dos canais por baixo dos botões. Em cima, sair e o que não cabe na barra. [second]: há um
 * segundo canal aberto. Por cima do vídeo tudo é branco, em todas as cores da app.
 */
@Composable
internal fun PhoneHud(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, state: StageState, full: Boolean, second: Boolean, actions: PhoneHudActions,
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
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().background(TOP_SHADE).then(cutouts).padding(horizontal = if (full) 14.dp else 4.dp, vertical = if (full) 8.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopButton(ItvIcons.Back, if (full) s.leaveFullScreen else s.backKeyName, mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl, onClick = actions.onBack)
            Spacer(Modifier.weight(1f))
            if (full) PadText(formatTime(now), 14f, Modifier.padding(horizontal = 10.dp), weight = FontWeight.SemiBold, color = Color.White, digits = true)
            AnimatedVisibility(clear, enter = fadeIn(tween(200)), exit = fadeOut(tween(120))) {
                Row {
                    if (second) {
                        TopButton(ItvIcons.SwapPlaylist, s.changeThisChannel, onClick = actions.onSecond)
                        TopButton(ItvIcons.Close, s.closeThisChannel, onClick = actions.onCloseSecond)
                    }
                    if (PlayerOption.SEND_TV in shownOptions(vm, playback)) TopButton(CastIcon, s.sendToTv) { actions.onOption(PlayerOption.SEND_TV) }
                    actions.onPip?.let { TopButton(ItvIcons.Pip, s.pictureInPicture, onClick = it) }
                }
            }
            if (!full) TopButton(ItvIcons.More, s.more, onClick = actions.onMore)
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(BOTTOM_SHADE).then(cutouts)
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
            val buttons = channelButtons(vm, channel, playback, catchup, entry, state, actions.onGuide, actions.onOption, actions.onMore)
            if (full) {
                Bar(buttons, named = true)
            } else {
                // A lista está por baixo: o botão dela leva-a ao canal a dar. O ecrã inteiro vai no fim.
                val shown = buttons.filter { it.button in UPRIGHT }.map { if (it.button == HudButton.CHANNELS) HudItem(it.button, it.icon, it.title, onClick = actions.onChannels) else it }
                Bar(shown + HudItem(HudButton.LAYOUT, ItvIcons.Fullscreen, s.fullScreen, onClick = actions.onFullscreen), named = false)
            }
            val data = content
            AnimatedVisibility(full && state.stripOpen && data != null, enter = fadeIn(tween(200)) + expandVertically(tween(240)), exit = fadeOut(tween(160)) + shrinkVertically(tween(220))) {
                if (data != null) ChannelStrip(vm, data, channel, state, card = 138.dp)
            }
        }
    }
}

/** A barra de vidro, com os botões a toda a largura; deitado, a pausa tem o nome ([named]). */
@Composable
private fun Bar(items: List<HudItem>, named: Boolean) {
    val shape = LocalCorners.current.bar
    Row(
        Modifier.fillMaxWidth().height(50.dp).clip(shape).background(GLASS).border(1.dp, EDGE, shape).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) { items.forEach { HudItemButton(it, named = named && it.button == HudButton.PAUSE, side = 13.dp) } }
}

@Composable
private fun TopButton(icon: ImageVector, title: String, mirrored: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = title }, contentAlignment = Alignment.Center) {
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
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
        if (rows.showLogos && channel.hasLogo()) HudLogo(channel, Modifier.size(92.dp, 50.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                if (rows.showNumbers) PadText("${channel.num}", 23f, weight = FontWeight.Medium, color = DIM, digits = true)
                PadText(channel.name, 24f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold, color = Color.White)
                if (rows.isFavorite(channel)) Icon(ItvIcons.Star, null, tint = PhoneColors.FavoriteGold, modifier = Modifier.size(16.dp))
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
 * Por baixo da imagem, ao alto: o canal primeiro, o que está a dar nele, de que trata, e o que vem a seguir com o sino do
 * lembrete. Tocar no canal abre o guia dele ([onGuide]).
 */
@Composable
internal fun PhoneNow(vm: AppViewModel, channel: Channel, onGuide: () -> Unit) {
    val s = LocalStrings.current
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val entries = remember(epg, channel.key) { vm.programmes(channel, epg) }
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val rows = rememberRowState(vm)
    val live = entries.at(now)
    val shown = catchup?.let { cu -> entries.firstOrNull { it.startMs == cu.startMs } ?: EpgEntry(cu.title, cu.startMs, cu.endMs) } ?: live
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(PhoneShapes.List).clickable(onClick = onGuide), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (rows.showLogos && channel.hasLogo()) {
                    Box(Modifier.size(68.dp, 48.dp).clip(LocalCorners.current.smallPlate).background(TabletColors.Plate), contentAlignment = Alignment.Center) { PadLogo(channel, 52.dp, 30.dp, ink = ON_PLATE) }
                }
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (rows.showNumbers) PadText("${channel.num}", 19f, weight = FontWeight.Medium, color = ItvColors.TextFaint, digits = true)
                        PadText(channel.name, 21f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold)
                    }
                    if (shown == null) PadText(s.noGuideInfo, 14.5f, color = ItvColors.TextFaint) else PadText(shown.title, 15f, color = ItvColors.TextDim)
                }
            }
            val favorite = rows.isFavorite(channel)
            ControlButton(if (favorite) ItvIcons.Star else ItvIcons.StarOutline, Modifier.size(48.dp).semantics { contentDescription = if (favorite) s.removeFavorite else s.addFavorite }, tint = if (favorite) PhoneColors.FavoriteGold else ItvColors.TextDim) { vm.toggleFavorite(channel) }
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

/** O que não cabe na barra, numa folha que sobe do fundo. As opções com escolhas abrem a folha delas ([onOption]). */
@Composable
internal fun PhoneMoreSheet(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, second: Boolean, onGuide: () -> Unit, onSecond: () -> Unit, onPip: (() -> Unit)?,
    onOption: (PlayerOption) -> Unit, onClose: () -> Unit,
) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val rows = rememberRowState(vm)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val ts = playback.timeshift
    fun then(action: () -> Unit): () -> Unit = {
        onClose()
        action()
    }
    BackHandler(onBack = onClose)
    CoversWindow()
    Box(Modifier.fillMaxSize().background(PhoneColors.Scrim).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 620.dp).clip(LocalCorners.current.sheet).background(PhoneColors.Sheet)
                .clickable(remember { MutableInteractionSource() }, indication = null) { }
                .navigationBarsPadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        ) {
            Section(channel.name) {
                MenuRow(s.tvGuide, null, icon = ItvIcons.Calendar, onClick = then(onGuide))
                val recording = recordings.isNotEmpty() && vm.recordingOf(channel) != null
                if (recording) {
                    MenuRow(s.stopRecording, null, icon = ItvIcons.Stop, onClick = then { vm.stopRecording(channel) })
                } else if (catchup == null && ts.available) {
                    MenuRow(s.record, null, icon = ItvIcons.RecordSeries, onClick = then { vm.recordNow(channel, ts.feed) })
                }
                val favorite = rows.isFavorite(channel)
                MenuRow(if (favorite) s.removeFavorite else s.addFavorite, null, icon = if (favorite) ItvIcons.Star else ItvIcons.StarOutline, onClick = then { vm.toggleFavorite(channel) })
                MenuRow(if (second) s.changeSecond else s.secondChannel, null, icon = ItvIcons.Split, onClick = then(onSecond))
                // Fora do direto: a velocidade (1× → 1,25× → 1,5× → 2×), sem fechar a folha.
                if (catchup != null || ts.shifted) MenuRow(s.playbackSpeed, PlaybackSpeed.label(playback.speed, s), icon = ItvIcons.Replay) { playback.speed = PlaybackSpeed.next(playback.speed) }
                shownOptions(vm, playback).filter { it !in ON_THE_BAR }.forEach { option ->
                    val value = when {
                        option == PlayerOption.SLEEP -> sleepAt?.let { s.minutes(minutesLeft(it, System.currentTimeMillis())) }
                        else -> null
                    }
                    MenuRow(option.label(), value, icon = option.icon, checked = option == PlayerOption.BACKGROUND && playback.backgroundAudio, onClick = then { onOption(option) })
                }
                if (!playback.radio) {
                    MenuRow(s.savePicture, null, icon = ItvIcons.Camera, onClick = then {
                        scope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, channel.name)) s.pictureSaved else s.pictureSaveFailed) }
                    })
                }
                onPip?.let { MenuRow(s.pictureInPicture, null, icon = ItvIcons.Pip, onClick = then(it)) }
                // Com um PIN definido: este canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
                if (prefs.pinHash != null) {
                    val locked = vm.isChannelLockedSetting(channel)
                    MenuRow(s.lockChannel, null, icon = ItvIcons.Lock, checked = locked, onClick = then { if (locked) vm.askToRemoveLock(channel) else vm.toggleChannelLock(channel) })
                }
            }
        }
    }
}

/** Os botões ao alto (o resto está na folha do "Mais"). */
private val UPRIGHT = setOf(HudButton.PAUSE, HudButton.START_OVER, HudButton.GO_LIVE, HudButton.CHANNELS, HudButton.AUDIO, HudButton.SUBTITLES)

/** As opções que já têm um botão por cima do vídeo. */
private val ON_THE_BAR = setOf(PlayerOption.AUDIO, PlayerOption.SUBTITLES, PlayerOption.SEND_TV)

private val DIM = Color.White.copy(alpha = 0.72f)
private val TOP_SHADE = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))
private val BOTTOM_SHADE = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.5f), 1f to Color.Black.copy(alpha = 0.88f))


private val CastIcon by lazy {
    ItvIcons.icon(
        "Cast",
        "M21 3H3c-1.1 0-2 .9-2 2v3h2V5h18v14h-7v2h7c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zM1 18v3h3c0-1.66-1.34-3-3-3zm0-4v2c2.76 0 5 2.24 5 5h2c0-3.87-3.13-7-7-7zm0-4v2c4.97 0 9 4.03 9 9h2c0-6.08-4.93-11-11-11z",
    )
}
