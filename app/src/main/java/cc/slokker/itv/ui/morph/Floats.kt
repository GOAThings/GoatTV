package cc.slokker.itv.ui.morph

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.PopupPositionProvider

/** Uma coisa por cima da página (o cartão maior de um canal, o balão do guia), mas por baixo dos menus: também pode ter botões de onde eles saem. */
@Stable
internal class Floater(val locals: CompositionLocalContext, val place: () -> PopupPositionProvider, val onOutside: () -> (() -> Unit)?, val content: @Composable () -> Unit)

/** Põe [content] por cima da página, onde [place] disser. [onOutside]: carregar fora, ou Voltar, é com ele (null: passa para a página). */
@Composable
internal fun Floats(place: PopupPositionProvider, onOutside: (() -> Unit)?, content: @Composable () -> Unit) {
    val morph = LocalMorph.current ?: return
    val locals = currentCompositionLocalContext
    val where by rememberUpdatedState(place)
    val outside by rememberUpdatedState(onOutside)
    val what by rememberUpdatedState(content)
    val float = remember(morph) { Floater(locals, { where }, { outside }) { what() } }
    DisposableEffect(float) {
        morph.floats += float
        onDispose { morph.floats -= float }
    }
}

@Composable
internal fun FloatLayer(float: Floater) = CompositionLocalProvider(float.locals) {
    float.onOutside()?.let { close ->
        BackHandler(onBack = close)
        Spacer(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onPress = { float.onOutside()?.invoke() }) })
    }
    Layout(float.content, Modifier.fillMaxSize()) { measurables, constraints ->
        val window = IntSize(constraints.maxWidth, constraints.maxHeight)
        val placed = measurables.map { it.measure(Constraints(maxWidth = window.width, maxHeight = window.height)) }
        layout(window.width, window.height) { placed.forEach { it.place(float.place().calculatePosition(IntRect.Zero, window, layoutDirection, IntSize(it.width, it.height))) } }
    }
}
