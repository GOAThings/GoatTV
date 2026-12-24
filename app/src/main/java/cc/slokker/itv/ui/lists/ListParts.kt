package cc.slokker.itv.ui.lists

import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.Prefs
import kotlinx.coroutines.channels.Channel as Calls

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

/**
 * As horas de tudo o que se mexe por contas ([Moving]), em segundos: as mesmas nas listas e na ilha dos avisos, para uma forma passar de umas
 * para a outra. Seguem a velocidade das animações do sistema, como as do Compose ([scale]: 2 = duas vezes mais devagar).
 */
internal object MotionTime {
    var scale = 1f
        private set

    fun follow(context: Context) {
        val chosen = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        // Desligadas (0): só há o aparecer e desaparecer, à velocidade de sempre.
        scale = if (chosen > 0f) chosen else 1f
    }

    fun at(nanos: Long): Double = nanos / 1e9 / scale
    fun now(): Double = at(System.nanoTime())
}

/** A hora do desenho: só corre enquanto alguma coisa se mexe. Quem a lê a desenhar volta a desenhar em cada frame. */
@Stable
internal class FrameClock {
    var now by mutableDoubleStateOf(MotionTime.now())
        private set
    private val calls = Calls<Unit>(Calls.CONFLATED)

    /** Vai começar um movimento: a hora de agora. */
    fun start(): Double {
        calls.trySend(Unit)
        return MotionTime.now()
    }

    /** Corre enquanto [moves] disser que sim, e volta a correr no próximo [start]. */
    suspend fun run(moves: (Double) -> Boolean) {
        for (call in calls) {
            do {
                withFrameNanos { now = MotionTime.at(it) }
            } while (moves(now))
        }
    }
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

    private companion object {
        const val HOLD_MS = 450L
    }
}

/** Desenha com a esquerda e a direita trocadas (em árabe). */
internal inline fun DrawScope.mirrored(on: Boolean, block: DrawScope.() -> Unit) = if (on) scale(-1f, 1f) { block() } else block()

/**
 * A cápsula com a gota a sair do lado direito dela: um contorno só, de cantos redondos por fora e por dentro ([join], já calculado para estas
 * medidas, em pontos do desenho). [left], [half] e [round]: onde a cápsula começa, metade da altura e os cantos dela; [end], [dropHalf] e
 * [dropRound]: até onde vai a gota, e o mesmo dela. [middle]: o meio das duas, em píxeis, como o que se desenha ([u]: um ponto em píxeis).
 */
internal fun Path.capsuleWithDrop(
    left: Float, side: Float, half: Float, round: Float, end: Float, dropHalf: Float, dropRound: Float, join: SoftJoin, middle: Float, u: Float,
) {
    rewind()
    fun arc(x: Float, y: Float, r: Float, from: Float, sweep: Float) =
        arcTo(Rect((x - r) * u, middle + (y - r) * u, (x + r) * u, middle + (y + r) * u), from, sweep, false)
    moveTo(left * u, middle)
    arc(left + round, round - half, round, 180f, 90f)
    arc(side - round, round - half, round, -90f, 90 + join.capsuleTo)
    arc(join.x, join.y, join.r, join.from, join.sweep)
    arc(end - dropRound, dropRound - dropHalf, dropRound, join.dropFrom, -join.dropFrom)
    // O lado de baixo, em espelho e ao contrário.
    arc(end - dropRound, dropHalf - dropRound, dropRound, 0f, -join.dropFrom)
    arc(join.x, -join.y, join.r, -(join.from + join.sweep), join.sweep)
    arc(side - round, half - round, round, -join.capsuleTo, 90 + join.capsuleTo)
    arc(left + round, half - round, round, 90f, 90f)
    close()
}

/** A sombra suave de uma forma preta redonda: anéis finos cada vez mais transparentes, sem desfocar nada (ver a da ilha). */
internal fun DrawScope.softShadow(left: Float, top: Float, width: Float, height: Float, r: Float, unit: Float, strength: Float = 1f) {
    if (width < 1 || height < 1) return
    val down = 12 * unit
    val ring = SHADOW_REACH * unit / SHADOW_RINGS
    drawRoundRect(Color.Black, Offset(left, top + down), Size(width, height), CornerRadius(r), alpha = SHADOW * strength)
    val stroke = Stroke(ring)
    for (i in 0 until SHADOW_RINGS) {
        val rest = 1f - (i + 0.5f) / SHADOW_RINGS
        val grow = ring * (i + 0.5f)
        drawRoundRect(
            Color.Black, Offset(left - grow, top - grow + down), Size(width + 2 * grow, height + 2 * grow), CornerRadius(r + grow),
            alpha = SHADOW * strength * rest * rest, style = stroke,
        )
    }
}

private const val SHADOW = 0.34f
private const val SHADOW_REACH = 30f
private const val SHADOW_RINGS = 10

/** As listas de canais que esta app já tem ([Prefs.ListStyles]). */
internal object ListStyles {
    val BUILT = listOf(Prefs.ListStyles.CLASSIC, Prefs.ListStyles.ISLAND, Prefs.ListStyles.BESIDE, Prefs.ListStyles.TOP)
}
