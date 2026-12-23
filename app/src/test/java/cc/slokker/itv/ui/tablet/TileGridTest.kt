package cc.slokker.itv.ui.tablet

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Até quatro canais no vídeo de um tablet: na página (16:9), em ecrã inteiro (16:10 e 4:3) e ao alto. */
class TileGridTest {
    private val page = Size(864f, 479f)
    private val full = Size(1256f, 776f)
    private val fourByThree = Size(1000f, 744f)
    private val tall = Size(776f, 1256f)
    private val gap = 6f

    private fun Rect.overlapsMuch(o: Rect) = left < o.right - 0.1f && o.left < right - 0.1f && top < o.bottom - 0.1f && o.top < bottom - 0.1f

    private fun check(count: Int, size: Size, big: Int?): List<Rect> {
        val frames = tileFrames(count, size, big, gap)
        assertEquals(count, frames.size)
        for (r in frames) {
            assertEquals("16:9 em $size", 16f / 9, r.width / r.height, 0.01f)
            assertTrue("$r fora de $size", r.left >= -0.1f && r.top >= -0.1f && r.right <= size.width + 0.1f && r.bottom <= size.height + 0.1f)
        }
        for (a in frames.indices) for (b in 0 until a) assertTrue("$a sobre $b em $size", !frames[a].overlapsMuch(frames[b]))
        return frames
    }

    @Test
    fun `tiles never overlap, stay inside and keep the picture's shape`() {
        for (size in listOf(page, full, fourByThree, tall)) for (count in 2..4) {
            check(count, size, null)
            for (big in 0 until count) check(count, size, big)
        }
    }

    @Test
    fun `one channel fills everything`() {
        assertEquals(listOf(Rect(0f, 0f, 864f, 479f)), tileFrames(1, page, null, gap))
        assertEquals(listOf(Rect(0f, 0f, 864f, 479f)), tileFrames(1, page, 0, gap))
    }

    @Test
    fun `two sit side by side in a wide picture and one over the other on a tall screen`() {
        val wide = check(2, page, null)
        assertEquals(wide[0].top, wide[1].top, 0.01f)
        assertTrue(wide[1].left > wide[0].right)
        val upright = check(2, tall, null)
        assertEquals(upright[0].left, upright[1].left, 0.01f)
        assertTrue(upright[1].top > upright[0].bottom)
    }

    @Test
    fun `four make two rows and a third alone sits in the middle`() {
        val four = check(4, page, null)
        assertEquals(four[0].top, four[1].top, 0.01f)
        assertEquals(four[2].top, four[3].top, 0.01f)
        assertEquals(four[0].left, four[2].left, 0.01f)
        val three = check(3, page, null)
        assertEquals(page.width / 2, three[2].center.x, 0.1f)
    }

    @Test
    fun `the heard channel gets the large picture with the others in their order`() {
        for (size in listOf(page, full, fourByThree, tall)) for (count in 2..4) for (big in 0 until count) {
            val frames = tileFrames(count, size, big, gap)
            val others = frames.indices.filter { it != big }
            others.forEach { assertTrue(frames[big].width > frames[it].width * 1.5f) }
            others.zipWithNext { a, b -> assertTrue(frames[b].left > frames[a].left || frames[b].top > frames[a].top) }
        }
        // Num lugar que já não existe, ficam todos iguais.
        assertEquals(tileFrames(3, page, null, gap), tileFrames(3, page, 3, gap))
    }
}
