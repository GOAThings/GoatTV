package cc.slokker.itv.ui.morph

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.at
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandPanel
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.player.engine.PlaybackFailure
import cc.slokker.itv.ui.player.engine.titleCard
import cc.slokker.itv.ui.tablet.rememberLastPicture
import cc.slokker.itv.ui.theme.tabular
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest

/**
 * O que o ecrã sabe fazer quando o canal não abre: cada um põe aqui o que tem (null: aí não se pode, ou já está à vista). [folds]: na TV, o Voltar
 * dobra o cartão até ser só a linha, e o OK volta a ser o de sempre (a barra).
 */
@Stable
internal class ChannelTrouble(val folds: Boolean = false) {
    var onBackup by mutableStateOf<(() -> Unit)?>(null)
    var onOthers by mutableStateOf<(() -> Unit)?>(null)

    /** Já está aberta outra coisa que o resolve (a fila dos canais): o cartão volta a ser só uma linha. */
    var busy by mutableStateOf(false)

    /** O canal não abre, e a ilha está a dizê-lo. */
    var failing by mutableStateOf(false)
}

/** Um canal que não abre: a última falha dele, e o botão em que se está. */
@Stable
internal class FailedCard : CardKeys() {
    /** A falha que se está a dizer; as tentativas que a app faz sozinha não a tiram daqui. */
    var failure by mutableStateOf<PlaybackFailure?>(null)

    /** A tentar outra vez agora mesmo. */
    var trying by mutableStateOf(false)
    var explaining by mutableStateOf(false)

    /** É só a linha, até o canal abrir. */
    var folded by mutableStateOf(false)
}

/** O cartão que desce para o meio da imagem: quanto falta para a próxima tentativa, o que se passa, e o que se pode fazer. */
internal fun failedPanel(card: FailedCard, channel: Channel, trouble: ChannelTrouble, onRetry: () -> Unit) =
    IslandPanel("failed", middle = true, round = 31.5.dp, keys = card, onBack = if (trouble.folds) ({ card.folded = true }) else null) { Failed(card, channel, trouble, onRetry) }

@Composable
private fun Failed(card: FailedCard, channel: Channel, trouble: ChannelTrouble, onRetry: () -> Unit) {
    val s = LocalStrings.current
    val failure = card.failure ?: return
    val info = failure.titleCard(s)
    val fixes = failure.explained?.fixes.orEmpty()
    val buttons = listOfNotNull(
        PopupButton(s.retry, onRetry),
        trouble.onBackup?.let { PopupButton(s.backupChannel, it) },
        trouble.onOthers?.let { PopupButton(s.otherChannels, it) },
        if (fixes.isEmpty() && info.detail == null || card.explaining) null else PopupButton(s.howToFix) { card.explaining = true },
    )
    MiddleCard(s.notOpening(channel.name), card.choice, buttons, lead = { Waiting(failure, card.trying || failure.analysing, it) }) {
        CardText(if (failure.explained == null) s.analysingError else listOfNotNull(info.title, info.cause).joinToString(". ") { it.trimEnd('.') } + ".", first = true)
        if (failure.retry > 0) CardText(s.triesByItself)
        if (!card.explaining) return@MiddleCard
        fixes.forEach { CardPoint(it) }
        info.detail?.let { CardDetail(it) }
    }
}

/**
 * Por trás de um canal que não abre: a imagem do programa (sem ela, a última que se viu nele), desfocada e escura, ou só preto. Quando ele abre
 * desfaz-se.
 */
@Composable
internal fun BehindFailure(vm: AppViewModel, channel: Channel, shown: Boolean, blurred: Boolean = true) {
    val seen = animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 350 else 450), label = "failed")
    val gone by remember { derivedStateOf { seen.value == 0f } }
    if (gone && !shown) return
    val url = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(System.currentTimeMillis())?.info?.image
    val last = vm.content.value?.playlist?.id?.let { rememberLastPicture(it, channel) }
    SoftPicture(Modifier.graphicsLayer { alpha = seen.value }, blurred) {
        if (url != null) AsyncImage(ImageRequest.Builder(LocalPlatformContext.current).data(url).size(SMALL).build(), null, it, contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        else if (last != null) Image(last, null, it, contentScale = ContentScale.Crop)
    }
}

/** Uma imagem desfocada e escura. Até ao Android 11, e na TV (sem [blurred]), uma cópia pequena esticada faz o mesmo. */
@Composable
internal fun SoftPicture(modifier: Modifier = Modifier, blurred: Boolean = true, picture: @Composable (Modifier) -> Unit) = Box(modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
    picture(Modifier.fillMaxSize().graphicsLayer {
        scaleX = 1.12f
        scaleY = 1.12f
    }.then(if (blurred) Modifier.blur(20.dp) else Modifier))
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.68f)))
}

/** Um anel com os segundos que faltam para tentar outra vez; a tentar, às voltas; sem mais tentativas, o sinal de que falhou. */
@Composable
private fun Waiting(failure: PlaybackFailure, trying: Boolean, size: Dp) {
    val left = remember(failure.retryAt) { mutableLongStateOf((failure.retryAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)) }
    LaunchedEffect(failure.retryAt) {
        while (left.longValue > 0) withFrameMillis { left.longValue = (failure.retryAt - SystemClock.elapsedRealtime()).coerceAtLeast(0) }
    }
    val seconds by remember(failure.retryAt) { derivedStateOf { (left.longValue + 999) / 1_000 } }
    when {
        trying || failure.retry > 0 && seconds == 0L -> Spinning(IslandColors.Amber, size, 0.06f)
        failure.retry > 0 -> Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) { arc(IslandColors.Amber, 360f * left.longValue / (failure.retrySeconds * 1_000f).coerceAtLeast(1f), 0.06f) }
            Text(seconds.toString(), color = Color.White, style = islandType(size.value * 0.355f, FontWeight.Bold).tabular, maxLines = 1)
        }
        else -> CardMark(ItvIcons.Warning, FAILED, size)
    }
}

/** Um pedaço de anel às voltas ([thick]: a grossura, parte do tamanho): só a camada roda. */
@Composable
internal fun Spinning(color: Color, size: Dp, thick: Float = 0.09f, modifier: Modifier = Modifier) {
    val turn = rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(tween(1_090, easing = LinearEasing)), label = "turn")
    Canvas(modifier.size(size).graphicsLayer { rotationZ = turn.value }) { arc(color, 104f, thick) }
}

internal fun DrawScope.arc(color: Color, sweep: Float, thick: Float) {
    val w = size.minDimension * thick
    val at = Offset(w / 2, w / 2)
    val box = Size(size.width - w, size.height - w)
    drawArc(Color.White, 0f, 360f, false, at, box, alpha = 0.15f, style = Stroke(w))
    if (sweep > 0f) drawArc(color, -90f, sweep.coerceAtMost(360f), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
}

internal val FAILED = Color(0xFFFF6B5E)

/** O tamanho (píxeis) da cópia da imagem do programa que fica por trás. */
private const val SMALL = 96
