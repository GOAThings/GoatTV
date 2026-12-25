package cc.slokker.itv.ui.player

import cc.slokker.itv.ui.morph.ChannelNumbers
import cc.slokker.itv.ui.morph.PopupTyping
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import cc.slokker.itv.ui.morph.LocalRootKeys
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.morph.After
import cc.slokker.itv.ui.morph.Backstage
import cc.slokker.itv.ui.morph.BarHome
import cc.slokker.itv.ui.morph.BarMenu
import cc.slokker.itv.ui.morph.BarSizes
import cc.slokker.itv.ui.morph.GrowMenu
import cc.slokker.itv.ui.morph.GrowSizes
import cc.slokker.itv.ui.morph.LISTS
import cc.slokker.itv.ui.morph.MorphHost
import cc.slokker.itv.ui.morph.MorphItem
import cc.slokker.itv.ui.morph.MorphPage
import cc.slokker.itv.ui.morph.RoomFit
import cc.slokker.itv.ui.morph.RoomHome
import cc.slokker.itv.ui.morph.RoomMenu
import cc.slokker.itv.ui.morph.Waits
import cc.slokker.itv.ui.morph.aspectPage
import cc.slokker.itv.ui.morph.audioPage
import cc.slokker.itv.ui.morph.channelAspect
import cc.slokker.itv.ui.morph.favoriteItem
import cc.slokker.itv.ui.morph.favoritePage
import cc.slokker.itv.ui.morph.picturePage
import cc.slokker.itv.ui.morph.qualityPage
import cc.slokker.itv.ui.morph.rememberBarMenu
import cc.slokker.itv.ui.morph.rememberGrowMenu
import cc.slokker.itv.ui.morph.sleepLeft
import cc.slokker.itv.ui.morph.sleepPage
import cc.slokker.itv.ui.morph.sourcesPage
import cc.slokker.itv.ui.player.engine.ChannelPlayback

/** As medidas dos menus na TV. (Os filmes deles têm 1280 de largura, e a TV 960 dp.) */
internal val TvGrow = GrowSizes(
    pill = 34.5.dp, gap = 1.5.dp, side = 6.dp, pad = 7.5.dp, foot = 2.25.dp, round = 23.dp, inside = 13.5.dp, icon = 16.dp, beside = 10.5.dp,
    text = 13.5.sp, value = 13.5.sp, narrow = 225.dp, wide = 330.dp, edge = 27.dp,
)

/** A barra da TV a fazer de menu: com as medidas dos botões dela (ver HudChip). */
@Composable
internal fun tvBarSizes(): BarSizes {
    val style = MaterialTheme.typography.labelLarge
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    return remember(style, line) {
        BarSizes(pill = line + CHIP_EDGE * 2, icon = CHIP_ICON, beside = CHIP_GAP, text = style.fontSize, inset = 10.5.dp, chevron = 15.dp, option = 15.75.dp, check = 15.dp)
    }
}

