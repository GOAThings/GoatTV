package cc.slokker.itv.ui.morph

import androidx.compose.foundation.border
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.kind
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandPanel
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.IslandSpring
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.mobile.focusOnOpen
import cc.slokker.itv.ui.player.BackupPanelState
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.rememberBackupPanel
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Uma linha: o número, o nome com o que se sabe dela por baixo, e a lista em que está ([tag]). */
@Immutable
internal class SourceRow(
    val key: String, val title: String, val sub: String? = null, val tag: String? = null, val numbered: Boolean = false, val on: Boolean = false, val dim: Boolean = false,
    val icon: ImageVector? = null, val act: () -> Unit = {},
)

/** As páginas: as reservas pela ordem, juntar um canal, e de que lista elas vêm. */
internal enum class SourcesPage { LIST, ADD, PLAYLIST }

/**
 * Os canais de reserva de um canal, na ilha: onde se está, e a linha que se tem na mão. Para o comando: as teclas de [PopupKeys] (OK pega numa
 * linha e pousa-a, ↑ ↓ mudam-na de sítio, e OK carregado um bocado tira-a).
 */
@Stable
internal class SourcesCard(private val state: BackupPanelState?) : PopupKeys {
    val clock = FrameClock()
    val list = LiftList()
    val choice = PopupChoice()
    var page by mutableStateOf(SourcesPage.LIST)

    /** As linhas à vista, e se podem mudar de sítio. */
    private var rows = emptyList<SourceRow>()
    private var lifts = false

    /** Já se andou nesta página: daí em diante a pílula não muda de sítio sozinha. */
    private var touched = false

    /** Só a primeira página tem botões por baixo das linhas. */
    private val buttons: Boolean get() = page == SourcesPage.LIST && choice.spots.isNotEmpty()

    /** A linha em que se está (−1: nos botões por baixo delas). */
    var at by mutableIntStateOf(0)
        private set

    /** Com um comando: está-se no campo da pesquisa (OK escreve nele), por cima da primeira linha. */
    var onField by mutableStateOf(false)
        private set

    /** Há um campo a que se chega com as setas; [write] abre-lhe o teclado. */
    var write: (() -> Unit)? = null

    override val writes: Boolean get() = page == SourcesPage.ADD

    fun open(page: SourcesPage) {
        this.page = page
        rows = emptyList()
        touched = false
        onField = false
        at = 0
        list.choose(0, clock.start())
        choice.show(false)
    }

    /** O que há para mostrar agora. */
    fun settle(rows: List<SourceRow>, lifts: Boolean) {
        val before = this.rows
        this.rows = rows
        this.lifts = lifts
        list.lay(rows.map { it.key }, clock.start())
        when {
            onField -> {}
            rows.isEmpty() -> if (page == SourcesPage.LIST) leave()
            // Outra pesquisa: fica na primeira que ainda se pode juntar.
            page == SourcesPage.ADD && rows.map { it.key } != before.map { it.key } -> go(rows.indexOfFirst { !it.dim }.coerceAtLeast(0))
            before.isEmpty() && !touched || at < 0 && !buttons -> go(0)
            at >= rows.size -> go(rows.lastIndex)
        }
    }

    fun point(row: Int) {
        touched = true
        go(row)
    }

    private fun go(row: Int) {
        if (list.lifted || row !in rows.indices) return
        at = row
        list.choose(row, clock.start())
        choice.show(false)
    }

    /** Passa para os botões por baixo da lista. */
    fun below() {
        touched = true
        leave()
    }

    private fun leave() {
        at = -1
        clock.start()
        choice.show(true)
    }

    override fun move(dx: Int, dy: Int): Boolean {
        touched = true
        if (dx != 0) return at < 0 && choice.move(dx, 0)
        if (list.lifted) return true.also { shift(dy) }
        when {
            onField -> if (dy > 0) toRows()
            dy < 0 && at <= 0 && write != null -> {
                onField = true
                at = -1
                clock.start()
            }
            at < 0 -> if (!choice.move(0, dy) && dy < 0) go(rows.lastIndex)
            at + dy in rows.indices -> go(at + dy)
            dy > 0 && buttons -> leave()
        }
        return true
    }

    /** Do campo para a primeira linha que se pode juntar. */
    fun toRows() {
        if (rows.isEmpty()) return
        onField = false
        go(rows.indexOfFirst { !it.dim }.coerceAtLeast(0))
    }

