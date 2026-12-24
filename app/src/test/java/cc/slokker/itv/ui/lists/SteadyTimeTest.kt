package cc.slokker.itv.ui.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyTimeTest {
    private val refresh = 1_000_000_000L / 60
    private val time = SteadyTime(0)

    /** Um frame demorado no meio de outros não faz saltar o que se mexe, e o seguinte já anda ao passo de sempre. */
    @Test
    fun aLongFrameDoesNotJump() {
        var at = 0L
        repeat(10) {
            at += refresh
            val before = time.time
            assertEquals(refresh / 1e9, time.frame(at) - before, 1e-6)
        }
        val before = time.time
        at += 9 * refresh
        val late = time.frame(at)
        assertTrue("saltou ${(late - before) * 60} frames", late - before < 2.1 * refresh / 1e9)
        at += refresh
        assertEquals(refresh / 1e9, time.frame(at) - late, 1e-6)
    }

    /** Numa TV sempre lenta, o movimento demora o que tem de demorar. */
    @Test
    fun allSlowFramesKeepTheSpeed() {
        for (i in 1..40) time.frame(6 * refresh * i)
        assertTrue("só passaram ${time.time * 60} de 240 frames", time.time > 225 * refresh / 1e9)
    }

    /** Com tudo parado conta o tempo de verdade: é por ele que se sabe se duas teclas foram seguidas. */
    @Test
    fun restCountsInFull() {
        time.frame(refresh)
        time.rest(5_000_000_000)
        assertEquals(5.0, time.time, 1e-6)
    }

    /** Um frame com a hora de antes do toque (o ecrã já o tinha marcado) não anda para trás. */
    @Test
    fun neverGoesBack() {
        time.rest(1_000_000_000)
        assertEquals(1.0, time.frame(990_000_000), 1e-9)
    }

    /** A meia velocidade (a definição do sistema), tudo demora o dobro. */
    @Test
    fun followsTheSystemSpeed() {
        time.scale = 2f
        time.rest(1_000_000_000)
        assertEquals(0.5, time.time, 1e-9)
    }
}
