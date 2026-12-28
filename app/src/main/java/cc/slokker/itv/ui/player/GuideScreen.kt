package cc.slokker.itv.ui.player

import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.theme.radius
import cc.slokker.itv.ui.glass.fadeEdgesHorizontal
import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.ui.input.key.nativeKeyCode
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import cc.slokker.itv.ui.common.ProgrammePicture
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.DayJump
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfo
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.ChannelLogo
import cc.slokker.itv.ui.common.ChannelNumber
import cc.slokker.itv.ui.common.KeyHint
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import cc.slokker.itv.ui.theme.GoatPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.util.lerp
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.minutesLeft
import androidx.compose.ui.graphics.drawscope.scale
import java.util.Calendar
import cc.slokker.itv.ui.theme.tabular
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.data.at
import cc.slokker.itv.data.isOn

/** Onde fica a pré-visualização do canal enquanto o guia está aberto (o vídeo encolhe para aqui). */
/** A informação do programa escolhido, entre os grupos e a grelha. */
private val HERO_HEIGHT = 118.dp
/** Altura do meio dessa informação (margem de cima + grupos + metade). */
private val HERO_CENTER = 20.dp + 40.dp + HERO_HEIGHT / 2

private val CHANNEL_COLUMN = 210.dp
private val ROW_HEIGHT = 44.dp
/** Espaço entre linhas (metade em cima, metade em baixo) e entre programas. */
private val ROW_GAP = 2.dp
private val CELL_GAP = 3.dp
private const val HALF_HOUR = 30 * 60_000L
/** Largura visível da grelha: 2 horas. */
private const val WINDOW_MS = 4 * HALF_HOUR
private const val PAGE_ROWS = 6
private const val HELD_HERO_DELAY_MS = 150L

/** Linhas já compostas fora do ecrã (as que vão entrar ao descer ou subir não se fazem no frame da tecla). */
@OptIn(ExperimentalFoundationApi::class)
private val GuideListCache = LazyLayoutCacheWindow(ahead = ROW_HEIGHT * 4, behind = ROW_HEIGHT * 3)

@OptIn(ExperimentalFoundationApi::class)
private fun guideListState(first: Int) = LazyListState(GuideListCache, first)

/**
 * O scroll das barras laterais (na TV, a linha com foco fica a 30% da altura e a lista desliza por baixo), mas com a
 * linha escolhida certa na 3.ª posição: a 30% ficava uma tira da linha de cima cortada por baixo da régua.
 */
@OptIn(ExperimentalFoundationApi::class)
private val GuideScrollSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - size * 2
}

/** Um bloco da grelha: um programa, ou um intervalo sem informação. */
private data class Slot(val entry: EpgEntry?, val start: Long, val end: Long)

