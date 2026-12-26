package cc.slokker.itv.ui.settings

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.lists.AtRest
import cc.slokker.itv.ui.lists.BesideLines
import cc.slokker.itv.ui.lists.Chip
import cc.slokker.itv.ui.lists.Chips
import cc.slokker.itv.ui.lists.DESIGN
import cc.slokker.itv.ui.lists.HeldKey
import cc.slokker.itv.ui.lists.ListType
import cc.slokker.itv.ui.lists.UnderPicture
import cc.slokker.itv.ui.lists.UnderWords
import cc.slokker.itv.ui.lists.Wheel
import cc.slokker.itv.ui.lists.WheelRow
import cc.slokker.itv.ui.lists.WheelState
import cc.slokker.itv.ui.lists.WheelTile
import cc.slokker.itv.ui.lists.chipsFit
import cc.slokker.itv.ui.lists.rememberListType
import cc.slokker.itv.ui.player.SideActions
import cc.slokker.itv.ui.theme.LocalPanelStyle
import cc.slokker.itv.ui.theme.LocalRail

/** Voltar dentro de uma página (sair das escolhas de uma linha) antes de sair dela. */
@Stable
internal class InnerBack {
    private val steps = ArrayList<() -> Boolean>()

    /** Uma página que se fecha não pode levar com ela o que é da de baixo: cada uma tira só o seu. */
    fun add(step: () -> Boolean) = steps.add(step)
    fun remove(step: () -> Boolean) = steps.remove(step)

    /** Recuou-se dentro da página; false: é com quem a mostra. */
    fun step(): Boolean = steps.asReversed().any { it() }
}

internal val LocalInnerBack = staticCompositionLocalOf { InnerBack() }

/** Com que se desenham as páginas no tema "ao lado da imagem"; null nos outros temas. */
internal class BesideLook(val type: ListType, val logos: Boolean)

@Composable
internal fun rememberBesideLook(prefs: Prefs): BesideLook {
    val density = LocalDensity.current
    val unit = with(density) { DESIGN.toPx() }
    // (O tamanho do texto já vem na densidade das Definições: ver PanelScale.)
    val type = rememberListType(unit, density.fontScale.coerceIn(0.8f, 1.6f))
    return remember(type, prefs.showLogos) { BesideLook(type, prefs.showLogos) }
}

/**
 * As linhas de uma página das Definições como a lista de canais do mesmo tema: a escolhida a meio, com o símbolo dela, e por baixo da imagem o que é e as
 * escolhas que tem. → ou OK entram nas escolhas; ← ou Voltar saem delas. [about]: o que se diz de uma linha; null: a explicação dela. [root]: não há página
 * antes desta. [below]: no lugar das palavras, por baixo da imagem. [onAt]: chegou-se a uma linha. [onHold]: manter OK numa. [carry]: uma linha "na mão".
 */