/** O que muda o nome, o ícone ou o valor dos botões do HUD. */
@Immutable
internal data class HudLook(
    val paused: Boolean,
    /** Este canal está a gravar: o botão pára. */
    val recording: Boolean,
    val favorite: Boolean,
    /** A proporção deste canal (Prefs.Aspect). */
    val aspect: String,
    val layout: DualLayout,
    /** Modo TV Pro: em vez do canal de reserva, as fontes. */
    val pro: Boolean,
    /** Quando o temporizador desliga, ou null. */
    val sleepAt: Long?,
) {
    fun label(button: HudButton, s: Strings): String = when (button) {
        HudButton.PAUSE -> if (paused) s.resume.replaceFirstChar { it.titlecase(s.locale) } else s.pauseLive
        HudButton.START_OVER -> s.startOver
        HudButton.GO_LIVE -> s.playerGoLive
        HudButton.CHANNELS -> s.searchChannels
        HudButton.GUIDE -> s.tvGuide
        HudButton.RECORD -> if (recording) s.stopRecording else s.record
        HudButton.AUDIO -> s.audio
        HudButton.SUBTITLES -> s.subtitles
        HudButton.MORE -> s.more
        HudButton.FAVORITE -> if (favorite) s.removeFavorite else s.addFavorite
        HudButton.SEARCH -> s.search
        HudButton.RECORDINGS -> s.recordings
        HudButton.SECOND_CHANNEL -> s.secondChannel
        HudButton.SWAP -> s.swapChannels
        HudButton.LAYOUT -> if (layout == DualLayout.PIP) s.splitScreen else s.pictureInPicture
        HudButton.ADD_CHANNEL -> s.addChannel
        HudButton.CHANGE_CHANNEL -> s.changeThisChannel
        HudButton.CLOSE_CHANNEL -> s.closeThisChannel
        HudButton.PICTURE_FIT -> s.aspect
        HudButton.BACKUP -> if (pro) s.proSources else s.backupChannel
        HudButton.GUIDE_CHANNEL -> s.epgGuideChannel
        HudButton.SLEEP -> s.sleepTimer
        HudButton.SAVE_PICTURE -> s.savePicture
        HudButton.SETTINGS -> s.settings
    }

    /** O que está escolhido, à direita da linha no "Mais". */
    fun value(button: HudButton, s: Strings): String? = when (button) {
        HudButton.PICTURE_FIT -> SideActions.aspectName(aspect, s)
        HudButton.SLEEP -> sleepAt?.let { s.minutes(minutesLeft(it, System.currentTimeMillis())) }
        else -> null
    }

    fun icon(button: HudButton): ImageVector = when (button) {
        HudButton.PAUSE -> if (paused) ItvIcons.Play else ItvIcons.Pause
        HudButton.START_OVER -> ItvIcons.Replay
        HudButton.GO_LIVE -> ItvIcons.ToLive
        HudButton.CHANNELS -> ItvIcons.Channels
        HudButton.GUIDE -> ItvIcons.Calendar
        HudButton.RECORD -> if (recording) ItvIcons.Stop else ItvIcons.RecordRing
        HudButton.AUDIO -> ItvIcons.Audio
        HudButton.SUBTITLES -> ItvIcons.Subtitles
        HudButton.MORE -> ItvIcons.More
        HudButton.FAVORITE -> if (favorite) ItvIcons.Star else ItvIcons.StarOutline
        HudButton.SEARCH -> ItvIcons.Search
        HudButton.RECORDINGS -> ItvIcons.Recordings
        HudButton.SECOND_CHANNEL, HudButton.ADD_CHANNEL, HudButton.CHANGE_CHANNEL -> ItvIcons.Pip
        HudButton.SWAP, HudButton.BACKUP -> ItvIcons.SwapPlaylist
        HudButton.LAYOUT -> if (layout == DualLayout.PIP) ItvIcons.Split else ItvIcons.Pip
        HudButton.CLOSE_CHANNEL -> ItvIcons.Close
        HudButton.PICTURE_FIT -> ItvIcons.Aspect
        HudButton.GUIDE_CHANNEL -> ItvIcons.Guide
        HudButton.SLEEP -> ItvIcons.Sleep
        HudButton.SAVE_PICTURE -> ItvIcons.Camera
        HudButton.SETTINGS -> ItvIcons.Settings
    }
}

/**
 * O que sai da barra do leitor na TV, um de cada vez: os menus que crescem de um botão ([grow]), a própria barra a passar a ser as escolhas ([bar]), e as que
 * ficam no preto que a imagem deixa ao afastar-se ([room]).
 */
@Stable
internal class HudPopups {
    val grow = MorphHost()
    val bar = BarHome()
    val room = RoomHome()

    /** Os números do canal, no canto da imagem. */
    val numbers: ChannelNumbers get() = grow.numbers
    private val typing = PopupTyping()

    /** Há um aberto: as teclas são dele, e a barra não se esconde. */
    val busy: Boolean get() = grow.busy || bar.busy || room.busy || numbers.open

    /** O que uma tecla do comando pediu, com a barra ainda por abrir: abre-se quando ela cá estiver. */
    var asked by mutableStateOf<HudButton?>(null)

    /** A última tecla que se carregou já com ele aberto. */
    private var ours: Key? = null

    /** As teclas, antes de quem tiver o foco (que fica onde está, ver [LocalRootKeys]). true: era dele. */
    fun onKey(e: KeyEvent, rtl: Boolean): Boolean {
        if (!busy) return false
        // Uma tecla carregada antes de ele abrir (o OK que se manteve numa linha) ainda é de quem a viu: não escolhe nada aqui.
        if (e.type == KeyEventType.KeyDown) {
            if (e.nativeKeyEvent.repeatCount > 0 && ours != e.key) return true
            ours = e.key
        } else if (ours != e.key) return false
        grow.current?.let { if (it.open) return it.onKey(e, rtl) }
        bar.current?.let { if (it.open) return it.onKey(e, rtl) }
        room.current?.let { if (it.open) return it.onKey(e, rtl) }
        return numbers.open && typing.onKey(numbers, null, e, rtl)
    }