/**
 * Guia de TV em grelha por cima do vídeo (que continua em ecrã inteiro, escurecido por trás): os grupos em cima,
 * o programa escolhido como no HUD, e canais nas linhas, horas nas colunas.
 * O foco é gerido à mão (linha + hora), como nos guias das boxes: andar para os lados segue os programas,
 * para cima/baixo mantém a hora. ↑ na primeira linha passa para o grupo (← → muda de grupo).
 * Manter ← ou → salta um dia, para a mesma hora ([DayJump]).
 * OK: em direto vê o canal; já passou e há arquivo vê em catch-up; ainda vai dar marca um lembrete.
 * Menu (≡) ou a tecla de gravar: gravar → gravar a série → desmarcar ([onRecord], ver AppViewModel.cycleRecording).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvGuide(
    vm: AppViewModel,
    playing: Channel,
    startGroup: String,
    onPlay: (Channel, String) -> Unit,
    onCatchup: (Channel, EpgEntry) -> Unit,
    onRecord: (Channel, EpgEntry) -> Unit = { _, _ -> },
    /** Com a imagem numa janela em cima (Definições → Aspeto): as cores; null = o guia clássico. */
    stage: StageColors? = null,
    /** Quanto a imagem já encolheu para a janela (0–1): o resto do guia aparece com ela. */
    stageProgress: () -> Float = { 1f },
    /** false enquanto desaparece (a fechar) ou com o PIN por cima: não recebe o foco; de volta a true, pede-o. */
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val version by vm.epgVersion.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    // As marcas de gravação (o ponto vermelho nos programas) mudam com as marcadas e as que estão a gravar.
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val recordingNow by vm.activeRecordings.collectAsStateWithLifecycle()
    val marks = remember(schedule, recordingNow) { java.util.Objects.hash(schedule, recordingNow.map { it.info.id }) }
    val content by vm.content.collectAsStateWithLifecycle()
    val data = content ?: return
    val now = rememberNow()

    val groups = remember(data, prefs) { vm.guideGroups() }
    var group by remember { mutableStateOf(groups.firstOrNull { it.id == startGroup }?.id ?: groups.firstOrNull()?.id ?: SpecialCategory.ALL) }
    val channels = remember(data, group, prefs.sort, prefs.hiddenGroups, prefs.hiddenChannels, prefs.channelOrder) { vm.channelsOf(group) }
    var row by remember(channels) { mutableIntStateOf(channels.indexOfFirst { it.key == playing.key }.coerceAtLeast(0)) }
    val opened = remember { System.currentTimeMillis() }
    var windowStart by remember { mutableLongStateOf(floorHalfHour(opened) - if (stage != null) HALF_HOUR else 0) }
    var focusTime by remember { mutableLongStateOf(opened) }
    var onHeader by remember { mutableStateOf(false) }
    // No topo, o botão de atualizar o guia (ao lado da hora): ↑ dos grupos, ou → no último grupo.
    var onRefresh by remember { mutableStateOf(false) }
    // Até onde o guia guarda programas (Definições → Guia).
    val minTime = floorHalfHour(opened - prefs.epgPastHours * 3600_000L)
    val maxTime = opened + prefs.epgFutureHours * 3600_000L
    val rowHeight = if (stage != null) STAGE_ROW_HEIGHT else ROW_HEIGHT
    val listState = remember { guideListState((row - 2).coerceAtLeast(0)) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(active) { if (active) focusWithRetry(focus) }

    fun entriesOf(ch: Channel) = vm.guideEntries(ch)

    /** O bloco na hora [t] da linha: o programa, ou o intervalo vazio até à meia hora seguinte. */
    fun slotAt(entries: List<EpgEntry>, t: Long): Slot {
        entries.at(t)?.let { return Slot(it, it.startMs, it.endMs) }
        val half = floorHalfHour(t)
        val prevEnd = entries.lastOrNull { it.endMs <= t }?.endMs ?: Long.MIN_VALUE
        val nextStart = entries.firstOrNull { it.startMs > t }?.startMs ?: Long.MAX_VALUE
        return Slot(null, maxOf(prevEnd, half), minOf(nextStart, half + HALF_HOUR))
    }

    val selectedChannel = channels.getOrNull(row)
    val selectedSlot = selectedChannel?.let { ch -> remember(ch, version, focusTime) { slotAt(entriesOf(ch), focusTime) } }

    // O programa em cima segue a escolha um frame depois (com a tecla segurada, só quando se para): o frame da tecla
    // fica só com a grelha e a placa começa a deslizar a tempo.
    val heroTarget = if (selectedChannel != null && selectedSlot != null) selectedChannel to selectedSlot else null
    var hero by remember { mutableStateOf(heroTarget) }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(heroTarget) {
        delay(if (held) HELD_HERO_DELAY_MS else 16)
        hero = heroTarget
    }
    val atNow = now in windowStart until windowStart + WINDOW_MS
    val tabs = remember(groups, data) { groups.map { it.id to it.name.ifBlank { data.categoryName(it.id) } } }

    val days = remember { DayJump() }

    /** Põe a grelha na hora [t], com um bocado do que vem antes quando a imagem está em cima. */
    fun showTime(t: Long) {
        windowStart = floorHalfHour(t) - if (stage != null) HALF_HOUR else 0
        focusTime = t
    }

    fun moveTo(slot: Slot) {
        focusTime = maxOf(slot.start, minTime)
        while (focusTime < windowStart) windowStart -= HALF_HOUR
        while (focusTime >= windowStart + WINDOW_MS) windowStart += HALF_HOUR
        // Ficar com o início do bloco visível, mas sem saltar a grelha para trás de mais.
        focusTime = maxOf(focusTime, windowStart)
    }

    fun act(ch: Channel, slot: Slot) {
        val e = slot.entry
        val t = System.currentTimeMillis()
        when {
            e == null || e.isOn(t) -> onPlay(ch, group)
            e.startMs > t -> vm.toggleReminder(ch, e)
            vm.canCatchup(ch, e) -> onCatchup(ch, e)
            else -> vm.showToast(s.noCatchup, NoticeMark.WARNING)
        }
    }

    // A lista anda como a das barras laterais: a linha escolhida pede para ser vista (mais abaixo, em cada linha) e
    // fica na 3.ª posição, com a lista a deslizar (GuideScrollSpec). Um salto de página para fora da vista vai lá direto.
    LaunchedEffect(row, channels) {
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == row }) listState.scrollToItem((row - 3).coerceAtLeast(0))
    }

    Box(
        modifier
            .fillMaxSize()
            .then(if (stage != null) Modifier.stageFadeIn(stageProgress) else Modifier.classicBackground())
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) {
                    held = false
                    return@onKeyEvent false
                }
                held = e.nativeKeyEvent.repeatCount > 0
                val ch = channels.getOrNull(row)
                val slot = selectedSlot
                when (e.key.nativeKeyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        when {
                            onHeader -> onRefresh = true
                            row == 0 -> onHeader = true
                            else -> row--
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        when {
                            onRefresh -> onRefresh = false
                            onHeader -> onHeader = false
                            else -> row = (row + 1).coerceAtMost(channels.lastIndex.coerceAtLeast(0))
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val forward = e.key.nativeKeyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
                        if (onRefresh) {
                            if (!forward) onRefresh = false
                        } else if (onHeader) {
                            val i = groups.indexOfFirst { it.id == group }
                            if (forward && i == groups.lastIndex) {
                                onRefresh = true
                            } else if (groups.isNotEmpty()) {
                                group = groups[(i + if (forward) 1 else -1).mod(groups.size)].id
                                row = 0
                            }
                        } else if (ch != null && slot != null && e.nativeKeyEvent.repeatCount > 0) {
                            days.held(forward, e.nativeKeyEvent.eventTime, minTime, maxTime)?.let(::showTime)
                        } else if (ch != null && slot != null) {
                            days.press(focusTime, e.nativeKeyEvent.eventTime)
                            val entries = entriesOf(ch)
                            if (forward) {
                                if (slot.end < maxTime) moveTo(slotAt(entries, slot.end))
                            } else {
                                // Um programa que começa antes da grelha: primeiro mostra-se o início dele.
                                if (slot.start < windowStart && windowStart > minTime) {
                                    windowStart -= HALF_HOUR
                                    focusTime = maxOf(slot.start, windowStart)
                                } else if (slot.start - 1 >= minTime) {
                                    moveTo(slotAt(entries, slot.start - 1))
                                }
                            }
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (onRefresh) {
                            if (e.nativeKeyEvent.repeatCount == 0) vm.refreshEpg()
                        } else if (!onHeader && ch != null && slot != null) {
                            act(ch, slot)
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.KEYCODE_MEDIA_RECORD -> {
                        val e2 = slot?.entry
                        if (!onHeader && ch != null && e2 != null && vm.canRecord(ch, e2)) onRecord(ch, e2)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP -> {
                        row = (row - PAGE_ROWS).coerceAtLeast(0); true
                    }
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN -> {
                        row = (row + PAGE_ROWS).coerceAtMost(channels.lastIndex.coerceAtLeast(0)); true
                    }
                    // Volta à hora atual.
                    AndroidKeyEvent.KEYCODE_INFO, AndroidKeyEvent.KEYCODE_0 -> {
                        showTime(System.currentTimeMillis())
                        true
                    }
                    else -> false
                }
            }
            .then(if (stage == null) Modifier.padding(horizontal = 28.dp, vertical = 20.dp) else Modifier),
    ) {
        val tabsRow: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GroupTabs(tabs, group, onHeader && !onRefresh, Modifier.weight(1f))
                // Sem este espaço, o último separador ficava encostado ao relógio (com muitos grupos, no Modo TV Pro).
                Spacer(Modifier.width(24.dp))
                RefreshPill(s.refreshEpg, focused = onRefresh)
                Spacer(Modifier.width(16.dp))
                Text(formatTime(now), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, shadow = TextShadow).tabular)
            }
        }
        val grid: @Composable (Modifier) -> Unit = { gridModifier ->
            BoxWithConstraints(gridModifier) {
                val timelineWidth = maxWidth - CHANNEL_COLUMN
                val dpPerMs = timelineWidth.value / WINDOW_MS
                fun x(t: Long): Dp = ((t - windowStart) * dpPerMs).dp
                // Linha da hora atual (a etiqueta com a hora fica na régua).
                if (stage != null && now in windowStart until windowStart + WINDOW_MS) {
                    Spacer(Modifier.matchParentSize().graphicsLayer().stageNowLine(listState) { CHANNEL_COLUMN + x(now) })
                } else if (now in windowStart until windowStart + WINDOW_MS) {
                    Box(
                        Modifier
                            .offset(x = CHANNEL_COLUMN + x(now) - 1.dp, y = RULER_HEIGHT)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(GoatPalette.Live.copy(alpha = 0.9f)),
                    )
                }
                // A placa branca do programa escolhido desliza de bloco em bloco (de linha em linha também).
                val density = LocalDensity.current
                val plateTarget: () -> Rect? = target@{
                    val slot = selectedSlot
                    if (onHeader || slot == null) return@target null
                    val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == row } ?: return@target null
                    with(density) {
                        val start = maxOf(slot.start, windowStart)
                        val end = minOf(slot.end, windowStart + WINDOW_MS)
                        val left = CHANNEL_COLUMN.toPx() + x(start).toPx()
                        val right = CHANNEL_COLUMN.toPx() + x(end).toPx() - CELL_GAP.toPx()
                        val top = RULER_HEIGHT.toPx() + item.offset + ROW_GAP.toPx()
                        Rect(left, top, right, top + item.size - ROW_GAP.toPx() * 2)
                    }
                }
                // A placa e a grelha em camadas próprias: a placa mexe-se em cada frame da animação sem obrigar a
                // redesenhar os textos das linhas todas.
                Spacer(Modifier.matchParentSize().graphicsLayer().guidePlate(plateTarget))
                Column(Modifier.graphicsLayer()) {
                    TimeRuler(windowStart, timelineWidth, now, s, stage != null)
                    CompositionLocalProvider(LocalBringIntoViewSpec provides GuideScrollSpec) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(channels, key = { _, ch -> ch.uid }) { index, ch ->
                                val entries = remember(ch, version) { entriesOf(ch) }
                                // Canais sem guia completo: pede o EPG curto quando a linha aparece.
                                LaunchedEffect(ch.key) {
                                    if (entries.isEmpty()) {
                                        kotlinx.coroutines.delay(300)
                                        vm.epgFor(ch)
                                    }
                                }
                                val bring = remember { BringIntoViewRequester() }
                                if (index == row && !onHeader) LaunchedEffect(Unit) { bring.bringIntoView() }
                                GuideRow(
                                    modifier = Modifier.bringIntoViewRequester(bring),
                                    vm = vm,
                                    height = rowHeight,
                                    stage = stage,
                                    channel = ch,
                                    entries = entries,
                                    selectedSlot = if (index == row && !onHeader) selectedSlot else null,
                                    isPlaying = ch.key == playing.key,
                                    locked = content?.playlist?.id?.let { prefs.isChannelLocked(it, ch.key) } == true,
                                    windowStart = windowStart,
                                    timelineWidth = timelineWidth,
                                    now = now,
                                    showNumbers = prefs.showNumbers,
                                    showLogos = prefs.showLogos,
                                    reminders = reminders.size * 1_000 + marks,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (stage != null) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val top = maxHeight * STAGE_TOP
                val heroWidth = maxWidth * STAGE_VIDEO.x
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.width(heroWidth).height(top).padding(start = 36.dp, top = 22.dp, end = 28.dp, bottom = 14.dp)) {
                        val shown = hero
                        if (shown != null) {
                            StageHero(vm, s, shown.first, shown.second, now, atNow, onHeader, prefs.showLogos, prefs.showNumbers, marks, onRefresh)
                        } else {
                            Text(s.noChannelsInGroup, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Box(Modifier.padding(start = 28.dp, end = 36.dp, top = 10.dp)) { tabsRow() }
                    grid(Modifier.fillMaxWidth().weight(1f).padding(start = 28.dp, end = 28.dp, bottom = 6.dp))
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                tabsRow()
            Box(Modifier.fillMaxWidth().height(HERO_HEIGHT).padding(start = 20.dp, bottom = 10.dp), contentAlignment = Alignment.BottomStart) {
                val shown = hero
                if (shown != null) {
                    GuideHero(vm, s, shown.first, shown.second, now, atNow, onHeader, prefs.showLogos, prefs.showNumbers, marks, onRefresh)
                } else {
                    Text(s.noChannelsInGroup, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyLarge)
                }
            }
                grid(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

/** O fundo do guia clássico: o vídeo escurecido, mais do lado do logótipo e do programa (o vídeo aí é claro). */
private fun Modifier.classicBackground() = background(GuideScrim).drawBehind {

                // O lado do logótipo e do programa, escurecido como o canto do zapping (o vídeo aí é claro).
                val center = Offset(0f, HERO_CENTER.toPx())
                val ry = HERO_HEIGHT.toPx() * 1.5f
                scale(scaleX = size.width * 0.55f / ry, scaleY = 1f, pivot = center) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color.Black.copy(alpha = 0.6f),
                            0.45f to Color.Black.copy(alpha = 0.35f),
                            0.75f to Color.Black.copy(alpha = 0.1f),
                            1f to Color.Transparent,
                            center = center,
                            radius = ry,
                        ),
                        radius = ry,
                        center = center,
                    )
                }
}


/** Escurecido do guia: o vídeo vê-se em cima (por trás dos grupos e do programa) e quase nada por trás da grelha. */
private val GuideScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.55f),
    0.12f to Color.Black.copy(alpha = 0.15f),
    0.24f to Color.Black.copy(alpha = 0.3f),
    0.38f to Color.Black.copy(alpha = 0.8f),
    0.52f to Color.Black.copy(alpha = 0.9f),
    1f to Color.Black.copy(alpha = 0.95f),
)

private val RULER_HEIGHT = 30.dp

/**
 * A placa do bloco escolhido, a deslizar até [target], por trás dos blocos (o texto do escolhido já é escuro). Em
 * "diferença" por cima obrigava a desenhar a grelha toda numa camada à parte em cada frame: na SHIELD, com o vídeo
 * em ecrã inteiro por trás, isso fazia saltar frames.
 */
@Composable
private fun Modifier.guidePlate(target: () -> Rect?): Modifier {
    val current by rememberUpdatedState(target)
    val left = remember { Animatable(0f) }
    val top = remember { Animatable(0f) }
    val right = remember { Animatable(0f) }
    val bottom = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { current() }.collect { r ->
            if (r == null) {
                shown = false
                return@collect
            }
            if (!shown) {
                // Aparece já no sítio (ao abrir, ou ao voltar dos grupos).
                left.snapTo(r.left); top.snapTo(r.top); right.snapTo(r.right); bottom.snapTo(r.bottom)
                shown = true
            } else {
                launch { left.animateTo(r.left, PlateSpring) }
                launch { top.animateTo(r.top, PlateSpring) }
                launch { right.animateTo(r.right, PlateSpring) }
                launch { bottom.animateTo(r.bottom, PlateSpring) }
            }
        }
    }
    return drawBehind {
        if (!shown) return@drawBehind
        val plate = Size(right.value - left.value, bottom.value - top.value)
        drawRoundRect(Color.White, Offset(left.value, top.value), plate, CornerRadius(ItvShapes.Side.Cell.radius(plate, this)))
    }
}

private val PlateSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/** Os grupos em separadores; com foco (↑ na primeira linha) o atual fica branco e ← → mudam. */
@Composable
private fun GroupTabs(groups: List<Pair<String, String>>, selected: String, focused: Boolean, modifier: Modifier) {
    val state = rememberLazyListState()
    val index = groups.indexOfFirst { it.first == selected }
    LaunchedEffect(index) { if (index >= 0) state.animateScrollToItem((index - 1).coerceAtLeast(0)) }
    LazyRow(state = state, modifier = modifier.fadeEdgesHorizontal(state), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(groups, key = { it.first }) { (id, name) ->
            val on = id == selected
            Text(
                name,
                maxLines = 1,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    on && focused -> Color.Black
                    on -> ItvColors.Text
                    else -> ItvColors.TextDim
                },
                modifier = Modifier
                    .clip(ItvShapes.Capsule)
                    .background(
                        when {
                            on && focused -> Color.White
                            on -> Color.White.copy(alpha = 0.14f)
                            else -> Color.Transparent
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

/** Atualizar o guia, ao lado da hora: só o ícone; com o foco, também o nome (como os grupos, placa branca). */
@Composable
private fun RefreshPill(label: String, focused: Boolean) {
    val color = if (focused) Color.Black else ItvColors.TextDim
    Row(
        Modifier
            .clip(ItvShapes.Capsule)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.10f))
            .padding(horizontal = if (focused) 14.dp else 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ItvIcons.Refresh, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        if (focused) {
            Spacer(Modifier.width(8.dp))
            Text(label, maxLines = 1, color = color, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
        }
    }
}

/** O programa escolhido, como no HUD: logótipo, canal, título, horas (e o que falta, se está a dar) e o que o OK faz. */
@Composable
private fun GuideHero(vm: AppViewModel, s: Strings, channel: Channel, slot: Slot, now: Long, atNow: Boolean, onHeader: Boolean, showLogos: Boolean, showNumbers: Boolean, marks: Int, onRefresh: Boolean = false) {
    val e = slot.entry
    val live = e == null || e.isOn(now)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        if (showLogos) {
            HudLogo(channel, Modifier.size(width = 104.dp, height = 60.dp))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            ChannelLine(channel, showNumber = showNumbers, style = MaterialTheme.typography.labelMedium)
            Text(
                e?.title ?: s.noGuideInfo,
                style = MaterialTheme.typography.headlineSmall.copy(shadow = TextShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 2.dp),
            )
            if (e != null && live) {
                ProgrammeTimes(e, now)
            } else if (e != null) {
                Text(
                    "${dayLabel(s, e.startMs)} ${formatTime(e.startMs)} — ${formatTime(e.endMs)}  ·  ${s.minutes(((e.endMs - e.startMs) / 60_000).toInt())}",
                    style = MaterialTheme.typography.bodySmall.copy(shadow = TextShadow),
                    color = ItvColors.TextDim,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(8.dp))
            GuideHints(vm, s, channel, e, live, now, atNow, onHeader, marks, onRefresh)
        }
        // O que o guia diz do programa (episódio, género, descrição, imagem), à direita, onde há espaço.
        val info = e?.info
        if (info != null && !onHeader) {
            Spacer(Modifier.width(24.dp))
            ProgrammeDetails(e, info, Modifier.width(440.dp).padding(end = 20.dp))
        }
    }
}

/** O que as teclas fazem no programa escolhido. Numa só linha: uma dica que não caiba (línguas com palavras longas) não aparece, em vez de ficar espremida. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuideHints(vm: AppViewModel, s: Strings, channel: Channel, e: EpgEntry?, live: Boolean, now: Long, atNow: Boolean, onHeader: Boolean, marks: Int, onRefresh: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), itemVerticalAlignment = Alignment.CenterVertically, maxLines = 1) {
        when {
            onRefresh -> KeyHint("OK", s.refreshEpgSub)
            // ↑ chega logo ao botão de atualizar, por muitos grupos que haja.
            onHeader -> {
                KeyHint("← →", s.changeGroup)
                KeyHint("↑", s.refreshEpg)
            }
            live -> KeyHint("OK", s.watch)
            e!!.startMs > now -> KeyHint("OK", if (vm.hasReminder(channel, e)) s.removeReminder else s.setReminder)
            vm.canCatchup(channel, e) -> KeyHint("OK", s.watchCatchup)
            else -> Text(s.noCatchup, color = ItvColors.TextFaint, style = MaterialTheme.typography.bodyMedium)
        }
        // Gravar (o que ainda não acabou, ou o que já deu e o servidor tem): o que o Menu faz a seguir.
        if (!onHeader && e != null && vm.canRecord(channel, e)) {
            val mark = remember(e, marks) { vm.recordMark(channel, e) }
            KeyHint(
                "≡",
                when (mark) {
                    AppViewModel.RecordMark.NONE -> s.record
                    AppViewModel.RecordMark.ONE -> if (e.endMs > now) s.recordSeries else s.cancelRecording
                    AppViewModel.RecordMark.SERIES -> s.cancelRecording
                },
            )
        }
        if (!onHeader && !atNow) KeyHint("0", s.backToNow)
        if (!onHeader) KeyHint(s.holdSides, s.changeDay)
    }
}

/** O programa escolhido no guia com a imagem em cima, à esquerda da janela do vídeo. */
@Composable
private fun StageHero(vm: AppViewModel, s: Strings, channel: Channel, slot: Slot, now: Long, atNow: Boolean, onHeader: Boolean, showLogos: Boolean, showNumbers: Boolean, marks: Int, onRefresh: Boolean) {
    val e = slot.entry
    val live = e == null || e.isOn(now)
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showLogos) {
                HudLogo(channel, Modifier.size(width = 52.dp, height = 32.dp))
                Spacer(Modifier.width(12.dp))
            }
            ChannelLine(channel, showNumber = showNumbers)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            e?.title ?: s.noGuideInfo,
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (e != null) {
            val times = if (live) {
                "${formatTime(e.startMs)} — ${formatTime(e.endMs)}  ·  ${s.minutesLeft(e.minutesLeft(now))}"
            } else {
                "${dayLabel(s, e.startMs)} ${formatTime(e.startMs)} — ${formatTime(e.endMs)}  ·  ${s.minutes(((e.endMs - e.startMs) / 60_000).toInt())}"
            }
            Text(
                listOfNotNull(times, e.info?.let(EpgInfoRules::line)).joinToString("  ·  "),
                style = MaterialTheme.typography.bodyMedium.tabular,
                color = ItvColors.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        // A descrição fica com o espaço que sobrar entre as horas e as teclas.
        Box(Modifier.weight(1f).padding(top = 6.dp)) {
            e?.info?.summary?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        GuideHints(vm, s, channel, e, live, now, atNow, onHeader, marks, onRefresh)
    }
}

/** Os detalhes de um programa no cimo do guia: a imagem (se houver e se se conseguir ir buscar) e, ao lado, o episódio · género e a descrição. */
@Composable
private fun ProgrammeDetails(entry: EpgEntry, info: EpgInfo, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        info.image?.let { url ->
            var there by remember(url) { mutableStateOf(true) }
            if (there) {
                ProgrammePicture(
                    url, EpgInfoRules.isFilm(entry), Modifier.size(width = 128.dp, height = 72.dp).clip(ItvShapes.Side.Picture),
                    onError = { there = false },
                )
                Spacer(Modifier.width(12.dp))
            }
        }
        Column {
            EpgInfoRules.line(info)?.let {
                Text(it, style = MaterialTheme.typography.labelMedium.copy(shadow = TextShadow), color = ItvColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            info.summary?.let {
                Text(it, style = MaterialTheme.typography.bodySmall.copy(shadow = TextShadow), color = ItvColors.TextDim, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TimeRuler(windowStart: Long, timelineWidth: Dp, now: Long, s: Strings, dot: Boolean = false) {
    Row(Modifier.fillMaxWidth().height(RULER_HEIGHT)) {
        Box(Modifier.width(CHANNEL_COLUMN).fillMaxHeight().padding(start = 16.dp), contentAlignment = Alignment.CenterStart) {
            // Noutro dia, o nome dele vê-se bem: a grelha é igual em todos.
            val day = dayLabel(s, windowStart)
            Text(day, style = MaterialTheme.typography.labelLarge, color = if (day == s.today) ItvColors.TextDim else ItvColors.Text)
        }
        Box(Modifier.width(timelineWidth).fillMaxHeight()) {
            val step = timelineWidth / 4
            val nowX = timelineWidth * ((now - windowStart).toFloat() / WINDOW_MS)
            val showNow = now in windowStart until windowStart + WINDOW_MS
            for (i in 0 until 4) {
                // A hora que fica por baixo da etiqueta vermelha não se mostra.
                if (showNow && !dot && (step * i + 24.dp - nowX).value.let { kotlin.math.abs(it) } < 60f) continue
                Text(
                    formatTime(windowStart + i * HALF_HOUR),
                    style = MaterialTheme.typography.labelLarge.tabular,
                    color = ItvColors.TextDim,
                    modifier = Modifier.offset(x = step * i + 6.dp).align(Alignment.CenterStart),
                )
            }
            // A hora atual, numa etiqueta por cima da linha vermelha.
            if (!dot && now in windowStart until windowStart + WINDOW_MS) {
                val x = timelineWidth * ((now - windowStart).toFloat() / WINDOW_MS)
                Text(
                    formatTime(now),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold).tabular,
                    color = Color(0xFF0B0B0B),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .layout { measurable, constraints ->
                            val p = measurable.measure(constraints)
                            layout(p.width, p.height) { p.place(x.roundToPx() - p.width / 2, 0) }
                        }
                        .clip(ItvShapes.Side.Small)
                        .background(GoatPalette.Live)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun GuideRow(
    vm: AppViewModel,
    height: Dp,
    stage: StageColors?,
    channel: Channel,
    entries: List<EpgEntry>,
    selectedSlot: Slot?,
    isPlaying: Boolean,
    /** O canal pede o PIN para abrir (o cadeado ao lado do nome). */
    locked: Boolean,
    windowStart: Long,
    timelineWidth: Dp,
    now: Long,
    showNumbers: Boolean,
    showLogos: Boolean,
    /** Só para voltar a ver os ícones quando os lembretes mudam. */
    reminders: Int,
    modifier: Modifier = Modifier,
) {
    val rowSelected = selectedSlot != null
    Row(modifier.fillMaxWidth().height(height).padding(vertical = ROW_GAP)) {
        Row(
            Modifier
                .width(CHANNEL_COLUMN)
                .fillMaxHeight()
                .padding(end = 8.dp)
                .clip(ItvShapes.Side.Cell)
                .background(if (rowSelected) Color.White.copy(alpha = stage?.selected ?: 0.08f) else Color.Transparent)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showNumbers) {
                ChannelNumber(channel.num, 34.dp, ItvColors.TextDim)
            }
            if (showLogos) {
                ChannelLogo(channel, 28.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                channel.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (rowSelected) FontWeight.SemiBold else FontWeight.Normal),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (locked) {
                Spacer(Modifier.width(8.dp))
                Icon(ItvIcons.Lock, null, modifier = Modifier.size(13.dp), tint = ItvColors.TextDim)
            }
            // O canal a dar: o ponto de "em direto".
            if (isPlaying) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(7.dp).clip(ItvShapes.Capsule).background(GoatPalette.Live))
            }
        }
        GuideTimeline(vm, channel, entries, selectedSlot, windowStart, now, reminders, stage, Modifier.width(timelineWidth).fillMaxHeight())
    }
}

/** Um bloco da linha do tempo: um programa, ou um espaço sem informação. */
private class Cell(
    val title: String,
    /** A hora de início a mostrar por baixo do título (null se o programa começou antes da grelha). */
    val startMs: Long?,
    val start: Long,
    val end: Long,
    val past: Boolean,
    val live: Boolean,
    val selected: Boolean,
    val icon: Int,
    /** O programa inteiro (para a barra do que está a dar). */
    val entryStart: Long? = null,
    val entryEnd: Long = 0,
)

private const val ICON_NONE = 0
private const val ICON_BELL = 1
private const val ICON_HISTORY = 2
private const val ICON_REC = 3

/**
 * Os programas de um canal na janela visível, desenhados num só Canvas (o texto medido com cache). Antes era
 * uma Row com duas linhas de texto por programa: ao andar no guia, compor e medir dezenas de nós por linha
 * fazia saltar frames na SHIELD.
 */
@Composable
private fun GuideTimeline(
    vm: AppViewModel,
    channel: Channel,
    entries: List<EpgEntry>,
    selectedSlot: Slot?,
    windowStart: Long,
    now: Long,
    reminders: Int,
    stage: StageColors?,
    modifier: Modifier,
) {
    val noInfo = LocalStrings.current.noGuideInfo
    val windowEnd = windowStart + WINDOW_MS
    val cells = remember(entries, selectedSlot, windowStart, now / 60_000, reminders) {
        buildList {
            val visible = entries.filter { it.endMs > windowStart && it.startMs < windowEnd }
            if (visible.isEmpty() && selectedSlot?.entry == null) {
                add(Cell(noInfo, null, windowStart, windowEnd, past = false, live = false, selected = false, icon = ICON_NONE))
            }
            for (e in visible) {
                val past = e.endMs <= now
                val icon = when {
                    vm.recordMark(channel, e) != AppViewModel.RecordMark.NONE -> ICON_REC
                    e.startMs > now && vm.hasReminder(channel, e) -> ICON_BELL
                    past && vm.canCatchup(channel, e) -> ICON_HISTORY
                    else -> ICON_NONE
                }
                add(
                    Cell(
                        e.title, e.startMs.takeIf { it >= windowStart }, maxOf(e.startMs, windowStart), minOf(e.endMs, windowEnd),
                        past, live = e.isOn(now), selected = selectedSlot?.entry == e, icon = icon,
                        entryStart = e.startMs, entryEnd = e.endMs,
                    ),
                )
            }
            // Bloco vazio escolhido (sem informação nessa hora).
            if (selectedSlot != null && selectedSlot.entry == null) {
                add(Cell(noInfo, null, maxOf(selectedSlot.start, windowStart), minOf(selectedSlot.end, windowEnd), past = false, live = false, selected = true, icon = ICON_NONE))
            }
        }
    }
    val measurer = rememberTextMeasurer(cacheSize = TEXT_CACHE)
    val title = MaterialTheme.typography.bodyMedium
    val titleSelected = title.copy(fontWeight = FontWeight.SemiBold)
    val time = MaterialTheme.typography.labelSmall.tabular
    val bell = rememberVectorPainter(ItvIcons.Bell)
    val rec = rememberVectorPainter(ItvIcons.Record)
    val history = rememberVectorPainter(ItvIcons.History)
    val accent = LocalAccent.current.brush
    Canvas(modifier) {
        val pxPerMs = size.width / WINDOW_MS
        val gap = CELL_GAP.toPx()
        val pad = 8.dp.toPx()
        val iconSize = 14.dp.toPx()
        for (c in cells) {
            val left = (c.start - windowStart) * pxPerMs
            val width = (c.end - c.start) * pxPerMs - gap
            if (width < 4.dp.toPx()) continue
            // O escolhido não tem fundo aqui: é a placa branca que desliza por trás da grelha.
            if (!c.selected) drawRoundRect(
                when {
                    stage != null -> Color.White.copy(alpha = if (c.past) stage.past else stage.cell)
                    c.live -> Color.White.copy(alpha = 0.1f)
                    c.past -> Color.White.copy(alpha = 0.025f)
                    else -> Color.White.copy(alpha = 0.06f)
                },
                Offset(left, 0f),
                Size(width, size.height),
                CornerRadius(ItvShapes.Side.Cell.radius(Size(width, size.height), this)),
            )
            // O que está a dar: quanto já passou, numa barra fina em baixo.
            if (stage == null && c.live && !c.selected && c.entryStart != null) {
                val barY = size.height - 6.dp.toPx()
                val barW = width - pad * 2
                val p = ((now - c.entryStart).toFloat() / (c.entryEnd - c.entryStart)).coerceIn(0f, 1f)
                val barH = 2.dp.toPx()
                drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(left + pad, barY), Size(barW, barH), CornerRadius(barH / 2))
                drawRoundRect(accent, Offset(left + pad, barY), Size(barW * p, barH), CornerRadius(barH / 2))
            }
            val ink = when {
                c.selected -> Color.Black
                c.past -> ItvColors.TextFaint
                else -> ItvColors.Text
            }
            var x = left + pad
            val painter = when (c.icon) {
                ICON_BELL -> bell
                ICON_HISTORY -> history
                ICON_REC -> rec
                else -> null
            }
            if (painter != null && width > 40.dp.toPx()) {
                val tint = when {
                    c.icon == ICON_REC -> GoatPalette.Live
                    c.selected -> Color.Black
                    else -> ItvColors.TextDim
                }
                translate(x, (size.height - iconSize) / 2) {
                    with(painter) { draw(Size(iconSize, iconSize), colorFilter = ColorFilter.tint(tint)) }
                }
                x += iconSize + 6.dp.toPx()
            }
            val maxWidth = (left + width - pad - x).toInt()
            if (maxWidth <= 0) continue
            val titleLayout = measurer.measure(
                c.title,
                (if (c.selected) titleSelected else title).copy(color = ink),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                constraints = Constraints(maxWidth = maxWidth),
            )
            // No que está a dar a barra já diz onde vai: a hora de início sairia por cima dela.
            val timeLayout = if (stage == null && c.startMs != null && !c.live && width > 90.dp.toPx()) {
                measurer.measure(
                    formatTime(c.startMs),
                    time.copy(
                        color = when {
                            c.selected -> Color.Black.copy(alpha = 0.6f)
                            c.past -> ItvColors.TextFaint.copy(alpha = 0.45f)
                            else -> ItvColors.TextFaint
                        },
                    ),
                    maxLines = 1,
                    constraints = Constraints(maxWidth = maxWidth),
                )
            } else {
                null
            }
            val textHeight = titleLayout.size.height + (timeLayout?.size?.height ?: 0)
            val top = (size.height - textHeight) / 2
            drawText(titleLayout, topLeft = Offset(x, top))
            if (timeLayout != null) drawText(timeLayout, topLeft = Offset(x, top + titleLayout.size.height))
        }
    }
}

/** Textos medidos guardados (títulos e horas das linhas à vista e das que acabaram de sair). */
private const val TEXT_CACHE = 256

private fun floorHalfHour(t: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = t }
    c.set(Calendar.MINUTE, if (c.get(Calendar.MINUTE) < 30) 0 else 30)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

// ---- O guia com a imagem em cima ----

/** As cores do guia com a imagem em cima: o fundo de cima, o painel da grelha e o branco (alfa) dos blocos. */
internal class StageColors(val top: Color, val sheet: Color, val edge: Color, val cell: Float, val past: Float, val selected: Float) {
    companion object {
        private val Black = StageColors(Color.Black, Color(0xFF0B0B0B), Color(0xFF1C1C1C), 0.075f, 0.033f, 0.13f)
        private val Grey = StageColors(Color(0xFF262626), Color(0xFF303030), Color(0xFF3D3D3D), 0.087f, 0.04f, 0.165f)

        /** null = o guia clássico. */
        fun of(prefs: Prefs) = when {
            prefs.guideStyle != Prefs.GuideStyles.STAGE -> null
            prefs.guideColor == Prefs.GuideColors.GREY -> Grey
            else -> Black
        }
    }
}

/** Onde fica o vídeo (em frações do ecrã) com este guia aberto. */
internal val STAGE_VIDEO = TileRect(0.59375f, 40f / 1080, 0.375f, 0.375f)
/** Onde começa o painel da grelha (fração da altura). */
private const val STAGE_TOP = 470f / 1080
private val STAGE_ROW_HEIGHT = 38.dp

internal const val STAGE_TRANSITION_MS = 320

/** O vídeo entre o ecrã inteiro (0) e a janela (1), só por transformação. */
internal fun Modifier.stageFit(progress: () -> Float) = graphicsLayer {
    val p = progress()
    val s = lerp(1f, STAGE_VIDEO.w, p)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = s
    scaleY = s
    translationX = size.width * STAGE_VIDEO.x * p
    translationY = size.height * STAGE_VIDEO.y * p
}

/** Os textos e a grelha aparecem na segunda parte da transição (com a imagem ainda grande tapavam-na). */
private fun Modifier.stageFadeIn(progress: () -> Float) = graphicsLayer {
    compositingStrategy = CompositingStrategy.ModulateAlpha
    alpha = ((progress() - 0.6f) / 0.4f).coerceIn(0f, 1f)
}

/** Os dois fundos lisos à volta do vídeo (que está por trás da janela): o buraco acompanha-o enquanto encolhe. */
internal fun Modifier.stageBackdrop(c: StageColors, progress: () -> Float): Modifier {
    val hole = Path()
    return drawBehind {
        val p = progress()
        val s = lerp(1f, STAGE_VIDEO.w, p)
        val left = size.width * STAGE_VIDEO.x * p
        val top = size.height * STAGE_VIDEO.y * p
        hole.rewind()
        hole.addRoundRect(RoundRect(Rect(left, top, left + size.width * s, top + size.height * s), CornerRadius(ItvShapes.Side.Pip.radius(size * s, this) * p)))
        val edge = size.height * STAGE_TOP
        clipPath(hole, ClipOp.Difference) {
            drawRect(c.top, Offset.Zero, Size(size.width, edge))
            drawRect(c.sheet, Offset(0f, edge), Size(size.width, size.height - edge))
            drawRect(c.edge, Offset(0f, edge), Size(size.width, 1.dp.toPx()))
        }
    }
}

/** A linha da hora atual, inteira até à última linha, por trás dos blocos (translúcidos) e dos títulos; com um ponto no cimo. */
private fun Modifier.stageNowLine(list: LazyListState, x: () -> Dp) = drawBehind {
    val cx = x().toPx()
    val w = 1.5.dp.toPx()
    val ruler = RULER_HEIGHT.toPx()
    val gap = ROW_GAP.toPx()
    drawCircle(GoatPalette.Live, 3.dp.toPx(), Offset(cx, ruler - 4.dp.toPx()))
    drawRect(GoatPalette.Live, Offset(cx - w / 2, ruler - 4.dp.toPx()), Size(w, 4.dp.toPx()))
    val last = list.layoutInfo.visibleItemsInfo.lastOrNull() ?: return@drawBehind
    val bottom = minOf(ruler + last.offset + last.size - gap, size.height)
    drawRect(GoatPalette.Live, Offset(cx - w / 2, ruler), Size(w, bottom - ruler))
}