@Composable
internal fun BesideItems(
    items: List<Item>, focusKey: String?, look: BesideLook, root: Boolean, about: (String) -> String?, below: (@Composable () -> Unit)? = null, onAt: (String) -> Unit = {},
    onHold: ((String) -> Unit)? = null, carry: Carry? = null,
    /** OK numa linha que só se lê. */
    onPick: (String) -> Unit = {},
) {
    val s = LocalStrings.current
    val shown = remember(items) { items.filter { it !is Item.Header } }
    val window = LocalWindowInfo.current.containerSize
    val wide = window.width / look.type.unit
    val high = window.height / look.type.unit
    val page = LocalPageShown.current
    val returnTo = if (page.count > 0) page.returnKey() ?: focusKey else focusKey
    val state = remember {
        val at = shown.indexOfFirst { it.key == returnTo }.takeIf { it >= 0 } ?: shown.indexOfFirst { it is Item.Check && it.checked }
        WheelState(at.coerceAtLeast(0))
    }
    /** A escolha em que se está, dentro das da linha; −1: na linha. */
    var chip by remember { mutableIntStateOf(-1) }
    // As linhas mudaram (chegaram da rede, ou uma apareceu): fica-se na mesma. Se foi a escolhida que saiu, saiu-se também das escolhas dela.
    val key = remember { arrayOf(shown.getOrNull(state.at)?.key) }
    remember(shown) {
        val at = shown.indexOfFirst { it.key == key[0] }
        if (at < 0) chip = -1
        state.jump(if (at >= 0) at else state.at.coerceIn(0, (shown.size - 1).coerceAtLeast(0)))
        shown
    }
    key[0] = shown.getOrNull(state.at)?.key
    val carried = carry?.key?.takeIf { it == key[0] }
    val rows = remember(shown, s, carried) { shown.map { it.row(s, carried == it.key) } }
    val reached by rememberUpdatedState(onAt)

    val now by rememberUpdatedState(shown)
    val hand by rememberUpdatedState(carry)
    LaunchedEffect(state) { snapshotFlow { state.at }.collect { at -> now.getOrNull(at)?.let { reached(it.key) } } }
    fun item(): Item? = now.getOrNull(state.at)
    fun choices(): Item.Choices? = item()?.let { item -> (item as? Item.Nav)?.choices?.takeIf { chipsFit(it.chips(), about(item.key) ?: item.explains(), state.motion, look.type) } }

    val back = LocalInnerBack.current
    DisposableEffect(back) {
        val step = { (chip >= 0).also { chip = -1 } }
        back.add(step)
        onDispose { back.remove(step) }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(page.count) { focusWithRetry(focus) }
    val ok = remember { HeldKey() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    fun enter() {
        val choices = choices() ?: return
        chip = choices.options.indexOfFirst { it.first == choices.selected }.coerceAtLeast(0)
    }

    /** [ok]: com o OK, e não com →. */
    fun act(ok: Boolean = true) {
        when (val item = item()) {
            is Item.Nav -> when {
                chip >= 0 -> choices()?.let { it.pick(it.options[chip.coerceIn(it.options.indices)].first) }
                choices()?.let { !ok || !it.direct } == true -> enter()
                else -> item.onClick()
            }
            is Item.Toggle -> item.onToggle(!item.checked)
            is Item.Check -> item.onClick()
            is Item.Action -> item.onClick()
            is Item.Info -> onPick(item.key)
            else -> Unit
        }
    }

    fun onKey(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val first = down && e.repeatCount == 0
        return when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val dy = if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (down && hand?.key != null) {
                    hand?.move?.invoke(dy)
                } else if (down) {
                    chip = -1
                    state.step(dy, now.size, run = e.repeatCount > 0)
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val on = (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl
                val count = choices()?.options?.size ?: 0
                when {
                    // (A linha pode ter ficado sem escolhas entretanto.)
                    chip >= 0 && count == 0 -> {
                        chip = -1
                        true
                    }
                    chip >= 0 -> {
                        if (down && (on || chip > 0)) chip = (chip + if (on) 1 else -1).coerceIn(0, count - 1) else if (first) chip = -1
                        true
                    }
                    on -> {
                        if (first && item() is Item.Nav) act(ok = false)
                        true
                    }
                    // ← volta à página de antes (ver leftGoesBack); na primeira não há para onde.
                    else -> root
                }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> ok.on(
                e, onHold = onHold?.takeIf { hand?.key == null }?.let { { item()?.let { item -> it(item.key) } } },
            ) { if (hand?.key != null) hand?.drop?.invoke() else act() }
            else -> false
        }
    }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent { onKey(it.nativeKeyEvent) }.focusRequester(focus).focusable()) {
        state.motion.wide = wide
        state.motion.screen = high
        Wheel(state, rows, look.type, look.logos, Modifier.align(Alignment.CenterStart))
        UnderPicture(state.motion, state.motion.wordsTop, { 1f }) {
            if (below != null) below()
            else AtRest({ state.at.takeIf { it in now.indices } }, rest = 60) { at ->
                // (Lê-se a linha de agora: uma escolha feita vê-se logo.)
                shown.getOrNull(at)?.let { item ->
                    val choices = (item as? Item.Nav)?.choices
                    val chips = choices?.chips()?.takeIf { chipsFit(it, about(item.key) ?: item.explains(), state.motion, look.type) }
                    // (Escolhas a mais para aqui: diz-se a que está a valer, e OK abre-as todas.)
                    UnderWords(look.type, item.title(), about(item.key) ?: item.explains() ?: (item as? Item.Nav)?.value.takeIf { choices != null && chips == null }) {
                        if (choices != null && chips != null) {
                            Chips(chips, choices.options.indexOfFirst { it.first == choices.selected }, if (at == state.at) chip else -1, look.type)
                        } else if (item is Item.Toggle) Chips(listOf(Chip(s.off), Chip(s.on)), if (item.checked) 1 else 0, -1, look.type)
                    }
                }
            }
        }
        // Para o leitor de ecrã.
        Box(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = shown.getOrNull(state.at)?.let { listOfNotNull(it.title(), rows.getOrNull(state.at)?.more, about(it.key) ?: it.explains()).joinToString(", ") }.orEmpty()
            },
        )
    }
}

/** A linha [key] está "na mão" (null: nenhuma): ↑ e ↓ levam-na ([move]), e OK larga-a ([drop]). */
internal class Carry(val key: String?, val move: (Int) -> Unit, val drop: () -> Unit)

/** Os atalhos da coluna à esquerda dos grupos (ver [SideButtonsPage], que é o mesmo nos outros temas). */
@Composable
internal fun BesideShortcuts(
    vm: AppViewModel, route: Route.SideButtons, focusKey: String?, look: BesideLook, onAt: (String) -> Unit, onChange: (Int) -> Unit, onOptions: (Int) -> Unit, onAdd: () -> Unit,
) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val s = LocalStrings.current
    val buttons = prefs.sideButtons
    val most = Prefs.SideButtons.MAX
    val full = buttons.size >= most
    var moving by route.moving
    // (A chave é a ação, e não o sítio: a linha em que se está vai com ela quando muda de lugar.)
    val items = buttons.map { action ->
        Item.Nav("sc:$action", SideActions.label(action, s, playlists, vm::sideGroupName), subtitle = SideActions.cycleHint(action, s), icon = SideActions.icon(action)) { onChange(buttons.indexOf(action)) }
    } + Item.Action("sb:add", s.sideButtonAdd, if (full) s.sideButtonsFull(most) else s.sideButtonsCount(buttons.size, most), ItvIcons.Add) {
        if (full) vm.showToast(s.sideButtonsFull(most), NoticeMark.WARNING) else onAdd()
    }
    val hand = moving?.let(buttons::getOrNull)
    val from = hand ?: focusKey?.removePrefix("sb:")?.toIntOrNull()?.let(buttons::getOrNull)
    BesideItems(
        items, from?.let { "sc:$it" } ?: focusKey, look, root = false,
        about = { key -> if (hand != null) "↑ ↓ · OK" else if (key == "sb:add") s.sideButtonsIntro else s.sideButtonHint },
        onAt = { key -> onAt(buttons.indexOf(key.removePrefix("sc:")).let { if (it >= 0) "sb:$it" else key }) },
        onHold = { key -> buttons.indexOf(key.removePrefix("sc:")).takeIf { it >= 0 }?.let(onOptions) },
        carry = Carry(
            hand?.let { "sc:$it" },
            move = { dy ->
                moving?.takeIf { it + dy in buttons.indices }?.let { at ->
                    vm.setSideButtons(buttons.toMutableList().apply { add(at + dy, removeAt(at)) })
                    moving = at + dy
                }
            },
            drop = { moving = null },
        ),
    )
}

