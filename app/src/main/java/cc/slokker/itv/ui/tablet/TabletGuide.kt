package cc.slokker.itv.ui.tablet

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Category
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.isOn
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalOnPlayed
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.launch
import java.util.TimeZone

/**
 * A altura da barra do programa tocado, em baixo no guia: o mini-leitor sobe outro tanto. Não conta com a barra de navegação
 * do sistema, que fica por baixo dela.
 */
internal val GUIDE_BAR_HEIGHT = 128.dp

/**
 * O guia em grelha: os canais à esquerda, as horas em cima, e desliza para todos os lados (PadGuide no iPad).
 * [current]: o canal a dar. [narrow]: o tablet ao alto. [bottomSpace]: o que o mini-leitor tapa em baixo.
 * [onBar]: a barra do programa tocado abriu ou fechou. [onEpg]: o guia de um canal só (manter o dedo no canal).
 *
 * Trata das barras do sistema, de cima e de baixo, conforme o sítio da janela onde a põem.
 */
@Composable
internal fun TabletGuide(vm: AppViewModel, current: Channel, narrow: Boolean, bottomSpace: Dp, onBar: (Boolean) -> Unit, onEpg: (Channel) -> Unit) {
    val content by vm.content.collectAsStateWithLifecycle()
    val data = content ?: return
    // As linhas têm altura certa: com a letra do sistema muito grande, o texto saía delas.
    val density = LocalDensity.current
    val limited = remember(density) { Density(density.density, density.fontScale.coerceAtMost(MAX_FONT_SCALE)) }
    CompositionLocalProvider(LocalDensity provides limited) {
        val column = if (LocalDesktop.current == null) (if (narrow) 154.dp else 218.dp) else if (narrow) 216.dp else 262.dp
        GuidePage(vm, data, current, column, bottomSpace, onBar, onEpg)
    }
}

