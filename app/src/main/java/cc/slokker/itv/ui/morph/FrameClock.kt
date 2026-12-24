package cc.slokker.itv.ui.morph

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.channels.Channel

/**
 * A hora do desenho, em segundos: só corre enquanto alguma coisa se mexe, e conta-se pelos frames e não pelo relógio. Um que demora mais (a
 * primeira vez que se escreve um menu) atrasa o movimento, em vez de o fazer saltar. Quem a lê a pôr no sítio ou a desenhar volta a fazê-lo em
 * cada frame.
 */
@Stable
internal class FrameClock {
    var now by mutableDoubleStateOf(0.0)
        private set

    /** A mesma hora, para quem não quer voltar a ser chamado quando ela mudar. */
    var time = 0.0
        private set
    private val calls = Channel<Unit>(Channel.CONFLATED)

    /** Vai começar um movimento: a hora de agora. */
    fun start(): Double {
        calls.trySend(Unit)
        return time
    }

    /** Corre enquanto [moves] disser que sim, e volta a correr no próximo [start]. */
    suspend fun run(moves: (Double) -> Boolean) {
        for (call in calls) {
            var last = 0L
            do {
                withFrameNanos {
                    time += if (last == 0L) FIRST else ((it - last) / 1e9).coerceIn(0.0, LONGEST)
                    last = it
                    now = time
                }
            } while (moves(time))
        }
    }

    private companion object {
        /** Quanto anda no primeiro frame, e o mais que anda num só. */
        const val FIRST = 1 / 60.0
        const val LONGEST = 0.034
    }
}
