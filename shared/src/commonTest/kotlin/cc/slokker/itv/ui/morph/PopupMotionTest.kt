package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Os popups da ilha (84, 85, 86b e 89): os movimentos com as contas dos filmes, e o que se pode fazer em cada um. */
class PopupMotionTest {
    /** A mola dos filmes: de 0 a 1, [t] segundos depois. */
    private fun sp(t: Double, response: Double, damping: Double): Double {
        if (t <= 0) return 0.0
        val w = 2 * PI / response
        val d = w * sqrt(1 - damping * damping)
        return 1 - exp(-damping * w * t) * (cos(d * t) + damping * w / d * sin(d * t))
    }

    private fun near(expected: Double, actual: Float, by: Double = 0.01) = assertTrue(abs(expected - actual) < by, "esperava $expected, veio $actual")

    @Test
    fun `a pilula branca comeca no sitio dela e desliza para os outros`() {
        val pill = SlidingPill()
        pill.go(Spot(36f, 204f, 120f, 50f), 1.0)
        assertEquals(36f, pill.spot(1.0).left)
        pill.go(Spot(166f, 204f, 180f, 50f), 2.0)
        near(36 + 130 * sp(0.12, 0.28, 0.86), pill.spot(2.12).left, 0.1)
        near(120 + 60 * sp(0.12, 0.28, 0.86), pill.spot(2.12).width, 0.1)
        assertFalse(pill.rests(2.12))
        assertTrue(pill.rests(4.0))
    }

    @Test
    fun `sem animacoes a pilula so muda de sitio`() {
        val pill = SlidingPill().apply { still = true }
        pill.go(Spot(0f, 0f, 10f, 10f), 0.0)
        pill.go(Spot(100f, 0f, 10f, 10f), 1.0)
        assertEquals(100f, pill.spot(1.0).left)
    }

    @Test
    fun `a bola comeca no 5 e nunca para no lugar vazio`() {
        val pin = PinKeys()
        pin.open(pointed = true, 0.0)
        assertEquals(4, pin.chosen)
        assertTrue(pin.move(0, 1, 1.0) && pin.move(0, 1, 1.2))
        assertEquals(10, pin.chosen)
        // À esquerda do 0 não há nada; à direita está o apagar.
        assertFalse(pin.move(-1, 0, 1.4))
        assertTrue(pin.move(1, 0, 1.6))
        assertEquals(PinKeys.ERASE, pin.chosen)
        pin.point(6, 2.0)
        assertFalse(pin.move(0, 1, 2.2))
        assertEquals(6, pin.chosen)
        near(0.0, pin.circleColumn(4.0))
    }

    @Test
    fun `quatro algarismos e depois certo ou errado`() {
        val pin = PinKeys()
        pin.open(pointed = false, 0.0)
        assertFalse(pin.type(1, 1.0) || pin.type(2, 1.1) || pin.type(3, 1.2))
        pin.erase(1.3)
        assertEquals("12", pin.digits)
        pin.type(3, 1.4)
        assertTrue(pin.type(4, 1.5))
        // Um quinto antes de se ver se está certo não conta (saía do sítio deles, e a app fechava-se).
        assertFalse(pin.type(5, 1.55))
        assertEquals("1234", pin.digits)
        pin.wrong(1.7)
        assertEquals("", pin.digits)
        // Enquanto está vermelho não se escreve.
        assertTrue(pin.red(2.0) && pin.full(3, 2.0))
        pin.type(9, 2.0)
        assertEquals("", pin.digits)
        assertFalse(pin.red(2.6))
        pin.type(9, 2.7)
        assertEquals("9", pin.digits)
        near(0.4 + 0.6 * sp(0.1, 0.30, 0.5), pin.dotScale(0, 2.8))
        pin.right(3.0)
        assertTrue(pin.right && pin.full(3, 3.1))
    }

    @Test
    fun `as teclas nascem do meio para fora`() {
        val pin = PinKeys()
        pin.open(pointed = true, 0.0)
        // A do meio de cima antes das do lado, e a primeira fila antes da última.
        assertTrue(pin.keyScale(1, 0.2) > pin.keyScale(0, 0.2))
        assertTrue(pin.keyScale(1, 0.2) > pin.keyScale(10, 0.2))
        near(0.5 + 0.5 * sp(0.3 - 0.10 - 0.02, 0.42, 0.70), pin.keyScale(0, 0.3))
        near(sin(0.1 * 33) * exp(-0.1 * 4.4), PinKeys.shake(0.1))
        assertEquals(0f, PinKeys.shake(0.8))
    }

