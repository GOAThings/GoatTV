package cc.slokker.itv.ui.lists

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** As listas de favoritos dentro da forma do canal ([ListAsk]), na ilha ao lado e na do cimo. */
class ListAskTest {
    private fun near(expected: Float, actual: Float, off: Float = 0.5f) = assertTrue(abs(expected - actual) <= off, "esperava $expected e é $actual")

    private fun side() = SideIsland().apply {
        count = 40
        open(4, 200f, 0.0)
    }

    @Test
    fun `a gota cresce com as linhas e volta a ser a de sempre`() {
        val s = side()
        val was = s.dropLength(2.0)
        near(SideIsland.DROP, s.dropTall(2.0))
        assertFalse(s.ask.seen(2.0))
        assertEquals(0f, s.ask.question(2.0))
        s.ask.open(4, 2.0)
        assertFalse(s.rests(2.1))
        near(SideIsland.ASK, s.dropLength(4.0))
        // O nome, a pergunta, quatro linhas e a margem.
        near(90f + 4 * 52 + 24, s.dropTall(4.0))
        near(32f, s.dropDown(4.0))
        near(40f, s.dropRadius(4.0))
        assertEquals(1f, s.ask.question(4.0))
        assertEquals(1f, s.ask.rowAlpha(3, 4.0))
        assertTrue(s.rests(4.0))
        s.ask.close(4.0)
        near(0f, s.ask.rowAlpha(0, 4.2), 0.01f)
        near(was, s.dropLength(6.0))
        near(SideIsland.DROP, s.dropTall(6.0))
        assertEquals(0f, s.ask.question(6.0))
        assertTrue(s.rests(6.0))
    }

    @Test
    fun `nunca sai do lado a direito da capsula`() {
        val s = side().apply { ask.most = askRoom }
        s.ask.open(20, 2.0)
        val half = s.dropTall(4.0) / 2
        assertTrue(half + s.dropDown(4.0) <= s.tall / 2 - SideIsland.WIDTH / 2, "sai por baixo")
        // Não cabendo todas, vê-se meia: percebe-se que há mais.
        near(0.5f, (s.ask.height - 90 - 24) / 52 % 1, 0.01f)
        near(1f, s.ask.rowAlpha(0, 4.0), 0.01f)
        assertTrue(s.ask.rowAlpha(12, 4.0) < 0.01f)
        // Com poucos canais a cápsula fica inteira enquanto isso.
        val few = SideIsland().apply { count = 2; open(0, 200f, 0.0) }
        val high = few.height(2.0)
        few.ask.open(4, 2.0)
        near(few.tall, few.height(4.0))
        few.ask.close(4.0)
        near(high, few.height(6.0))
    }

    @Test
    fun `a placa vai para a linha escolhida, e as linhas deslizam para ela caber`() {
        val a = ListAsk()
        a.open(20, 0.0)
        assertTrue(a.marked(0, 1.0))
        near(a.rowY(0, 1.0), a.markY(1.0))
        a.to(15, 1.0)
        assertTrue(a.marked(15, 3.0))
        near(a.rowY(15, 3.0), a.markY(3.0))
        assertTrue(a.markY(3.0) in a.head..a.height, "a linha 15 não se vê: ${a.markY(3.0)} de ${a.height}")
        assertEquals(1f, a.rowAlpha(15, 3.0))
        a.to(19, 3.0)
        near(a.height - ListAsk.FOOT - ListAsk.ROW / 2, a.markY(5.0))
        // Outra vez aberta, do princípio.
        a.close(5.0)
        a.open(4, 7.0)
        assertTrue(a.marked(0, 7.0))
        near(a.head + ListAsk.ROW / 2, a.markY(7.0))
    }

    @Test
    fun `na ilha do cimo a linha do canal fica no sitio e as outras saem`() {
        val s = TopList().apply { count = 40; open(4, 0f, 0.0) }
        // A correr, tem cinco linhas.
        for (i in 1..6) s.step(4 + i, 0f, 1.0 + i * 0.05, run = true)
        s.tick(1.4)
        val y = s.rowY(0f, 4.0)
        s.ask.head = s.high + 2
        s.ask.open(4, 1.5)
        var t = 1.5
        while (t < 4) {
            s.tick(t)
            t += 1.0 / 60
        }
        near(TopList.TOP + s.high / 2, s.rowY(0f, 4.0))
        near(s.ask.height, s.height(4.0))
        assertTrue(s.rowAlpha(1f, 4.0) < 0.01f)
        assertEquals(1f, s.rowAlpha(0f, 4.0))
        assertTrue(y > 0)
        s.ask.close(4.0)
        near(s.high, s.height(6.0))
        assertTrue(s.rowAlpha(1f, 6.0) > 0.05f)
        assertTrue(s.rests(6.0))
    }

    @Test
    fun `com as animacoes desligadas esta logo toda aberta`() {
        val s = SideIsland().apply {
            still = true
            count = 40
            open(4, 200f, 0.0)
        }
        s.ask.open(4, 1.0)
        near(322f, s.dropTall(1.0))
        assertEquals(1f, s.ask.question(1.0))
        assertTrue(s.ask.rowAlpha(0, 1.02) < 0.2f)
        assertEquals(1f, s.ask.rowAlpha(3, 1.2))
        s.ask.close(2.0)
        near(SideIsland.DROP, s.dropTall(2.0))
        assertEquals(0f, s.ask.rowAlpha(0, 2.0))
    }
}