/** Pôr por ordem uma lista de (id, nome): OK pega numa linha e larga-a. */
@Composable
internal fun BesideOrder(all: List<Pair<String, String>>, look: BesideLook, onMove: (id: String, delta: Int) -> Unit) {
    val s = LocalStrings.current
    var hand by remember { mutableStateOf<String?>(null) }
    val items = all.map { (id, name) -> Item.Info(id, name, if (hand == id) s.moving else "") }
    BesideItems(
        items, null, look, root = false, about = { if (hand != null) "↑ ↓ · OK" else "OK · ${s.sideButtonMove}" },
        carry = Carry(hand, move = { dy -> hand?.let { onMove(it, dy) } }, drop = { hand = null }), onPick = { hand = it },
    )
}

/** Uma página que não é só linhas (escrever um texto, pôr por ordem…), no sítio delas. */
@Composable
internal fun BesideOther(content: @Composable () -> Unit) = Box(Modifier.fillMaxHeight().width(DESIGN * (BesideLines.LEFT - 18)).padding(start = DESIGN * 44, top = DESIGN * 44, bottom = DESIGN * 36)) {
    BesideLocals(content)
}

/** Os painéis dos outros temas aqui: sem blocos (já se está no preto), e a linha escolhida a branco, como as escolhas por baixo da imagem. */
@Composable
private fun BesideLocals(content: @Composable () -> Unit) = CompositionLocalProvider(LocalPanelStyle provides Prefs.PanelStyles.SHADOW_WHITE, LocalRail provides null, content = content)

