package cc.slokker.itv.ui.lists

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import cc.slokker.itv.ui.morph.ChannelSpot
import cc.slokker.itv.ui.player.FavoriteGrow
import cc.slokker.itv.ui.player.LocalFavoriteGrow
import android.util.LruCache
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.SportsHub
import cc.slokker.itv.data.at
import cc.slokker.itv.data.isOn
import cc.slokker.itv.data.kind
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.player.GroupEntry
import cc.slokker.itv.ui.player.LocalPlaylistMenuBack
import cc.slokker.itv.ui.player.Panel
import cc.slokker.itv.ui.player.SideActions
import cc.slokker.itv.ui.player.rememberGroups
import cc.slokker.itv.ui.player.sideButtonLabel
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** Quem desenha a lista no tema escolhido ([Prefs.ListStyles]); null para a clássica. */
internal fun listFace(style: String): ListFace? = if (style == Prefs.ListStyles.BESIDE) ListFace() else null

/**
 * A lista de canais do tema "ao lado da imagem". Aqui juntam-se os canais, as palavras, os grupos, os atalhos, o guia de um canal e o que fica por baixo da
 * imagem; as teclas são do [ListState] e o desenho da [ListFace]. Faz o que a clássica faz. Não há uma linha composta por canal: compõe-se uma vez, já antes
 * de ser precisa (assim que o canal dá, [calm]), e depois só se desenha. [next]: o grupo com que se vai abrir. [settings]: as definições (ou as
 * gravações) estão abertas, e a imagem fica ao lado para elas.
 */
@Composable
internal fun NewList(
    face: ListFace,
    mode: Panel,
    group: String,
    next: String,
    playing: Channel,
    calm: () -> Boolean,
    vm: AppViewModel,
    playlistMenu: Boolean,
    epgChannel: Channel?,
    settings: Boolean,
    actions: ListActions,
) {
    var early by remember(face) { mutableStateOf(false) }
    // Já composta para as definições: fica, para a imagem voltar ao sítio quando elas se fecham (mesmo sem nenhum canal ter aberto).
    if (settings && !early) early = true
    if (!early && ListSwitches.ready) LaunchedEffect(face) {
        snapshotFlow(calm).first { it }
        delay(EARLY_MS)
        early = true
    }
    // Escondida, só vai atrás do canal quando ele já está: a zapar não se lhe mexe.
    var settled by remember { mutableStateOf(playing) }
    LaunchedEffect(playing) {
        delay(EARLY_MS)
        settled = playing
    }
    // (Com a lista aberta não se lê [ListState.shown]: abrir compõe uma vez só.)
    val hidden = mode == Panel.None && !face.state.shown
    if (hidden && !early && !settings) return
    val content by vm.content.collectAsStateWithLifecycle()
    val data = content ?: return
    key(face) { Opened(face, data, mode, hidden, if (hidden) next else group, if (hidden) settled else playing, vm, playlistMenu, epgChannel, settings, actions) }
}