    @Test
    fun `os algarismos das teclas`() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, null, 0, null), (0 until PinKeys.KEYS).map(PinKeys::digit))
    }

    @Test
    fun `uma luz corre da fonte que falhou para a seguinte`() {
        val route = SourceRoute()
        route.mark(listOf(SourceMark.FAILED, SourceMark.TRYING, SourceMark.WAITING), 1.0)
        assertEquals(0f, route.light(0, 1.0))
        assertEquals(1f, route.light(0, 1.3))
        // A seguinte só se vê a tentar quando a luz lá chega.
        assertEquals(SourceMark.WAITING, route.shown(1, 1.1))
        assertEquals(SourceMark.TRYING, route.shown(1, 1.25))
        route.mark(listOf(SourceMark.FAILED, SourceMark.FAILED, SourceMark.TRYING), 5.0)
        assertEquals(SourceMark.FAILED, route.shown(1, 5.0))
        assertEquals(0f, route.light(1, 5.0))
        // O que não mudou não volta a saltar.
        near(1.0, route.pop(0, 5.0))
        near(sp(0.1, 0.40, 0.5), route.pop(1, 5.1))
        route.mark(listOf(SourceMark.FAILED, SourceMark.FAILED, SourceMark.ON), 6.0)
        assertEquals(SourceMark.ON, route.shown(2, 6.0))
        assertTrue(route.rests(8.0))
    }

    @Test
    fun `uma linha na mao troca de lugar com as outras`() {
        val list = LiftList()
        list.lay(listOf("a", "b", "c"), 0.0)
        list.choose(1, 0.5)
        list.lift(true, 1.0)
        near(sp(0.1, 0.28, 0.7), list.held(1.1))
        // Sobe um lugar: a pílula vai com ela, e a de cima desce.
        list.lay(listOf("b", "a", "c"), 2.0)
        assertEquals(0, list.chosen)
        near(1 - sp(0.15, 0.38, 0.80), list.place("b", 2.15))
        near(sp(0.15, 0.38, 0.80), list.place("a", 2.15))
        near(1 - sp(0.15, 0.38, 0.80), list.pill(2.15))
        assertTrue(list.dim("a", 2.1) < 1f && list.dim("b", 2.1) == 1f)
        list.lift(false, 3.0)
        assertTrue(list.rests(6.0) && !list.lifted)
        assertEquals(0f, list.held(6.0), 0.001f)
    }

    @Test
    fun `uma linha arrastada muda de lugar a meio do caminho`() {
        val list = LiftList()
        list.lay(listOf("a", "b", "c"), 0.0)
        list.lift(true, 1.0)
        assertEquals(0, list.drag(0.4f))
        assertEquals(0.4f, list.place("a", 1.0), 0.001f)
        assertEquals(1, list.drag(0.2f))
        list.lay(listOf("b", "a", "c"), 1.1)
        // Continua debaixo do dedo: 0,6 linhas abaixo de onde estava.
        assertEquals(0.6f, list.place("a", 1.1), 0.001f)
        assertEquals(0.6f, list.pill(1.1), 0.001f)
        // E não passa das pontas.
        list.drag(9f)
        assertTrue(list.place("a", 1.1) <= 2.41f)
        // Ao largá-la não dá um salto: vai de onde estava para o lugar dela.
        list.lay(listOf("b", "c", "a"), 1.2)
        val was = list.place("a", 1.3)
        list.lift(false, 1.3)
        assertEquals(was, list.place("a", 1.3), 0.001f)
        assertEquals(2f, list.place("a", 4.0), 0.01f)
        assertEquals(2f, list.pill(4.0), 0.01f)
    }

    // ---- Os números no canto (88) ----

    private fun near(expected: Float, actual: Float) = assertTrue(abs(expected - actual) <= 0.6f, "esperava $expected e é $actual")

    private fun corner() = CornerCard(Spot(0f, 0f, 296f, 56f), 28f, 40f).apply { show(10.0) }

    @Test
    fun `do ponto sai a linha e dela o cartao como no filme`() {
        val c = corner()
        for (t in listOf(0.03, 0.1, 0.2, 0.5)) {
            val dot = 56 * Moving.spring(t, 0.32f, 0.80f).coerceIn(0f, 1f)
            val wide = Moving.spring(t - 0.06, 0.48f, 0.74f)
            near(dot + (296 - dot) * wide, c.width(10 + t))
            near(dot, c.height(10 + t))
        }
        assertEquals(1f, c.lineSeen(11.0))
        c.open(430f, 392f, 12.0)
        for (t in listOf(0.05, 0.15, 0.3, 0.8)) {
            val big = Moving.spring(t, 0.50f, 0.80f)
            near(296 + 134 * big, c.width(12 + t))
            near(56 + 336 * big, c.height(12 + t))
        }
        assertEquals(0f, c.lineSeen(12.2))
        assertEquals(1f, c.cardSeen(12.5))
        near(40f, c.round(14.0))
        c.shrink(14.0)
        assertEquals(0f, c.cardSeen(14.2))
        near(296f, c.width(16.0))
        near(56f, c.height(16.0))
        assertEquals(1f, c.lineSeen(16.0))
        assertTrue(c.rests(16.0))
    }

    @Test
    fun `o cartao aberto acerta-se com o que diz e no fim desaparece`() {
        val c = corner()
        c.open(430f, 392f, 12.0)
        c.fit(430f, 600f, 13.0)
        assertTrue(c.height(13.1) in 392f..600f)
        near(600f, c.height(15.0))
        c.hide(15.0)
        assertFalse(c.open)
        assertFalse(c.closed(15.05))
        assertTrue(c.closed(17.0))
        assertTrue(c.seen(17.0) < 0.001f)
    }

    @Test
    fun `sem animacoes a linha e o cartao so aparecem`() {
        val c = CornerCard(Spot(0f, 0f, 296f, 56f), 28f, 40f).apply { still = true }
        c.show(10.0)
        near(296f, c.width(10.0))
        c.open(430f, 392f, 11.0)
        near(430f, c.width(11.0))
        near(392f, c.height(11.0))
    }
}
