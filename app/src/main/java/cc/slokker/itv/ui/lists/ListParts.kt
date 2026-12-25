package cc.slokker.itv.ui.lists

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import android.content.Context
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.view.Display
import android.view.KeyEvent
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry

/** Um ponto dos desenhos (1280 na largura do ecrã). */
internal val DESIGN = 0.75.dp

/** O que uma lista de canais pede ao leitor: o mesmo que a clássica (SidePanel). */
internal class ListActions(
    val play: (Channel) -> Unit,
    val openGroups: () -> Unit,
    val pickGroup: (String) -> Unit,
    val settings: () -> Unit,
    val recordings: () -> Unit,
    val sports: () -> Unit,
    val addPlaylist: () -> Unit,
    val sideButton: (String) -> Unit,
    val playlistMenu: (Boolean) -> Unit,
    val close: () -> Unit,
    val openGuide: (Channel) -> Unit,
    val closeGuide: () -> Unit,
    val guidePlay: (Channel) -> Unit,
    val guideCatchup: (Channel, EpgEntry) -> Unit,
)

/** O que se mexe por contas ([Moving]) segue a velocidade das animações do sistema, como o do Compose, e o ritmo deste ecrã. */
internal fun MotionTime.follow(context: Context) {
    val chosen = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    // Desligadas (0): só há o aparecer e desaparecer, à velocidade de sempre.
    scale = if (chosen > 0f) chosen else 1f
    val rate = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f
    screen = 1e9 / rate.coerceAtLeast(20f)
}

/**
 * Uma tecla que se carrega um instante ou se mantém: só conta o que começou já com a lista à vista. Conta o tempo desde a primeira vez que ela
 * chegou: as repetições de alguns comandos vêm como se fossem outra vez a primeira, e as de outros não vêm.
 */
internal class HeldKey {
    private var since = 0L
    private var held = false

    /** true: tratada. [onTap] ao largar; [onHold] uma vez, ao fim de um instante carregada (sem ele, só há o toque). */
    fun on(e: KeyEvent, onHold: (() -> Unit)?, onTap: () -> Unit): Boolean {
        when (e.action) {
            KeyEvent.ACTION_DOWN -> if (e.repeatCount == 0) {
                since = e.eventTime
                held = false
            } else if (since != 0L && !held && onHold != null && e.eventTime - since >= HOLD_MS) {
                held = true
                onHold()
            }
            KeyEvent.ACTION_UP -> {
                val long = e.eventTime - since >= 2 * HOLD_MS
                val mine = since != 0L && !held && !e.isCanceled
                since = 0L
                if (mine) if (long && onHold != null) onHold() else onTap()
            }
        }
        return true
    }

    companion object {
        const val HOLD_MS = 450L
    }
}

/** Enquanto se mantém OK num canal, uma linha corre à volta do mosaico dele; chegada ao fim, abrem-se as listas de favoritos. */
internal class HoldRing {
    private val line = Path()
    private val part = Path()
    private val measure = PathMeasure()

    /** O mosaico tem [w] por [h] píxeis, com o meio em [x], [y], e os cantos com [round]; [unit]: um ponto do desenho. */
    fun DrawScope.paint(state: ListState, now: Double, x: Float, y: Float, w: Float, h: Float, round: Float, unit: Float) {
        val run = state.held(now)
        val alpha = if (run <= 0f) 0f else state.heldAlpha(now)
        if (alpha <= 0f) return
        val out = OUT * unit
        line.rewind()
        line.addRoundRect(RoundRect(x - w / 2 - out, y - h / 2 - out, x + w / 2 + out, y + h / 2 + out, CornerRadius(round + out)))
        measure.setPath(line, forceClosed = true)
        part.rewind()
        measure.getSegment(0f, measure.length * run, part, startWithMoveTo = true)
        drawPath(part, Color.White, alpha, Stroke(WIDE * unit, cap = StrokeCap.Round))
    }

    companion object {
        /** Um toque não chega a mostrá-la (s); e em quanto se apaga. */
        const val AFTER = 0.11
        const val LEAVES = 0.22
        private const val OUT = 4f
        private const val WIDE = 3.5f
    }
}

/** Desenha com a esquerda e a direita trocadas (em árabe). */
internal inline fun DrawScope.mirrored(on: Boolean, block: DrawScope.() -> Unit) = if (on) scale(-1f, 1f) { block() } else block()