@Composable
private fun Opened(
    face: ListFace, data: PlaylistContent, mode: Panel, hidden: Boolean, group: String, playing: Channel, vm: AppViewModel, playlistMenu: Boolean,
    epgChannel: Channel?, settings: Boolean, actions: ListActions,
) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val epgVersion by vm.epgVersion.collectAsStateWithLifecycle()
    val minute = rememberNow() / 60_000
    val s = LocalStrings.current
    val context = LocalContext.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val unit = with(density) { DESIGN.toPx() }
    val pieces = remember(unit) { ListPieces(unit) }
    val type = rememberListType(unit, (prefs.textScale * density.fontScale).coerceIn(0.8f, 1.6f))
    val tiles = rememberLogoTiles(unit, BesideLines.TILE_WIDTH, BesideLines.TILE_HEIGHT, BesideLines.TILE_RADIUS, BesideLines.LARGE, prefs.showLogos)
    val still = OpeningChoice.reduceMotion(context)
    val state = face.state
    val motion = face.motion
    val clock = face.clock

    // ---- Os canais ----
    val channels = remember(data, group, favorites, prefs.sort, prefs.hiddenChannels, prefs.channelOrder, prefs.pinHash, prefs.lockedGroups, unlocked) { vm.channelsOf(group) }
    val favoriteKeys = remember(favorites, data) { favorites[data.playlist.id].orEmpty().toSet() }
    // O que se diz de cada um: muda com o guia, de minuto a minuto, e com o que se lhe faz.
    val words = remember(type, data, epgVersion, minute, favoriteKeys, playing.uid, prefs.showNumbers, prefs.epgInList, s) {
        WordCache({ face.words(type, it) }) { ch ->
            val now = System.currentTimeMillis()
            val e = if (prefs.epgInList) vm.cachedEpg(ch).at(now) else null
            ChannelInfo(
                name = ch.name,
                number = if (prefs.showNumbers) ch.num.toString() else null,
                programme = e?.title ?: if (ch.uid == playing.uid) s.watchingNow else if (prefs.epgInList) s.noGuideInfo else null,
                left = e?.let { s.minutesLeft(it.minutesLeft(now)) },
                done = e?.let { ((now - it.startMs).toFloat() / (it.endMs - it.startMs)).coerceIn(0f, 1f) } ?: 0f,
                favorite = ch.key in favoriteKeys,
                locked = prefs.isChannelLocked(data.playlist.id, ch.key),
                live = ch.uid == playing.uid,
                quality = data.pro?.quality(ch.key)?.let(::qualityLabel),
            )
        }
    }

    // ---- Os grupos, as listas de canais e as opções de uma: prontos assim que nada se mexe ----
    var settled by remember { mutableStateOf(false) }
    val ready = settled || mode == Panel.Groups
    val groups = if (ready) rememberGroups(vm, data) else emptyList()
    var optionsFor by remember { mutableStateOf<Playlist?>(null) }
    if (!playlistMenu && optionsFor != null) optionsFor = null
    val level = when {
        mode != Panel.Groups -> Level.CHANNELS
        !playlistMenu -> Level.GROUPS
        optionsFor == null -> Level.PLAYLISTS
        else -> Level.OPTIONS
    }
    // Voltar com as opções de uma lista abertas regressa às listas (ver PlayerScreen.goBack).
    val back = LocalPlaylistMenuBack.current
    DisposableEffect(back) {
        val step = { (optionsFor != null).also { optionsFor = null } }
        back.stepBack = step
        onDispose { if (back.stepBack === step) back.stepBack = null }
    }
    val shortcuts = if (ready) rememberShortcuts(data, playlists, prefs, vm, actions) else Shortcuts.None
    val rows = remember(level, groups, playlists, optionsFor, s, data.playlist.id) {
        when (level) {
            Level.CHANNELS, Level.GROUPS -> groups.map { g -> g.row(s) { actions.pickGroup(g.id) } }
            Level.PLAYLISTS -> playlists.map { p ->
                WordRow(p.id, p.name, { p.type.kind.label }, check = p.id == data.playlist.id, onHold = { optionsFor = p }) {
                    actions.playlistMenu(false)
                    if (p.id != data.playlist.id) vm.switchPlaylist(p)
                }
            } + WordRow(ADD, s.addPlaylist) {
                actions.playlistMenu(false)
                actions.addPlaylist()
            }
            Level.OPTIONS -> optionsFor?.let { p ->
                listOfNotNull(
                    WordRow("reload", s.reloadChannels) {
                        actions.playlistMenu(false)
                        if (p.id == data.playlist.id) vm.reloadPlaylist() else vm.switchPlaylist(p)
                    },
                    // O guia é o da lista aberta: nas outras, escolhê-las já o traz.
                    if (p.id == data.playlist.id) WordRow("guide", s.refreshEpg) {
                        actions.playlistMenu(false)
                        vm.refreshEpg()
                    } else null,
                )
            }.orEmpty()
        }
    }
    val rowWords = remember(type, rows) { RowCache(rows) { face.row(type, it) } }
    val icons = WordIcons(rememberSign(ItvIcons.Star, 30 * unit), rememberSign(ItvIcons.Lock, 26 * unit)).let { remember(it.star, it.lock) { it } }
    val paint = LocalAccent.current.let { remember(type, icons, it) { WordPaint(type, icons, it) } }
    val title = remember(type, level, optionsFor, s) {
        when (level) {
            Level.PLAYLISTS -> s.playlists
            Level.OPTIONS -> optionsFor?.name
            else -> null
        }?.let { type.line(it, type.style(16f, 600, 20f), TITLE_WIDTH) }
    }
    val hint = remember(type, level, s) { if (level == Level.PLAYLISTS) type.block(s.playlistHoldHint, type.style(14.5f, 500, 18f), TITLE_WIDTH, lines = 2) else null }
    val own = remember(type, s) { type.line(s.besideOwn, type.style(15f, 600, 19f)) }
    val look = ListLook(
        unit, type, pieces, tiles, rowWords, icons, rememberSign(ItvIcons.Check, 28 * unit), rememberSign(ItvIcons.LockOpen, 26 * unit), LocalAccent.current, title, hint, own,
    )
    // As listas de favoritos em que se pode pôr o escolhido: um menu que sai da linha dele.
    val grow = LocalFavoriteGrow.current
    val latest by rememberUpdatedState(words)
    val spots = remember(face, grow) { RowSpots(face, state, { latest }) }
    val window = LocalWindowInfo.current.containerSize

    // (Já para esta composição: o que a lista põe no ecrã tem estas medidas.)
    motion.wide = window.width / unit
    motion.screen = window.height / unit

    // O que mudou desde a última vez: antes de se desenhar este frame.
    SideEffect {
        if (hidden || !state.shown) MotionTime.follow(context)
        motion.still = still
        state.rtl = rtl
        face.look = look
        state.actions = actions
        state.favorite = { ch -> if (grow == null || !spots.open(ch, grow)) vm.toggleFavorite(ch) }
        state.stepBack = { optionsFor = null }
        state.sync(mode, level, group, channels, playing, words, rows, shortcuts, epgChannel)
        state.keep(settings)
    }
    DisposableEffect(Unit) { onDispose { state.dispose() } }
    LaunchedEffect(Unit) {
        clock.run { now ->
            val moves = !motion.rests(now) || state.holding(now)
            if (!moves) {
                state.rests()
                settled = true
            }
            moves
        }
    }

    LaunchedEffect(pieces) {
        withContext(Dispatchers.Default) { pieces.makeCorner() }
        pieces.ready = true
        clock.start()
        // (E outra vez no frame seguinte, para tirar o que só serviu para aquecer: ver [ListFace.warm].)
        withFrameNanos { }
        clock.start()
    }

    // ---- À volta do escolhido: os logótipos, as palavras e o guia que falta ----
    LaunchedEffect(channels, tiles) {
        snapshotFlow { state.at }.collect { at ->
            if (channels.isNotEmpty()) tiles.want(AROUND.mapNotNull { channels.getOrNull(ListWheel.item(at + it, channels.size)) }.distinctBy { it.uid })
        }
    }
    val next = remember { listOf(0) + (1..AHEAD).flatMap { listOf(it, -it) } }
    LaunchedEffect(words, channels, paint, hidden) {
        snapshotFlow { state.at }.collectLatest { at ->
            // As contas do guia são da thread do ecrã; medir as letras e pintá-las não.
            val near = next.mapNotNull { channels.getOrNull(ListWheel.item(at + it, channels.size)) }.distinctBy { it.uid }
                .map { it to if (words.find(it) == null) words.info(it) else null }
            Letters.work {
                // (Escondida, pintam-se só as que se vão ver primeiro: mudam a cada minuto.)
                near.forEachIndexed { i, (ch, info) ->
                    (if (info == null) words.find(ch) else words.make(ch, info))?.let { if (!hidden || i < FIRST) it.bake(paint) }
                    // (Já se está noutro canal: começa-se pelas de lá.)
                    yield()
                }
            }
        }
    }
    LaunchedEffect(rowWords, paint, hidden) {
        snapshotFlow { state.row }.collectLatest { at -> Letters.work { rowWords.near(at, if (hidden) null else paint) } }
    }
    LaunchedEffect(shortcuts, type) { Letters.work { shortcuts.all.forEach { it.name(type) } } }
    // A cor à volta da lista: a do canal em que se está (nos grupos e nas definições, a do que está a dar), quando se pára nele.
    LaunchedEffect(face, tiles, prefs.besideColor, playing, settings) {
        if (!prefs.besideColor) return@LaunchedEffect face.glow(null)
        snapshotFlow { tiles.painted; ((if (state.level == Level.CHANNELS && !settings) state.channel(state.at) else null) ?: playing).let(tiles::color) }.collectLatest { color ->
            delay(180)
            if (color != null) face.glow(color)
        }
    }
    LaunchedEffect(channels, prefs.epgInList) {
        if (!prefs.epgInList) return@LaunchedEffect
        snapshotFlow { state.at }.collectLatest { at ->
            val ch = channels.getOrNull(ListWheel.item(at, channels.size)) ?: return@collectLatest
            if (vm.cachedEpg(ch).at(System.currentTimeMillis()) != null) return@collectLatest
            delay(250) // não pedir o guia de cada canal por onde se passa a correr
            vm.epgFor(ch)
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(mode != Panel.None, epgChannel == null) { if (mode != Panel.None && epgChannel == null) focusWithRetry(focus) }
    val talks = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { state.onKey(it.nativeKeyEvent) }.focusRequester(focus).focusProperties { canFocus = mode != Panel.None }.focusable(),
    ) {
        face.run { Layers() }
        if (!hidden && epgChannel == null) Under(face, look, vm, prefs, shortcuts, groups, nothing = if (channels.isEmpty()) data.categoryName(group) else null, favorites = group == SpecialCategory.FAVORITES)
        if (grow != null && !hidden) {
            Spacer(face.run { rowPlace() }.onPlaced { spots.at = it })
            // (Parado num canal, o menu dele já fica pronto.)
            LaunchedEffect(spots, grow) { snapshotFlow { state.at }.collectLatest { at -> delay(NEAR_MS); state.channel(at)?.let { spots.near(it, grow) } } }
        }
        // Para o leitor de ecrã.
        if (talks && !hidden) Spacer(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = channels.getOrNull(ListWheel.item(state.at, channels.size))?.let(words.info)
                    ?.let { listOfNotNull(it.number, it.name, it.programme, it.left).joinToString(", ") }.orEmpty()
            },
        )
        state.guide?.let { shown ->
            // Só começa a abrir quando o guia já está composto: isso custa mais do que um frame.
            LaunchedEffect(shown) {
                withFrameNanos { }
                state.growGuide()
            }
            BesideGuide(shown, epgChannel != null, vm, face, type, actions)
        }
    }
}

