package cc.slokker.itv.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.vector.ImageVector
import cc.slokker.itv.R
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.island.IslandButton
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.mobile.Corners
import cc.slokker.itv.ui.mobile.Field
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.mobile.MenuRow
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerCorners
import cc.slokker.itv.ui.mobile.Section
import cc.slokker.itv.ui.mobile.ToggleRow
import cc.slokker.itv.ui.mobile.focusOnOpen
import cc.slokker.itv.ui.player.NetHintNotice
import cc.slokker.itv.ui.player.NetVerdict
import cc.slokker.itv.ui.player.NetVerdictCard
import cc.slokker.itv.ui.player.NumberNotice
import cc.slokker.itv.ui.player.mbps
import cc.slokker.itv.ui.player.needsHint
import cc.slokker.itv.ui.player.netLink
import cc.slokker.itv.ui.tablet.CoversWindow
import cc.slokker.itv.ui.tablet.PadButton
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** O que está aberto por cima da janela, além do que os tablets também têm. */
internal sealed interface Opened {
    class Backup(val channel: Channel) : Opened
    class Rename(val channel: Channel) : Opened
    data object Connection : Opened
    data object Keys : Opened
}

/** Por cima de tudo: os cartões do canal e a pergunta ao fechar. (O número a escrever-se e os avisos são da ilha.) */
@Composable
internal fun DesktopLayer(parts: DesktopParts, vm: AppViewModel, playback: MobilePlayback, watching: Boolean, onAddPlaylist: () -> Unit) {
    val current = vm.playing.collectAsStateWithLifecycle().value ?: return
    val scope = rememberCoroutineScope()
    when (val open = parts.opened) {
        is Opened.Backup -> PlayerCorners {
            ClickCard(parts, parts::close) {
                BackupPart(
                    vm, open.channel, playing = playback.core.takeIf { open.channel.key == current.key && vm.catchup.value == null },
                    onAddPlaylist = {
                        parts.close()
                        onAddPlaylist()
                    },
                ) { failovers ->
                    parts.close()
                    vm.content.value?.let { data -> scope.launch { playback.core.playBackup(vm.backupStreams(data, open.channel, failovers)) } }
                }
            }
        }
        is Opened.Rename -> ClickCard(parts, parts::close) { RenamePart(vm, open.channel, parts::close) }
        Opened.Connection -> PlayerCorners { ClickCard(parts, parts::close) { ConnectionPart(vm, playback) } }
        Opened.Keys -> KeysCard(parts::close)
        null -> Unit
    }
    NumberEntry(parts, vm)
    StopsWarning(parts, vm, current, playback, watching)
    Box(Modifier.fillMaxSize()) { parts.closing?.let { ClosingCard(parts, vm, it) } }
}

/** Uma pergunta no meio da janela, com botões. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoticeCard(title: String, text: String?, modifier: Modifier = Modifier, buttons: @Composable () -> Unit) = PlayerCorners {
    val shape = LocalCorners.current.notice
    Column(
        modifier.padding(24.dp).widthIn(max = 560.dp).shadow(18.dp, shape).clip(shape).background(PhoneColors.Sheet).border(1.dp, TabletColors.Line, shape)
            .clickable(remember { MutableInteractionSource() }, null) { }.padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        PadText(title, 19f, weight = FontWeight.Bold, lines = 2)
        if (text != null) PadText(text, 15f, Modifier.padding(top = 6.dp), color = ItvColors.TextDim, lines = 5)
        FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
    }
}

/** O nome do canal nesta app; vazio volta ao da lista. */
@Composable
private fun RenamePart(vm: AppViewModel, channel: Channel, onClose: () -> Unit) {
    val s = LocalStrings.current
    var name by remember(channel.key) { mutableStateOf(vm.channelNameChoice(channel).orEmpty()) }
    fun save() {
        vm.setChannelName(channel, name)
        onClose()
    }
    Section("${s.channelRename} · ${channel.name}") {
        Field(s.channelNameSub, name, Modifier.focusOnOpen().padding(horizontal = 12.dp, vertical = 8.dp), onDone = ::save) { name = it }
        MenuRow(s.save, null, icon = ItvIcons.Check, onClick = ::save)
    }
}

