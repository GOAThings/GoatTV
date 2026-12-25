package cc.slokker.itv.ui.mobile

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.SendToTv
import cc.slokker.itv.data.TvFinder
import cc.slokker.itv.data.deviceName
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.morph.After
import cc.slokker.itv.ui.morph.GrowKind
import cc.slokker.itv.ui.morph.GrowMenu
import cc.slokker.itv.ui.morph.GrowSizes
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MorphAnchor
import cc.slokker.itv.ui.morph.MorphItem
import cc.slokker.itv.ui.morph.MorphPage
import cc.slokker.itv.ui.morph.rememberGrowMenu
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Enviar para a TV": as TVs com a GoatTV na rede de casa (a última usada primeiro). Um toque manda o canal a dar
 * (só ids e nome, ver [SendToTv]); a dar na TV, [onSent] para o canal no telemóvel (larga a ligação ao fornecedor).
 */
@Composable
internal fun sendPage(vm: AppViewModel, onSent: () -> Unit): MorphPage {
    val s = LocalStrings.current
    val morph = LocalMorph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val finder = remember { TvFinder(context.applicationContext) }
    DisposableEffect(finder) {
        finder.start(scope)
        onDispose { finder.stop() }
    }
    val tvs by finder.tvs.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(SEARCH_MS)
        searching = false
    }
    val store = remember { context.getSharedPreferences(STORE, Context.MODE_PRIVATE) }
    var last by remember { mutableStateOf(store.getString(LAST, null)) }
    var sending by remember { mutableStateOf<String?>(null) }
    val ordered = SendToTv.order(tvs.map { it.name }, last).map { tvs[it] }
    return MorphPage(
        s.sendToTv, CastIcon,
        ordered.map { tv ->
            MorphItem(tv.host, tv.name, ItvIcons.Tv, value = if (sending == tv.host) "…" else null, after = After.STAY) {
                // (De uma gravação vai o canal dela: é esse que se diz que está a dar.)
                val channel = vm.catchup.value?.channel ?: vm.playing.value
                val content = vm.content.value
                if (sending != null || channel == null || content == null) return@MorphItem
                sending = tv.host
                val body = SendToTv.body(content.playlist.id, channel.key, channel.name, vm.prefs.value.proLineup.orEmpty(), deviceName(context))
                scope.launch {
                    val (status, _) = TvFinder.send(tv, body)
                    sending = null
                    when (SendToTv.outcome(status)) {
                        SendToTv.PLAYING -> {
                            last = tv.name
                            store.edit().putString(LAST, tv.name).apply()
                            vm.showToast(s.sendPlaying(tv.name))
                            morph?.close()
                            onSent()
                        }
                        SendToTv.MISSING -> vm.showToast(s.sendMissing(tv.name))
                        SendToTv.CLOSED -> vm.showToast(s.sendClosed(tv.name))
                        else -> vm.showToast(s.sendFailed(tv.name))
                    }
                }
            }
        },
        // A procurar enquanto não aparece nada (e mais um pouco); sem TVs, o que verificar.
        note = if (searching) s.sendSearching else s.sendEmpty.takeIf { ordered.isEmpty() },
    )
}

/** O botão disso: as TVs saem dele, e só se procuram com ele aberto. */
@Composable
internal fun SendMenu(vm: AppViewModel, onSent: () -> Unit, sizes: GrowSizes, face: @Composable () -> Unit, button: @Composable (Modifier, onClick: () -> Unit) -> Unit) {
    val s = LocalStrings.current
    val morph = LocalMorph.current
    val anchor = remember { MorphAnchor() }
    val own = remember { arrayOfNulls<GrowMenu>(1) }
    val menu = rememberGrowMenu(anchor, sizes, GrowKind.ICON, face) { if (own[0]?.alive == true) sendPage(vm, onSent) else MorphPage(s.sendToTv, CastIcon, emptyList(), s.sendSearching) }
    own[0] = menu
    button(Modifier.onPlaced { anchor.at = it }.focusRequester(anchor.focus)) { morph?.open(menu) }
}

internal val CastIcon by lazy {
    ItvIcons.icon(
        "Cast",
        "M21 3H3c-1.1 0-2 .9-2 2v3h2V5h18v14h-7v2h7c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zM1 18v3h3c0-1.66-1.34-3-3-3zm0-4v2c2.76 0 5 2.24 5 5h2c0-3.87-3.13-7-7-7zm0-4v2c4.97 0 9 4.03 9 9h2c0-6.08-4.93-11-11-11z",
    )
}

/** O mDNS pode levar uns segundos a responder numa rede com muitos aparelhos. */
private const val SEARCH_MS = 6_000L
private const val STORE = "send_to_tv"
private const val LAST = "last"
