package cc.slokker.itv.ui.lists

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "A imagem dá lugar" ([Beside]) e "a lista na ilha" ([TopList]). */
class OtherListsTest {
    private fun near(expected: Float, actual: Float, off: Float = 0.5f) = assertTrue(abs(expected - actual) <= off, "esperava $expected e é $actual")

    private fun beside(count: Int = 40, act: Beside.() -> Unit = {}) = Beside().apply {
        this.count = count
        open(4, 0f, 0.0)
        act()
    }

    private fun top(count: Int = 40, act: TopList.() -> Unit = {}) = TopList().apply {
        this.count = count
        open(4, 0f, 0.0)
        act()
    }

    // ---- A imagem dá lugar ----

    @Test
    fun `a imagem encolhe para o sitio dela e volta a encher o ecra`() {
        val s = beside()
        near(0f, s.pictureX(0.0))
        near(1280f, s.pictureWidth(0.0))
        near(508f, s.pictureX(2.0))
        near(153f, s.pictureY(2.0))
        near(736f, s.pictureWidth(2.0))
        near(414f, s.pictureHeight(2.0))
        near(30f, s.pictureRound(2.0))
        assertTrue(s.rests(2.0))
        s.choose(2.0)
        near(1280f, s.pictureWidth(4.0))
        near(0f, s.pictureRound(4.0), 0.1f)
        assertFalse(s.seen(4.0))
        assertTrue(s.rests(4.0))
        // Fechar duas vezes (o OK, e a lista que fecha a seguir) é fechar uma.
        s.open(0, 0f, 5.0)
        s.choose(7.0)
        s.close(7.05)
        near(1280f, s.pictureWidth(9.0))
    }

    @Test
    fun `com a interface em grande a imagem fica com o que sobra e a mesma forma`() {
        val s = beside { wide = 1066.7f }.apply { screen = 600f }
        near(1066.7f - 36, s.pictureX(2.0) + s.pictureWidth(2.0))
        near(508f, s.pictureX(2.0))
        near(1066.7f / 600, s.pictureWidth(2.0) / s.pictureHeight(2.0), 0.01f)
        near(300f, s.pictureY(2.0) + s.pictureHeight(2.0) / 2)
    }

    @Test
    fun `o guia faz mais um bocado de lugar e a lista sai`() {
        val s = beside { guide(true, 2.0) }
        near(1244f, s.pictureX(4.0) + s.pictureWidth(4.0))
        assertTrue(s.pictureX(4.0) >= Beside.GUIDE_LEFT + s.guideWidth + Beside.GUIDE_GAP - 1)
        near(1f, s.guideAlpha(4.0), 0.01f)
        near(0f, s.rowAlpha(0f, 4.0), 0.01f)
        s.guide(false, 4.0)
        near(508f, s.pictureX(6.0))
        near(1f, s.rowAlpha(0f, 6.0), 0.01f)
    }

    @Test
    fun `o escolhido e maior e tem lugar para o programa`() {
        val s = beside()
        near(360f, s.rowY(0f))
        near(360f + 68 + 36, s.rowY(1f))
        near(360f - 2 * 68 - 36, s.rowY(-2f))
        near(333f, s.nameY(0f))
        near(s.rowY(1f), s.nameY(1f))
        near(1f, s.nameScale(0f, 1f), 0.001f)
        near(0.8f, s.nameScale(0f, 0.8f), 0.001f)
        near(0.68f, s.nameScale(1f, 1f), 0.001f)
        near(1f, s.moreAlpha(0f), 0.001f)
        near(0f, s.moreAlpha(1f), 0.001f)
        near(1.26f, s.tileScale(0f, 2.0), 0.001f)
        near(0f, s.rowAlpha(5.3f, 2.0), 0.001f)
        near(1f, s.rowAlpha(0f, 2.0), 0.01f)
        near(1f, s.rowAlpha(4f, 2.0), 0.01f)
        // Entram da esquerda.
        assertTrue(s.rowX(0f, 0.2) < -5f)
        near(0f, s.rowX(0f, 2.0))
    }

