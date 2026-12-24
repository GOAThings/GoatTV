package cc.slokker.itv.ui.player

import androidx.compose.foundation.layout.fillMaxSize
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.isOn
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.common.ChannelLogo
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.LocalRowFocused
import cc.slokker.itv.ui.glass.ShadowFocusFill
import cc.slokker.itv.ui.glass.darkFocus
import cc.slokker.itv.ui.glass.fadeEdges
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.glass.rememberPanelListState
import cc.slokker.itv.ui.glass.rowPlate
import cc.slokker.itv.ui.glass.rowText
import cc.slokker.itv.ui.glass.slidingFocus
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.GoatPalette
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.LocalPanelStyle
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.roundToInt

/**
 * O guia de um canal, ao lado da lista de canais (→ na lista): o que está a dar em grande, com a imagem, quanto falta e a
 * descrição, e os outros programas por ordem, cada um com a sua imagem. A caixa, as linhas e o seletor são os da lista de canais, em
 * todos os temas.
 * OK: a dar agora vê o canal; já passou vê em catch-up (se houver); ainda vai dar marca um lembrete.
 * ← ou Voltar regressa à lista.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChannelEpgPanel(
    channel: Channel,
    vm: AppViewModel,
    onPlay: (Channel) -> Unit,
    onCatchup: (Channel, EpgEntry) -> Unit,
    onBack: () -> Unit,
    onRecord: (EpgEntry) -> Unit = { vm.cycleRecording(channel, it) },
    /** Sem painel seu, a encher o sítio que lhe dão: o fundo é de quem o mostra (a lista em ilha). */
    bare: Boolean = false,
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
    // Abre com o que está a dar em cima; ↑ mostra os que já acabaram.
    val state = rememberPanelListState(channel) { current }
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
            else -> vm.showToast(s.noCatchup, NoticeMark.WARNING)
        }
    }

    val style = LocalPanelStyle.current
    val shadow = Prefs.PanelStyles.isShadow(style)
    // Como na lista de canais: um só destaque a deslizar, ou (no Sombra com seletor branco e no Modo TV Pro) o de cada linha.
    val sliding = style != Prefs.PanelStyles.SHADOW_WHITE && style != Prefs.PanelStyles.SOLID
    val chosen = remember(channel) { mutableLongStateOf(-1L) }
    val onTop = remember(channel) { NowOnTop() }
    val width = guidePanelWidth(prefs.panelWidth)
    // A lista em ilha está do outro lado em árabe, e as teclas dela também.
    val backKey = if (bare && LocalLayoutDirection.current == LayoutDirection.Rtl) AndroidKeyEvent.KEYCODE_DPAD_RIGHT else AndroidKeyEvent.KEYCODE_DPAD_LEFT
    Column(
        Modifier
            .then(
                // No estilo Sombra não há caixa: as linhas ficam por cima da sombra (ver PlayerScreen).
                if (bare) Modifier.fillMaxSize().padding(horizontal = 6.dp)
                else Modifier.padding(start = PANEL_GAP).width(width).fillMaxHeight().then(if (shadow) Modifier else Modifier.glass(ItvShapes.Side.Panel)).clip(ItvShapes.Side.Panel),
            )
            .padding(start = 10.dp, end = 10.dp, top = if (bare) 18.dp else 14.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key.nativeKeyCode == backKey) {
                    onBack()
                    true
                } else {
                    false
                }
            },
    ) {
        Row(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (prefs.showLogos) {
                ChannelLogo(channel, 40.dp)
                Spacer(Modifier.width(12.dp))
            }
            Text(channel.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (shown.isNotEmpty()) FirstDay(state, shown, now)
        }
        if (shown.isEmpty()) {
            Text(s.noGuideInfo, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
            // Algo com foco, para as teclas continuarem a funcionar aqui.
            GlassRow(onClick = { onPlay(channel) }, modifier = Modifier.focusRequester(focus), title = s.watch)
            return@Column
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides onTop) { LazyColumn(
            state = state,
            // O mesmo ar entre as linhas que na lista de canais (no Modo TV Pro são cartões).
            verticalArrangement = Arrangement.spacedBy(if (style == Prefs.PanelStyles.SOLID) 8.dp else 2.dp),
            contentPadding = PaddingValues(bottom = 14.dp),
            modifier = Modifier
                .fadeEdges(state, cutOnly = true)
                .then(if (sliding) Modifier.slidingFocus(state, fill = ShadowFocusFill.takeIf { shadow }) { chosen.longValue } else Modifier),
        ) {
            items(shown, key = { it.startMs }, contentType = { it.isOn(now) }) { e ->
                val recordMark = remember(e, schedule, recordingNow) { if (e.endMs > now) vm.recordMark(channel, e) else AppViewModel.RecordMark.NONE }
                val recorded = recordMark != AppViewModel.RecordMark.NONE
                val icon = when {
                    recordMark == AppViewModel.RecordMark.SERIES -> ItvIcons.RecordSeries
                    recordMark == AppViewModel.RecordMark.ONE -> ItvIcons.Record
                    e.startMs > now && reminders.isNotEmpty() && vm.hasReminder(channel, e) -> ItvIcons.Bell
                    e.endMs <= now && vm.canCatchup(channel, e) -> ItvIcons.History
                    else -> null
                }
                ProgrammeRow(
                    channel, e, width,
                    now = if (e.isOn(now)) now else null,
                    past = e.endMs <= now,
                    icon = icon, recorded = recorded, logos = prefs.showLogos, sliding = sliding,
                    onFocus = { chosen.longValue = e.startMs },
                    onClick = { act(e) },
                    // Menu (≡) ou a tecla de gravar: gravar → a série → desmarcar (como no guia).
                    modifier = (if (asked?.let { it == e.startMs } ?: (e === shown[current])) Modifier.focusRequester(focus) else Modifier).onPreviewKeyEvent { k ->
                        val code = k.key.nativeKeyCode
                        val rec = (code == AndroidKeyEvent.KEYCODE_MENU || code == AndroidKeyEvent.KEYCODE_MEDIA_RECORD) && e.endMs > System.currentTimeMillis()
                        if (rec && k.type == KeyEventType.KeyUp) {
                            asked = e.startMs
                            onRecord(e)
                        }
                        rec
                    }.then(if (e.isOn(now)) Modifier.onSizeChanged { onTop.height = it.height } else Modifier),
                )
            }
        } }
    }
}

/** Onde pára a lista: o que está a dar (a linha grande) em cima, e os outros a um terço da altura, como nas outras listas da TV. */
@OptIn(ExperimentalFoundationApi::class)
private class NowOnTop : BringIntoViewSpec {
    /** A altura da linha grande. */
    var height = 0

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - if (size.roundToInt() == height) 0f else (containerSize * 0.3f).coerceAtMost(containerSize - size)
}

/** O dia do primeiro programa à vista (o que está a dar é de hoje, mesmo que tenha começado ontem). */
@Composable
private fun FirstDay(state: LazyListState, shown: List<EpgEntry>, now: Long) {
    val s = LocalStrings.current
    val day by remember(state, shown, now, s) {
        derivedStateOf { shown.getOrNull(state.firstVisibleItemIndex)?.let { dayLabel(s, if (it.isOn(now)) now else it.startMs, long = true) }.orEmpty() }
    }
    Text(day, Modifier.padding(start = 12.dp), color = ItvColors.TextFaint, style = MaterialTheme.typography.bodySmall, maxLines = 1)
}

/**
 * Um programa. Com [now] é o que está a dar: em grande, com a etiqueta, quanto falta, a linha do progresso e a descrição; os outros têm
 * a hora, o episódio e o género, e o título. Os que já acabaram ([past]) ficam esbatidos.
 * O foco lê-se só ao desenhar (menos o título, que anda se não couber): andar na lista não volta a compor as linhas.
 */
@Composable
private fun ProgrammeRow(
    channel: Channel, e: EpgEntry, panel: Dp, now: Long?, past: Boolean, icon: ImageVector?, recorded: Boolean, logos: Boolean, sliding: Boolean,
    onFocus: () -> Unit, onClick: () -> Unit, modifier: Modifier,
) {
    val s = LocalStrings.current
    val type = MaterialTheme.typography
    val accent = LocalAccent.current
    val focused = remember { mutableStateOf(false) }
    val dark = darkFocus(sliding)
    val ink = { if (dark && focused.value) Color.Black else ItvColors.Text }
    val dim = { ink().copy(alpha = 0.78f) }
    val faint = { ink().copy(alpha = 0.62f) }
    // No estilo Sombra a hora é branca, como o resto.
    val bright = if (Prefs.PanelStyles.isShadow(LocalPanelStyle.current)) ItvColors.Text else lerp(accent.start, Color.White, 0.5f)
    val lit = { if (dark && focused.value) Color.Black else bright }
    val info = e.info
    // Sem descrição, a linha grande fica mais baixa. Num painel estreito as imagens encolhem com ele, para o texto ter onde caber.
    val size = when {
        now == null -> SMALL
        info?.summary.isNullOrBlank() -> LOWER
        else -> LARGE
    } * (panel / (Prefs().panelWidth + WIDER).dp).coerceAtMost(1f)
    Row(
        modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused.value = it.isFocused
                if (it.isFocused) onFocus()
            }
            .rowPlate(sliding) { focused.value }
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .graphicsLayer {
                alpha = if (past) 0.55f else 1f
                // Cada desenho com a sua transparência, sem um ecrã à parte por linha.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .padding(start = 14.dp, end = 12.dp, top = if (now != null) 10.dp else 7.dp, bottom = if (now != null) 10.dp else 7.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp),
        verticalAlignment = if (now != null) Alignment.Top else Alignment.CenterVertically,
    ) {
        // Com a etiqueta no canto, o logótipo (sem imagem no guia) fica por baixo dela.
        val logo = if (now != null) Modifier.padding(top = 18.dp).fillMaxWidth(0.7f).fillMaxHeight(0.72f) else Modifier.fillMaxWidth(0.78f).fillMaxHeight(0.76f)
        ProgrammeTile(channel, info?.image, EpgInfoRules.isFilm(e), logos, Modifier.size(size, size * 9 / 16), logo) {
            if (now != null) Box(Modifier.align(Alignment.TopStart).padding(7.dp).background(GoatPalette.Live, ItvShapes.Side.Small).padding(horizontal = 7.dp, vertical = 2.dp)) {
                Text(s.now, color = Color.White, style = type.labelSmall, maxLines = 1)
            }
        }
        Column(Modifier.weight(1f)) {
            if (now != null) {
                BasicText(e.title, style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = ink)
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Times(e, now, type.bodySmall.tabular, dim, Modifier.weight(1f))
                    if (icon != null) Mark(icon) { if (recorded) GoatPalette.Live else lit() }
                }
                val done = e.progress(now)
                val brush = accent.brush
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                Spacer(
                    Modifier.padding(vertical = 7.dp).fillMaxWidth().height(3.dp).drawBehind {
                        val r = CornerRadius(this.size.height / 2)
                        drawRoundRect(ink().copy(alpha = 0.2f), cornerRadius = r)
                        val w = this.size.width * done
                        drawRoundRect(brush, Offset(if (rtl) this.size.width - w else 0f, 0f), Size(w, this.size.height), r)
                    },
                )
                info?.summary?.takeIf { it.isNotBlank() }?.let {
                    BasicText(it, style = type.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = dim)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    BasicText(formatTime(e.startMs), Modifier.alignByBaseline(), style = type.labelLarge.tabular, maxLines = 1, color = lit)
                    EpgInfoRules.line(info)?.let {
                        BasicText(it, Modifier.alignByBaseline(), style = type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = faint)
                    }
                }
                Title(e.title, type.titleSmall, focused, ink)
            }
        }
        if (now == null && icon != null) Mark(icon) { if (recorded) GoatPalette.Live else lit() }
    }
}

