package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import kotlin.math.abs
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** As formas que se transformam: os sítios têm de ser os dos filmes (menu.js, em píxeis de 1280 por 720), a qualquer hora. */
class MorphTest {
    private fun near(expected: Float, actual: Float, off: Float = 0.6f, what: String = "") = assertTrue(abs(expected - actual) <= off, "$what esperava $expected e é $actual")

    private fun spring(t: Double, response: Float, damping: Float) = Moving.spring(t, response, damping)

    // ---- O menu que cresce do botão (81) ----

    private val film = GrowShape.Look(pitch = 48f, pill = 46f, side = 8f, pad = 10f, foot = 3f, round = 31f)
    private val button = Spot(1080f, 634f, 110f, 46f)

    private fun grown(rows: Int = 8, room: Float = 640f, up: Boolean = true, chosen: Int = 0) = GrowShape(film).apply {
        open(button, 23f, 916f, 300f, up, room, rows, chosen, now = 10.0)
    }

    /** Quanto está aberto um menu de 8 linhas: mais devagar do que no filme, para não saltar do botão. */
    private fun eight(t: Double) = spring(t, 0.576f, 0.855f)

    @Test
    fun `o menu cresce do botao como no filme`() {
        val m = grown()
        val h = 10 + 8 * 48 + 10 + 46 + 3f
        for (t in listOf(0.02, 0.08, 0.15, 0.25, 0.4, 0.8)) {
            val now = 10 + t
            val o = eight(t)
            near(mix(1080f, 916f, o), m.left(now), what = "lado em $t:")
            near(mix(110f, 300f, o), m.width(now), what = "largura em $t:")
            near(mix(634f, 634 + 46 + 3 - h, o), m.top(now), what = "cimo em $t:")
            near(mix(46f, h, o), m.height(now), what = "altura em $t:")
            near(mix(23f, 31f, o.coerceIn(0f, 1f)), m.round(now), what = "cantos em $t:")
            // A pílula: no filme conta-se de dentro da forma.
            val rh = mix(46f, h, o)
            val home = rh - 49 + 3 * (1 - o.coerceIn(0f, 1f))
            val first = rh - (h - (10 + 7 * 48))
            near(mix(634f, 634 + 49 - h, o) + mix(home, first, spring(t - 0.04, 0.42f, 0.80f)), m.pillTop(now), off = 1.6f, what = "pílula em $t:")
        }
        // As linhas começam pela mais perto do botão.
        assertTrue(m.rowSeen(0, 10.2) > m.rowSeen(4, 10.2) && m.rowSeen(4, 10.2) > m.rowSeen(7, 10.2))
        assertEquals(1f, m.rowSeen(7, 10.6))
        assertTrue(m.rests(12.0) && !m.closed(12.0))
    }

    /** O "Mais" da TV tem onze linhas: subia num sexto de segundo, com as palavras atrás. */
    @Test
    fun `um menu alto sobe com calma e as linhas aparecem com a ponta dele`() {
        val small = grown(rows = 3)
        val tall = grown(rows = 11)
        assertTrue(tall.openness(10.12) < small.openness(10.12) - 0.1f)
        assertTrue((0..60).maxOf { tall.openness(10 + it / 60.0) } < 1.01f)
        // Nenhuma fica para trás: três linhas depois de a ponta passar por uma, ela já se lê.
        for (t in 1..40) for (row in 0 until 11) {
            val now = 10 + t / 60.0
            if (tall.top(now) < tall.rowTop(row, now) - 3 * 48) assertTrue(tall.rowSeen(row, now) > 0.8f, "linha $row em $t")
            if (row > 0) assertTrue(tall.rowSeen(row, now) <= tall.rowSeen(row - 1, now))
        }
        assertEquals(1f, tall.rowSeen(10, 10.8))
        // Com o comando o botão já é branco: vê-se tudo por cima dele desde a primeira imagem.
        val lit = GrowShape(film).apply { lit = true }
        lit.open(button, 23f, 916f, 300f, true, 640f, 11, 0, now = 10.0)
        assertEquals(1f, lit.seen(10.0))
    }