    @Test
    fun `os grupos sao outra roda no mesmo sitio e deixam lugar aos botoes`() {
        val s = beside { group(3, 9, 2.0, jump = true) }
        s.groups(true, 4, 0f, 2.0)
        near(4f, s.position(2.0))
        near(0f, s.rowAlpha(0f, 2.099), 0.05f)
        assertTrue(s.words(2.2))
        near(3f, s.position(2.2))
        near(1f, s.rowAlpha(0f, 4.0), 0.01f)
        assertTrue(s.fadeBottom(4.0) < s.buttonY(0) - Beside.BUTTON / 2)
        near(1f, s.footAlpha(4.0), 0.01f)
        s.groups(false, 7, 0f, 4.0)
        assertFalse(s.words(4.2))
        near(7f, s.position(4.2))
        near(706f, s.fadeBottom(4.2))
        near(0f, s.footAlpha(4.2), 0.01f)
    }

    // ---- A lista na ilha ----

    @Test
    fun `abre-se numa linha ao cimo e ao meio`() {
        val s = top()
        near(608f, s.width(2.0))
        near(88f, s.height(2.0))
        near(28f, s.top(2.0))
        near(640f, s.left(2.0) + s.width(2.0) / 2)
        near(44f, s.radius(2.0))
        near(1f, s.rowAlpha(0f, 2.0), 0.01f)
        assertTrue(s.rests(2.0))
        // As vizinhas estão fora dela.
        assertTrue(s.rowY(1f, 2.0) - 20 > s.top(2.0) + s.height(2.0))
    }

    @Test
    fun `um passo so roda e correr faz crescer para cinco linhas`() {
        val s = top()
        s.step(5, 0f, 2.0, run = false)
        near(88f, s.height(2.3), 1f)
        near(5f, s.position(3.0), 0.01f)
        s.step(6, 0f, 3.0, run = true)
        s.step(7, 0f, 3.1, run = true)
        s.tick(3.5)
        near(398f, s.height(3.75), 8f)
        near(1f, s.markAlpha(3.75), 0.05f)
        assertFalse(s.rests(3.75))
        // Daí a um instante volta a uma.
        s.tick(3.85)
        near(88f, s.height(5.5), 1f)
        assertTrue(s.rests(5.5))
    }

    @Test
    fun `tres teclas seguidas contam como correr e devagar nao`() {
        val fast = top()
        for (i in 1..3) fast.step(4 + i, 0f, 2.0 + i * 0.2, run = false)
        near(398f, fast.height(3.2), 8f)
        val slow = top()
        for (i in 1..3) slow.step(4 + i, 0f, 2.0 + i * 0.6, run = false)
        near(88f, slow.height(4.5), 1f)
    }

    @Test
    fun `so mostra as linhas que ha`() {
        fun height(count: Int) = top(count).run {
            step(5, 0f, 2.0, run = true)
            height(2.65)
        }
        near(88f, height(1), 4f)
        near(3 * 76f + 18, height(2), 8f)
        near(398f, height(3), 10f)
    }

    @Test
    fun `no OK as palavras saem e a forma fica para a ilha`() {
        val s = top()
        s.choose(2.0)
        near(2.12f, s.fliesAt.toFloat(), 0.001f)
        near(608f, s.width(s.fliesAt), 15f)
        assertTrue(s.rowAlpha(0f, s.fliesAt) < 0.1f)
        s.gone()
        assertFalse(s.seen(2.2))
    }

    @Test
    fun `fechar encolhe-a e o guia sai de baixo dela`() {
        val s = top { guide(true, 2.0) }
        near(28f + 88 + 14, s.guideTop(4.0))
        near(720f - 36, s.guideBottom(4.0))
        near(640f, s.guideLeft(4.0) + s.guideWidth / 2)
        assertTrue(s.guideTop(2.02) < 28f + 88)
        s.close(4.0)
        near(0f, s.alpha(4.4), 0.01f)
        near(50f, s.width(4.4), 1f)
        assertTrue(s.rests(6.0))
    }
}