    /** Um passo para trás: a página de antes ou, na primeira, recolhe-se. */
    fun back() {
        grow.current?.let { if (it.open) return it.back() }
        bar.current?.let { if (it.open) return it.back() }
        room.current?.let { if (it.open) return it.close() }
        numbers.close()
    }

    /** A barra foi-se, e o que saiu dela também. (Os números não: são do canto da imagem.) */
    fun close() {
        grow.close()
        bar.current?.close()
        room.close()
        asked = null
    }
}

/** Os menus dos botões da barra, à espera da tecla: ao abrir só falta mexê-los. */
internal class HudMenus(
    private val popups: HudPopups, private val audio: BarMenu, private val sleep: BarMenu, private val subtitles: RoomMenu, private val more: GrowMenu, private val lists: GrowMenu,
) {
    /** Abre o do [button]; false: não tem nenhum. */
    fun open(button: HudButton): Boolean {
        when (button) {
            HudButton.AUDIO -> popups.bar.open(audio)
            HudButton.SLEEP -> popups.bar.open(sleep)
            HudButton.SUBTITLES -> popups.room.open(subtitles)
            HudButton.MORE -> popups.grow.open(more)
            // Pela tecla dos favoritos, com várias listas: em quais está o canal.
            HudButton.FAVORITE -> popups.grow.open(lists)
            else -> return false
        }
        return true
    }
}

/** [subtitles]: vive no ecrã do leitor, porque também se abre sem a barra. [rows]: o que há no "Mais" agora; [act]: o que cada uma faz. */
@Composable
internal fun rememberHudMenus(
    vm: AppViewModel, channel: Channel, playback: ChannelPlayback, popups: HudPopups, subtitles: RoomMenu, rows: List<HudButton>, look: HudLook, radio: Boolean, act: (HudButton) -> Unit,
): HudMenus {
    val s = LocalStrings.current
    val bar = popups.bar
    val room = popups.room
    val shown by rememberUpdatedState(channel)
    val audio = rememberBarMenu(bar, HudButton.AUDIO) { at -> audioPage(vm, playback, at) }
    Waits(room, subtitles)
    // O que se abre a partir do "Mais" só se prepara com ele aberto.
    val quality = remember(bar, s) { BarMenu(bar, HudButton.MORE) { qualityPage() ?: MorphPage(s.hlsQuality, ItvIcons.Tune, emptyList(), s.noTracks) } }
    val sources = remember(bar, playback) { BarMenu(bar, HudButton.MORE) { sourcesPage(vm, shown, playback) } }
    val sleep = remember(bar) { BarMenu(bar, HudButton.MORE) { sleepPage(vm) } }
    val picture = remember(room) { RoomMenu { picturePage(vm) } }
    val face: @Composable () -> Unit = { HudFace(bar.faces[HudButton.MORE]?.side ?: Roomy.start) }
    val more = rememberGrowMenu(bar.anchor(HudButton.MORE), TvGrow, face = face) { at ->
        tvMorePage(vm, channel, at, rows, look, radio, onQuality = { bar.open(quality) }, onSources = { bar.open(sources) }, onPicture = { room.open(picture) }, onNumbers = { popups.numbers.show() }, act)
    }
    val lists = remember(bar) { GrowMenu(bar.anchor(HudButton.MORE), TvGrow, face) { favoritePage(vm, shown) } }
    if (more.alive) {
        if (qualityPage() != null) Waits(bar, quality, OPENED_MS)
        if (look.pro) Waits(bar, sources, OPENED_MS)
        if (!radio) Waits(room, picture, OPENED_MS)
    }
    return remember(audio, sleep, subtitles, more, lists) { HudMenus(popups, audio, sleep, subtitles, more, lists) }
}