    @Test
    fun `ao fechar volta tudo para dentro do botao`() {
        val m = grown()
        m.choose(3, 11.0)
        m.close(12.0)
        assertTrue(m.closing)
        assertFalse(m.closed(12.1))
        for (t in listOf(0.05, 0.12, 0.2, 0.3)) near(mix(300f, 110f, spring(t, 0.36f, 0.96f)), m.width(12 + t), what = "largura em $t:")
        assertEquals(0f, m.rowSeen(0, 12.11))
        assertTrue(m.closed(13.0))
        near(button.top, m.pillTop(13.0))
        near(button.left, m.pillLeft(13.0))
        near(button.width, m.pillWidth(13.0))
        assertEquals(0f, m.seen(13.0), 0.01f)
    }

    @Test
    fun `para baixo e o mesmo ao contrario`() {
        val m = grown(up = false)
        near(631f, m.top(20.0))
        near(631f + 453, m.bottom(20.0))
        near(634f + 46 + 10, m.rowTop(0, 20.0))
        near(634f + 46 + 10 + 48, m.rowTop(1, 20.0))
        near(m.rowTop(0, 20.0), m.pillTop(20.0))
    }

    @Test
    fun `sem lugar para todas as linhas elas deslizam ate se ver a escolhida`() {
        val m = grown(rows = 12, room = 400f)
        // A última que se vê fica a meio: percebe-se que há mais.
        near(59 + 6.5f * 48, m.height(20.0))
        near(645f - m.height(20.0), m.most)
        assertEquals(0f, m.hidden(far = false, 20.0))
        m.choose(11, 20.0)
        near(m.most, m.hidden(far = false, 22.0))
        // Está dentro do que se vê, entre o cimo da forma e o título.
        assertTrue(m.rowTop(11, 22.0) >= m.bandTop(22.0) && m.rowTop(11, 22.0) + 46 <= m.bandBottom(22.0))
        near(m.rowTop(11, 22.0), m.pillTop(22.0))
        m.choose(0, 22.0)
        assertTrue(m.rowTop(0, 24.0) + 46 <= m.bandBottom(24.0))
        // Com o dedo, nunca passa das pontas.
        assertEquals(m.most - m.hidden(far = false, 24.0), m.slide(9_000f), 0.5f)
        assertEquals(0f, m.slide(10f))
    }

    @Test
    fun `umas escolhas abrem-se na mesma forma sem a pilula saltar`() {
        val m = grown()
        m.choose(4, 11.0)
        val row = m.rowTop(4, 12.0)
        val before = m.pillTop(12.0)
        m.turn(rows = 3, row = 1, into = true, now = 12.0)
        near(before, m.pillTop(12.0), 0.01f)
        near(row - button.top, m.titleShift(12.0), 0.01f)
        // Desce até ao pé, e trepa de lá para a escolha de agora.
        var t = 12.0
        while (t < 14) {
            m.tick(t)
            t += 1 / 60.0
        }
        near(m.rowTop(1, 14.0), m.pillTop(14.0))
        near(0f, m.titleShift(14.0))
        near(m.height(3), m.height(14.0))
        assertEquals(1f, m.titleSeen(14.0))
        assertEquals(0f, m.wordSeen(14.0))
        // E volta atrás, para a linha de onde veio.
        val there = m.pillTop(14.0)
        m.turn(rows = 8, row = 4, into = false, now = 14.0)
        near(there, m.pillTop(14.0), 0.01f)
        near(row, m.pillTop(16.0))
        near(m.height(8), m.height(16.0))
        assertEquals(1f, m.wordSeen(16.0))
        assertEquals(0f, m.titleSeen(16.0))
        assertTrue(m.rests(16.0))
    }

