package cc.slokker.itv.ui.morph

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.channels.Channel

/** A velocidade das animações do sistema, para o que se mexe por contas a seguir como o Compose (2 = duas vezes mais devagar). */
internal object MotionTime {
    var scale = 1f
}

/**
 * Conta a hora de um movimento (em segundos) pelos frames, e não pelo relógio: um que demora mais, como a primeira vez que se escreve um menu,
 * atrasa o movimento em vez de o fazer saltar. [time]: a hora de agora.
 */
internal class FrameTime(var time: Double = 0.0) {
    private var last = 0L

    /** Mais um frame. */
    fun next(nanos: Long): Double {
        time += if (last == 0L) FIRST / MotionTime.scale else ((nanos - last) / 1e9).coerceIn(0.0, LONGEST) / MotionTime.scale
        last = nanos
        return time
    }

    /** O primeiro passo, sem esperar pelo frame. */
    fun step(): Double {
        time += FIRST / MotionTime.scale
        return time
    }

    /** Nada se mexe: o próximo frame é outra vez o primeiro. */
    fun rest() {
        last = 0L
    }

    private companion object {
        /** Quanto anda no primeiro frame, e o mais que anda num só. */
        const val FIRST = 1 / 60.0
        const val LONGEST = 0.034
    }
}

/** A hora do desenho: só corre enquanto alguma coisa se mexe. Quem a lê a pôr no sítio ou a desenhar volta a fazê-lo em cada frame. */
@Stable
internal class FrameClock {
    private val frames = FrameTime()
    var now by mutableDoubleStateOf(0.0)
        private set

    /** A mesma hora, para quem não quer voltar a ser chamado quando ela mudar. */
    val time: Double get() = frames.time
    private val calls = Channel<Unit>(Channel.CONFLATED)
    private var rests = true

    /** Vai começar um movimento: a hora de agora. (Parado, dá já o primeiro passo: vê-se no desenho seguinte, sem esperar por mais um.) */
    fun start(): Double {
        val from = frames.time
        if (rests) {
            rests = false
            now = frames.step()
        }
        calls.trySend(Unit)
        return from
    }

    /** Mostra como fica [after] segundos depois de agora, sem o tempo passar. */
    fun peek(after: Double) {
        if (rests) now = frames.time + after
    }

    /** Corre enquanto [moves] disser que sim, e volta a correr no próximo [start]. */
    suspend fun run(moves: (Double) -> Boolean) {
        for (call in calls) {
            rests = false
            frames.rest()
            do {
                withFrameNanos { now = frames.next(it) }
            } while (moves(frames.time))
            rests = true
        }
    }
}
