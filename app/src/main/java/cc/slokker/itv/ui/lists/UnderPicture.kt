package cc.slokker.itv.ui.lists

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.player.ProgrammeTile
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** O que fica por baixo da imagem do canal, a [top] do cimo do ecrã (medidas do desenho). [alpha]: quanto se vê; lê-se só a desenhar. */
@Composable
internal fun BoxScope.UnderPicture(lines: BesideLines, top: Float, alpha: () -> Float, content: @Composable () -> Unit) = Box(
    Modifier
        .align(Alignment.TopStart)
        .offset(DESIGN * BesideLines.LEFT, DESIGN * top)
        .width(DESIGN * lines.pictureWide)
        .graphicsLayer {
            this.alpha = alpha()
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
) { content() }

/**
 * Mostra o que [of] diz, mas só quando se pára: a andar pela lista apaga-se, e não se compõe nada enquanto as linhas se mexem. [rest]: quanto se espera
 * (ms) antes de mostrar o novo.
 */
@Composable
internal fun <T : Any> AtRest(of: () -> T?, rest: Long = 150, content: @Composable (T) -> Unit) {
    var shown by remember { mutableStateOf<T?>(null) }
    val seen = remember { Animatable(0f) }
    val what by rememberUpdatedState(of)
    LaunchedEffect(Unit) {
        snapshotFlow { what() }.collectLatest { next ->
            if (next != shown) {
                if (shown != null) seen.animateTo(0f, tween(90))
                delay(rest)
                shown = next
                // Compô-lo custa mais do que um frame: só depois começa a ver-se.
                repeat(2) { withFrameNanos { } }
            }
            if (next != null) seen.animateTo(1f, tween(200))
        }
    }
    Box(
        Modifier.graphicsLayer {
            alpha = seen.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
    ) { shown?.let { content(it) } }
}

/** O nome do escolhido e o que há a dizer dele. [more]: por baixo, como as escolhas de uma definição. */
@Composable
internal fun UnderWords(type: ListType, title: String, text: String?, lines: Int = 3, more: @Composable () -> Unit = {}) = Column {
    BasicText(title, style = type.style(30f, 680, 38f, -0.6f).copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (!text.isNullOrBlank()) BasicText(
        text, Modifier.padding(top = DESIGN * 8), style = type.about().copy(color = Color.White.copy(alpha = 0.62f)), maxLines = lines, overflow = TextOverflow.Ellipsis,
    )
    more()
}

/** Um programa por baixo da imagem: a imagem dele, a hora (ou o canal) e o nome. */
internal class Card(
    val channel: Channel,
    val image: String?,
    val film: Boolean,
    val top: String,
    val title: String,
    /** Quanto já passou do que está a dar agora. */
    val done: Float? = null,
    /** O canal também se vê, num canto da imagem (nos grupos). */
    val named: Boolean = false,
)

@Composable
internal fun Cards(cards: List<Card>, lines: BesideLines, type: ListType, logos: Boolean, tiles: LogoTiles) {
    val wide = DESIGN * ((lines.pictureWide - (BesideLines.CARDS - 1) * BesideLines.CARD_GAP) / BesideLines.CARDS)
    Row(horizontalArrangement = Arrangement.spacedBy(DESIGN * BesideLines.CARD_GAP)) {
        cards.forEachIndexed { i, card ->
            Column(Modifier.width(wide)) {
                ProgrammeTile(card.channel, card.image, card.film, logos, Modifier.size(wide, wide * 9 / 16)) { picture ->
                    if (card.named && picture && logos) Canvas(Modifier.align(Alignment.TopStart).padding(DESIGN * 8).size(DESIGN * BADGE_WIDTH, DESIGN * BADGE_HEIGHT)) {
                        tiles.painted
                        tiles[card.channel]?.let { image -> scale(size.width / image.width, size.height / image.height, Offset.Zero) { drawImage(image) } }
                    }
                    card.done?.let { done ->
                        Spacer(
                            Modifier.align(Alignment.BottomStart).padding(horizontal = DESIGN * 12, vertical = DESIGN * 10).fillMaxWidth().height(DESIGN * 4).drawBehind {
                                val round = CornerRadius(size.height / 2)
                                drawRoundRect(Color.White.copy(alpha = 0.32f), cornerRadius = round)
                                val w = size.width * done.coerceIn(0f, 1f)
                                val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
                                drawRoundRect(Color.White, Offset(if (rtl) size.width - w else 0f, 0f), Size(w, size.height), round)
                            },
                        )
                    }
                }
                BasicText(
                    card.top, Modifier.padding(top = DESIGN * 9), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = type.style(15f, 600, 20f).tabular.copy(color = Color.White.copy(alpha = if (i == 0 && !card.named) 0.95f else 0.6f)),
                )
                BasicText(card.title, style = type.style(18f, 620, 24f, -0.2f).copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Uma escolha por baixo da imagem. */
internal class Chip(val label: String, val brush: Brush? = null)

/** As escolhas de uma definição: a que está a valer a branco, e um contorno à volta daquela em que se está ([at]; −1: em nenhuma). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Chips(chips: List<Chip>, chosen: Int, at: Int, type: ListType) {
    val accent = LocalAccent.current
    FlowRow(
        Modifier.padding(top = DESIGN * 20),
        horizontalArrangement = Arrangement.spacedBy(DESIGN * 12), verticalArrangement = Arrangement.spacedBy(DESIGN * 12),
    ) {
        chips.forEachIndexed { i, chip ->
            val on = i == chosen
            val round = DESIGN * 14
            Row(
                Modifier
                    .drawBehind {
                        if (i != at) return@drawBehind
                        val out = 4.5f * DESIGN.toPx()
                        drawRoundRect(
                            accent.start, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(round.toPx() + out), Stroke(3 * DESIGN.toPx()),
                        )
                    }
                    .background(if (on) Color.White else TilePlate, RoundedCornerShape(round))
                    .padding(horizontal = DESIGN * 22, vertical = DESIGN * 11),
                horizontalArrangement = Arrangement.spacedBy(DESIGN * 10), verticalAlignment = Alignment.CenterVertically,
            ) {
                chip.brush?.let { Spacer(Modifier.size(DESIGN * 18).background(it, CircleShape)) }
                BasicText(chip.label, style = type.style(19f, 620, 25f, -0.2f).copy(color = if (on) Ink else Color.White), maxLines = 1)
            }
        }
    }
}

private fun ListType.about() = style(20f, 450, 28f, -0.1f)

/** As escolhas cabem por baixo da imagem: em duas filas quando muito, a seguir ao que se diz da linha ([about]) e antes do fim do ecrã. */
internal fun chipsFit(chips: List<Chip>, about: String?, lines: BesideLines, type: ListType): Boolean {
    val wide = lines.pictureWide
    // (Tantas nunca cabem, por mais curtas que sejam: medir os nomes de todas as línguas parava a TV 130 ms, com as letras delas por carregar.)
    if (chips.size * SMALLEST_CHIP > wide * CHIP_ROWS) return false
    // (As mesmas medidas de [UnderWords] e [Chips].)
    val words = 38 * type.scale + if (about.isNullOrBlank()) 0f else 8 + type.block(about, type.about(), wide, 3).size.height / type.unit
    val high = 25 * type.scale + 22
    val rows = min(CHIP_ROWS, ((lines.screen - lines.wordsTop - words - 20 - 10 + 12) / (high + 12)).toInt())
    if (rows < 1) return false
    var line = 1
    var x = 0f
    for (chip in chips) {
        val w = type.line(chip.label, type.style(19f, 620, 25f, -0.2f)).size.width / type.unit + 44 + (if (chip.brush != null) 28 else 0) + 2 // (Os arredondamentos ao píxel.)
        if (x > 0 && x + w > wide) {
            if (++line > rows) return false
            x = 0f
        }
        x += w + 12
    }
    return true
}

/** Uma escolha com duas letras, e o espaço a seguir. */
private const val SMALLEST_CHIP = 76f

/** Quantas filas de escolhas cabem por baixo da imagem; com mais do que isso, as escolhas são uma página. */
private const val CHIP_ROWS = 2
