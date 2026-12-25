package cc.slokker.itv.ui.mobile

import cc.slokker.itv.ui.i18n.capitals
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.SportsHub
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import java.util.Calendar
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.common.BoxedLogo
import cc.slokker.itv.ui.tablet.ON_PLATE
import cc.slokker.itv.ui.tablet.PadLogo
import kotlinx.coroutines.delay

/**
 * O ecrã inicial do telemóvel (a app já não abre a dar o último canal): os canais vistos há pouco em cartões
 * "Continuar" a deslizar, e os grupos numa grelha. Tocar num cartão abre o canal; num grupo, a lista dele.
 */
@Composable
internal fun MobileHome(
    vm: AppViewModel,
    data: PlaylistContent,
    last: Channel,
    onPlay: (Channel) -> Unit,
    onGroup: (String) -> Unit,
    onLockedGroup: (String) -> Unit,
    onSearch: () -> Unit,
    onRecordings: () -> Unit,
    onSports: () -> Unit,
    onFavorites: () -> Unit,
    onAddPlaylist: () -> Unit,
) {
    val s = LocalStrings.current
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val activeRecordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val recentKeys by vm.recents.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    // O último canal primeiro (mesmo que ainda não tenha entrado nos Recentes), depois os outros.
    val recents = remember(data, recentKeys, last) {
        (listOf(last) + vm.channelsOf(SpecialCategory.RECENT)).distinctBy { it.key }
            .filterNot { vm.isGroupLocked(it.categoryId) }
            .take(HOME_RECENTS)
    }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // Os favoritos com o que está a dar agora. Sem os canais e grupos com PIN: o início está sempre à vista.
    val onNow = remember(data, favorites, prefs, unlocked) {
        vm.channelsOf(SpecialCategory.FAVORITES).filterNot { vm.isGroupLocked(it.categoryId) || vm.isChannelLocked(it) }.take(HOME_ON_NOW)
    }
    // As chaves são o que guideGroups() lê: grupos à vista, ordem, favoritos, recentes e o que está desbloqueado.
    val groups = remember(data, favorites, prefs, recentKeys, unlocked) { vm.guideGroups().filter { it.id != SpecialCategory.RECENT } }
    val locked = remember(data, unlocked, prefs) { vm.orderedGroups(includeHidden = false).filter { vm.isGroupLocked(it.id) } }
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(s.greeting(hour), color = ItvColors.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    PlaylistPill(vm, data, Modifier.padding(top = 6.dp, end = 12.dp), onAddPlaylist)
                }
                // O Sports Hub, as gravações (o ponto fica vermelho enquanto grava) e a pesquisa.
                if (SportsHub.ENABLED) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(PhoneColors.Tile).clickable(onClick = onSports),
                        contentAlignment = Alignment.Center,
                    ) { Icon(ItvIcons.Sports, s.sportsHub, tint = ItvColors.TextDim, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(PhoneColors.Tile).clickable(onClick = onRecordings),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (activeRecordings.isEmpty()) ItvIcons.Recordings else ItvIcons.Record, s.recordings,
                        tint = if (activeRecordings.isEmpty()) ItvColors.TextDim else PhoneColors.LiveRed, modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(PhoneColors.Tile).clickable(onClick = onSearch),
                    contentAlignment = Alignment.Center,
                ) { Icon(ItvIcons.Search, s.search, tint = ItvColors.TextDim, modifier = Modifier.size(20.dp)) }
            }
        }
        item {
            val pager = rememberPagerState { recents.size }
            HorizontalPager(
                state = pager,
                contentPadding = PaddingValues(start = 18.dp, end = if (recents.size > 1) 42.dp else 18.dp),
                pageSpacing = 12.dp,
                modifier = Modifier.padding(top = 14.dp),
            ) { page ->
                ContinueCard(vm, recents[page], first = page == 0) { onPlay(recents[page]) }
            }
            if (recents.size > 1) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
                    repeat(recents.size) { i ->
                        val on = i == pager.currentPage
                        Box(
                            Modifier.padding(horizontal = 3.dp).size(width = if (on) 18.dp else 6.dp, height = 6.dp)
                                .clip(CircleShape).background(if (on) ItvColors.Text else ItvColors.TextFaint.copy(alpha = 0.5f)),
                        )
                    }
                }
            }
        }
        if (onNow.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.homeOnNow, color = ItvColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                    // Leva ao separador dos favoritos (a lista toda, e onde se muda a ordem).
                    Text(
                        s.favorites, color = LocalAccent.current.start, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onFavorites).padding(6.dp),
                    )
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(onNow, key = { it.uid }) { ch -> OnNowCard(vm, ch, prefs.showLogos) { onPlay(ch) } }
                }
            }
        }
        item {
            Text(
                s.groups, color = ItvColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 10.dp),
            )
        }
        val tiles = groups.map { it.id to it.name.ifBlank { data.categoryName(it.id) } }.map { (id, name) -> GroupTileInfo(id, name, false) } +
            locked.map { GroupTileInfo(it.id, it.name, true) }
        items(tiles.chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { g ->
                    GroupTile(vm, g, prefs.showLogos, Modifier.weight(1f)) { if (g.locked) onLockedGroup(g.id) else onGroup(g.id) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private class GroupTileInfo(val id: String, val name: String, val locked: Boolean)

/** Um canal visto há pouco: logótipo, o que está a dar, quanto falta e "Ver". */
@Composable
private fun ContinueCard(vm: AppViewModel, channel: Channel, first: Boolean, onClick: () -> Unit) {
    val s = LocalStrings.current
    val accent = LocalAccent.current
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val current = epg.at(now)
    Box(
        Modifier
            .fillMaxWidth()
            .height(196.dp)
            .clip(PhoneShapes.Hero)
            .background(Brush.linearGradient(listOf(PhoneColors.HeroTop, PhoneColors.HeroBottom)))
            .drawBehind {
                // Um brilho da cor de destaque no canto, para o cartão não ser um bloco liso.
                drawCircle(
                    Brush.radialGradient(
                        listOf(accent.start.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.78f, size.height * 0.2f),
                        radius = size.width * 0.55f,
                    ),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.78f, size.height * 0.2f),
                )
            }
            .clickable(onClick = onClick)
            .padding(18.dp),
    ) {
        if (current == null) BoxedLogo(channel, 96.dp, 64.dp, 52.dp, color = Color.Black.copy(alpha = 0.35f)) else BoxedLogo(channel, 84.dp, 56.dp, 44.dp, color = Color.Black.copy(alpha = 0.35f))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            // Sem guia o título já é o nome do canal: por cima fica só "Continuar" (ou nada), sem o repetir.
            val overline = when {
                current != null -> if (first) "${s.homeContinue} · ${channel.name}" else channel.name
                first -> s.homeContinue
                else -> null
            }
            if (overline != null) {
                Text(
                    overline.capitals(),
                    color = ItvColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                current?.title ?: channel.name, color = ItvColors.Text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(CircleShape).background(Color.White).padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(ItvIcons.Play, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.watch, color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                if (current != null) {
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                            Box(Modifier.fillMaxWidth(current.progress(now)).height(3.dp).background(accent.brush))
                        }
                        val left = current.minutesLeft(now)
                        Text(
                            "${formatTime(current.startMs)} – ${formatTime(current.endMs)} · ${s.minutesLeft(left)}",
                            color = ItvColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Um favorito no início: o logótipo, o que está a dar (sem guia, o nome do canal), quanto falta e a barra do programa. */
@Composable
private fun OnNowCard(vm: AppViewModel, channel: Channel, showLogos: Boolean, onClick: () -> Unit) {
    val s = LocalStrings.current
    val accent = LocalAccent.current
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val current = epg.at(now)
    Column(Modifier.width(164.dp).clip(PhoneShapes.Tile).background(PhoneColors.Tile).clickable(onClick = onClick).padding(12.dp)) {
        BoxedLogo(channel, 36.dp, 36.dp, 34.dp, initials = !showLogos)
        Text(
            current?.title ?: channel.name, color = ItvColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
        )
        Row {
            // O nome encolhe primeiro: o tempo que falta fica sempre inteiro.
            Text(
                if (current != null) channel.name else s.noGuideInfo, color = ItvColors.TextFaint, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (current != null) {
                Text(" · ${s.minutesLeft(current.minutesLeft(now))}", color = ItvColors.TextFaint, fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
        // Sem guia não há barra (vazia parecia um programa no início), mas o cartão fica da mesma altura.
        Box(Modifier.padding(top = 9.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(if (current != null) PhoneColors.ProgressTrack else Color.Transparent)) {
            if (current != null) Box(Modifier.fillMaxWidth(current.progress(now)).fillMaxHeight().background(accent.brush))
        }
    }
}

/** Um grupo: até três logótipos dos canais dele (só as iniciais, com os logos desligados), o nome e quantos canais tem. Os bloqueados pedem o PIN. */
@Composable
private fun GroupTile(vm: AppViewModel, group: GroupTileInfo, showLogos: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val s = LocalStrings.current
    val channels = remember(group.id, group.locked) { if (group.locked) emptyList() else vm.channelsOf(group.id) }
    Column(modifier.clip(PhoneShapes.Tile).background(PhoneColors.Tile).clickable(onClick = onClick).padding(14.dp)) {
        Row(Modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            channels.take(3).forEach { ch ->
                BoxedLogo(ch, 34.dp, 24.dp, 20.dp, initials = !showLogos, color = PhoneColors.Tile, round = 6.dp)
            }
        }
        Text(
            if (group.locked) "🔒 ${group.name}" else group.name,
            color = if (group.locked) ItvColors.TextFaint else ItvColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp),
        )
        Text(if (group.locked) " " else s.groupChannels(channels.size), color = ItvColors.TextFaint, fontSize = 13.sp, maxLines = 1)
    }
}

/**
 * O canal a dar fora do ecrã do canal: uma barra por cima dos separadores com o vídeo pequeno (que é de [PhoneStage], por trás disto), o
 * programa, pausa e fechar. Tocar nela ou puxá-la volta ao canal em grande: pelo caminho, a imagem empurra o que está escrito.
 */
@Composable
internal fun MiniPlayer(vm: AppViewModel, channel: Channel, playback: MobilePlayback, pull: PhonePull, onOpen: () -> Unit, onClose: () -> Unit) {
    val s = LocalStrings.current
    val accent = LocalAccent.current
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val current = remember(epg, now, channel.key) { vm.programmes(channel, epg).at(now) }
    val shown = playback.shown
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(Modifier.fillMaxSize().clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxSize().padding(start = MiniSizes.Inside, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(MiniSizes.Picture, MiniSizes.PictureHeight)) {
                // Uma rádio não tem imagem: aqui, tão pequeno, só o logótipo.
                if (playback.radio) Box(Modifier.fillMaxSize().clip(Corners.player.miniPicture).background(Color.Black), contentAlignment = Alignment.Center) { PadLogo(shown.channel, 60.dp, 32.dp, ink = ON_PLATE) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).clipToBounds().graphicsLayer { translationX = pull.aside(rtl) }) {
                Text(shown.channel.name, color = ItvColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = if (shown.past) shown.title else current?.let { "${it.title} · ${s.minutesLeft(it.minutesLeft(now))}" }
                if (sub != null) Text(sub, color = ItvColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(
                if (playback.playing) ItvIcons.Pause else ItvIcons.Play, null, tint = ItvColors.Text,
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .clickable { if (playback.playing) playback.player.pause() else playback.player.play() }
                    .padding(10.dp),
            )
            Icon(ItvIcons.Close, null, tint = ItvColors.TextDim, modifier = Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClose).padding(11.dp))
        }
        val seen = if (shown.past) seenPart(vm, playback) else current?.progress(now)
        if (seen != null) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(PhoneColors.ProgressTrack)) {
                Box(Modifier.fillMaxWidth(seen).fillMaxHeight().background(accent.brush))
            }
        }
    }
}

/** Quanto já se viu da gravação, ou do programa que já deu, de segundo a segundo. */
@Composable
private fun seenPart(vm: AppViewModel, playback: MobilePlayback): Float? {
    val past = vm.catchup.collectAsStateWithLifecycle().value ?: return null
    return produceState(0f, past, playback) {
        while (true) {
            val at = if (playback.ready) past.positionAt(playback.archiveStart, playback.player.currentPosition) else past.positionMs
            value = (at.toFloat() / past.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
            delay(1_000)
        }
    }.value
}

private const val HOME_RECENTS = 6

/** Quantos favoritos cabem na fila "A dar agora" do início (os outros estão no separador). */
private const val HOME_ON_NOW = 12