/** O mesmo para um painel dos outros temas que se escreve ou que vem com o seu título: recebe a largura que tem. */
@Composable
internal fun BesidePlain(content: @Composable (Dp) -> Unit) = BesideLocals { content(DESIGN * (BesideLines.LEFT - 18) - 24.dp) }

private fun Item.Choices.chips(): List<Chip> = options.map { (value, label) -> Chip(label, swatches[value]) }

private fun Item.title(): String = when (this) {
    is Item.Nav -> title
    is Item.Toggle -> title
    is Item.Check -> title
    is Item.Action -> title
    is Item.Info -> title
    is Item.Header -> text
}

private fun Item.explains(): String? = when (this) {
    is Item.Nav -> subtitle
    is Item.Toggle -> subtitle
    is Item.Check -> subtitle
    is Item.Action -> subtitle
    is Item.Info -> subtitle
    is Item.Header -> null
}

/** Uma linha das Definições como linha da roda; [hand]: está "na mão". */
private fun Item.row(s: Strings, hand: Boolean): WheelRow {
    if (hand) return WheelRow(key, title(), more = s.moving, tile = WheelTile.Sign(ItvIcons.UpDown, brand = true))
    fun logo(name: String, url: String?) = WheelTile.Logo(Channel(uid = (name + url).hashCode(), key = "settings:$name:$url", num = 0, name = name, logo = url, categoryId = ""))
    fun sign(icon: ImageVector?) = icon?.let { WheelTile.Sign(it) }
    return when (this) {
        is Item.Nav -> WheelRow(key, title, more = value ?: subtitle, signs = if (locked) listOf(ItvIcons.Lock) else emptyList(), tile = if (showLogo) logo(title, logo) else sign(icon ?: settingIcon(key)))
        is Item.Toggle -> WheelRow(key, title, more = if (checked) s.on else s.off, tile = if (eye) WheelTile.Sign(if (checked) ItvIcons.Visible else ItvIcons.Hidden) else WheelTile.Switch(checked), faint = eye && !checked)
        is Item.Check -> WheelRow(
            key, title, more = subtitle, signs = if (checked) listOf(ItvIcons.Check) else emptyList(),
            tile = when {
                showLogo -> logo(title, logo)
                swatch != null -> WheelTile.Colour(swatch)
                else -> sign(icon)
            },
        )
        is Item.Action -> WheelRow(key, title, more = subtitle, tile = WheelTile.Sign(icon ?: settingIcon(key) ?: ItvIcons.Chevron, brand = icon != null))
        is Item.Info -> WheelRow(key, title, more = value.ifEmpty { null }, tile = sign(icon))
        is Item.Header -> WheelRow(key, text)
    }
}

