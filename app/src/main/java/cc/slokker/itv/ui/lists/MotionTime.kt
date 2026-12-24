package cc.slokker.itv.ui.lists

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.channels.Channel

/**
 * As horas de tudo o que se mexe por contas ([Moving]), em segundos: as mesmas nas listas e na ilha dos avisos, para uma forma passar de umas
 * para a outra.
 */
internal object MotionTime {
    private val steady = SteadyTime(System.nanoTime())

    /** A velocidade das animações do sistema, para seguir a par do Compose (2 = duas vezes mais devagar); e quanto dura uma imagem do ecrã, em ns. */
    var scale: Float by steady::scale
    var screen: Double by steady::screen

    /** Quantas coisas se estão a mexer. */
    private var moving = 0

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

/** A hora do desenho: só corre enquanto alguma coisa se mexe. Quem a lê a desenhar volta a desenhar em cada frame. */
@Stable
internal class FrameClock {
    var now by mutableDoubleStateOf(MotionTime.now())
        private set
    private val calls = Channel<Unit>(Channel.CONFLATED)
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