/** "06:00 – 06:30 · faltam 5 min"; o que falta passa para a linha de baixo quando não cabe ao lado (o texto em grande). */
@Composable
private fun Times(e: EpgEntry, now: Long, style: TextStyle, ink: () -> Color, modifier: Modifier) {
    val s = LocalStrings.current
    Layout(
        {
            BasicText("${formatTime(e.startMs)} – ${formatTime(e.endMs)}", style = style, maxLines = 1, color = ink)
            BasicText(" · ", style = style, maxLines = 1, color = ink)
            BasicText(s.minutesLeft(e.minutesLeft(now)), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ink)
        },
        modifier,
    ) { (time, dot, left), constraints ->
        val free = constraints.copy(minWidth = 0)
        val t = time.measure(free)
        val d = dot.measure(free)
        val l = left.measure(free)
        val fits = t.width + d.width + l.width <= constraints.maxWidth
        layout(constraints.maxWidth, if (fits) t.height else t.height + l.height) {
            t.placeRelative(0, 0)
            if (fits) d.placeRelative(t.width, 0)
            if (fits) l.placeRelative(t.width + d.width, 0) else l.placeRelative(0, t.height)
        }
    }
}

/** O título numa linha só: com o foco anda para o lado, se não couber (como nas outras listas). */
@Composable
private fun Title(text: String, style: TextStyle, focused: State<Boolean>, ink: () -> Color) {
    CompositionLocalProvider(LocalRowFocused provides focused.value) {
        BasicText(text, Modifier.padding(top = 3.dp).rowText(), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ink)
    }
}

