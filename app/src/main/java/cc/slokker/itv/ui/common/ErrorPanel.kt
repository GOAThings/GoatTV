package cc.slokker.itv.ui.common

import cc.slokker.itv.ui.theme.LocalShapes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.ui.theme.ItvColors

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

/** Atalho do comando: tecla num chip + o que faz. */
@Composable
fun KeyHint(key: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .border(1.dp, ItvColors.Ink.copy(alpha = 0.22f), LocalShapes.current.Small)
                .background(ItvColors.Ink.copy(alpha = 0.06f), LocalShapes.current.Small)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(key, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
        }
        Spacer(Modifier.width(8.dp))
        Text(label, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
