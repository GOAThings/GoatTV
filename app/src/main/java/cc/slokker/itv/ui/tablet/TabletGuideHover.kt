package cc.slokker.itv.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

/** Um programa do guia e onde está o rato (píxeis da janela). */
internal class GuideSpot(val pick: GuidePick, val pointer: Offset)

/**
 * O guia com um rato (só num computador): parar em cima de um programa abre um balão com o que ele é e o que se pode fazer
 * ([open]). O balão fica ao lado do ponteiro, e não por baixo: descer a coluna passa ao programa seguinte, andar para o lado
 * entra nele. Carregar num programa que não está a dar, no balão ou com o botão direito prende-o até se carregar fora.
 */
@Stable
internal class GuideHover {
    /** O programa por baixo do rato. */
    var spot by mutableStateOf<GuideSpot?>(null)

    /** O do balão. */
    var open by mutableStateOf<GuideSpot?>(null)
        private set
    var pinned by mutableStateOf(false)
        private set

    /** O rato está em cima do balão. */
    var inside by mutableStateOf(false)

    fun show(spot: GuideSpot) {
        open = spot
        pinned = false
    }

    /** Prende o balão aberto, ou abre já o do programa por baixo do rato. */
    fun pin() {
        if (open == null || !inside) open = spot ?: open
        pinned = open != null
    }

    fun close() {
        open = null
        pinned = false
        inside = false
    }

    /** O programa de [channel] com o contorno: o do balão, ou o que está por baixo do rato. */
    fun lit(channel: Channel): EpgEntry? = (open ?: spot)?.pick?.takeIf { it.channel.uid == channel.uid }?.entry
}

/** O rato por cima dos programas de um canal. */
internal fun Modifier.guideHover(channel: Channel, entries: List<EpgEntry>, scroll: GuideScroll, hover: GuideHover): Modifier {
    val place = arrayOfNulls<LayoutCoordinates>(1)
    return onGloballyPositioned { place[0] = it }.pointerInput(channel.uid, entries, scroll) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val at = event.changes.firstOrNull()?.position ?: continue
                if (event.type == PointerEventType.Exit) {
                    if (hover.spot?.pick?.channel?.uid == channel.uid) hover.spot = null
                    continue
                }
                val span = scroll.geometry.touched(entries, scroll.x + if (scroll.rtl) size.width - at.x else at.x)
                val origin = place[0]?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
                hover.spot = if (span == null || span.index == GUIDE_NO_PROGRAMME) null else GuideSpot(GuidePick(channel, entries[span.index]), origin + at)
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) hover.pin()
            }
        }
    }
}

/** Quando o balão abre e fecha: só se o rato parar, e com tempo para ir do programa até ele. */
@Composable
internal fun GuideHoverTimes(hover: GuideHover, scroll: GuideScroll) {
    LaunchedEffect(hover) {
        snapshotFlow { Triple(hover.spot?.pick, hover.inside, hover.pinned) }.collectLatest { (pick, inside, pinned) ->
            when {
                pinned || inside -> Unit
                pick == null -> {
                    delay(CLOSE_MS)
                    hover.close()
                }
                pick != hover.open?.pick -> {
                    delay(if (hover.open == null) OPEN_MS else NEXT_MS)
                    hover.spot?.let(hover::show)
                }
            }
        }
    }
    // A grelha andou por baixo do rato: o balão já não é do que lá está.
    LaunchedEffect(hover, scroll) {
        snapshotFlow { Triple(scroll.x, scroll.rows.firstVisibleItemIndex, scroll.rows.firstVisibleItemScrollOffset) }.drop(1).collect {
            hover.spot = null
            hover.close()
        }
    }
}

private const val OPEN_MS = 420L
private const val NEXT_MS = 160L
private const val CLOSE_MS = 260L
