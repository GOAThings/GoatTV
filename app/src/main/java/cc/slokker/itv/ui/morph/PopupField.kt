package cc.slokker.itv.ui.morph

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.ui.island.islandType

/** Um campo de um popup: o que está escrito, o que se diz com ele vazio, e o que fazer a cada letra. */
@Immutable
internal class PopupField(val text: String, val hint: String, val onText: (String) -> Unit)

/** Onde se escreve. [onDone]: a tecla do teclado do ecrã que diz que já está ([action]). */
@Composable
internal fun PopupInput(field: PopupField, modifier: Modifier = Modifier, icon: ImageVector? = null, action: ImeAction = ImeAction.Done, onDone: () -> Unit = {}) {
    BasicTextField(
        field.text, field.onText, modifier, singleLine = true, textStyle = islandType(14f, FontWeight.Medium).copy(color = Color.White), cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(imeAction = action, autoCorrectEnabled = false), keyboardActions = KeyboardActions { onDone() },
        decorationBox = { write -> PopupInputFace(field, icon = icon, write = write) },
    )
}

/** Como um campo se vê; sem [write] é só isso (o que ainda está a sair). */
@Composable
internal fun PopupInputFace(field: PopupField, modifier: Modifier = Modifier, icon: ImageVector? = null, write: (@Composable () -> Unit)? = null) {
    val type = islandType(14f, FontWeight.Medium)
    Row(
        modifier.fillMaxWidth().height(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.13f)).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon?.let { Icon(it, null, Modifier.size(17.dp), tint = Color.White.copy(alpha = 0.6f)) }
        Box(Modifier.weight(1f)) {
            if (field.text.isEmpty()) Text(field.hint, color = Color.White.copy(alpha = 0.6f), style = type, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (write != null) write() else Text(field.text, color = Color.White, style = type, maxLines = 1)
        }
    }
}