@Composable
private fun GuidePage(vm: AppViewModel, data: PlaylistContent, current: Channel, column: Dp, bottomSpace: Dp, onBar: (Boolean) -> Unit, onEpg: (Channel) -> Unit) {
    val s = LocalStrings.current
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val selected by vm.selectedCategory.collectAsStateWithLifecycle()
    // Onde se ficou da última vez que se esteve no guia desta lista.
    val memory = viewModel(key = "guide:" + data.playlist.id) { TabletGuideMemory() }
    // As chaves são o que guideGroups() lê: grupos à vista, ordem, favoritos, recentes e o que está desbloqueado.
    val tabs = remember(data, favorites, prefs, recents, unlocked) {
        guideTabs(vm.guideGroups(), vm.orderedGroups(includeHidden = false), vm::isGroupLocked, data::categoryName)
    }
    // O grupo pode não estar à vista (ex.: "Todos" escondido): fica o do canal a dar, ou o primeiro.
    val shown = shownTab(tabs, memory.group ?: selected, current.categoryId)
    val channels = remember(data, favorites, prefs, recents, unlocked, shown) { vm.channelsOf(shown) }

    val now = rememberMinute()
    val picked = remember(data.playlist.id) { mutableStateOf<GuidePick?>(null) }
    val scroll = rememberGuideScroll(memory, now, prefs.epgPastHours, prefs.epgFutureHours)
    val scope = rememberCoroutineScope()
    var pinFor by remember { mutableStateOf<GuideTab?>(null) }

    SideEffect { memory.shown = shown }
    // Outro grupo começa no primeiro canal, à mesma hora (também quando muda sem se tocar nele: bloqueou-se outra vez…).
    var before by remember(data.playlist.id) { mutableStateOf(shown) }
    if (before != shown) {
        before = shown
        picked.value = null
        scroll.rows.requestScrollToItem(0)
    }

    val group by rememberUpdatedState(shown)
    val played by rememberUpdatedState(LocalOnPlayed.current)
    val hold by rememberUpdatedState(onEpg)
    // Com um rato, o que o programa é vê-se só de passar por cima dele, num balão (ver GuideHover): a barra de baixo não faz falta.
    val desktop = LocalDesktop.current
    val hover = remember(desktop, scroll) { if (desktop == null) null else GuideHover() }
    val actions = remember(vm, picked, hover) {
        fun watch(channel: Channel) {
            vm.play(channel, group)
            played()
        }
        GuideActions(
            onPick = { pick ->
                val on = pick.entry.isOn(System.currentTimeMillis())
                when {
                    hover != null -> if (on) watch(pick.channel) else hover.pin()
                    // Tocar outra vez no programa a dar abre o canal.
                    picked.value == pick && on -> watch(pick.channel)
                    else -> picked.value = pick
                }
            },
            onWatch = ::watch,
            onHold = { hold(it) },
            onAgain = { pick ->
                vm.playCatchup(pick.channel, pick.entry)
                played()
            },
        )
    }
    if (hover != null) GuideHoverTimes(hover, scroll)

    val barOpen by remember(picked) { derivedStateOf { picked.value != null } }
    val tellBar by rememberUpdatedState(onBar)
    LaunchedEffect(barOpen) { tellBar(barOpen) }
    DisposableEffect(Unit) { onDispose { tellBar(false) } }
    BackHandler(barOpen) { picked.value = null }

    Box(Modifier.fillMaxSize().recalculateWindowInsets().background(TabletColors.Page).statusBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            val tab = { tab: GuideTab -> if (tab.locked) pinFor = tab else memory.group = tab.id }
            val go = { time: Long -> scope.launch { scroll.goTo(time) }; Unit }
            if (desktop == null) GuideTop(tabs, shown, scroll, now, tab, go) else desktop.GuideHead(tabs, shown, scroll, now, vm::refreshEpg, tab, go)
            if (channels.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(s.noChannelsInGroup, color = ItvColors.TextFaint, fontSize = 15.sp) }
            } else {
                val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val bottom = system + bottomSpace + if (barOpen) GUIDE_BAR_HEIGHT else 0.dp
                GuideGrid(vm, channels, current, scroll, now, picked, actions, column, bottom, Modifier.fillMaxSize().padding(start = if (desktop == null) 0.dp else 13.dp), hover)
            }
        }
        // Ao fechar, a barra desce ainda com o programa que tinha.
        var last by remember { mutableStateOf(picked.value) }
        picked.value?.let { last = it }
        AnimatedVisibility(barOpen, Modifier.align(Alignment.BottomCenter), slideInVertically(tween(BAR_MS)) { it }, slideOutVertically(tween(BAR_MS)) { it }) {
            last?.let { pick ->
                GuideBar(
                    vm, pick, now,
                    onWatch = { actions.onWatch(pick.channel) },
                    onAgain = { actions.onAgain(pick) },
                    onClose = { picked.value = null },
                )
            }
        }
    }
    pinFor?.let { tab ->
        SettingsPin(s.enterPin, onClose = { pinFor = null }, rejected = vm::pinRejected) { pin ->
            vm.unlockGroup(tab.id, pin).also { if (it) { pinFor = null; memory.group = tab.id } }
        }
    }
}

/** O sítio da grelha: o de quando se saiu do guia, ou o agora no primeiro canal. Ao sair, guarda-o. */
@Composable
private fun rememberGuideScroll(memory: TabletGuideMemory, now: LongState, pastHours: Int, futureHours: Int): GuideScroll {
    val dp = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scroll = remember(memory, pastHours, futureHours, dp, rtl) {
        val opened = System.currentTimeMillis()
        val geometry = GuideGeometry.of(opened, pastHours, futureHours, TimeZone.getDefault().getOffset(opened).toLong(), dp)
        val start = memory.hour(opened)?.let { geometry.x(it).coerceAtLeast(0f) } ?: geometry.scrollTo(opened, 0f)
        GuideScroll(geometry, GuideScroll.rows(memory.row, memory.rowOffset), start, rtl)
    }
    DisposableEffect(scroll) {
        onDispose {
            val time = System.currentTimeMillis()
            val atNow = scroll.geometry.nowVisible(scroll.x, scroll.view, now.longValue)
            memory.leave(scroll.rows.firstVisibleItemIndex, scroll.rows.firstVisibleItemScrollOffset, if (atNow) null else scroll.geometry.time(scroll.x), time)
        }
    }
    return scroll
}

// ---- Por cima: os grupos, Agora e o dia ----

/** Um grupo em cima da grelha; os bloqueados ([locked]) aparecem com o cadeado e pedem o PIN. */
internal class GuideTab(val id: String, val name: String, val locked: Boolean)

/**
 * Os grupos que o guia mostra ([open]: os especiais e os desbloqueados), com os bloqueados no sítio deles na lista
 * ([ordered]: todos os da lista que não estão escondidos).
 */