/** O "Mais" da TV: o que não cabe na barra, a começar pelo mais usado (a primeira linha é a mais perto do botão). */
@Composable
private fun tvMorePage(
    vm: AppViewModel, channel: Channel, at: String?, rows: List<HudButton>, look: HudLook, radio: Boolean,
    onQuality: () -> Unit, onSources: () -> Unit, onPicture: () -> Unit, onNumbers: () -> Unit, act: (HudButton) -> Unit,
): MorphPage {
    val s = LocalStrings.current
    when (at) {
        ASPECT -> return aspectPage(vm, channel)
        SLEEP -> return sleepPage(vm)
        LISTS -> return favoritePage(vm, channel)
    }
    val favorite = favoriteItem(vm, channel)
    val aspect = SideActions.aspectName(channelAspect(vm, channel), s)
    val left = sleepLeft(vm)
    val quality = qualityPage()?.items?.firstOrNull { it.on }?.title
    val items = buildList {
        for (row in rows) {
            fun item(after: After, act: () -> Unit) = MorphItem(row.name, look.label(row, s), look.icon(row), after = after, act = act)
            when (row) {
                HudButton.FAVORITE -> add(favorite)
                HudButton.PICTURE_FIT -> {
                    add(MorphItem(ASPECT, s.aspect, ItvIcons.Aspect, value = aspect, into = ASPECT))
                    if (!radio) add(MorphItem("picture", s.pictureSection, ItvIcons.Palette, after = After.THEN, act = onPicture))
                    if (quality != null) add(MorphItem("quality", s.hlsQuality, ItvIcons.Tune, value = quality, after = After.THEN, act = onQuality))
                }
                HudButton.SLEEP -> add(MorphItem(SLEEP, s.sleepTimer, ItvIcons.Sleep, value = left, into = SLEEP))
                HudButton.BACKUP -> add(item(After.THEN) { if (look.pro) onSources() else act(row) })
                // O que abre outra coisa: primeiro volta tudo para dentro do botão.
                HudButton.SEARCH, HudButton.RECORDINGS, HudButton.SECOND_CHANNEL, HudButton.ADD_CHANNEL, HudButton.CHANGE_CHANNEL, HudButton.GUIDE_CHANNEL -> add(item(After.THEN) { act(row) })
                else -> add(item(After.CLOSE) { act(row) })
            }
        }
        add(MorphItem("info", s.streamInfo, ItvIcons.Info, after = After.THEN, act = onNumbers))
    }
    return MorphPage(s.more, ItvIcons.More, items)
}

/** O que está escrito no botão "Mais", tal e qual, para a forma que sai dele. */
@Composable
private fun HudFace(start: Dp) = Row(
    Modifier.fillMaxHeight().padding(start = start), horizontalArrangement = Arrangement.spacedBy(CHIP_GAP), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(ItvIcons.More, null, Modifier.size(CHIP_ICON), tint = Color.White)
    Text(LocalStrings.current.more, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
}

/** A imagem a afastar-se para o lado das escolhas: só por transformação, como na lista ao lado dela (ver BesideFace), e o vídeo continua a dar sem falhas. */
internal fun Modifier.stepsAside(fit: RoomFit, stage: Rect): Modifier = graphicsLayer {
    val at = fit.place(stage)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = at.width / stage.width
    scaleY = scaleX
    translationX = at.left
    translationY = at.top
}

/** Os cantos da imagem afastada, por cima dela: à volta já é preto, só falta tapar as pontas (um anel preto encostado a ela por fora). */
@Composable
internal fun AsideCorners(fit: RoomFit, stage: Rect) = Spacer(
    Modifier.fillMaxSize().drawBehind {
        val round = fit.corners()
        if (round < 1f) return@drawBehind
        val at = fit.place(stage)
        val ring = round * 0.45f
        drawRoundRect(
            Color.Black, Offset(at.left - ring / 2, at.top - ring / 2), Size(at.width + ring, at.height + ring), CornerRadius(round + ring / 2), style = Stroke(ring),
        )
    },
)

/**
 * O ensaio dos menus que esperam (ver [Backstage]): na TV não há um fundo que os tape, porque por trás da app está o vídeo. Desenham-se quase sem cor nenhuma,
 * e a placa gráfica fica a saber fazê-los.
 */
@Composable
internal fun HudBackstage() = Spacer(
    Modifier.fillMaxSize().graphicsLayer {
        alpha = 1 / 255f
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.drawBehind { Backstage.run { draw() } },
)

private const val ASPECT = "aspect"
private const val SLEEP = "sleep"

/** Quanto se espera com o "Mais" aberto: até ele já não se mexer. */
private const val OPENED_MS = 1_200L
