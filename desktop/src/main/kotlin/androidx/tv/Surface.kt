@file:OptIn(ExperimentalFoundationApi::class)

package androidx.tv.material3

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
class Border(val border: BorderStroke, val inset: Dp = 0.dp, val shape: Shape = RectangleShape) {
    companion object {
        val None = Border(BorderStroke(0.dp, Color.Transparent))
    }
}

@Immutable
class Glow(val elevationColor: Color, val elevation: Dp) {
    companion object {
        val None = Glow(Color.Transparent, 0.dp)
    }
}

@Immutable
class ClickableSurfaceShape internal constructor(internal val shape: Shape, internal val focused: Shape, internal val pressed: Shape)

@Immutable
class ClickableSurfaceScale internal constructor(internal val scale: Float, internal val focused: Float, internal val pressed: Float)

@Immutable
class ClickableSurfaceBorder internal constructor(internal val border: Border, internal val focused: Border, internal val pressed: Border)

@Immutable
class ClickableSurfaceGlow internal constructor(internal val glow: Glow)

@Immutable
class ClickableSurfaceColors internal constructor(
    internal val container: Color, internal val content: Color, internal val focusedContainer: Color, internal val focusedContent: Color,
    internal val pressedContainer: Color, internal val pressedContent: Color, internal val disabledContainer: Color, internal val disabledContent: Color,
)

object ClickableSurfaceDefaults {
    fun shape(shape: Shape = RectangleShape, focusedShape: Shape = shape, pressedShape: Shape = shape) = ClickableSurfaceShape(shape, focusedShape, pressedShape)

    fun scale(scale: Float = 1f, focusedScale: Float = 1f, pressedScale: Float = scale) = ClickableSurfaceScale(scale, focusedScale, pressedScale)

    fun border(border: Border = Border.None, focusedBorder: Border = border, pressedBorder: Border = focusedBorder) = ClickableSurfaceBorder(border, focusedBorder, pressedBorder)

    fun glow(glow: Glow = Glow.None, focusedGlow: Glow = glow, pressedGlow: Glow = glow) = ClickableSurfaceGlow(glow)

    fun colors(
        containerColor: Color = Color.Transparent, contentColor: Color = Color.White, focusedContainerColor: Color = containerColor, focusedContentColor: Color = contentColor,
        pressedContainerColor: Color = focusedContainerColor, pressedContentColor: Color = focusedContentColor,
        disabledContainerColor: Color = containerColor, disabledContentColor: Color = contentColor,
    ) = ClickableSurfaceColors(
        containerColor, contentColor, focusedContainerColor, focusedContentColor, pressedContainerColor, pressedContentColor, disabledContainerColor, disabledContentColor,
    )
}

/** O botão dos ecrãs de TV; aqui responde ao rato (por cima dele é como ter o foco) e ao botão direito. */
@Composable
fun Surface(
    onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, enabled: Boolean = true,
    shape: ClickableSurfaceShape = ClickableSurfaceDefaults.shape(), colors: ClickableSurfaceColors = ClickableSurfaceDefaults.colors(),
    scale: ClickableSurfaceScale = ClickableSurfaceDefaults.scale(), border: ClickableSurfaceBorder = ClickableSurfaceDefaults.border(),
    glow: ClickableSurfaceGlow = ClickableSurfaceDefaults.glow(), interactionSource: MutableInteractionSource? = null, content: @Composable BoxScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val lit = focused || hovered
    val container = if (!enabled) colors.disabledContainer else if (pressed) colors.pressedContainer else if (lit) colors.focusedContainer else colors.container
    val ink = if (!enabled) colors.disabledContent else if (pressed) colors.pressedContent else if (lit) colors.focusedContent else colors.content
    val outline = if (pressed) shape.pressed else if (lit) shape.focused else shape.shape
    val edge = if (pressed) border.pressed else if (lit) border.focused else border.border
    CompositionLocalProvider(LocalContentColor provides ink) {
        Box(
            modifier.scale(if (pressed) scale.pressed else if (lit) scale.focused else scale.scale).clip(outline).background(container)
                .then(if (edge.border.width > 0.dp) Modifier.border(edge.border, edge.shape.takeIf { it != RectangleShape } ?: outline) else Modifier)
                .combinedClickable(source, indication = null, enabled = enabled, role = Role.Button, onLongClick = onLongClick, onClick = onClick),
            contentAlignment = Alignment.TopStart, propagateMinConstraints = true, content = content,
        )
    }
}

/** Um painel que não se carrega. */
@Composable
fun Surface(modifier: Modifier = Modifier, shape: Shape = RectangleShape, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.clip(shape), propagateMinConstraints = true, content = content)
