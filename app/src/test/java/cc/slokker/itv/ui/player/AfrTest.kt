package cc.slokker.itv.ui.player

import cc.slokker.itv.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Para que modo vai a TV, e quando (a medida da cadência é do núcleo partilhado, ver FpsEstimatorTest). */
class AfrTest {
    @Test
    fun entrelacadoVaiPara50Hz() {
        // 1080i50 / 576i: 25 imagens com os dois campos, ou 50 se o descodificador os separar.
        val modes = listOf(1 to 60f, 2 to 59.94f, 3 to 50f, 4 to 24f)
        assertEquals(3, FrameRateMatcher.bestMode(modes, 25f))
        assertEquals(3, FrameRateMatcher.bestMode(modes, 50f))
        assertEquals(2, FrameRateMatcher.bestMode(modes, 29.97f))
    }

    @Test
    fun desligadoNuncaMuda() {
        val s = AfrSession()
        assertNull(s.onFps(Prefs.AfrMode.OFF, 25f))
    }

    @Test
    fun aoComecarSoNoPrimeiroCanal() {
        val s = AfrSession()
        assertEquals(25f, s.onFps(Prefs.AfrMode.START, 25f))
        // A mesma medida outra vez, ou outro canal: fica como está.
        assertNull(s.onFps(Prefs.AfrMode.START, 25f))
        s.newChannel()
        assertNull(s.onFps(Prefs.AfrMode.START, 29.97f))
        // Saiu-se do player (a TV voltou ao modo normal): ao voltar, muda outra vez.
        s.reset()
        assertEquals(29.97f, s.onFps(Prefs.AfrMode.START, 29.97f))
    }

    @Test
    fun sempreEmCadaCanal() {
        val s = AfrSession()
        assertEquals(25f, s.onFps(Prefs.AfrMode.ALWAYS, 25f))
        assertNull(s.onFps(Prefs.AfrMode.ALWAYS, 25f))
        s.newChannel()
        assertEquals(59.94f, s.onFps(Prefs.AfrMode.ALWAYS, 59.94f))
    }
}