    override fun ok() {
        if (onField) {
            write?.invoke()
            return
        }
        if (at < 0) return choice.pick()
        val row = rows.getOrNull(at) ?: return
        list.press(clock.start())
        if (lifts) list.lift(!list.lifted, clock.start()) else row.act()
    }

    override fun hold(): Boolean = lifts && at >= 0 && true.also { remove(at) }
    override fun erase(): Boolean = !writes && hold()

    fun remove(row: Int) {
        val key = rows.getOrNull(row)?.key ?: return
        list.lift(false, clock.start())
        state?.remove(key)
    }

    /** A linha da mão passa [by] lugares. */
    private fun shift(by: Int) {
        val key = rows.getOrNull(at)?.key ?: return
        state?.move(key, by)
        val order = state?.failovers ?: return
        list.lay(order, clock.start())
        at = order.indexOf(key).coerceAtLeast(0)
    }

    /** Pegar numa linha com o rato ou o dedo, levá-la ([by] linhas mais para baixo) e largá-la. */
    fun grab(row: Int) {
        point(row)
        list.lift(true, clock.start())
    }

    fun drag(by: Float) {
        val step = list.drag(by)
        clock.start()
        if (step != 0) shift(step)
    }

    fun drop() = list.lift(false, clock.start())
}

/**
 * Os canais de reserva de [channel], enquanto estiver no ecrã: a ilha abre-se com a lista deles. [mainId]: a lista do canal, se não for a
 * aberta. [onTry]: dá-los já no lugar dele (null: não está a dar). [onAddPlaylist]: juntar uma lista à app (null: aqui não se pode). Com
 * [waits] fica só à espera, já escrita: ao abrir a ilha só tem de se mexer.
 */
@Composable
internal fun SourcesPopup(vm: AppViewModel, channel: Channel, onTry: ((List<String>) -> Unit)?, onAddPlaylist: (() -> Unit)?, waits: Boolean = false, onClose: () -> Unit) {
    val island = LocalIsland.current ?: return
    val s = LocalStrings.current
    val content by vm.content.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val id = content?.playlist?.id ?: return
    val backup = remember(prefs.backupPlaylist, playlists, id) { vm.backupOf(id) }
    // (Mudar de lista de reserva é começar outra vez.)
    key(channel.key, backup?.id) {
        val state = rememberBackupPanel(vm, channel)
        // Sem lista de reserva ainda, começa-se por escolher uma.
        val first = if (backup == null && !vm.proMode && playlists.size > 1) SourcesPage.PLAYLIST else SourcesPage.LIST
        val card = remember { SourcesCard(state).apply { page = first } }
        val close by rememberUpdatedState(onClose)
        val play by rememberUpdatedState(onTry)
        val add by rememberUpdatedState(onAddPlaylist)
        val page = card.page
        val panel = remember(page) {
            IslandPanel(
                "sources-$page", round = 31.5.dp, keys = card, shade = 0f,
                onBack = { if (card.list.lifted) card.drop() else if (page == SourcesPage.LIST || page == SourcesPage.PLAYLIST && backup == null) close() else card.open(SourcesPage.LIST) },
            ) {
                Column(Modifier.width(WIDTH)) {
                    when (page) {
                        SourcesPage.LIST -> Sources(vm, state, card, backup?.name, play, onDone = { close() })
                        SourcesPage.ADD -> AddSource(state, card)
                        SourcesPage.PLAYLIST -> ChooseList(vm, id, backup?.id, card, add?.let { { close(); it() } })
                    }
                }
            }
        }
        LaunchedEffect(panel, waits) {
            val part = IslandPart(SOURCES, s.backupChannel, channel.name, panel = panel, spring = IslandSpring(0.52f, 0.80f))
            if (!waits) return@LaunchedEffect island.put(part, IslandKind.QUESTION)
            island.finish(SOURCES)
            // (Só depois de se recolher é que volta ao princípio, para a próxima vez.)
            delay(SETTLED_MS)
            if (page != first) card.open(first) else island.ready(part)
        }
        DisposableEffect(Unit) {
            onDispose {
                island.finish(SOURCES)
                island.unready(SOURCES)
            }
        }
    }
}

