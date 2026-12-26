package cc.slokker.itv.ui.lists

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A lista ao lado da imagem, os atalhos e o que fica por baixo dela. */
class BesideTest {
    private fun near(expected: Float, actual: Float, off: Float = 0.6f, what: String = "") = assertTrue(abs(expected - actual) <= off, "$what esperava $expected e é $actual")
    private fun opened(act: Beside.() -> Unit = {}) = Beside().apply { act(); open(4, 0.0) }

    @Test
    fun `a imagem fica no sitio do desenho e volta a encher o ecra`() {
        val s = opened()
        near(0f, s.pictureX(0.0))
        near(1280f, s.pictureWidth(0.0))
        near(476f, s.pictureX(3.0)); near(36f, s.pictureY(3.0)); near(768f, s.pictureWidth(3.0)); near(432f, s.pictureHeight(3.0))
        assertEquals(1f, s.around(3.0), 0.01f)
        assertTrue(s.rests(3.0))
        s.close(3.0)
        near(1280f, s.pictureWidth(6.0)); near(720f, s.pictureHeight(6.0))
        assertFalse(s.seen(6.0))
    }

    @Test
    fun `com as definicoes abertas a imagem nao volta a encher o ecra`() {
        val s = opened()
        s.keep(true, 3.0)
        s.close(3.0)
        for (t in listOf(3.05, 3.2, 3.5, 5.0)) near(476f, s.pictureX(t), what = "$t")
        // A lista já não se vê, só a imagem ao lado.
        assertFalse(s.listed(5.0))
        assertTrue(s.seen(5.0))
        s.keep(false, 6.0)
        near(0f, s.pictureX(9.0))
        // Abertas sem lista nenhuma (pela barra do leitor), a imagem também se afasta; e a lista por cima não a faz saltar.
        val t = Beside()
        t.keep(true, 1.0)
        near(476f, t.pictureX(4.0))
        assertFalse(t.listed(4.0))
        t.open(0, 4.0)
        near(476f, t.pictureX(4.01))
    }

    @Test
    fun `o que fica por baixo da imagem cabe no ecra tambem com a interface em grande`() {
        for ((wide, high) in listOf(1280f to 720f, 1164f to 655f, 1067f to 600f)) {
            val s = opened { this.wide = wide; screen = high }
            near(wide - BesideLines.EDGE, s.pictureX(3.0) + s.pictureWidth(3.0), what = "$wide")
            near(wide / high, s.pictureWidth(3.0) / s.pictureHeight(3.0), 0.01f, "$wide")
            // Uma imagem de um programa, a hora e o nome dele.
            val card = (s.pictureWide - 3 * BesideLines.CARD_GAP) / BesideLines.CARDS
            assertTrue(s.cardsTop + card * 9 / 16 + 60 < high, "$wide")
        }
    }

    @Test
    fun `os nomes acabam antes da imagem`() {
        assertTrue(BesideLines.NAME_LEFT + BesideLines.NAME_WIDTH < BesideLines.LEFT - 16)
        assertTrue(BesideLines.TILE_LEFT + BesideLines.TILE_WIDTH * (1 + BesideLines.LARGE) / 2 < BesideLines.NAME_LEFT)
        assertTrue(Beside.SHORTCUT_NAME + Beside.SHORTCUT_WIDTH < BesideLines.LEFT)
    }

    @Test
    fun `os atalhos cabem no ecra e os escolhidos ficam a parte`() {
        for (high in listOf(720f, 600f)) for (count in 1..8) for (own in 0..count) {
            val s = Beside().apply { screen = high }
            val ys = (0 until count).map { s.shortcutY(it, count, own) }
            assertTrue(ys.first() > 50 && ys.last() < high - 50, "$high $count $own: $ys")
            near(high / 2, (ys.first() + ys.last()) / 2, what = "$count $own")
            for (i in 1 until count) assertTrue(ys[i] - ys[i - 1] >= Beside.SHORTCUT_SIDE, "$high $count $own: $ys")
        }
        // As medidas do desenho: seis, com três da app.
        val s = Beside()
        assertEquals(74f, s.shortcutY(1, 6, 3) - s.shortcutY(0, 6, 3), 0.01f)
        assertEquals(74f + Beside.OWN_GAP, s.shortcutY(3, 6, 3) - s.shortcutY(2, 6, 3), 0.01f)
    }

    @Test
    fun `dos canais aos grupos e aos atalhos ve-se sempre um lado de cada vez`() {
        val s = opened()
        assertTrue(s.inChannels(2.0))
        s.words(true, 4, 2.0)
        assertTrue(s.inChannels(2.05))
        assertTrue(s.inWords(2.2))
        s.shortcuts(true, 3.0)
        assertTrue(s.inWords(3.05))
        assertTrue(s.inShortcuts(3.2))
        assertEquals(1f, s.shortcutAlpha(5.0), 0.01f)
        s.shortcuts(false, 5.0)
        assertTrue(s.inWords(5.2))
        s.words(false, 9, 6.0)
        assertTrue(s.inChannels(6.2))
        near(9f, s.position(6.2), 0.01f)
    }

    @Test
    fun `o guia de um canal toma o lugar da lista e a imagem nao se mexe`() {
        val s = opened()
        s.guide(true, 2.0)
        near(768f, s.pictureWidth(4.0))
        assertEquals(1f, s.guideAlpha(4.0), 0.01f)
        assertEquals(0f, s.rowAlpha(0f, 4.0), 0.01f)
        s.guide(false, 4.0)
        assertEquals(0f, s.guideAlpha(6.0), 0.01f)
        assertEquals(1f, s.rowAlpha(0f, 6.0), 0.01f)
    }

    @Test
    fun `a cor de um canal ve-se no preto e nao fica cinzenta`() {
        assertEquals(0x2A3446, BesideGlow.of(0x20242C))
        val red = BesideGlow.of(0x5A1614)
        assertTrue((red shr 16 and 0xFF) >= 110 && (red and 0xFF) < 40)
        // Uma cor já clara fica como está.
        assertEquals(0xE04030, BesideGlow.of(0xE04030))
    }

    @Test
    fun `a roda de uma pagina anda uma linha de cada vez e para`() {
        val w = BesideWheel()
        w.jump(2)
        near(2f, w.position(0.0), 0.001f)
        w.to(3, 0.0, run = false)
        assertFalse(w.rests(0.05))
        near(3f, w.position(2.0), 0.001f)
        assertTrue(w.rests(2.0))
        assertEquals(1f, w.edge(0f), 0.001f)
        assertEquals(0f, w.edge(5.3f), 0.001f)
    }
}
