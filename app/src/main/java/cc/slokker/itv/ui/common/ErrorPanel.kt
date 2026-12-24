package cc.slokker.itv.ui.common

import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/**
 * Um erro explicado: o que aconteceu ([title]), a causa provável ([cause]),
 * os passos para resolver ([fixes]) e o detalhe técnico ([detail]), para quem precisar de ajuda.
 */
data class ErrorInfo(
    val title: String,
    val cause: String? = null,
    val fixes: List<String> = emptyList(),
    val detail: String? = null,
)

private val ErrorRed = Color(0xFFF2777E)
private val StepBlue = Color(0xFF9FB4FF)
private val CardShape = RoundedCornerShape(18.dp)

/**
 * Cartão de erro do arranque ("Compact card", como o do player): o símbolo, o que foi e porquê, os passos numerados e,
 * numa barra em baixo, os botões ([footer]) com o detalhe técnico à direita. [status] é uma linha de estado viva
 * (ex.: "Nova tentativa em 5 s"). [notice]: não é bem um erro (ex.: ainda não há listas): "+" azul em vez do "!" vermelho.
 */
@Composable
fun ErrorPanel(
    info: ErrorInfo,
    modifier: Modifier = Modifier,
    status: String? = null,
    notice: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
) {
    Column(modifier.widthIn(min = 480.dp, max = 580.dp).glass(CardShape, notice = true).clip(CardShape)) {
        Row(Modifier.padding(start = 26.dp, end = 26.dp, top = 22.dp)) {
            val tint = if (notice) StepBlue else ErrorRed
            Box(
                Modifier
                    .size(32.dp)
                    .background(tint.copy(alpha = 0.16f), CircleShape)
                    .border(1.5.dp, tint.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (notice) "+" else "!", color = tint, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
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
                status?.let {
                    Spacer(Modifier.height(13.dp))
                    StatusLine(it)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        if (footer != null || info.detail != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(ItvColors.Ink.copy(alpha = 0.08f)))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                footer?.invoke()
                Spacer(Modifier.weight(1f))
                info.detail?.let { Text(it, color = ItvColors.TextFaint, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** Atalho do comando: tecla num chip + o que faz. */
@Composable
fun KeyHint(key: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .border(1.dp, ItvColors.Ink.copy(alpha = 0.22f), ItvShapes.Small)
                .background(ItvColors.Ink.copy(alpha = 0.06f), ItvShapes.Small)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(key, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
        }
        Spacer(Modifier.width(8.dp))
        Text(label, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatusLine(text: String) {
    val pulse by rememberInfiniteTransition(label = "status").animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "pulse",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).alpha(pulse).background(LocalAccent.current.brush, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(text, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
    }
}