/** O sítio do canal escolhido numa lista em que é sempre o mesmo, para o menu dele ([FavoriteGrow]). */
private class RowSpots(private val face: ListFace, private val state: ListState, private val words: () -> WordCache) {
    var at: LayoutCoordinates? = null
    private var last: ChannelSpot? = null

    private fun of(ch: Channel): ChannelSpot = last?.takeIf { it.channel.uid == ch.uid } ?: ChannelSpot(ch).also {
        it.at = at
        it.face = { face.RowFace(ch, words()[ch]) }
        last = it
    }

    fun near(ch: Channel, grow: FavoriteGrow) {
        if (at != null && state.shown) grow.near(of(ch))
    }

    fun open(ch: Channel, grow: FavoriteGrow): Boolean {
        if (at == null) return false
        grow.open(of(ch))
        return true
    }
}

/** Um grupo como linha de palavras. */
private fun GroupEntry.row(s: Strings, onPick: () -> Unit) = WordRow(
    id, name, { s.groupChannels(count) }, lock = if (!locked) WordRow.Lock.NONE else if (open) WordRow.Lock.OPEN else WordRow.Lock.CLOSED,
    onPick = onPick,
)

/** As palavras dos canais já medidas ([measure]); [info] diz o que se sabe de um. */
internal class WordCache(private val measure: (ChannelInfo) -> ListText, val info: (Channel) -> ChannelInfo) {
    /** Só as de perto: cada uma é uma imagem. */
    private val made = LruCache<Int, ListText>(MOST)