/** A ligação do canal a dar: se aguenta, os números, e o que experimentar quando pára. */
@Composable
private fun ConnectionPart(vm: AppViewModel, playback: MobilePlayback) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val net by vm.net.state.collectAsStateWithLifecycle()
    NetVerdictCard(net, Modifier.padding(horizontal = 12.dp))
    Section(s.netRightNow) {
        MenuRow(s.netSpeed, net.gettingKbps?.let { s.netMbit(mbps(it)) } ?: "—") {}
        MenuRow(s.netNeeds, net.needsKbps?.let { s.netMbit(mbps(it)) } ?: "—") {}
        MenuRow(s.netAhead, "${net.bufferMs / 1_000} s") {}
        MenuRow(s.netReply, net.replyMs?.let { "$it ms" } ?: "—") {}
        MenuRow(s.netStops, "${net.stops}") {}
        if (net.link.cable || net.link.wifi) MenuRow(s.netNetwork, s.netLink(net.link)) {}
    }
    Section(s.netTry) { stopActions(vm, prefs, playback, s).forEach { (title, icon, act) -> MenuRow(title, null, icon = icon, onClick = act) } }
    Section(null) {
        ToggleRow(s.netGraph, prefs.netGraph, s.netGraphSub) { vm.setPref(Prefs.Key.NET_GRAPH, it) }
        ToggleRow(s.netWarnings, prefs.netWarnings, s.netWarningsSub) { vm.setPref(Prefs.Key.NET_WARNINGS, it) }
    }
}

/** O que se pode experimentar num canal que pára, com o nome e o símbolo: um buffer maior e o outro formato (quando é mesmo outro endereço). */
private fun stopActions(vm: AppViewModel, prefs: Prefs, playback: MobilePlayback, s: Strings): List<Triple<String, ImageVector, () -> Unit>> = buildList {
    val bigger = when (prefs.buffer) {
        Prefs.Buffer.LIVE -> Prefs.Buffer.SMALL
        Prefs.Buffer.SMALL -> Prefs.Buffer.NORMAL
        Prefs.Buffer.NORMAL -> Prefs.Buffer.LARGE
        else -> null
    }
    if (bigger != null) add(Triple(s.netBiggerBuffer, ItvIcons.Buffer) { vm.setPref(Prefs.Key.BUFFER, bigger) })
    val core = playback.core
    val now = core.currentCandidate
    val other = core.candidates.indices.firstOrNull { i -> core.candidates[i].let { i != core.attempt && it.format != now?.format && it.url != now?.url } }
    if (other != null && vm.catchup.value == null) {
        val format = core.candidates[other].format
        add(
            Triple(s.netTryFormat(if (format == StreamFormat.HLS) "HLS" else "TS"), ItvIcons.SwapPlaylist) {
                vm.setStreamFormat(format)
                core.switchTo(other)
            },
        )
    }
}

/** "Este canal está sempre a parar": uma vez por canal, quando se percebe porquê. */
@Composable
private fun StopsWarning(parts: DesktopParts, vm: AppViewModel, channel: Channel, playback: MobilePlayback, watching: Boolean) {
    val island = LocalIsland.current ?: return
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(channel.key, prefs.netWarnings, watching) {
        shown = false
        if (!prefs.netWarnings || !watching) return@LaunchedEffect
        // (O primeiro estado ainda pode ser o do canal anterior.)
        vm.net.state.drop(1).first { it.needsHint() }
        shown = true
        delay(STOPS_MS)
        shown = false
    }
    NetHintNotice(
        island, vm.net, shown,
        actions = {
            fun then(act: () -> Unit): () -> Unit = {
                shown = false
                act()
            }
            stopActions(vm, prefs, playback, s).map { (title, _, act) -> IslandButton(title, then(act)) } +
                IslandButton(s.netDetails, then { parts.open(Opened.Connection) }) + IslandButton(s.netDontShow, then { vm.setPref(Prefs.Key.NET_WARNINGS, false) })
        },
        onClose = { shown = false },
    )
}

