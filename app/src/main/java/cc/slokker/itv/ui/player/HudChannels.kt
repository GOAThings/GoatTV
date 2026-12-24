package cc.slokker.itv.ui.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.at
import cc.slokker.itv.playback.HudRules
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.common.ProgrammePicture

import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.panelListState
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ControlRadius
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Vistos há pouco", por baixo da barra do HUD: os últimos canais vistos ([channels], ver AppViewModel.watchedLately), cada um com
 * a imagem do programa que está a dar (a do guia: nunca se abre um canal só para o espreitar) ou, sem ela, com o logótipo. Abre no
 * primeiro, que é o canal de antes; ← → andam, OK muda de canal e a fila fica (o canal que se deixou passa para o princípio, e é
 * ele o escolhido: OK, OK vai e volta), ↑ volta aos botões ([onUp]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HudChannels(
    vm: AppViewModel,
    nav: HudNav,
    channels: List<Channel>,
    playing: Channel,
    /** O foco é da fila. */
    active: Boolean,
    onPick: (Channel) -> Unit,
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // As imagens leem-se do guia que está em memória: outra vez quando chega guia novo e de minuto a minuto.
    val guide by vm.epgVersion.collectAsStateWithLifecycle()
    val minute = rememberNow() / 60_000
    val images = remember(guide, minute) { HashMap<String, ProgrammeImage>() }
    val start = remember(channels) { HudRules.firstCard(channels.indexOfFirst { it.key == playing.key }, channels.size) }
    val state = remember { panelListState(start) }
    // O cartão com o foco: só as teclas o leem (mudar de cartão só volta a desenhar os dois).
    val at = remember(channels) { intArrayOf(start) }
    var target by remember(channels) { mutableIntStateOf(start) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val press = { code: Int ->
        when (code) {
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                val right = code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
                // Nas pontas fica: o foco não foge para os botões por cima.
                if (at[0] + (if (right != rtl) 1 else -1) in channels.indices) focusManager.moveFocus(if (right) FocusDirection.Right else FocusDirection.Left)
            }
            AndroidKeyEvent.KEYCODE_DPAD_UP -> onUp()
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> Unit
            else -> channels.getOrNull(at[0])?.let(onPick)
        }
        Unit
    }
    LaunchedEffect(active, channels, nav.waits) {
        if (!active || channels.isEmpty()) return@LaunchedEffect
        target = at[0]
        if (state.layoutInfo.visibleItemsInfo.none { it.index == target }) state.scrollToItem(target)
        focusWithRetry(focus)
        nav.play({ nav.row }, press)
    }
    Column(modifier) {
        Text(
            LocalStrings.current.watchedLately, Modifier.padding(start = 48.dp, top = 14.dp), color = ItvColors.TextDim,
            style = MaterialTheme.typography.labelMedium.copy(shadow = TextShadow), maxLines = 1,
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides Centred) {
            LazyRow(
                Modifier
                    .fillMaxWidth()
                    // (O OK é do cartão com o foco.)
                    .onKeyEvent { e ->
                        val code = e.key.nativeKeyCode
                        if (e.type != KeyEventType.KeyDown || !isArrow(code)) return@onKeyEvent false
                        press(code)
                        true
                    },
                state = state,
                contentPadding = PaddingValues(start = 48.dp, top = 9.dp, end = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
            ) {
                // Cada lugar da fila é sempre o mesmo cartão: ao mudar de canal mudam os canais neles, e o foco não se perde.
                itemsIndexed(channels) { i, channel ->
                    ChannelCard(
                        vm, channel, images,
                        guide = guide, minute = minute, number = prefs.showNumbers, logo = prefs.showLogos,
                        modifier = if (i == target) Modifier.focusRequester(focus) else Modifier,
                        onFocus = { at[0] = i },
                        onClick = { onPick(channel) },
                    )
                }
            }
        }
    }
}

/** O cartão com o foco fica ao meio, enquanto houver canais dos dois lados. */
@OptIn(ExperimentalFoundationApi::class)
private val Centred = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - (containerSize - size) / 2
}

/** Um canal da fila: a imagem do que está a dar com o logótipo no canto (ou só o logótipo), e o número e o nome por baixo. */
@Composable
private fun ChannelCard(
    vm: AppViewModel, channel: Channel, images: HashMap<String, ProgrammeImage>, guide: Int, minute: Long, number: Boolean, logo: Boolean,
    modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .width(CARD_WIDTH)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9)
                // O contorno branco do escolhido, por fora da imagem.
                .drawWithContent {
                    drawContent()
                    if (!focused) return@drawWithContent
                    val w = RING.toPx()
                    drawRoundRect(
                        Color.White, Offset(-w / 2, -w / 2), Size(size.width + w, size.height + w),
                        CornerRadius(ControlRadius.toPx() + w / 2), style = Stroke(w),
                    )
                }
                .clip(RoundedCornerShape(ControlRadius))
                .background(Tile),
            contentAlignment = Alignment.Center,
        ) {
            key(channel.uid) { ChannelImage(vm, channel, images, guide, minute, logo) }
        }
        Row(
            Modifier.padding(start = 2.dp, top = 7.dp, end = 2.dp).graphicsLayer { alpha = if (focused) 1f else 0.8f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val style = MaterialTheme.typography.labelMedium.copy(shadow = TextShadow)
            if (number) {
                Text(channel.num.toString(), color = Color.White.copy(alpha = 0.6f), style = style.copy(fontWeight = FontWeight.Medium).tabular, maxLines = 1)
                Spacer(Modifier.width(6.dp))
            }
            Text(channel.name, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** O que se vê num cartão: a imagem do programa a dar com o logótipo no canto, só o logótipo, ou (sem logótipos) as iniciais. */
@Composable
private fun BoxScope.ChannelImage(vm: AppViewModel, channel: Channel, images: HashMap<String, ProgrammeImage>, guide: Int, minute: Long, logo: Boolean) {
    // Fora da thread do ecrã: ler os programas de um canal é abrir o guia dele. O que já se leu serve logo quando o canal muda de lugar.
    val now by produceState(images[channel.key], guide, minute) {
        value = withContext(Dispatchers.Default) {
            val live = vm.guideEntries(channel).at(System.currentTimeMillis())
            ProgrammeImage(live?.info?.image, film = live != null && EpgInfoRules.isFilm(live))
        }.also { images[channel.key] = it }
    }
    val image = now
    var missing by remember(image?.url) { mutableStateOf(false) }
    when {
        // Ainda não se leu o guia (uns milissegundos): o cartão vazio, para o logótipo não piscar.
        image == null -> Unit
        image.url != null && !missing -> {
            ProgrammePicture(image.url, image.film, Modifier.fillMaxSize(), onError = { missing = true })
            if (logo) CornerLogo(channel, Modifier.align(Alignment.TopStart))
        }
        logo -> HudLogo(channel, Modifier.size(width = 88.dp, height = 48.dp))
        else -> Text(channel.name.take(2).uppercase(), style = MaterialTheme.typography.titleLarge, color = ItvColors.TextFaint)
    }
}

/** A imagem do programa a dar num canal (null sem ela) e se é um filme (ver ProgrammePicture). */
private data class ProgrammeImage(val url: String?, val film: Boolean)

/** O logótipo pequeno, numa placa escura no canto da imagem. */
@Composable
private fun CornerLogo(channel: Channel, modifier: Modifier) {
    val url = LocalChannelLogos.current[channel.key] ?: channel.logo
    var missing by remember(url) { mutableStateOf(url == null) }
    if (missing) return
    Box(modifier.padding(4.dp).size(width = 38.dp, height = 21.dp).background(Plate, RoundedCornerShape(5.dp))) {
        HudLogo(channel, Modifier.fillMaxSize(), margin = DpSize(5.dp, 3.dp), onMissing = { missing = true })
    }
}

/** Quanto a fila ocupa: o título, as imagens (16:9) e o número e o nome por baixo. */
internal val HUD_ROW = 126.dp

/** Sete cartões entre as margens: (960 − 2×48 − 6×12) / 7. */
private val CARD_WIDTH = 113.dp
private val CARD_GAP = 12.dp
private val RING = 3.dp
private val Tile = Color(0xFF1B1D23)
private val Plate = Color(0xCC0B0C10)
