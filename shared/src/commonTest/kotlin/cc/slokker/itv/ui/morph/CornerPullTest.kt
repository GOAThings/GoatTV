package cc.slokker.itv.ui.morph

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CornerPullTest {
    private val big = Spot(70f, 24f, 880f, 495f)
    private val small = Spot(960f, 600f, 300f, 169f)
    private val way = CornerPull.way(big, small)

    private fun near(a: Float, b: Float) = assertTrue(abs(a - b) < 0.5f, "$a != $b")

    @Test
    fun `parada esta no sitio dela`() {
        val still = CornerPull.picture(big, small, 0f, 0f, way)
        near(still.left, big.left)
        near(still.top, big.top)
        near(still.width, big.width)
        near(still.height, big.height)
    }

    @Test
    fun `vai com o dedo e no fim do caminho tem o tamanho pequeno`() {
        val end = CornerPull.picture(big, small, 200f, way, way)
        near(end.width, small.width)
        near(end.height, small.height)
        near(end.top + end.height / 2, big.top + big.height / 2 + way)
        near(end.left + end.width / 2, big.left + big.width / 2 + 200f)
        // Para lá do fim já não encolhe mais.
        near(CornerPull.picture(big, small, 0f, way * 1.4f, way).width, small.width)
    }

    @Test
    fun `para cima quase nao anda nem encolhe`() {
        val up = CornerPull.picture(big, small, 30f, -100f, way)
        near(up.width, big.width)
        assertTrue(up.top > big.top - 10f)
        near(up.left, big.left)
    }

    @Test
    fun `um quarto do caminho ou um piparote chega`() {
        assertFalse(CornerPull.stays(way * 0.2f, 0f, way))
        assertTrue(CornerPull.stays(way * 0.3f, 0f, way))
        assertTrue(CornerPull.stays(way * 0.05f, way * 2, way))
        // Atirada para cima volta, mesmo já em baixo.
        assertFalse(CornerPull.stays(way * 0.8f, -way * 2, way))
        assertFalse(CornerPull.stays(-10f, 0f, way))
    }

    @Test
    fun `fica no lado para onde a levaram`() {
        assertTrue(CornerPull.left(400f, 0f, 70f, 1280f))
        assertFalse(CornerPull.left(900f, 0f, 70f, 1280f))
        // Largada quase ao meio, conta para onde ia.
        assertTrue(CornerPull.left(720f, -900f, 70f, 1280f))
        assertFalse(CornerPull.left(620f, 900f, 70f, 1280f))
    }

    @Test
    fun `a pagina do canal apaga se antes do fim`() {
        assertEquals(1f, CornerPull.page(CornerPull.turned(0f)))
        assertEquals(0f, CornerPull.behind(CornerPull.turned(0f)))
        assertEquals(0f, CornerPull.page(CornerPull.turned(0.6f)))
        assertEquals(1f, CornerPull.behind(CornerPull.turned(0.6f)))
        // Nunca as duas bem à vista.
        for (i in 0..100) assertTrue(CornerPull.page(i / 100f) * CornerPull.behind(i / 100f) < 0.05f, "$i")
    }

    @Test
    fun `num ecra baixo o caminho nao fica curto de mais`() {
        assertTrue(CornerPull.way(big, Spot(900f, 100f, 300f, 169f)) >= big.height * 0.5f)
    }
}
