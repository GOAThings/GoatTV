package cc.slokker.itv.desktop.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import cc.slokker.itv.ui.theme.ItvColors
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Anda-se pelo teclado (Tab, setas): só então se vê onde está o foco; com o rato era um contorno a mais. */
internal object KeyboardUse {
    var on by mutableStateOf(false)
}

/** O que se carrega fica um pouco mais claro com o rato em cima, e mais ainda ao carregar. */
internal object HoverIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HoverNode(interactionSource, overPicture = false)

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = 1
}

/** O mesmo por cima do vídeo, onde tudo é branco em todas as cores da app. */
internal object OverPicture : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HoverNode(interactionSource, overPicture = true)

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = 2
}

private class HoverNode(private val source: InteractionSource, private val overPicture: Boolean) : Modifier.Node(), DrawModifierNode {
    private var hovered = 0
    private var pressed = 0
    private var focused = 0

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect {
                when (it) {
                    is HoverInteraction.Enter -> hovered++
                    is HoverInteraction.Exit -> hovered--
                    is PressInteraction.Press -> pressed++
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed--
                    is FocusInteraction.Focus -> focused++
                    is FocusInteraction.Unfocus -> focused--
                }
                invalidateDraw()
            }
        }
    }

    override fun onDetach() {
        hovered = 0
        pressed = 0
        focused = 0
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val ink = if (overPicture) Color.White else ItvColors.Ink
        if (pressed > 0) drawRect(ink.copy(alpha = if (overPicture) 0.2f else 0.10f)) else if (hovered > 0) drawRect(ink.copy(alpha = if (overPicture) 0.12f else 0.055f))
        if (focused > 0 && KeyboardUse.on) drawRect(ink.copy(alpha = 0.7f), style = Stroke(3.dp.toPx()))
    }
}

/** Os botões que aparecem com o rato em cima de uma linha ([row]) contam como ela: ir até eles não os esconde. */
@Composable
internal fun Modifier.keepsHover(row: MutableInteractionSource): Modifier = hoverable(row)
