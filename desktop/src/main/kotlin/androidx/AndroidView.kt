@file:JvmName("AndroidViewKt")

package androidx.compose.ui.viewinterop

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import java.awt.EventQueue

/** Uma vista que não é do Compose mas tem alguma coisa dele por cima (as legendas), e que sabe quando está no ecrã. */
interface WindowView {
    fun onEnter()
    fun onLeave()

    /** Onde se vê agora, em píxeis da janela (com as camadas do Compose que a encolhem ou a movem). */
    fun onPlaced(bounds: Rect)

    @Composable
    fun Content()
}

/**
 * Põe uma vista (a imagem de um canal) no meio dos menus: aqui fica um buraco na janela, por onde se vê o palco dos vídeos.
 * [update] volta a correr quando muda alguma coisa do que lê, como no Android.
 */
@Composable
fun <T : View> AndroidView(factory: (Context) -> T, modifier: Modifier = Modifier, onRelease: (T) -> Unit = {}, update: (T) -> Unit = {}) {
    val context = LocalContext.current
    val view = remember { factory(context) }
    val latest by rememberUpdatedState(update)
    val release by rememberUpdatedState(onRelease)
    val observer = remember { UpdateObserver() }
    SideEffect { observer.run { latest(view) } }
    DisposableEffect(view) {
        observer.start()
        (view as? WindowView)?.onEnter()
        onDispose {
            observer.stop()
            (view as? WindowView)?.onLeave()
            release(view)
        }
    }
    Box(
        modifier
            .onGloballyPositioned { at ->
                val from = at.localToWindow(Offset.Zero)
                val to = at.localToWindow(Offset(at.size.width.toFloat(), at.size.height.toFloat()))
                (view as? WindowView)?.onPlaced(Rect(minOf(from.x, to.x), minOf(from.y, to.y), maxOf(from.x, to.x), maxOf(from.y, to.y)))
                view.layout(0, 0, at.size.width, at.size.height)
            }
            .drawBehind { drawRect(Color.Transparent, blendMode = BlendMode.Clear) },
    ) { (view as? WindowView)?.Content() }
}

/** Corre o `update` e volta a corrê-lo quando muda o que ele leu. */
private class UpdateObserver {
    private val observer = SnapshotStateObserver { changed -> if (EventQueue.isDispatchThread()) changed() else EventQueue.invokeLater(changed) }
    private var task: () -> Unit = {}

    fun start() = observer.start()

    fun stop() {
        observer.stop()
        observer.clear()
    }

    fun run(task: () -> Unit) {
        this.task = task
        observer.observeReads(this, { it.run(it.task) }, task)
    }
}

