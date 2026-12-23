package cc.slokker.itv.ui.tablet

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** As medidas dos tablets, com os números do iPad: um de 10" (1280×800), um de 8" (960×600) e ao alto. */
class TabletFrameTest {
    private val bars = FrameInsets(top = 24f, bottom = 48f)
    private val ten = TabletFrame(1280f, 800f, bars)
    private val eight = TabletFrame(960f, 600f, bars)
    private val upright = TabletFrame(800f, 1280f, bars)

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
        // 32 % da largura, entre 330 e 400.
        assertEquals(400f, ten.list, 0f)
        assertEquals(330f, eight.list, 0f)
        assertEquals(378f, TabletFrame(1180f, 820f).list, 0f)
        assertEquals(Rect(0f, 24f, 880f, 24f + 495f), ten.video)
        assertEquals(Rect(0f, 24f, 630f, 24f + 354f), eight.video)
        assertEquals(Rect(0f, 24f, 800f, 24f + 450f), upright.video)
        // Uma janela larga e baixa: a altura fica em 64 % da janela.
        assertEquals(320f, TabletFrame(853f, 500f).video.height, 0f)
    }

    @Test
    fun `the screen's cutouts keep the video and the mini player inside`() {
        val cut = TabletFrame(1280f, 800f, FrameInsets(start = 30f, top = 24f, end = 20f, bottom = 48f))
        assertEquals(30f, cut.video.left, 0f)
        assertEquals(1280f - 20f - 400f, cut.video.right, 0f)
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
        assertEquals(400f, ten.placed(ten.video, rtl = true).left, 0f)
        assertEquals(ten.full, ten.placed(ten.full, rtl = true))
    }

    @Test
    fun `a narrow or low window keeps the phone layout`() {
        assertTrue(TabletFrame.fits(1280, 752))
        assertTrue(TabletFrame.fits(600, 960))
        assertTrue(TabletFrame.fits(960, 528))
        // Metade de um tablet de 8" e um telemóvel deitado.
        assertFalse(TabletFrame.fits(480, 552))
        assertFalse(TabletFrame.fits(900, 400))
    }
}