    fun find(ch: Channel): ListText? = made[ch.uid]
    operator fun get(ch: Channel): ListText = make(ch, null)
    fun make(ch: Channel, known: ChannelInfo?): ListText = made[ch.uid] ?: measure(known ?: info(ch)).also { made.put(ch.uid, it) }

    private companion object {
        const val MOST = 28
    }
}

/** O mesmo para as linhas de palavras, as do guia de um canal e as das definições. */
internal class RowCache<T>(private val rows: List<T>, private val measure: (T) -> ListText) {
    private val made = arrayOfNulls<ListText>(rows.size)

    operator fun get(i: Int): ListText = made[i] ?: measure(rows[i]).also { made[i] = it }

    /** Prepara as que estão à volta de [at], das mais perto para as mais longe (sem [paint] só as mede), e larga as que ficaram longe. */
    suspend fun near(at: Int, paint: WordPaint?) {
        for (d in 0..NEAR) {
            for (i in setOf(at - d, at + d)) if (i in rows.indices) get(i).let { if (paint != null) it.bake(paint) }
            yield()
        }
        for (i in rows.indices) if (i !in at - 2 * NEAR..at + 2 * NEAR) made[i] = null
    }

    private companion object {
        /** Veem-se umas seis para cada lado; com a tecla carregada passam umas vinte por segundo. */
        const val NEAR = 10
    }
}