    @Test
    fun `paginas dentro de paginas - so a de fora tem o nome do botao no pe`() {
        val m = grown()
        m.turn(rows = 5, row = 0, into = true, now = 12.0)
        assertTrue(m.wordSeen(12.05) > 0f)
        // Outra por dentro: o título da de antes sai do pé, e o nome do botão não volta.
        m.turn(rows = 3, row = 0, into = true, now = 14.0, depth = 2)
        assertEquals(1f, m.footSeen(14.0))
        assertEquals(0f, m.footSeen(14.2))
        assertEquals(1f, m.titleSeen(14.2))
        assertEquals(0f, m.wordSeen(14.05))
        // De volta à do meio: o título dela fica no pé.
        m.turn(rows = 5, row = 2, into = false, now = 16.0, depth = 1)
        assertEquals(0f, m.wordSeen(17.0))
        assertEquals(1f, m.footSeen(17.0))
        assertEquals(0f, m.titleSeen(17.0))
        // Ao recolher-se daí, volta a ler-se o do botão.
        m.close(18.0)
        assertEquals(1f, m.wordSeen(18.2))
        assertEquals(0f, m.footSeen(18.2))
    }

    @Test
    fun `sem nada para escolher nao ha pilula e as linhas que chegam depois nascem na mesma`() {
        val m = GrowShape(film).apply { open(button, 23f, 916f, 300f, up = true, room = 640f, rows = 1, chosen = 0, now = 10.0, bare = true) }
        assertEquals(0f, m.pillSeen(11.0))
        m.fit(916f, 300f, rows = 200, now = 12.0, bare = false)
        assertEquals(0f, m.rowSeen(0, 12.0))
        assertEquals(1f, m.rowSeen(0, 12.5))
        assertEquals(1f, m.pillSeen(12.5))
        // (E com centenas de linhas não fica a mexer-se à espera das que não se veem.)
        assertTrue(m.rests(14.0))
        for (row in listOf(0, 3, 7)) assertEquals(row, m.rowAt(m.rowTop(row, 14.0) + 5, 14.0))
        // O teclado do ecrã tapa um bocado: fica mais baixa.
        m.fit(916f, 300f, rows = 200, now = 14.0, room = 300f)
        assertTrue(m.height(16.0) <= 300f)
    }

    @Test
    fun `com as animacoes desligadas so aparece e desaparece`() {
        val m = GrowShape(film).apply { still = true; open(button, 23f, 916f, 300f, true, 640f, 8, 2, now = 1.0) }
        near(300f, m.width(1.0))
        near(m.rowTop(2, 1.0), m.pillTop(1.0))
        assertTrue(m.seen(1.03) in 0.01f..0.99f)
        assertEquals(1f, m.seen(1.2))
        m.close(2.0)
        near(300f, m.width(2.05))
        assertTrue(m.closed(2.2))
    }

    // ---- A barra que passa a ser as escolhas (80) ----

    private val bar = BarChoices.Look(inset = 14f, chevron = 30f, gap = 16f, after = 30f, end = 6f, shove = 46f, spread = 8f, come = 70f, leave = 30f)

    private fun turned(chosen: Int = 0, width: Float = 1152f) = BarChoices(bar).apply {
        open(x = 700f, width = 110f, inside = 719f, chosen = chosen, now = 10.0)
        lay(width, 130f, floatArrayOf(140f, 170f, 110f, 120f), 10.0)
    }

    @Test
    fun `os outros botoes fogem para os dois lados e o titulo vai para o principio`() {
        val b = turned()
        for (t in listOf(0.05, 0.1, 0.2, 0.4)) {
            val o = spring(t, 0.44f, 0.84f).coerceIn(0f, 1f)
            val q = (1 - o * 2.1f).coerceIn(0f, 1f)
            near(q, b.otherSeen(10 + t), 0.001f)
            near(-(1 - q) * (46 + 8 * 2), b.otherShift(-2, 10 + t), 0.01f)
            near((1 - q) * (46 + 8), b.otherShift(1, 10 + t), 0.01f)
            near(mix(689f, 14f, spring(t, 0.44f, 0.84f)), b.titleX(10 + t))
            val x = mix(700f, 14 + 130 + 8 + 30f, spring(t - 0.02, 0.46f, 0.80f))
            near(x, b.pillX(10 + t))
        }
        assertEquals(0f, b.otherSeen(10.3))
        assertTrue(b.optionSeen(0, 10.25) > b.optionSeen(2, 10.25))
        assertTrue(b.rests(12.0))
    }

