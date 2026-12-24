package cc.slokker.itv.ui.lists

import android.hardware.display.DisplayManager
import android.view.Display
import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.drawscope.DrawScope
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
    private val steady = SteadyTime(System.nanoTime())
    val scale: Float get() = steady.scale

    /** Quantas coisas se estão a mexer. */
    private var moving = 0

    fun follow(context: Context) {
        val chosen = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        // Desligadas (0): só há o aparecer e desaparecer, à velocidade de sempre.
        steady.scale = if (chosen > 0f) chosen else 1f
        val rate = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f
        steady.screen = 1e9 / rate.coerceAtLeast(20f)
    }

    /** Vai começar um movimento: a hora de agora. Com tudo parado é a de verdade (por ela se sabe se duas teclas foram seguidas). */
    fun now(): Double {
        if (moving == 0) steady.rest(System.nanoTime())
        return steady.time
    }

    fun frame(nanos: Long): Double = steady.frame(nanos)

    /** Enquanto [block] corre, há alguma coisa a mexer-se. */
    suspend fun whileMoving(block: suspend () -> Unit) {
        moving++
        try {
            block()
        } finally {
            moving--
        }
    }
}

/**
 * A conta de [MotionTime], em segundos; os instantes que recebe são em ns. Um frame demorado no meio de outros (o que se compõe com uma tecla) não faz
 * saltar o que se mexe: continua quase de onde estava. Parar um instante pouco se vê; um salto vê-se sempre.
 */
internal class SteadyTime(private var last: Long) {
    var time = 0.0
        private set

    /** A velocidade das animações do sistema (2: tudo demora o dobro). */
    var scale = 1f

    /** Quanto tempo passa de um frame para o seguinte: o do ecrã (que tanto pode estar a 60 como a 24 imagens por segundo), e o que tem passado. */
    var screen = 1e9 / 60
    private var usual = screen

    /** Nada se mexeu até agora: conta o tempo todo. */
    fun rest(nanos: Long) {
        pass(nanos, Double.MAX_VALUE)
        usual = screen
    }

    /** Um frame: anda o tempo que passou, até ao dobro do costume. Se forem todos demorados, o costume passa a ser esse. */
    fun frame(nanos: Long): Double {
        val step = nanos - last
        pass(nanos, 2 * usual)
        if (step > 0) usual += (step - usual) / 4
        return time
    }

    private fun pass(nanos: Long, most: Double) {
        if (nanos <= last) return
        time += minOf((nanos - last).toDouble(), most) / 1e9 / scale
        last = nanos
    }
}

/** A hora do desenho: só corre enquanto alguma coisa se mexe. Quem a lê a desenhar volta a desenhar em cada frame. */
@Stable
internal class FrameClock {
    var now by mutableDoubleStateOf(MotionTime.now())
        private set
    private val calls = Calls<Unit>(Calls.CONFLATED)
    private var late: ((Double) -> Unit)? = null
    private var wait = 0

    /** Vai começar um movimento: a hora de agora. */
    fun start(): Double {
        calls.trySend(Unit)
        return MotionTime.now()
    }

    /** O mesmo, mas só depois de [frames] frames: os que a mudança que o causou ainda leva a compor (com o movimento já a andar, parava a meio). */
    fun startAfter(frames: Int, begin: (Double) -> Unit) {
        late = begin
        wait = frames
        start()
    }

    /** Já não é para começar. */
    fun forget() {
        late = null
    }

    /** Corre enquanto [moves] disser que sim, e volta a correr no próximo [start]. */
    suspend fun run(moves: (Double) -> Boolean) {
        for (call in calls) MotionTime.whileMoving {
            var moved = false
            do {
                withFrameNanos { nanos ->
                    val time = MotionTime.frame(nanos)
                    late?.let { begin ->
                        if (wait-- <= 0) {
                            late = null
                            begin(time)
                        }
                    }
                    // (À espera, e sem mais nada a mexer-se, não se desenha.)
                    if (late == null || moved) now = time
                }
                if (late == null) moved = moves(now)
            } while (late != null || moved)
            // Mais um: o que mudou ao parar (a forma que já voou para a ilha) também se desenha.
            withFrameNanos { now = MotionTime.frame(it) }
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


/** As listas de canais que esta app já tem ([Prefs.ListStyles]). */
internal object ListStyles {
    val BUILT = listOf(Prefs.ListStyles.CLASSIC, Prefs.ListStyles.ISLAND, Prefs.ListStyles.BESIDE, Prefs.ListStyles.TOP)

    /** A escolhida em [prefs]; uma que esta app não conheça (veio de outra mais nova) é a clássica. */
    fun of(prefs: Prefs): String = (ListSwitches.style ?: prefs.listStyle).takeIf { it in BUILT } ?: Prefs.ListStyles.CLASSIC
}