/** Um atalho, à esquerda dos grupos. [about]: o que se diz dele por baixo da imagem. */
internal class Shortcut(val icon: Painter, val label: String, val about: String?, val run: () -> Unit) {
    @Volatile private var made: TextLayoutResult? = null

    fun name(type: ListType): TextLayoutResult = made ?: type.line(label, type.style(22f, 660, 28f, -0.4f), Beside.SHORTCUT_WIDTH / 1.2f).also { made = it }
}

/** Os atalhos: os da app e, a partir de [own], os escolhidos nas definições. Chega-se a eles já em cima de [home]. */
internal class Shortcuts(val all: List<Shortcut>, val own: Int, val home: Int) {
    companion object {
        val None = Shortcuts(emptyList(), 0, 0)
    }
}

/** Os da coluna dos grupos da lista clássica: as listas, as gravações, os desportos e as Definições; e, a seguir, os escolhidos nelas. */
@Composable
private fun rememberShortcuts(data: PlaylistContent, playlists: List<Playlist>, prefs: Prefs, vm: AppViewModel, actions: ListActions): Shortcuts {
    val s = LocalStrings.current
    val swap = rememberVectorPainter(ItvIcons.SwapPlaylist)
    val recordings = rememberVectorPainter(ItvIcons.Recordings)
    val sports = rememberVectorPainter(ItvIcons.Sports)
    val settings = rememberVectorPainter(ItvIcons.Settings)
    val main = remember(playlists.size > 1, data.pro == null, s, actions) {
        listOfNotNull(
            // No Modo TV Pro não se escolhe lista: é uma só, feita com todas.
            Shortcut(swap, s.playlists, s.besideAboutChange) { actions.playlistMenu(true) }.takeIf { playlists.size > 1 && data.pro == null },
            Shortcut(recordings, s.recordings, s.besideAboutRecordings, actions.recordings),
            Shortcut(sports, s.sportsHub, null, actions.sports).takeIf { SportsHub.ENABLED },
            Shortcut(settings, s.settings, s.besideAboutSettings, actions.settings),
        )
    }
    val side = prefs.sideButtons.map { action ->
        key(action) {
            val icon = rememberVectorPainter(SideActions.icon(action))
            val label = sideButtonLabel(action, s, playlists, prefs, vm::sideGroupName, null)
            remember(action, label, actions) { Shortcut(icon, label, s.besideAboutOwn(Prefs.SideButtons.MAX)) { actions.sideButton(action) } }
        }
    }
    return remember(main, side) { Shortcuts(main + side, main.size, main.lastIndex) }
}