/** O sinal de um programa: a gravar, com lembrete, ou que se pode ver outra vez. */
@Composable
private fun Mark(icon: ImageVector, tint: () -> Color) {
    val painter = rememberVectorPainter(icon)
    Spacer(Modifier.size(16.dp).drawBehind { with(painter) { draw(size, colorFilter = ColorFilter.tint(tint())) } })
}

/** A largura do painel ao lado de uma lista de canais com [list], sem passar da margem direita do ecrã (a lista larga, a interface em grande). */
@Composable
internal fun guidePanelWidth(list: Int): Dp {
    val screen = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return minOf((list + WIDER).dp, screen - LISTS_START - list.dp - PANEL_GAP - RIGHT_MARGIN)
}

/** Quanto o painel é mais largo do que a lista de canais, o espaço entre os dois e a margem que deixa à direita. */
private const val WIDER = 150
private val PANEL_GAP = 12.dp
private val RIGHT_MARGIN = 27.dp

/** As larguras das imagens (16:9): a do que está a dar, sem descrição, e a dos outros. */
private val LARGE = 192.dp
private val LOWER = 144.dp
private val SMALL = 104.dp

/** Quanto do que já passou se mostra (para o catch-up). */
private const val PAST_SHOWN_MS = 6 * 3600_000L