/** O número que se está a escrever; ao fim de um instante, abre o canal dele. */
@Composable
private fun NumberEntry(parts: DesktopParts, vm: AppViewModel) {
    val s = LocalStrings.current
    val number = parts.number
    LaunchedEffect(number) {
        if (number.isEmpty()) return@LaunchedEffect
        if (number.length < 4 && vm.numberCanGrow(number)) delay(NUMBER_MS)
        parts.number = ""
        number.toIntOrNull()?.let { if (!vm.playNumber(it)) vm.showToast(s.noChannelNumber(it), NoticeMark.WARNING) }
    }
    LocalIsland.current?.let { NumberNotice(it, number, vm) }
}

/** Fechar a app com uma gravação a decorrer: ela parava. [then]: fecha mesmo. */
@Composable
private fun BoxScope.ClosingCard(parts: DesktopParts, vm: AppViewModel, then: () -> Unit) {
    val s = LocalStrings.current
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    // Acabou entretanto: já não há nada a perguntar.
    LaunchedEffect(recordings.isEmpty()) { if (recordings.isEmpty()) parts.closing = null }
    val title = recordings.firstOrNull()?.info?.title ?: return
    BackHandler { parts.closing = null }
    CoversWindow()
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null) { parts.closing = null })
    NoticeCard(s.recordingSwitchTitle(title), desktopText(R.string.closing_recording), Modifier.align(Alignment.Center)) {
        PadButton(ItvIcons.Record, desktopText(R.string.closing_minimize), filled = true) {
            parts.closing = null
            parts.minimize()
        }
        PadButton(ItvIcons.Stop, desktopText(R.string.closing_stop)) {
            parts.closing = null
            then()
        }
        PadButton(ItvIcons.Close, desktopText(R.string.cancel)) { parts.closing = null }
    }
}

/** As teclas, todas juntas. */
@Composable
private fun KeysCard(onClose: () -> Unit) {
    val s = LocalStrings.current
    BackHandler(onBack = onClose)
    CoversWindow()
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 940.dp).shadow(18.dp, KEYS).clip(KEYS).background(PhoneColors.Sheet).border(1.dp, TabletColors.Line, KEYS)
                .clickable(remember { MutableInteractionSource() }, null) { }.padding(horizontal = 30.dp, vertical = 24.dp),
        ) {
            PadText(desktopText(R.string.keys), 24f, Modifier.padding(bottom = 12.dp), weight = FontWeight.ExtraBold)
            Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                val half: @Composable (List<Pair<String, List<String>>>) -> Unit = { rows ->
                    Column(Modifier.weight(1f)) {
                        rows.forEach { (what, keys) ->
                            Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                PadText(what.replaceFirstChar { it.titlecase(s.locale) }, 15f, Modifier.weight(1f), weight = FontWeight.Medium)
                                keys.forEach { PadText(it, 13f, Modifier.clip(KEY).background(ItvColors.Ink.copy(alpha = 0.10f)).padding(horizontal = 9.dp, vertical = 4.dp), weight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
                half(
                    listOf(
                        "${s.pause} / ${s.resume}" to listOf(desktopText(R.string.key_space)),
                        desktopText(R.string.key_jump) to listOf("←", "→"),
                        desktopText(R.string.volume) to listOf("↑", "↓"),
                        desktopText(R.string.mute) to listOf("M"),
                        s.changeChannel to listOf("PgUp", "PgDn"),
                        s.keyActionLast to listOf("⌫"),
                        s.channelNumbers to listOf("0", "…", "9"),
                        s.record to listOf("R"),
                        s.backupChannels to listOf("B"),
                    ),
                )
                half(
                    listOf(
                        desktopText(R.string.full_screen) to listOf("F", "F11"),
                        s.pictureInPicture to listOf("W"),
                        desktopText(R.string.keys_list) to listOf("L"),
                        s.tvGuide to listOf("G"),
                        s.search to listOf("Ctrl", "K"),
                        desktopText(R.string.menu_size) to listOf("Ctrl", "+", "−", "0"),
                        s.close to listOf("Esc"),
                        desktopText(R.string.keys) to listOf("F1"),
                    ),
                )
            }
        }
    }
}

private val KEYS = RoundedCornerShape(18.dp)
private val KEY = RoundedCornerShape(6.dp)
private const val STOPS_MS = 25_000L
private const val NUMBER_MS = 1_600L