/** Uma lista a fingir, com tudo o que a verdadeira desenha (ver Rehearsal). */
@Composable
internal fun SampleSources() {
    val card = remember { SourcesCard(null) }
    Column(Modifier.width(WIDTH)) {
        Page(card, "Aa 0", "Bb 1", "Aa 0", back = true)
        PopupInput(PopupField("", "Aa 0") {}, Modifier.focusProperties { canFocus = false }.padding(horizontal = SIDE), ItvIcons.Search)
        Rows(card, listOf(SourceRow("a", "Aa 0", "Bb 1", "Aa", numbered = true), SourceRow("b", "Aa 0", tag = "Aa", dim = true, icon = ItvIcons.Playlist)), lifts = true)
        Below(card, listOf(PopupButton("Aa") {}, PopupButton("Bb") {}))
    }
}

/**
 * Os canais de reserva ([popup]) já estão à espera na ilha com o "Mais" aberto ou com o canal por abrir, que é de onde se chega a eles: ao
 * carregar só falta ela mexer-se.
 */
@Composable
internal fun Reserves(open: Boolean, morph: MorphHost, trouble: ChannelTrouble, popup: @Composable (waits: Boolean) -> Unit) {
    val near = trouble.onBackup != null && (morph.current != null || trouble.failing)
    var early by remember { mutableStateOf(false) }
    LaunchedEffect(near) {
        if (near) delay(NEAR_MS)
        early = near
    }
    if (open || early) popup(!open)
}

private const val SOURCES = "sources"

/** Quanto se espera para os escrever: o que se abriu passa à frente. */
private const val NEAR_MS = 1_500L

/** Dá já [failovers] no lugar de [channel], que [playback] tem a dar. (O popup que o pede fecha-se antes de isto acabar.) */
internal fun AppViewModel.playFrom(playback: ChannelPlayback, channel: Channel, failovers: List<String>) {
    val data = content.value ?: return
    viewModelScope.launch { playback.playBackup(backupStreams(data, channel, failovers)) }
}

/** As reservas pela ordem em que se tentam; no Modo TV Pro, as fontes do canal, da melhor para a pior. */
@Composable
private fun Sources(vm: AppViewModel, state: BackupPanelState, card: SourcesCard, backup: String?, onTry: ((List<String>) -> Unit)?, onDone: () -> Unit) {
    val s = LocalStrings.current
    val channel = state.channel
    val content by vm.content.collectAsStateWithLifecycle()
    fun play(failovers: List<String>) {
        onTry?.invoke(failovers)
        onDone()
    }
    if (content?.pro != null) {
        val sources = remember(content, channel.key) { vm.proSources(channel) }
        Page(card, channel.name, s.proSources, note = s.proSourcesIntro.takeIf { sources.isNotEmpty() } ?: s.none)
        Rows(
            card,
            sources.map { source ->
                SourceRow(
                    "p${source.index}", listOfNotNull(qualityName(source.quality), source.playlistName).joinToString(" · "), listOfNotNull(source.channelName, s.sourceHistory(source.history)).joinToString(" · "),
                    s.proSourceDown.takeIf { source.down },
                ) { play(listOf(source.index.toString())) }
            },
        )
        return
    }
    val choices = state.choices
    val failovers = if (choices == null) emptyList() else state.failovers
    val note = when {
        state.loading -> s.backupChecking
        choices == null -> s.backupUnavailable(backup.orEmpty())
        failovers.isEmpty() -> s.backupNoneNote(channel.name)
        else -> null
    }
    Page(card, if (note == null) s.backupFailoversIntro(channel.name) else channel.name, if (state.automatic) s.backupChannelAuto else s.backupYourOrder, note)
    Rows(
        card,
        failovers.mapNotNull { f -> choices?.channelOf(f)?.let { SourceRow(f, it.name, state.history(f, s), state.source(f, s), numbered = true) } },
        lifts = true,
    )
    Below(
        card,
        listOfNotNull(
            if (choices == null) null else PopupButton(s.backupAddChannel) { card.open(SourcesPage.ADD) },
            if (onTry == null || failovers.isEmpty()) null else PopupButton(s.backupChannelTry) { play(failovers) },
            if (state.automatic) null else PopupButton(s.backupResetAuto, state::reset),
            backup?.let { PopupButton("${s.backupPlaylist}: $it") { card.open(SourcesPage.PLAYLIST) } },
        ),
    )
}

