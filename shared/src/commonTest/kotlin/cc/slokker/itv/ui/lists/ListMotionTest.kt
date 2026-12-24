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
        assertTrue(ListWheel.ENDLESS_FROM > 2 * SideIsland.REACH + 1)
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

    // ---- A ilha ao lado ----

    private fun opened(words: Float = 200f) = SideIsland().apply { open(4, words, 0.0) }

    @Test
    fun `aberta esta nas medidas do desenho e nao se mexe`() {
        val s = opened()
        assertFalse(s.rests(0.5))
        assertTrue(s.rests(2.0))
        near(36f, s.left(2.0), 0.2f)
        near(118f, s.width(2.0), 0.2f)
        near(616f, s.height(2.0), 1f)
        near(16f + 200 + 50, s.dropLength(2.0), 0.3f)
        near(26f, s.fillet(2.0), 0.1f)
        near(1.17f, s.tileScale(0f, 2.0))
        near(0.93f, s.tileScale(2f, 2.0))
        near(96f, s.tileY(1f))
        near(-183f, s.tileY(-2f))
        assertEquals(0f, s.tileAlpha(3.8f, 2.0))
        near(1f, s.wordsAlpha(2.0))
        near(0f, s.oldAlpha(2.0))
        near(1f, s.shade(2.0))
    }

    @Test
    fun `num ecra baixo a capsula cabe`() {
        val s = opened().apply { screen = 600f }
        near(600f - 2 * SideIsland.EDGE, s.height(2.0), 1f)
        assertEquals(300f, s.centre)
    }

    @Test
    fun `um passo leva a roda e a gota com as palavras`() {
        val s = opened(200f)
        s.step(5, 300f, 2.0, run = false)
        // As palavras de antes saem antes de as novas chegarem, para o lado para onde a lista anda.
        assertTrue(s.oldAlpha(2.05) > 0.3f && s.wordsAlpha(2.05) < 0.05f)
        assertTrue(s.oldY(2.1) < 0 && s.wordsY(2.1) > 0)
        near(0f, s.oldAlpha(2.14))
        near(1f, s.wordsAlpha(2.25))
        near(5f, s.position(3.2), 0.005f)
        near(366f, s.dropLength(3.2), 0.5f)
        // Para cima, ao contrário; com a tecla carregada mudam logo.
        s.step(4, 200f, 4.0, run = false)
        assertTrue(s.oldY(4.1) > 0 && s.wordsY(4.1) < 0)
        s.step(3, 200f, 6.0, run = true)
        assertEquals(1f, s.wordsAlpha(6.0))
        assertEquals(0f, s.oldAlpha(6.0))
        assertEquals(0f, s.wordsY(6.0))
    }

    @Test
    fun `no OK dobra-se para dentro da gota antes de ela voar`() {
        val s = opened()
        s.choose(2.0)
        assertEquals(2.28, s.fliesAt, 0.0001)
        assertTrue(s.height(s.fliesAt) < SideIsland.DROP + 24, "ainda com ${s.height(s.fliesAt)}")
        near(0f, s.tileAlpha(1f, s.fliesAt), 0.06f)
        assertTrue(s.tileAlpha(0f, s.fliesAt) > 0.99f)
        near(0f, s.wordsAlpha(s.fliesAt + 0.06))
        near(16f + 200 + 50, s.dropLength(s.fliesAt), 12f)
        s.gone()
        assertFalse(s.seen(2.3))
        assertTrue(s.closed)
        near(0f, s.shade(2.4), 0.001f)
    }

    @Test
    fun `fecha para onde saiu e volta a abrir a meio sem saltar`() {
        val s = opened()
        s.close(2.0)
        assertTrue(s.closed)
        assertFalse(s.seen(3.0))
        assertTrue(s.rests(3.5))
        val again = opened()
        again.close(2.0)
        val height = again.height(2.2)
        again.open(4, 200f, 2.2)
        near(height, again.height(2.2), 1f)
        near(616f, again.height(4.0), 1f)
    }

    @Test
    fun `com os grupos fica larga e a gota recolhe-se`() {
        val s = opened()
        s.hold(true, 200f, 2.0)
        s.widen(true, 2.0)
        near(336f, s.width(3.5), 0.5f)
        near(36f, s.left(3.5), 0.2f)
        near(0f, s.dropLength(3.5), 0.2f)
        near(0f, s.wordsAlpha(2.2))
        near(1f, s.rowAlpha(0f, 3.5))
        near(0.6f, s.rowAlpha(2f, 3.5))
        near(59f, s.radius(3.5), 0.2f)
        s.widen(false, 4.0)
        s.hold(false, 200f, 4.0)
        near(118f, s.width(5.5), 0.5f)
        near(266f, s.dropLength(5.5), 0.5f)
        near(1f, s.wordsAlpha(5.5))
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
