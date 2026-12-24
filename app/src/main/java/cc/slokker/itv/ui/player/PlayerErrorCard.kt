package cc.slokker.itv.ui.player

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.radius
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.ui.common.ErrorInfo
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay

private val ErrorRed = Color(0xFFF2777E)
private val StepBlue = Color(0xFF9FB4FF)
private val CardShape get() = ItvShapes.Player.Panel
private val ChipShape get() = ItvShapes.Player.Small

/**
 * Erro de reprodução ao centro ("Compact card"): o vídeo escurece um pouco e, ao centro, o "!" vermelho, o que foi e
 * porquê, os passos numerados e, numa barra em baixo, a próxima tentativa (a contar para trás) ou o detalhe técnico,
 * e as teclas. A voltar a tentar sozinho, uma linha azul no fundo do cartão enche-se até à tentativa.
 */
@Composable
internal fun BoxScope.ErrorCard(
    info: ErrorInfo,
    status: String?,
    retry: Int,
    maxRetries: Int,
    retrySeconds: Int,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)))
    Column(modifier.widthIn(min = 480.dp, max = 580.dp).glass(CardShape, notice = true).clip(CardShape)) {
        Row(Modifier.padding(start = 26.dp, end = 26.dp, top = 22.dp)) {
            Box(
                Modifier
                    .size(32.dp)
                    .background(ErrorRed.copy(alpha = 0.16f), CircleShape)
                    .border(1.5.dp, ErrorRed.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("!", color = ErrorRed, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(13.dp))
            Column {
                Text(info.title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold))
                info.cause?.let {
                    Spacer(Modifier.height(3.dp))
                    Text(it, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
                if (info.fixes.isNotEmpty()) {
                    Spacer(Modifier.height(13.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        info.fixes.forEachIndexed { i, fix ->
                            Row {
                                Text(
                                    "${i + 1}",
                                    color = StepBlue,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    modifier = Modifier.width(17.dp),
                                )
                                Text(fix, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Fica com o que sobra dos atalhos: um detalhe comprido corta-se ele, e não os empurra para fora.
                StatusText(info.detail, status, retry, maxRetries, retrySeconds, Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Key("OK", s.retry)
                    Key("↑ ↓", s.changeChannel)
                    Key("←", s.channelListHint)
                }
            }
            if (retry > 0 && retrySeconds > 0) RetryBar(retry, retrySeconds, Modifier.align(Alignment.BottomStart))
        }
    }
}

/**
 * A linha da esquerda na barra do cartão: a próxima tentativa a contar para trás, o estado ou o detalhe técnico.
 * A contagem vive só aqui e numa camada sua: ao mudar a cada segundo só este texto se refaz (com ela no cartão, o
 * cartão todo, vidro incluído, refazia-se e perdia um frame por segundo no SHIELD).
 */
@Composable
private fun StatusText(detail: String?, status: String?, retry: Int, maxRetries: Int, retrySeconds: Int, modifier: Modifier) {
    val s = LocalStrings.current
    val deadline = remember(retry) { SystemClock.elapsedRealtime() + retrySeconds * 1_000L }
    val secondsLeft by produceState(retrySeconds, deadline) {
        while (true) {
            val left = deadline - SystemClock.elapsedRealtime()
            value = ((left + 999) / 1_000).toInt().coerceAtLeast(0)
            if (left <= 0) break
            delay(left % 1_000 + 1)
        }
    }
    val line = if (retry > 0) s.retryIn(retry, maxRetries, secondsLeft) else status
    Text(
        (line ?: detail).orEmpty(),
        color = when {
            retry > 0 -> StepBlue
            line != null -> ItvColors.TextDim
            else -> ItvColors.TextFaint
        },
        fontWeight = if (retry > 0) FontWeight.SemiBold else FontWeight.Normal,
        fontSize = if (line != null) 13.sp else 10.sp,
        maxLines = 1,
        softWrap = false,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = modifier.graphicsLayer { },
    )
}

/** Atalho do comando, à medida do cartão: tecla num chip + o que faz. */
@Composable
private fun Key(key: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .border(1.dp, Color.White.copy(alpha = 0.22f), ChipShape)
                .background(Color.White.copy(alpha = 0.06f), ChipShape)
                .padding(horizontal = 7.dp, vertical = 1.dp),
        ) {
            Text(key, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(6.dp))
        Text(label, color = ItvColors.TextDim, fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}

/** A linha no fundo do cartão: enche-se até à próxima tentativa (recomeça a cada tentativa). */
@Composable
private fun RetryBar(retry: Int, seconds: Int, modifier: Modifier) {
    val fill = remember(retry) { Animatable(0f) }
    LaunchedEffect(retry) { fill.animateTo(1f, tween(seconds * 1_000, easing = LinearEasing)) }
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val h = 2.5.dp.toPx()
        // Só na parte direita do fundo, sem entrar na curva dos cantos; o cartão corta a metade de baixo do brilho.
        val edge = CardShape.radius(size, this) * 0.8f
        lightLine(edge, edge + (size.width - 2 * edge) * fill.value, size.height - h, h, fadeStart = false)
    }
}

private val LineBlue = Color(0xFF7A93F8)
private val LineCyan = Color(0xFF46B3F8)

/**
 * Uma linha de luz de [from] a [to] à altura [y], com [h] de espessura: as pontas esbatem-se (a do início só se
 * [fadeStart]; a do fim sempre) e o brilho à volta é uma oval que se apaga em todas as direções — nada de cantos.
 */
private fun DrawScope.lightLine(from: Float, to: Float, y: Float, h: Float, fadeStart: Boolean) {
    val len = to - from
    if (len <= 0.5f) return
    val soft = (48.dp.toPx() / len).coerceAtMost(0.5f)
    val start = if (fadeStart) LineCyan.copy(alpha = 0f) else LineCyan
    val line = Brush.horizontalGradient(
        0f to start,
        soft to LineCyan,
        (1f - soft) to LineBlue,
        1f to LineBlue.copy(alpha = 0f),
        startX = from,
        endX = to,
    )
    // Sem ponta esbatida no início a oval estica-se para trás, para a luz não fugir do lado de onde a linha parte.
    val cx = if (fadeStart) from + len / 2f else from
    val rx = if (fadeStart) len / 2f else len
    val ry = 18.dp.toPx()
    val cy = y + h / 2f
    scale(scaleX = rx / ry, scaleY = 1f, pivot = Offset(cx, cy)) {
        drawCircle(
            Brush.radialGradient(
                0f to LineBlue.copy(alpha = 0.28f),
                0.4f to LineBlue.copy(alpha = 0.11f),
                1f to Color.Transparent,
                center = Offset(cx, cy),
                radius = ry,
            ),
            radius = ry,
            center = Offset(cx, cy),
        )
    }
    drawRect(line, Offset(from, y), Size(len, h))
}