/** Juntar um canal: a pesquisa nas duas listas e, sem nada escrito, os que se parecem com ele. */
@Composable
private fun AddSource(state: BackupPanelState, card: SourcesCard) {
    val s = LocalStrings.current
    val choices = state.choices ?: return
    val list = if (state.query.isBlank()) state.suggested else state.results
    val added = state.failovers.toSet()
    Page(card, s.backupAddChannel, null, note = null, back = true)
    val desktop = LocalDesktop.current != null
    val remote = withRemote()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // (Com um comando o teclado só se abre com OK no campo: aqui começa-se nos sugeridos.)
    if (remote) DisposableEffect(card) {
        card.write = {
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
        onDispose { card.write = null }
    }
    PopupInput(
        PopupField(state.query, s.backupChannelSearchAll) { state.query = it },
        Modifier.then(if (desktop) Modifier.focusOnOpen() else if (remote) Modifier.focusRequester(focus) else Modifier).padding(horizontal = SIDE).padding(bottom = 6.dp)
            .then(if (remote && card.onField) Modifier.border(2.dp, Color.White, CircleShape) else Modifier),
        ItvIcons.Search, ImeAction.Search,
    ) {
        keyboard?.hide()
        card.toRows()
    }
    if (list.isNotEmpty() || state.query.isNotBlank()) Text(
        if (state.query.isBlank()) s.backupSuggested else s.backupChannelResults, Modifier.padding(horizontal = SIDE + 14.dp, vertical = 5.dp), color = DIM, style = islandType(12f, FontWeight.Medium),
    )
    Rows(
        card,
        list.map { (c, fromMain) ->
            val f = choices.failoverOf(c, fromMain)
            SourceRow((if (fromMain) "m:" else "b:") + c.key, c.name, s.backupAlreadyAdded.takeIf { f in added }, state.source(f, s), dim = f in added) {
                if (f !in added) state.toggle(f)
                state.query = ""
                card.open(SourcesPage.LIST)
            }
        },
    )
    End(list.size)
}

/** De que lista vêm as reservas: uma das outras, nenhuma, ou juntar uma. */
@Composable
private fun ChooseList(vm: AppViewModel, id: String, chosen: String?, card: SourcesCard, onAdd: (() -> Unit)?) {
    val s = LocalStrings.current
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    fun use(playlist: String?) {
        vm.setBackupPlaylist(id, playlist)
        card.open(SourcesPage.LIST)
    }
    Page(card, s.backupPlaylist, null, s.backupPlaylistSub, back = chosen != null)
    val rows = playlists.filter { it.id != id }.map { p -> SourceRow(p.id, p.name, tag = p.type.kind.label, on = p.id == chosen, icon = ItvIcons.Playlist) { use(p.id) } } +
        listOfNotNull(
            if (chosen == null) null else SourceRow("none", s.backupPlaylistNone, icon = ItvIcons.Close) { use(null) },
            onAdd?.let { SourceRow("add", s.addPlaylist.trimStart('+', ' '), icon = ItvIcons.Add, act = it) },
        )
    Rows(card, rows)
    End(rows.size)
}

/** Por baixo da última linha de uma página. (Não cabendo todas, a que se vê a meio vai mesmo até à ponta.) */
@Composable
private fun End(rows: Int) {
    if (rows <= VISIBLE) Spacer(Modifier.height(SIDE))
}

/** O cimo de uma página: o que é, e à direita o que se sabe dela. [note]: o que há a dizer antes das linhas (ou em vez delas). */
@Composable
private fun Page(card: SourcesCard, title: String, state: String?, note: String?, back: Boolean = false) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = SIDE, end = SIDE + 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val name = Modifier.weight(1f).then(if (back) Modifier.clip(CircleShape).clickable(null, null, role = Role.Button) { card.open(SourcesPage.LIST) }.focusProperties { canFocus = false } else Modifier)
        Row(name.padding(start = 13.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (back) Icon(ItvIcons.Back, null, Modifier.size(17.dp).rotate(if (rtl) 180f else 0f), tint = DIM)
            Text(title, color = Color.White, style = islandType(16.5f, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (state != null) Text(state, color = DIM, style = islandType(12f, FontWeight.Normal), maxLines = 1)
    }
    if (note != null) Text(note, Modifier.padding(start = SIDE + 13.dp, end = SIDE + 13.dp, bottom = 12.dp), color = DIM, style = islandType(13f, FontWeight.Normal), lineHeight = 1.4.em)
}

/** Os botões por baixo das linhas. */
@Composable
private fun Below(card: SourcesCard, buttons: List<PopupButton>) {
    if (buttons.isEmpty()) return Spacer(Modifier.height(SIDE))
    LaunchedEffect(Unit) { if (card.at >= 0) card.choice.show(false) }
    PopupButtons(buttons, card.choice, Modifier.padding(start = SIDE + 9.dp, end = SIDE + 9.dp, top = 10.dp, bottom = 18.dp), onPoint = { card.below() })
}

/** As linhas, com a pílula branca naquela em que se está. [lifts]: pega-se nelas para as mudar de sítio, e podem-se tirar. */
@Composable
private fun Rows(card: SourcesCard, rows: List<SourceRow>, lifts: Boolean = false) {
    // (Num telemóvel cada linha tem de ter lugar para o dedo.)
    val high = if (LocalDesktop.current != null || withRemote()) ROW else if (LocalConfiguration.current.screenWidthDp < 600) 54.dp else 50.dp
    val pitch = high + ROW_GAP
    val clock = card.clock
    val list = card.list
    list.still = OpeningChoice.reduceMotion(LocalContext.current)
    SideEffect { card.settle(rows, lifts) }
    LaunchedEffect(card) { clock.run { !list.rests(it) } }
    if (rows.isEmpty()) return
    val scroll = rememberScrollState()
    val most = pitch * minOf(rows.size.toFloat(), VISIBLE)
    ScrollTo(card, scroll, pitch)
    Layout(
        {
            rows.forEachIndexed { i, row -> key(row.key) { Line(card, row, i, lifts, high, pitch) } }
        },
        Modifier.fillMaxWidth().heightIn(max = most).verticalScroll(scroll).drawBehind { pill(card, high, pitch, MORPH_INK, BlendMode.SrcOver, 1.dp.toPx()) }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                pill(card, high, pitch, Color.White, BlendMode.Xor, 0f)
            },
    ) { measurables, constraints ->
        val step = pitch.toPx()
        val tall = high.roundToPx()
        val placed = measurables.map { it.measure(Constraints.fixed(constraints.maxWidth, tall)) }
        layout(constraints.maxWidth, (step * placed.size).roundToInt()) {
            placed.forEachIndexed { i, it ->
                val name = rows[i].key
                it.placeWithLayer(0, 0, zIndex = if (i == list.chosen) 1f else 0f) {
                    val now = clock.now
                    val y = list.place(name, now) * step
                    translationY = y
                    alpha = list.dim(name, now) * if (rows[i].dim) 0.45f else 1f
                    if (i == list.chosen) {
                        val grown = 1 + LIFT * list.held(now)
                        scaleX = grown
                        scaleY = grown
                    } else if (list.held(now) > 0.01f) {
                        // Por baixo da que vai na mão não se veem as letras das outras.
                        val over = list.pill(now) * step
                        clip = true
                        shape = if (y < over) RoundWindow(0f, 0f, size.width, (over - y).coerceIn(0f, size.height), 0f) else RoundWindow(0f, (over + tall - y).coerceIn(0f, size.height), size.width, size.height, 0f)
                    }
                }
            }
        }
    }
}

/** A linha em que se está nunca fica de fora. */
@Composable
private fun ScrollTo(card: SourcesCard, scroll: ScrollState, pitch: Dp) {
    val step = with(LocalDensity.current) { pitch.toPx() }
    LaunchedEffect(card.at) {
        val top = card.at * step
        val view = scroll.viewportSize
        if (card.at < 0 || view == 0) return@LaunchedEffect
        if (top < scroll.value) scroll.animateScrollTo(top.roundToInt()) else if (top + step > scroll.value + view) scroll.animateScrollTo((top + step - view).roundToInt())
    }
}

private fun DrawScope.pill(card: SourcesCard, high: Dp, pitch: Dp, color: Color, mode: BlendMode, inside: Float) {
    if (card.at < 0) return
    val now = card.clock.now
    val list = card.list
    val grown = (1 + LIFT * list.held(now)) * (1 - list.sunk(now))
    val side = PILL_SIDE.toPx()
    val wide = (size.width - 2 * side) * grown
    val tall = high.toPx() * grown
    drawRoundRect(
        color, Offset((size.width - wide) / 2 + inside, list.pill(now) * pitch.toPx() - (tall - high.toPx()) / 2 + inside), Size(wide - 2 * inside, tall - 2 * inside), CornerRadius(tall / 2 - inside),
        blendMode = mode,
    )
}

@Composable
private fun Line(card: SourcesCard, row: SourceRow, index: Int, lifts: Boolean, high: Dp, pitch: Dp) {
    val s = LocalStrings.current
    val haptics = LocalHapticFeedback.current
    val at by rememberUpdatedState(index)
    val current by rememberUpdatedState(row)
    val desktop = LocalDesktop.current != null
    val remote = withRemote()
    Row(
        Modifier.pointerInput(card) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Enter || event.type == PointerEventType.Move && !event.changes.first().pressed) if (card.at != at) card.point(at)
                }
            }
        }.combinedClickable(
            null, null, role = Role.Button,
            onLongClick = if (!lifts) null else ({
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                card.remove(at)
            }),
        ) {
            card.point(at)
            if (!lifts) current.act()
        }.focusProperties { canFocus = false }.semantics(mergeDescendants = true) { if (row.on) selected = true }.padding(start = PILL_SIDE + 16.dp, end = PILL_SIDE + if (lifts && !remote) 6.dp else 15.dp).fillMaxHeight(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.numbered) Text("${index + 1}", Modifier.width(15.dp), color = Color.White.copy(alpha = 0.5f), style = islandType(14f, FontWeight.Medium).tabular, maxLines = 1)
        row.icon?.let { Icon(it, null, Modifier.size(18.dp), tint = Color.White) }
        Column(Modifier.weight(1f)) {
            Text(row.title, color = Color.White, style = islandType(14.6f, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            row.sub?.let { Text(it, color = Color.White.copy(alpha = 0.64f), style = islandType(11.6f, FontWeight.Normal).tabular, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        val hand = { if (card.list.chosen == at) card.list.held(card.clock.now).coerceIn(0f, 1f) else 0f }
        Box(contentAlignment = Alignment.CenterEnd) {
            row.tag?.let {
                Text(
                    it, (if (remote && lifts) Modifier.graphicsLayer { alpha = 1 - hand() } else Modifier).background(Color(0xFF80828C).copy(alpha = 0.26f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
                    color = Color.White.copy(alpha = 0.78f), style = islandType(11.3f, FontWeight.Medium), maxLines = 1,
                )
            }
            // Com um comando, a que está na mão diz para onde anda, no lugar da lista em que está.
            if (remote && lifts) Icon(ItvIcons.UpDown, null, Modifier.size(21.dp).graphicsLayer { alpha = hand() }, tint = Color.White)
        }
        if (row.on) Icon(ItvIcons.Check, null, Modifier.size(18.dp), tint = Color.White)
        if (lifts && !remote) Handles(card, at = { at }, chosen = card.at == index, touch = !desktop, pitch, handle = s.backupFailoversHintPhone, remove = s.backupFailoverRemove)
    }
}

/** Por onde se leva uma linha com o rato ou o dedo, e o que a tira. (Sem rato vê-se a pega em todas.) */
@Composable
private fun Handles(card: SourcesCard, at: () -> Int, chosen: Boolean, touch: Boolean, pitch: Dp, handle: String, remove: String) {
    val row by rememberUpdatedState(at)
    val shown = chosen || touch
    Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.fillMaxHeight().width(38.dp).then(
                if (!shown) Modifier else Modifier.pointerInput(card) {
                    detectVerticalDragGestures(onDragStart = { card.grab(row()) }, onDragEnd = { card.drop() }, onDragCancel = { card.drop() }) { change, dy ->
                        change.consume()
                        card.drag(dy / pitch.toPx())
                    }
                },
            ),
            contentAlignment = Alignment.Center,
        ) { if (shown) Icon(ItvIcons.DragHandle, handle, Modifier.size(20.dp), tint = Color.White.copy(alpha = if (chosen) 1f else 0.5f)) }
        Box(
            Modifier.fillMaxHeight().width(34.dp).then(if (!chosen) Modifier else Modifier.clickable(null, null, role = Role.Button) { card.remove(row()) }.focusProperties { canFocus = false }),
            contentAlignment = Alignment.Center,
        ) { if (chosen) Icon(ItvIcons.Close, remove, Modifier.size(17.dp), tint = Color.White) }
    }
}

private val DIM = Color.White.copy(alpha = 0.6f)
private val WIDTH = 495.dp

/** À volta das linhas, e à volta da pílula. */
private val SIDE = 9.dp
private val PILL_SIDE = 9.dp
private val ROW = 48.dp
private val ROW_GAP = 1.5.dp

/** Quantas linhas se veem sem deslizar. */
private const val VISIBLE = 5.5f

/** Quanto cresce a linha que se tem na mão. */
private const val LIFT = 0.022f
