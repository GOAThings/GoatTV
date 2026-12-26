package cc.slokker.itv.ui.morph

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** O menu do telemóvel no ecrã do desenho 95: 412 de largura, 892 de altura. */
class PhoneMenuTest {
    private fun menu(rtl: Boolean = false) = PhoneMenu().apply { place(412f, 892f - PhoneMenu.BOTTOM, rtl) }

    private fun assertSpot(left: Float, top: Float, width: Float, height: Float, it: Spot) {
        for ((want, got) in listOf(left to it.left, top to it.top, width to it.width, height to it.height)) assertEquals(want, got, 0.1f)
    }

    /** Uma página comprida lida até [to], de 6 em 6. Devolve a hora. */
    private fun PhoneMenu.read(from: Float, to: Float, now: Double, room: Float = 2_000f): Double {
        var t = now
        val steps = (kotlin.math.abs(to - from) / 6).toInt().coerceAtLeast(1)
        for (i in 0..steps) {
            scrolled(from + (to - from) * i / steps, room, t)
            t += 0.016
        }
        return t
    }

    @Test
    fun theMeasuresOfTheDesign() {
        val m = menu()
        assertSpot(14f, 808f, 384f, 64f, m.bar(0.0))
        // O canal em pequeno, em cada canto: em baixo, por cima da barra.
        assertSpot(198f, 688f, 200f, 110f, m.corner(left = false, top = false, 200f, 110f, PhoneMenu.HEAD, 0.0))
        assertSpot(14f, 688f, 200f, 110f, m.corner(left = true, top = false, 200f, 110f, PhoneMenu.HEAD, 0.0))
        assertSpot(198f, 104f, 200f, 110f, m.corner(left = false, top = true, 200f, 110f, PhoneMenu.HEAD, 0.0))
        assertEquals(94f, PhoneMenu.room(0f))
        assertEquals(892f - 688f + PhoneMenu.GAP, PhoneMenu.room(110f))
        assertSpot(18f, 812f, 75.2f, 56f, m.lens(0.0))
        assertSpot(18f + 4 * 75.2f, 808f, 75.2f, 64f, m.tab(4, 0.0))
        m.read(0f, 200f, 1.0)
        assertTrue(m.small)
        assertSpot(14f, 818f, 54f, 54f, m.bar(9.0))
        // Encolhida: do lado do botão fica por cima dele, do outro desce até ao fim; em cima não se mexe.
        assertSpot(14f, 698f, 200f, 110f, m.corner(left = true, top = false, 200f, 110f, PhoneMenu.HEAD, 9.0))
        assertSpot(198f, 762f, 200f, 110f, m.corner(left = false, top = false, 200f, 110f, PhoneMenu.HEAD, 9.0))
        assertSpot(14f, 104f, 200f, 110f, m.corner(left = true, top = true, 200f, 110f, PhoneMenu.HEAD, 9.0))
        // O ícone da página fica no meio do botão; os outros, os nomes e a cápsula já não se veem.
        assertEquals(14f + 27f, m.tab(0, 9.0).let { it.left + it.width / 2 }, 0.1f)
        assertEquals(listOf(1f, 0f, 0f, 0f), listOf(m.tabSeen(0, 9.0), m.tabSeen(1, 9.0), m.wordSeen(9.0), m.lensSeen(9.0)))
        assertTrue(m.rests(9.0))
    }

    @Test
    fun readingDownShrinksItAndUpOpensIt() {
        val m = menu()
        var t = m.read(0f, 20f, 1.0)
        assertFalse(m.small)
        t = m.read(20f, 30f, t)
        assertTrue(m.small)
        // Um pouco para trás não chega; conta-se de onde se virou.
        t = m.read(30f, 400f, t)
        t = m.read(400f, 380f, t)
        assertTrue(m.small)
        t = m.read(380f, 370f, t)
        assertFalse(m.small)
        // E o mesmo outra vez para baixo.
        t = m.read(370f, 390f, t)
        assertFalse(m.small)
        m.read(390f, 400f, t)
        assertTrue(m.small)
    }

    @Test
    fun theTopAndTheEndsOfThePage() {
        val m = menu()
        // Devagar até ao cimo: abre lá.
        var t = m.read(0f, 30f, 1.0)
        assertTrue(m.small)
        t = m.read(30f, 12f, t)
        assertTrue(m.small)
        t = m.read(12f, 0f, t)
        assertFalse(m.small)
        // Puxada para lá do fim, a página volta sozinha: não é a pessoa a andar para cima.
        t = m.read(0f, 560f, t, room = 500f)
        t = m.read(560f, 500f, t, room = 500f)
        assertTrue(m.small)
        // Nem quando a lista, afinal, é mais curta.
        m.scrolled(430f, 430f, t)
        assertTrue(m.small)
        // Nem o contrário no princípio.
        m.open(t)
        t = m.read(-60f, 0f, t)
        assertFalse(m.small)
        // Uma página que mal anda nunca a encolhe.
        m.read(0f, 60f, t, room = 60f)
        assertFalse(m.small)
    }