    @Test
    fun `escolhida uma a barra volta sozinha dai a um segundo`() {
        val b = turned()
        b.choose(1, 12.0)
        near(b.optionX(1, 14.0), b.pillX(14.0))
        near(170f, b.pillWidth(14.0))
        assertEquals(BarChoices.NEVER, b.backAt)
        b.pick(14.0)
        assertEquals(15.0, b.backAt)
        // Andar outra vez desfaz a espera.
        b.choose(2, 14.5)
        assertEquals(BarChoices.NEVER, b.backAt)
        b.close(16.0)
        near(700f, b.pillX(18.0))
        near(110f, b.pillWidth(18.0))
        assertTrue(b.closed(18.0) && b.otherSeen(18.0) > 0.99f)
    }

    @Test
    fun `as escolhas que nao cabem deslizam`() {
        val b = turned(chosen = 3, width = 460f)
        val last = b.optionX(3, 12.0)
        assertTrue(last >= b.bandStart && last + 120 <= 460, "a escolhida vê-se: $last")
        near(last, b.pillX(12.0))
        assertTrue(b.hidden(end = false, 12.0) > 0)
        b.choose(0, 12.0)
        assertTrue(b.optionX(0, 14.0) >= b.bandStart)
        // A pílula vai com elas debaixo do dedo.
        b.slide(40f)
        near(b.optionX(0, 14.0), b.pillX(14.0))
    }

    @Test
    fun `outras escolhas na mesma barra sem a pilula saltar`() {
        val b = turned()
        val before = b.pillX(12.0)
        b.turn(chosen = 5, now = 12.0)
        assertEquals(0f, b.optionSeen(0, 12.0))
        b.lay(1152f, 190f, FloatArray(13) { 90f }, 12.0)
        near(before, b.pillX(12.0), 0.01f)
        near(b.optionX(5, 14.0), b.pillX(14.0))
        assertEquals(1f, b.titleSeen(14.0))
        assertEquals(0f, b.oldTitleSeen(14.0))
    }

    // ---- A imagem que se afasta (83) ----

    @Test
    fun `a imagem afasta-se e volta como no filme`() {
        val r = MakeRoom()
        assertEquals(1f, r.hud(5.0))
        r.open(0, 10.0)
        for (t in listOf(0.05, 0.2, 0.4)) near(mix(0f, 508f, spring(t, 0.58f, 0.88f)), r.between(0f, 508f, 10 + t))
        assertEquals(0f, r.hud(10.25))
        assertTrue(r.rowSeen(0, 10.4) > r.rowSeen(3, 10.4))
        r.choose(2, 12.0)
        near(1f, r.near(2, 13.0), 0.01f)
        near(0.76f, r.rowScale(0, 13.0), 0.01f)
        r.close(14.0)
        assertEquals(0f, r.hud(14.2), 0.01f)
        assertEquals(1f, r.hud(14.7), 0.01f)
        assertTrue(r.closed(15.0) && r.rests(15.0))
        near(0f, r.part(15.0), 0.002f)
    }

    @Test
    fun `depois do ensaio esta tudo como se nunca se tivesse aberto`() {
        val m = grown()
        m.shut()
        assertTrue(m.closed(10.2) && m.closing)
        assertEquals(0f, m.seen(10.2))
        assertEquals(0f, m.taken(10.2))
        val b = turned()
        b.shut()
        assertTrue(b.closed(10.2))
        assertEquals(1f, b.otherSeen(10.2))
        assertEquals(0f, b.pillSeen(10.2))
        val r = MakeRoom()
        r.open(2, 10.0)
        r.shut()
        assertTrue(r.closing)
        assertEquals(1f, r.hud(10.2))
        assertEquals(0f, r.part(10.2))
        // E abre-se outra vez como da primeira.
        m.open(button, 23f, 916f, 300f, true, 640f, 8, 0, now = 20.0)
        near(mix(110f, 300f, eight(0.1)), m.width(20.1))
    }

