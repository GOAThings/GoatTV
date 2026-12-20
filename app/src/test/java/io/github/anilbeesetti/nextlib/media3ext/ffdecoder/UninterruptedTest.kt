package io.github.anilbeesetti.nextlib.media3ext.ffdecoder

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class UninterruptedTest {
    /** Interrompe a thread antes e durante o fecho: tem de esperar pelo fim dele, e ficar interrompida. */
    @Test
    fun oFechoAcabaMesmoInterrompido() {
        val started = CountDownLatch(1)
        val closed = AtomicBoolean()
        val waited = AtomicBoolean()
        val still = AtomicBoolean()
        val t = thread {
            Thread.currentThread().interrupt()
            uninterrupted {
                started.countDown()
                val decoding = thread { Thread.sleep(200) }
                decoding.join()
                closed.set(true)
            }
            waited.set(closed.get())
            still.set(Thread.currentThread().isInterrupted)
        }
        started.await()
        repeat(3) { t.interrupt(); Thread.sleep(20) }
        t.join()
        assertTrue(waited.get())
        assertTrue(still.get())
    }
}
