package cc.slokker.itv.ui.morph

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** O leitor do telemóvel puxado para baixo (e para cima), num ecrã com 393 de largura. */
class PlayerPullTest {
    private val big = Spot(0f, 59f, 393f, 221f)
    private val small = Spot(16f, 690f, 84f, 47f)
    private val way = PlayerPull.way(big, small)

    private fun centre(p: PlayerPull, now: Double) = p.picture(big, small, now).let { it.top + it.height / 2 }

    @Test
    fun thePictureGoesWithTheFinger() {
        val p = PlayerPull()
        p.grab(1.0)
        assertEquals(59f + 110.5f, centre(p, 1.0), 0.01f)
        for (by in listOf(1f, 37f, 200f, way)) {
            p.drag(by, way)
            assertEquals(59f + 110.5f + by, centre(p, 1.0), 0.05f)
        }
        // Para lá dos dois sítios não há caminho.
        p.drag(way + 200, way)
        assertEquals(1f, p.value(1.0))
        p.drag(-80f, way)
        assertEquals(0f, p.value(1.0))
        // Nas pontas está exatamente nos sítios.
        p.snap(small = true)
        p.picture(big, small, 2.0).let { assertEquals(listOf(16f, 690f, 84f, 47f), listOf(it.left, it.top, it.width, it.height)) }
    }

    @Test
    fun aQuarterOfTheWayIsEnough() {
        assertTrue(dropped(0.27f, 0f))
        assertFalse(dropped(0.23f, 0f))
        // De pequena, é o mesmo para cima.
        assertFalse(dropped(-0.27f, 0f, small = true))
        assertTrue(dropped(-0.23f, 0f, small = true))
    }

    @Test
    fun soIsAFlick() {
        assertTrue(dropped(0.04f, 700f))
        assertFalse(dropped(-0.04f, -700f, small = true))
        // Puxada para baixo e largada a ir para cima: a pessoa mudou de ideias.
        assertFalse(dropped(0.6f, -700f))
        // Devagar não é um piparote.
        assertFalse(dropped(0.04f, 300f))
    }

    private fun dropped(part: Float, speed: Float, small: Boolean = false): Boolean {
        val p = PlayerPull(small)
        p.grab(1.0)
        p.drag(part * way, way)
        return p.drop(speed, way, 1.0).also { assertEquals(it, p.small) }
    }

    /** Ao largar segue com a velocidade do dedo, e chega ao fim sem sair do sítio mais do que um bocadinho. */
    @Test
    fun itNeverJumps() {
        for (speed in listOf(-900f, 0f, 400f, 1_500f, 6_000f)) {
            val p = PlayerPull()
            p.grab(1.0)
            p.drag(0.4f * way, way)
            val before = centre(p, 1.0)
            p.drop(speed, way, 1.0)
            assertEquals(before, centre(p, 1.0), 0.05f)
            // (O primeiro instante anda ao ritmo a que o dedo ia; a mola só depois se sente.)
            assertEquals(speed.coerceIn(-9 * way, 9 * way), (centre(p, 1.0005) - before) / 0.0005f, 60f)
            var last = before
            var now = 1.0
            while (now < 3.0) {
                now += 1 / 120.0
                val at = centre(p, now)
                assertTrue(abs(at - last) < abs(speed) / 120 + 0.12f * way, "a jump at $now with $speed")
                assertTrue(p.value(now) in -0.02f..1.02f, "too far at $now with $speed: ${p.value(now)}")
                last = at
            }
            assertTrue(p.rests(3.0))
            assertEquals(if (p.small) 1f else 0f, p.value(3.0), 0.001f)
        }
    }

    /** Apanhada a meio do caminho fica onde está, e vai com o dedo daí. */
    @Test
    fun itCanBeCaughtOnTheWay() {
        val p = PlayerPull()
        p.go(small = true, now = 1.0)
        val before = p.value(1.12)
        assertTrue(before in 0.05f..0.95f)
        p.grab(1.12)
        assertEquals(before, p.value(1.5), 0.0001f)
        p.drag(0.1f * way, way)
        assertEquals((before + 0.1f).coerceAtMost(1f), p.value(1.5), 0.0001f)
        assertFalse(p.rests(1.5))
        // Ainda ia para pequena: é daí que se conta o quarto do caminho.
        assertTrue(p.small)
    }

    @Test
    fun withLessMotionItIsThereAtOnce() {
        val p = PlayerPull()
        p.still = true
        p.grab(1.0)
        p.drag(0.3f * way, way)
        assertEquals(0.3f, p.value(1.0), 0.0001f)
        p.drop(0f, way, 1.0)
        assertEquals(1f, p.value(1.0))
        assertTrue(p.rests(1.0))
    }

    /** Uma coisa sai enquanto a outra aparece, e nas pontas só se vê uma. */
    @Test
    fun oneFadesIntoTheOther() {
        val p = PlayerPull()
        assertEquals(listOf(1f, 0f, 0f), listOf(p.page(0.0), p.bar(0.0), p.round(9f, 0.0)))
        p.grab(1.0)
        var page = 1f
        var bar = 0f
        for (i in 1..20) {
            p.drag(i / 20f * way, way)
            assertTrue(p.page(1.0) <= page && p.bar(1.0) >= bar)
            page = p.page(1.0)
            bar = p.bar(1.0)
        }
        assertEquals(listOf(0f, 1f, 1f, 9f), listOf(page, bar, p.behind(1.0), p.round(9f, 1.0)))
    }

    @Test
    fun sidewaysChangesTheChannel() {
        assertTrue(PlayerPull.upright(4f, 11f))
        assertFalse(PlayerPull.upright(11f, 4f))
        assertEquals(1, PlayerPull.channel(-120f, 0f, 393f, rtl = false))
        assertEquals(-1, PlayerPull.channel(120f, 0f, 393f, rtl = false))
        assertEquals(-1, PlayerPull.channel(-120f, 0f, 393f, rtl = true))
        // Pouco, e devagar: nada. Um piparote chega; a voltar para trás não.
        assertEquals(0, PlayerPull.channel(-60f, -100f, 393f, rtl = false))
        assertEquals(1, PlayerPull.channel(-40f, -900f, 393f, rtl = false))
        assertEquals(0, PlayerPull.channel(-40f, 900f, 393f, rtl = false))
    }
}
