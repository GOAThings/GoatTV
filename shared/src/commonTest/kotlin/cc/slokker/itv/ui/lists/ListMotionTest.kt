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

    // ---- O canto entre a cápsula e a gota ----

    /** A que distância um ponto (por fora) está de uma forma de cantos redondos, centrada em (0, [cy]=0) de cima a baixo. */
    private fun away(x: Float, y: Float, left: Float, right: Float, half: Float, round: Float): Float {
        val dx = maxOf(left + round - x, x - (right - round), 0f)
        val dy = maxOf(abs(y) - (half - round), 0f)
        return kotlin.math.sqrt(dx * dx + dy * dy) - round
    }

    @Test
    fun `o canto toca na capsula e na gota em todos os momentos`() {
        val join = SoftJoin()
        // A gota a sair, a cápsula a dobrar-se, e as duas coisas ao mesmo tempo.
        for (half in listOf(308f, 200f, 122f, 90f, 70f, 64f, 63f)) for (out in listOf(1f, 5f, 20f, 60f, 90f, 130f, 300f)) for (soft in listOf(8f, 26f, 44f)) {
            assertTrue(join.fit(118f, half, 59f, 118 + out, 63f, 63f, soft))
            val drop = away(join.x, join.y, -500f, 118 + out, 63f, 63f)
            val capsule = away(join.x, join.y, 0f, 118f, half, 59f)
            assertTrue(abs(drop - soft) < 0.1f && abs(capsule - soft) < 0.1f, "$half $out $soft: a $capsule da capsula e $drop da gota")
            assertTrue(join.sweep in -90.01f..0f && join.capsuleTo in -90f..0f && join.dropFrom in -90f..0f)
            // Os arcos encontram-se: onde acaba um começa o outro, na mesma direção.
            near(join.capsuleTo + 180, join.from, 0.01f)
            near(join.dropFrom + 180, join.from + join.sweep, 0.01f)
        }
        // Aberta, é o canto dos desenhos: do lado a direito para o cimo a direito.
        join.fit(118f, 308f, 59f, 418f, 63f, 63f, 26f)
        near(118f + 26, join.x)
        near(-63f - 26, join.y)
        near(180f, join.from)
        near(-90f, join.sweep)
        // Dobrada até à altura da gota, já não há canto: é uma forma só, sem degraus.
        join.fit(118f, 63f, 59f, 418f, 63f, 63f, 26f)
        near(0f, join.sweep, 4f)
        // Um guia mais alto do que a cápsula não tem onde fazer canto.
        assertFalse(join.fit(118f, 200f, 59f, 418f, 260f, 37f, 26f))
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
        val s = SideIsland().apply {
            screen = 600f
            open(4, 200f, 0.0)
        }
        near(600f - 2 * SideIsland.EDGE, s.height(2.0), 1f)
        assertEquals(300f, s.centre)
    }

    @Test
    fun `com poucos canais a capsula so tem a altura deles`() {
        fun height(count: Int) = SideIsland().apply {
            this.count = count
            open(0, 200f, 0.0)
        }.height(2.0)
        near(126f, height(1), 0.5f)
        near(2 * (96f + 28 + 40), height(2), 0.5f)
        assertTrue(height(3) in 400f..560f)
        near(616f, height(5), 1f)
        near(616f, height(60_000), 1f)
        // Com os grupos é sempre inteira, e ao voltar vai para a altura do novo.
        val s = SideIsland().apply {
            count = 2
            open(0, 200f, 0.0)
            groups(true, 0, 200f, 2.0)
        }
        near(616f, s.height(4.0), 1f)
        // Ao lado do guia também: os dois com a mesma altura.
        val beside = SideIsland().apply {
            count = 1
            open(0, 200f, 0.0)
            guide(true, 2.0)
        }
        near(616f, beside.height(4.0), 1f)
        near(beside.height(4.0), beside.guideHeight(4.0), 1f)
        s.count = 40
        s.groups(false, 0, 200f, 4.0)
        near(616f, s.height(6.0), 1f)
        s.count = 1
        s.jump(0, 6.0)
        near(126f, s.height(8.0), 0.5f)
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
        s.groups(true, 4, 200f, 2.0)
        s.group(2, 5, 2.0, jump = true)
        near(336f, s.width(3.5), 0.5f)
        near(36f, s.left(3.5), 0.2f)
        near(0f, s.dropLength(3.5), 0.2f)
        near(0f, s.wordsAlpha(2.2))
        near(59f, s.radius(3.5), 0.2f)
        // Cinco grupos cabem: ficam ao centro, o escolhido em cheio.
        near(1f, s.rowAlpha(2, 5, 3.5))
        near(0.6f, s.rowAlpha(0, 5, 3.5))
        near((s.rowsTop + s.rowsBottom) / 2, s.rowY(2, 5, 3.5), 0.1f)
        s.groups(false, 7, 200f, 4.0)
        near(118f, s.width(5.5), 0.5f)
        near(266f, s.dropLength(5.5), 0.5f)
        near(1f, s.wordsAlpha(5.5))
        near(7f, s.position(4.0))
    }

    @Test
    fun `muitos grupos rolam e os das pontas nao deixam espaco vazio`() {
        val s = opened()
        s.groups(true, 4, 200f, 2.0)
        s.group(0, 40, 2.0, jump = true)
        near(s.rowsTop + s.rowHeight / 2, s.rowY(0, 40, 4.0), 0.1f)
        s.group(39, 40, 4.0, jump = false)
        near(s.rowsBottom - s.rowHeight / 2, s.rowY(39, 40, 6.0), 0.5f)
        near(1f, s.chosen(39, 6.0))
        s.group(20, 40, 6.0, jump = false)
        near((s.rowsTop + s.rowsBottom) / 2, s.rowY(20, 40, 8.0), 0.5f)
        // O que passa da ponta não se vê, e os botões ficam por baixo da lista, dentro da cápsula.
        assertEquals(0f, s.rowAlpha(0, 40, 8.0))
        assertTrue(s.buttonY(0) - SideIsland.BUTTON / 2 > s.rowsBottom)
        assertTrue(s.buttonY(0) + SideIsland.BUTTON / 2 < s.centre + 308)
        near(168f, s.buttonX(1, 3))
    }

    @Test
    fun `a gota cresce ate ser o guia e volta`() {
        val s = opened()
        assertFalse(s.guideSeen(2.0))
        s.guide(true, 2.0)
        // Começa onde a gota estava, agarrada à cápsula.
        near(36f + 118 - 1, s.guideLeft(2.0), 0.3f)
        near(36f + 118 + 266, s.guideRight(2.0), 0.5f)
        near(126f, s.guideHeight(2.0), 0.3f)
        assertEquals(0f, s.guideWords(2.1))
        near(36f + 118 + 16, s.guideLeft(4.0), 0.3f)
        near(36f + 118 + 16 + 560, s.guideRight(4.0), 0.5f)
        near(616f, s.guideHeight(4.0), 1f)
        near(1f, s.guideWords(4.0))
        near(0f, s.wordsAlpha(4.0))
        s.guide(false, 4.0)
        assertFalse(s.guideSeen(5.5))
        near(1f, s.wordsAlpha(5.5))
    }

    @Test
    fun `com as animacoes desligadas so aparece e desaparece`() {
        val s = SideIsland().apply {
            still = true
            open(4, 200f, 0.0)
        }
        assertEquals(616f, s.height(0.0))
        assertEquals(0f, s.alpha(0.0))
        assertEquals(1f, s.alpha(0.2))
        near(1f, s.wordsAlpha(0.2))
        s.step(5, 300f, 1.0, run = false)
        assertEquals(5f, s.position(1.0))
        assertEquals(366f, s.dropLength(1.0), 0.5f)
        s.close(2.0)
        assertTrue(s.seen(2.1) && s.alpha(2.1) < 1f)
        assertFalse(s.seen(2.3))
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
