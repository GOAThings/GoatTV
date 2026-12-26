package cc.slokker.itv.ui.lists

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListMotionTest {
    private fun near(expected: Float, actual: Float, off: Float = 0.01f) = assertTrue(abs(expected - actual) <= off, "esperava $expected e é $actual")

    // ---- A roda ----

    @Test
    fun `do ultimo passa-se ao primeiro e a roda nao tem fim`() {
        assertEquals(12, ListWheel.step(11, 1, 12))
        assertEquals(0, ListWheel.item(12, 12))
        assertEquals(11, ListWheel.item(-1, 12))
        assertEquals(59_999, ListWheel.item(-1, 60_000))
        assertEquals(5, ListWheel.item(5 + 12 * 7, 12))
    }

    @Test
    fun `com poucos canais a volta passa por todos e nenhum se ve duas vezes`() {
        assertEquals(0, ListWheel.step(2, 1, 3))
        assertEquals(2, ListWheel.step(0, -1, 3))
        assertEquals(-1, ListWheel.item(-1, 3))
        assertEquals(-1, ListWheel.item(3, 3))
        assertEquals(0, ListWheel.step(0, 1, 1))
        assertEquals(1, ListWheel.step(0, 1, 2))
        assertEquals(0, ListWheel.step(1, 1, 2))
        assertEquals(0, ListWheel.step(0, 1, 0))
        assertEquals(-1, ListWheel.item(0, 0))
        // Os que se veem de uma vez (o do meio, e os outros até à ponta) nunca chegam para se repetirem.
        assertEquals(0f, BesideWheel().edge(ListWheel.ENDLESS_FROM / 2f))
    }

    @Test
    fun `vai-se para um canal pelo lado mais perto`() {
        assertEquals(12, ListWheel.nearest(11, 0, 12))
        assertEquals(-1, ListWheel.nearest(0, 11, 12))
        assertEquals(26, ListWheel.nearest(24, 2, 12))
        assertEquals(2, ListWheel.nearest(0, 2, 5))
        assertEquals(0, ListWheel.nearest(3, 9, 0))
    }

    // ---- As molas ----

    @Test
    fun `uma mola e a mesma dos filmes`() {
        val m = Moving()
        m.go(1f, 0.42f, 0.78f, now = 5.0)
        for (t in listOf(0.0, 0.05, 0.2, 0.4, 0.9)) near(Moving.spring(t, 0.42f, 0.78f), m.value(5 + t), 0.001f)
        m.snap(0f)
        m.go(1f, 0.34f, 1f, now = 5.0)
        for (t in listOf(0.05, 0.2, 0.6)) near(Moving.spring(t, 0.34f, 1f), m.value(5 + t), 0.001f)
        assertEquals(1f, Moving.spring(3.0, 0.42f, 0.78f), 0.0001f)
    }

    @Test
    fun `muda de destino a meio sem saltar nem travar`() {
        val m = Moving()
        m.go(1f, 0.36f, 0.84f, now = 0.0)
        val before = m.value(0.12) - m.value(0.119)
        val at = m.value(0.12)
        m.go(2f, 0.36f, 0.84f, now = 0.12)
        near(at, m.value(0.12), 0.0001f)
        near(before, m.value(0.121) - m.value(0.12), 0.0006f)
        near(2f, m.value(2.0), 0.0001f)
        assertFalse(m.rests(0.2, 0.002f))
        assertTrue(m.rests(1.6, 0.002f))
    }

    @Test
    fun `espera pela hora dela`() {
        val m = Moving(3f)
        m.go(5f, 0.4f, 1f, now = 1.0, after = 0.5)
        assertEquals(3f, m.value(1.4))
        assertFalse(m.rests(1.4, 0.1f))
        near(5f, m.value(4.0))
        m.ease(0f, 0.2f, now = 4.0)
        near(2.5f, m.value(4.1))
        assertEquals(0f, m.value(4.3))
        assertTrue(m.rests(4.3, 0.1f))
    }

    // ---- O voo para a ilha dos avisos ----

    @Test
    fun `parte de onde a lista a deixou e pousa onde a ilha a quer`() {
        val f = IslandFlight(36f, 297f, 340f, 126f, 1.0)
        f.go(640f, 32f, 260f, 75f, 1.0)
        near(206f, f.centreX(1.0), 0.01f)
        near(360f, f.centreY(1.0), 0.01f)
        near(340f, f.width(1.0), 0.01f)
        near(126f, f.height(1.0), 0.01f)
        near(59f, f.travel(59f, 48f, 1.0), 0.01f)
        assertEquals(0f, f.words(1.1))
        assertFalse(f.landed(1.3))
        near(640f, f.centreX(2.6), 0.5f)
        near(69.5f, f.centreY(2.6), 0.5f)
        near(48f, f.travel(59f, 48f, 2.6), 0.1f)
        assertEquals(1f, f.words(1.5))
        assertTrue(f.landed(2.6))
        // A ilha quer outro tamanho a meio: vai para ele sem saltar.
        val g = IslandFlight(36f, 297f, 340f, 126f, 0.0)
        g.go(640f, 32f, 260f, 75f, 0.0)
        val w = g.width(0.2)
        g.go(640f, 32f, 420f, 75f, 0.2)
        near(w, g.width(0.2), 0.01f)
        near(420f, g.width(2.0), 0.5f)
    }
}