    @Test
    fun `reaberto a meio de fechar continua de onde esta`() {
        val m = grown()
        m.close(12.0)
        val was = m.height(12.12)
        m.again(12.12)
        assertFalse(m.closing)
        near(was, m.height(12.12))
        assertTrue(m.height(12.35) > was)
        near(m.height(8), m.height(14.0))
        assertEquals(1f, m.rowSeen(0, 13.0))
        val b = turned()
        b.close(12.0)
        val pill = b.pillX(12.1)
        val seen = b.otherSeen(12.1)
        b.again(12.1)
        near(pill, b.pillX(12.1))
        assertEquals(seen, b.otherSeen(12.1), 0.01f)
        assertEquals(1f, b.openness(14.0), 0.01f)
        val r = MakeRoom()
        r.open(0, 10.0)
        r.close(12.0)
        val part = r.part(12.2)
        val hud = r.hud(12.5)
        r.open(0, 12.5)
        assertTrue(abs(hud - r.hud(12.5)) < 0.12f && part < 1f)
        assertEquals(0f, r.hud(12.8))
    }

    @Test
    fun `ao fechar vai para onde o botao esta agora`() {
        val m = grown()
        m.close(12.0, left = 1140f, width = 120f)
        near(916f, m.left(12.0))
        near(1140f, m.left(14.0))
        near(120f, m.width(14.0))
        near(634f, m.top(14.0))
    }

    @Test
    fun `de uma linha a forma e logo preta e a pilula nasce com as linhas`() {
        val m = GrowShape(film)
        m.open(Spot(1_000f, 100f, 276f, 84f), 16f, 990f, 300f, up = false, room = 700f, rows = 5, chosen = 0, now = 10.0, plain = true)
        assertEquals(0f, m.pillSeen(10.02))
        // Nunca passa pelo cimo, onde está o nome do canal.
        near(m.rowTop(0, 10.0), m.pillTop(10.0))
        near(m.rowTop(0, 12.0), m.pillTop(12.0))
        assertEquals(1f, m.pillSeen(12.0), 0.01f)
        assertTrue(m.top(12.0) <= 100f && m.bottom(12.0) > 184f + 5 * 46f)
        m.close(12.0)
        assertTrue(m.pillSeen(12.2) < 0.01f)
        near(100f, m.top(14.0))
        near(84f, m.height(14.0))
        assertTrue(m.closed(14.0))
    }

    @Test
    fun `so se escrevem as linhas que se podem ver`() {
        val m = GrowShape(film)
        m.open(Spot(1_000f, 100f, 276f, 40f), 16f, 990f, 300f, up = false, room = 460f, rows = 200, chosen = 100, now = 10.0)
        val first = m.first(12.0)
        val last = m.last(12.0)
        assertTrue(100 in first..last)
        assertTrue(last - first < 20)
        for (row in 0 until 200) if (m.inside(row, 12.0) > 0f) assertTrue(row in first..last, "$row")
    }

    @Test
    fun `so salta o visto da linha em que se carregou`() {
        val m = grown()
        m.choose(1, 11.0)
        m.check(11.0)
        assertEquals(1f, m.checkScale(0, 11.05))
        assertTrue(m.checkScale(1, 11.05) < 0.5f)
        near(1f, m.checkScale(1, 13.0))
    }

    @Test
    fun `a pilula nunca sai da forma`() {
        val m = grown()
        var t = 10.0
        while (t < 11.5) {
            if (abs(t - 10.7) < 0.009) m.choose(7, t)
            if (abs(t - 11.0) < 0.009) m.close(t)
            assertTrue(m.pillLeft(t) >= m.left(t) - 0.5f && m.pillLeft(t) + m.pillWidth(t) <= m.right(t) + 0.5f, "de lado em $t")
            assertTrue(m.pillTop(t) + m.pillHeight(t) <= m.bottom(t) + 1.5f, "em baixo em $t")
            assertTrue(m.round(t) <= min(m.width(t), m.height(t)) / 2 + 0.01f)
            t += 1 / 120.0
        }
    }
}