    @Test
    fun anotherPageOpensIt() {
        val m = menu()
        val t = m.read(0f, 200f, 1.0)
        m.go(2, t)
        assertFalse(m.small)
        assertEquals(2, m.page)
        assertEquals(2, m.lit(t + 3))
        // A página nova pode já estar a meio: só conta o que se andar nela.
        m.scrolled(900f, 2_000f, t + 1)
        assertFalse(m.small)
        // Encolhida, tocar no botão só a abre.
        val later = m.read(900f, 1_000f, t + 2)
        assertTrue(m.small)
        m.press(40f, 840f, later)
        assertEquals(-1, m.release(later + 0.05))
        assertFalse(m.small)
        assertEquals(2, m.page)
    }

    @Test
    fun aTapChoosesWhatIsUnderTheFinger() {
        val m = menu()
        for (i in 0..4) {
            m.press(18f + 75.2f * (i + 0.5f), 840f, i.toDouble())
            assertFalse(m.holding)
            assertEquals(i, m.release(i + 0.08))
            m.go(i, i + 0.08)
            assertEquals(0f, m.held(i + 0.1))
        }
        // A cápsula escorrega até lá.
        m.go(0, 10.0)
        assertTrue(m.lens(10.1).left in 20f..300f)
        assertSpot(18f, 812f, 75.2f, 56f, m.lens(14.0))
    }

    @Test
    fun theLensGoesWithTheFinger() {
        val m = menu()
        m.press(55f, 840f, 1.0)
        assertFalse(m.linger(1.1))
        assertFalse(m.rests(1.1))
        assertTrue(m.linger(1.3))
        assertTrue(m.holding)
        // Cresce 10 para cada lado e 12 para cima e para baixo, e fica no meio do dedo; a barra também cresce, nas pontas.
        assertSpot(55.6f - 37.6f - 10f, 800f, 95.2f, 80f, m.lens(3.0))
        assertSpot(7f, 808f, 398f, 64f, m.bar(3.0))
        var ticks = 0
        var t = 3.0
        for (x in 55..206 step 3) {
            if (m.drag(x.toFloat(), 838f, t)) ticks++
            t += 0.016
        }
        assertEquals(2, ticks)
        assertEquals(2, m.over)
        assertEquals(204f, m.lens(t + 1).let { it.left + it.width / 2 }, 2f)
        assertEquals(2, m.release(t + 1))
        m.go(2, t + 1)
        assertFalse(m.holding)
        assertSpot(18f + 2 * 75.2f, 812f, 75.2f, 56f, m.lens(t + 5))
    }

    @Test
    fun leavingTheBarUpwardsChoosesNothing() {
        val m = menu()
        m.press(55f, 840f, 1.0)
        m.drag(200f, 760f, 1.1)
        assertTrue(m.holding)
        m.drag(200f, 740f, 1.2)
        assertFalse(m.holding)
        m.drag(200f, 840f, 1.3)
        assertEquals(-1, m.release(1.4))
        assertSpot(18f, 812f, 75.2f, 56f, m.lens(6.0))
    }

    @Test
    fun fromRightToLeftItIsTheOtherWayRound() {
        val m = menu(rtl = true)
        assertSpot(412f - 18f - 75.2f, 812f, 75.2f, 56f, m.lens(0.0))
        m.press(30f, 840f, 1.0)
        assertEquals(4, m.release(1.05))
        m.read(0f, 200f, 2.0)
        assertSpot(412f - 14f - 54f, 818f, 54f, 54f, m.bar(9.0))
        // O botão está à direita: é desse lado que o canal em pequeno fica por cima dele.
        assertSpot(198f, 698f, 200f, 110f, m.corner(left = false, top = false, 200f, 110f, PhoneMenu.HEAD, 9.0))
        assertSpot(14f, 762f, 200f, 110f, m.corner(left = true, top = false, 200f, 110f, PhoneMenu.HEAD, 9.0))
    }

    @Test
    fun withoutAnimationsItChangesAtOnce() {
        val m = menu().apply { still = true }
        m.press(55f, 840f, 1.0)
        m.drag(204f, 840f, 1.5)
        assertEquals(0f, m.held(1.5))
        assertSpot(18f + 2 * 75.2f, 812f, 75.2f, 56f, m.lens(1.5))
        assertEquals(2, m.release(1.5))
        m.go(2, 1.5)
        m.read(0f, 200f, 2.0)
        assertSpot(14f, 818f, 54f, 54f, m.bar(2.6))
        assertTrue(m.rests(2.6))
    }
}