/** O que se vê por baixo da imagem: o que dá a seguir no canal escolhido, o que está a dar nos canais do grupo, ou o que o atalho faz. */
@Composable
private fun BoxScope.Under(
    face: ListFace, look: ListLook, vm: AppViewModel, prefs: Prefs, shortcuts: Shortcuts, groups: List<GroupEntry>,
    /** O nome do grupo, se não tem canais; e se é o dos favoritos. */
    nothing: String?, favorites: Boolean,
) {
    val state = face.state
    val lines = face.motion
    val s = LocalStrings.current
    val version by vm.epgVersion.collectAsStateWithLifecycle()
    val minute = rememberNow() / 60_000
    val group by rememberUpdatedState(groups)
    val empty by rememberUpdatedState(nothing)
    UnderPicture(lines, lines.cardsTop, { lines.underAlpha(face.clock.now) }) {
        AtRest({
            when (state.level) {
                Level.CHANNELS -> state.channel(state.at)
                Level.GROUPS -> if (state.inShortcuts) null else state.rows.getOrNull(state.row)?.id
                else -> null
            }
        }) { what ->
            // (Mais pequenos do que na lista, e só para aqui: os dela continuam a carregar-se.)
            val badges = rememberLogoTiles(look.unit, BADGE_WIDTH, BADGE_HEIGHT, BADGE_ROUND, 1f, prefs.showLogos)
            val cards = remember(what, version, minute, s) {
                val now = System.currentTimeMillis()
                fun card(ch: Channel, e: EpgEntry?, top: String, named: Boolean) =
                    Card(ch, e?.info?.image, e != null && EpgInfoRules.isFilm(e), top, e?.title ?: s.noGuideInfo, e?.takeIf { it.isOn(now) }?.progress(now), named)
                if (what is Channel) {
                    val all = vm.guideEntries(what).ifEmpty { vm.cachedEpg(what) }
                    all.dropWhile { it.endMs <= now }.take(BesideLines.CARDS).map { card(what, it, if (it.isOn(now)) nowLabel(s) else formatTime(it.startMs), named = false) }
                } else if (group.firstOrNull { it.id == what }?.let { it.locked && !it.open } != false) {
                    emptyList()
                } else {
                    vm.channelsOf(what as String).take(BesideLines.CARDS).map { card(it, vm.cachedEpg(it).at(now), it.name, named = true) }
                }
            }
            if (what !is Channel) LaunchedEffect(cards) { badges.want(cards.map { it.channel }) }
            Cards(cards, lines, look.type, prefs.showLogos, badges)
        }
    }
    UnderPicture(lines, lines.wordsTop, { lines.underAlpha(face.clock.now) }) {
        AtRest<Any>({ if (state.level == Level.GROUPS && state.inShortcuts) state.pick else empty.takeIf { state.level == Level.CHANNELS } }, rest = 60) { what ->
            if (what is Int) shortcuts.all.getOrNull(what)?.let { UnderWords(look.type, it.label, it.about) }
            else UnderWords(look.type, what as String, if (favorites) s.noFavoritesYet else s.noChannelsInGroup)
        }
    }
}

/** "Agora": a etiqueta da app está em maiúsculas em algumas línguas, e aqui é uma palavra como a hora ao lado. */
private fun nowLabel(s: Strings) = s.now.lowercase(s.locale).replaceFirstChar { it.titlecase(s.locale) }

private fun qualityLabel(quality: Int): String? = when (quality) {
    ChannelMatch.Quality.SD -> "SD"
    ChannelMatch.Quality.HD -> "HD"
    ChannelMatch.Quality.FHD -> "FHD"
    ChannelMatch.Quality.UHD -> "4K"
    ChannelMatch.Quality.Q8K -> "8K"
    else -> null
}

/** O título e a ajuda das listas de canais (medidas do desenho). */
private const val TITLE_WIDTH = 272f
private const val ADD = "add"

/** Quanto depois de o canal dar se prepara a lista (ms), e as palavras que já se deixam pintadas (o canal que está a dar e os do lado). */
private const val EARLY_MS = 1500L

/** Quanto se está parado num canal até o menu dele se preparar. */
private const val NEAR_MS = 350L

/** Quantos canais para cada lado do escolhido têm as palavras medidas antes de se verem. */
private const val AHEAD = 8

/** O logótipo de um canal num canto da imagem do programa dele (medidas do desenho). */
internal const val BADGE_WIDTH = 46f
internal const val BADGE_HEIGHT = 32f
private const val BADGE_ROUND = 9f
private const val FIRST = 3

/** À volta do escolhido: os logótipos que se pedem antes, do mais perto para o mais longe. */
private val AROUND = listOf(0) + (1..12).flatMap { listOf(it, -it) }
