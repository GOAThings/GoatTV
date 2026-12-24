package cc.slokker.itv.ui.tablet

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** As medidas dos ecrãs grandes com o canal em grande, ao lado dos ícones do menu: um tablet de 10" (1280×800), um de 8" (960×600), ao alto, e as janelas de um computador. */
class TabletFrameTest {
    private val rail = TabletFrame.RAIL
    private val bars = FrameInsets(top = 24f, bottom = 48f)
    private val ten = TabletFrame(1280f, 800f, bars, rail)
    private val eight = TabletFrame(960f, 600f, bars, rail)
    private val upright = TabletFrame(800f, 1280f, bars, rail)

    @Test
    fun `lying down the list sits beside the video, upright below it`() {
        assertTrue(ten.beside)
        assertTrue(ten.roomForMenu)
        // Num de 8" a lista ainda cabe ao lado, mas o menu inteiro não.
        assertTrue(eight.beside)
        assertFalse(eight.roomForMenu)
        assertFalse(upright.beside)
        assertFalse(upright.roomForMenu)
    }

    @Test
    fun `the video is 16 by 9 beside the list and never too tall`() {
        // A lista é estreita, e mais ainda num tablet pequeno.
        assertEquals(342f, ten.list, 0f)
        assertEquals(300f, eight.list, 0f)
        assertEquals(Rect(rail, 24f, 1280f - 342f, 24f + 485f), ten.video)
        assertEquals(Rect(rail, 24f, 960f - 300f, 24f + 329f), eight.video)
        assertEquals(Rect(rail, 24f, 800f, 24f + 407f), upright.video)
        // Uma janela larga e baixa: a altura fica em 70 % da janela.
        assertEquals(350f, TabletFrame(1300f, 500f, docked = rail).video.height, 0f)
    }

    @Test
    fun `a window too low for the list below the video has it beside`() {
        // Um telemóvel dobrável aberto, deitado e ao alto; e uma janela pequena num computador, com os menus no máximo.
        val fold = TabletFrame(841f, 701f, FrameInsets(top = 24f, bottom = 24f), rail)
        assertTrue(fold.beside)
        assertEquals(Rect(rail, 24f, 541f, 24f + 262f), fold.video)
        assertFalse(TabletFrame(701f, 841f, FrameInsets(top = 24f, bottom = 24f), rail).beside)
        assertTrue(TabletFrame(790f, 478f, docked = rail).beside)
        // Estreita de mais para os dois, fica por baixo; e a lista fica sempre com umas linhas.
        val small = TabletFrame(700f, 640f, docked = rail)
        assertFalse(small.beside)
        assertEquals(110f, small.programme, 0f)
        assertEquals(1280f - upright.video.bottom - 230f, upright.programme, 0f)
    }

    @Test
    fun `in a very wide window the list takes what the video leaves`() {
        val full = TabletFrame(1920f, 1080f, docked = rail)
        assertEquals(756f, full.video.height, 0f)
        assertEquals(16f / 9, full.video.width / full.video.height, 0.001f)
        assertEquals(1920f, full.video.right + full.list, 0.01f)
        // Mas não passa de 520.
        assertEquals(520f, TabletFrame(2560f, 1200f, docked = rail).list, 0f)
    }

    @Test
    fun `the screen's cutouts keep the video and the mini player inside`() {
        val cut = TabletFrame(1280f, 800f, FrameInsets(start = 30f, top = 24f, end = 20f, bottom = 48f), rail)
        assertEquals(30f + rail, cut.video.left, 0f)
        assertEquals(1280f - 20f - 342f, cut.video.right, 0f)
        assertEquals(1280f - 20f - 18f, cut.mini(MiniCorner(), TabletFrame.MENU + 30f, 0f).right, 0f)
        assertEquals(TabletFrame.MENU + 30f + 18f, cut.mini(MiniCorner(start = true), TabletFrame.MENU + 30f, 0f).left, 0f)
        // O ecrã inteiro vai mesmo até às pontas.
        assertEquals(Rect(0f, 0f, 1280f, 800f), cut.full)
    }

    @Test
    fun `the mini player stays in its corner and rises over what must not be covered`() {
        val menu = TabletFrame.MENU
        val right = ten.mini(MiniCorner(), menu, 0f)
        assertEquals(304f, right.width, 0f)
        assertEquals(171f, right.height, 0f)
        assertEquals(1280f - 18f, right.right, 0f)
        assertEquals(800f - 48f - 4f, right.bottom, 0f)
        assertEquals(right.translate(0f, -148f), ten.mini(MiniCorner(), menu, 148f))
        val topLeft = ten.mini(MiniCorner(start = true, top = true), menu, 148f)
        assertEquals(menu + 18f, topLeft.left, 0f)
        assertEquals(24f + 12f, topLeft.top, 0f)
        // Ao alto é um pouco mais pequeno; sem barras em baixo, 18 de margem.
        assertEquals(272f, upright.mini(MiniCorner(), TabletFrame.RAIL, 0f).width, 0f)
        assertEquals(1280f - 18f - 4f, TabletFrame(800f, 1280f).mini(MiniCorner(), 0f, 0f).bottom, 0f)
    }

    @Test
    fun `dropping the mini player takes it to the nearest corner of the page`() {
        val menu = TabletFrame.MENU
        for (start in listOf(true, false)) for (top in listOf(true, false)) {
            val corner = MiniCorner(start, top)
            val at = ten.mini(corner, menu, 0f).center
            assertEquals(corner, ten.corner(at.x, at.y, menu))
        }
        // O meio conta a partir do menu, e não da ponta do ecrã.
        assertTrue(ten.corner(700f, 100f, menu).start)
        assertFalse(ten.corner(700f, 100f, 0f).start)
        // Atirado para fora do ecrã com força: na mesma o canto desse lado.
        assertEquals(MiniCorner(start = true, top = true), ten.corner(-900f, -400f, menu))
    }

    @Test
    fun `right to left languages mirror the places`() {
        val mini = ten.mini(MiniCorner(), TabletFrame.MENU, 0f)
        assertEquals(mini, ten.placed(mini, rtl = false))
        val mirrored = ten.placed(mini, rtl = true)
        assertEquals(18f, mirrored.left, 0f)
        assertEquals(mini.width, mirrored.width, 0f)
        assertEquals(mini.top, mirrored.top, 0f)
        // O vídeo fica à direita, com a lista à esquerda dele.
        assertEquals(342f, ten.placed(ten.video, rtl = true).left, 0f)
        assertEquals(ten.full, ten.placed(ten.full, rtl = true))
    }

    @Test
    fun `a narrow or low window keeps the phone layout`() {
        assertTrue(TabletFrame.fits(1280, 752))
        assertTrue(TabletFrame.fits(600, 960))
        assertTrue(TabletFrame.fits(960, 528))
        assertTrue(TabletFrame.fits(790, 476))
        // Metade de um tablet de 8" e um telemóvel deitado.
        assertFalse(TabletFrame.fits(480, 552))
        assertFalse(TabletFrame.fits(900, 400))
    }
}