/** O símbolo de uma definição que só tem nome nos outros temas. */
private fun settingIcon(key: String): ImageVector? = when (if (key.startsWith("p:")) "playlist" else key) {
    "playlist" -> ItvIcons.Playlist
    "add" -> ItvIcons.Add
    "pro" -> ItvIcons.Tv
    Prefs.Key.PANEL_STYLE, Prefs.Key.ACCENT, Prefs.Key.OUTLINE_COLOR, Prefs.Key.GUIDE_COLOR, Prefs.Key.BESIDE_COLOR, Prefs.Key.SUBTITLE_STYLE -> ItvIcons.Palette
    Prefs.Key.LANGUAGE, Prefs.Key.AUDIO_LANGUAGE, Prefs.Key.SUBTITLE_LANGUAGE -> ItvIcons.Globe
    Prefs.Key.UI_SCALE, Prefs.Key.PANEL_WIDTH, Prefs.Key.ASPECT -> ItvIcons.Aspect
    Prefs.Key.TEXT_SIZE, Prefs.Key.SUBTITLE_SIZE, Prefs.Key.SUBTITLE_POSITION, "subs" -> ItvIcons.Subtitles
    Prefs.Key.SIDE_BUTTONS -> ItvIcons.Star
    Prefs.Key.GUIDE_STYLE, "epg", "epg_now", "guide" -> ItvIcons.Guide
    Prefs.Key.OPENING -> ItvIcons.PlayCircle
    Prefs.Key.PANEL_TIMEOUT, Prefs.Key.IDLE_STOP, Prefs.Key.EPG_OFFSET, Prefs.Key.CATCHUP_OFFSET, Prefs.Key.RECONNECT_SECONDS, Prefs.Key.AUDIO_DELAY -> ItvIcons.Clock
    Prefs.Key.EPG_REFRESH, Prefs.Key.PLAYLIST_REFRESH, "reload" -> ItvIcons.Refresh
    Prefs.Key.EPG_PAST_HOURS, Prefs.Key.EPG_FUTURE_HOURS -> ItvIcons.Calendar
    Prefs.Key.BUFFER -> ItvIcons.Buffer
    Prefs.Key.HLS_QUALITY, "hls_quality" -> ItvIcons.Quality
    Prefs.Key.AUDIO_LEVEL -> ItvIcons.Levels
    Prefs.Key.LOGO_SOURCE, Prefs.Key.SORT, "logo", "name" -> ItvIcons.Channels
    Prefs.Key.FAVORITE_LISTS_ON -> ItvIcons.Star
    Prefs.Key.STARTUP -> ItvIcons.Tv
    Prefs.Key.BACK_ACTION -> ItvIcons.Back
    "audio" -> ItvIcons.Audio
    "info" -> ItvIcons.Info
    "net", "probe" -> ItvIcons.Wifi
    "newpin", "nopin", "locked", "lockedch" -> ItvIcons.Lock
    else -> ItvIcons.Tune
}

/** O que se diz de cada página, por baixo da imagem, em cima da linha que a abre. */
internal fun aboutPage(key: String, s: Strings): String? = when (key) {
    "current" -> s.besideAboutChannel
    "playback" -> s.besideAboutPlayback
    "picture" -> s.besideAboutPicture
    "connection" -> s.besideAboutConnection
    "zapping" -> s.besideAboutZapping
    "guide" -> s.besideAboutGuide
    "appearance" -> s.besideAboutAppearance
    "channels" -> s.besideAboutChannels
    "general" -> s.besideAboutGeneral
    "lists" -> s.besideAboutLists
    "parental" -> s.besideAboutParental
    "account" -> s.besideAboutAccount
    else -> null
}