internal fun guideTabs(open: List<Category>, ordered: List<Category>, locked: (String) -> Boolean, name: (String) -> String): List<GuideTab> {
    val inList = ordered.mapTo(HashSet()) { it.id }
    fun tab(id: String, own: String, locked: Boolean) = GuideTab(id, own.ifBlank { name(id) }, locked)
    return open.filter { it.id !in inList }.map { tab(it.id, it.name, false) } + ordered.map { tab(it.id, if (it.id == PlaylistContent.OTHERS) "" else it.name, locked(it.id)) }
}

/** O grupo a mostrar: o escolhido ([wanted]), ou o do canal a dar ([playing]), ou o primeiro que não peça o PIN. */
internal fun shownTab(tabs: List<GuideTab>, wanted: String, playing: String): String {
    val free = tabs.filterNot { it.locked }
    return (free.firstOrNull { it.id == wanted } ?: free.firstOrNull { it.id == playing } ?: free.firstOrNull())?.id ?: SpecialCategory.ALL
}

/** Os grupos em separadores, o botão que volta ao agora (branco enquanto ele se vê) e o dia que se está a ver, que se muda ali. */
@Composable
private fun GuideTop(tabs: List<GuideTab>, shown: String, scroll: GuideScroll, now: LongState, onTab: (GuideTab) -> Unit, onGo: (Long) -> Unit) {
    val s = LocalStrings.current
    val list = rememberLazyListState()
    // O grupo em uso fica ao meio: já lá está ao abrir, e desliza ao mudar.
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(shown, tabs.size) {
        list.centre(tabs.indexOfFirst { it.id == shown }, animated = placed)
        placed = true
    }
    Row(
        Modifier.fillMaxWidth().padding(end = 18.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(Modifier.weight(1f), list, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(tabs, key = { it.id }) { tab ->
                val on = tab.id == shown
                GuidePill(
                    if (tab.locked) "🔒 ${tab.name}" else tab.name, if (on) TabletColors.Raised else Color.Transparent,
                    if (on) ItvColors.Text else ItvColors.TextFaint,
                ) { onTab(tab) }
            }
        }
        val here by remember(scroll) { derivedStateOf { scroll.view == 0f || scroll.geometry.nowVisible(scroll.x, scroll.view, now.longValue) } }
        GuidePill(s.guideNow, if (here) ItvColors.Solid else TabletColors.Pill, if (here) ItvColors.OnSolid else ItvColors.Text) { onGo(System.currentTimeMillis()) }
        GuideDays(scroll, now, onGo)
    }
}

/** O dia que se está a ver; tocar mostra os que o guia tem. */
@Composable
private fun GuideDays(scroll: GuideScroll, now: LongState, onGo: (Long) -> Unit) {
    val s = LocalStrings.current
    val zone = remember { TimeZone.getDefault() }
    fun dayOf(time: Long) = (time + zone.getOffset(time)).floorDiv(DAY_MS)
    // O dia muda poucas vezes; a hora muda a cada imagem enquanto a grelha desliza.
    val day by remember(scroll) { derivedStateOf { dayOf(scroll.geometry.shownTime(scroll.x)) } }
    val today by remember(scroll) { derivedStateOf { dayOf(now.longValue) } }
    val label = remember(day, today, s) { dayLabel(s, (day * DAY_MS + DAY_MS / 2).let { it - zone.getOffset(it) }) }
    GuideMenu(
        options = {
            scroll.geometry.days(System.currentTimeMillis()).map { time -> GuideOption(dayLabel(s, time), checked = dayOf(time) == day) { onGo(time) } }
        },
    ) { open -> GuidePill(label, TabletColors.Pill, ItvColors.Text, ItvIcons.Chevron, open) }
}

@Composable
private fun GuidePill(label: String, back: Color, ink: Color, chevron: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.height(38.dp).clip(CircleShape).background(back).clickable(onClick = onClick).padding(start = 16.dp, end = if (chevron == null) 16.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (chevron != null) Icon(chevron, null, tint = ink, modifier = Modifier.padding(start = 2.dp).size(20.dp).rotate(90f))
    }
}

/** Põe a posição [index] ao meio do que se vê. */
private suspend fun LazyListState.centre(index: Int, animated: Boolean) {
    if (index < 0) return
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val away = item.offset + item.size / 2f - (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    if (animated) animateScrollBy(away) else scrollBy(away)
}

private const val MAX_FONT_SCALE = 1.3f
private const val BAR_MS = 280
private const val DAY_MS = 24 * 3_600_000L
