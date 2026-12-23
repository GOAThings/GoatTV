package cc.slokker.itv.data

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.coroutineContext

/**
 * O trabalho grande de que ninguém está à espera: renovar uma lista ou um guia por trás, gravá-los, o índice da conta.
 * Duas threads de prioridade baixa: numa lista de dezenas de milhares de canais são segundos de CPU mesmo quando o canal
 * está a arrancar, e com a prioridade normal roubavam tempo à imagem e às animações.
 */
object Calm {
    private val count = AtomicInteger()

    val dispatcher: CoroutineDispatcher = Executors.newFixedThreadPool(2) { work ->
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            work.run()
        }, "goattv-calm-${count.incrementAndGet()}").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /** [block] fora da thread principal: aqui mesmo se já se está no [Calm], senão com a prioridade normal (há quem espere). */
    suspend fun <T> io(block: suspend () -> T): T =
        if (coroutineContext[ContinuationInterceptor] === dispatcher) block() else withContext(Dispatchers.IO) { block() }
}
