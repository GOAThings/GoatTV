package cc.slokker.itv.ui.mobile

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O canal do telemóvel com o dedo: quando é que a app muda, e que páginas estão no ecrã até lá. (Os sítios e os movimentos: PlayerPullTest.) */
class PhonePullTest {
    private val upright = PhonePull.Places(false, Rect(0f, 24f, 412f, 256f), Rect(16f, 775.5f, 100f, 822.5f), Rect(8f, 768f, 404f, 830f))
    private val lying = PhonePull.Places(true, Rect(0f, 0f, 915f, 412f), Rect(183f, 412f, 732f, 659f), Rect.Zero)
    private val onPicture = Offset(200f, 100f)

    private val frames = BroadcastFrameClock()
    private val pull = PhonePull()
    private val arrived = mutableListOf<Boolean>()
    private var time = 0L

    /** O canal abre-se em [places], em grande ou no mini-leitor ([small]). */
    private fun playing(places: PhonePull.Places = upright, small: Boolean = false, test: suspend () -> Unit) = runBlocking(frames) {
        pull.lay(places)
        pull.follow(video = true, small)
        val runs = launch { pull.moves { arrived += it } }
        yield()
        test()
        runs.cancel()
    }

    private suspend fun wait(seconds: Double) = repeat((seconds * 60).toInt()) {
        time += 16_666_667
        frames.sendFrame(time)
        yield()
    }

    private fun finger(by: Float): Boolean {
        if (!pull.touch(onPicture, 32f)) return false
        pull.grab()
        pull.drag(by)
        return true
    }

    @Test
    fun `the app only changes when the picture has arrived, and the page it left goes after that`() = playing {
        assertFalse(pull.near)
        assertTrue(finger(300f))
        assertTrue(pull.near)
        pull.drop(0f)
        pull.lift()
        wait(0.1)
        assertTrue(arrived.isEmpty())
        wait(1.0)
        assertEquals(listOf(true), arrived)
        assertTrue(pull.near)
        pull.follow(video = true, small = true)
        assertEquals(listOf(false, true, true), listOf(pull.near, pull.barSeen, pull.pageGone))
        // Já lá está: nada volta a andar.
        wait(1.0)
        assertEquals(1f, pull.bar)
        assertEquals(1, arrived.size)
    }

    @Test
    fun `let go too early, or taken by the system, it goes back and the app stays`() = playing {
        for (taken in listOf(false, true)) {
            assertTrue(finger(if (taken) 400f else 60f))
            if (!taken) pull.drop(0f)
            pull.lift()
            wait(1.0)
            assertEquals(1f, pull.page)
            assertFalse(pull.near)
        }
        assertTrue(arrived.isEmpty())
    }

    @Test
    fun `the small player can be pulled up again at once, by any part of its bar`() = playing {
        assertTrue(finger(400f))
        pull.drop(0f)
        pull.lift()
        wait(0.35)
        // Ainda a assentar, e a app ainda não mudou.
        assertTrue(arrived.isEmpty())
        assertTrue(pull.touch(Offset(390f, 800f), 32f))
        pull.grab()
        pull.drag(-300f)
        pull.drop(0f)
        pull.lift()
        wait(1.0)
        assertEquals(listOf(1f, 0f), listOf(pull.page, pull.bar))
        assertTrue(arrived.isEmpty())
        assertFalse(pull.near)
    }

    @Test
    fun `where letting go is enough the words of the page are gone, before the next page can be read`() = playing {
        assertEquals(1f, pull.words)
        val way = 775.5f + 23.5f - 140f
        assertTrue(finger(way * 0.1f))
        assertTrue(pull.words > 0.6f)
        pull.drag(way * 0.25f)
        assertEquals(0f, pull.words)
        assertTrue(pull.page > 0.6f)
        pull.lift()
    }

    @Test
    fun `a button takes it there too, and a channel that opens is already there`() = playing(small = true) {
        assertEquals(1f, pull.bar)
        assertFalse(pull.near)
        pull.follow(video = true, small = false)
        assertTrue(pull.near)
        wait(1.0)
        assertFalse(pull.near)
        assertEquals(listOf(1f, 0f), listOf(pull.page, pull.bar))
        assertTrue(arrived.isEmpty())
    }

    @Test
    fun `a touch on the page while it is still on its way finds the app as it will be`() = playing {
        finger(300f)
        pull.drop(0f)
        pull.lift()
        wait(0.1)
        pull.settle { arrived += it }
        assertEquals(listOf(true), arrived)
        pull.follow(video = true, small = true)
        // A imagem acaba o caminho dela.
        assertTrue(pull.near)
        // Tocou-se já no mini-leitor: ele volta a crescer. (Com a app ainda "em grande", abri-lo não mudava nada.)
        wait(0.3)
        assertTrue(pull.touch(Offset(300f, 800f), 32f))
        pull.lift()
        pull.follow(video = true, small = false)
        wait(1.0)
        assertFalse(pull.near)
        assertEquals(1f, pull.page)
        assertEquals(1, arrived.size)
    }

    @Test
    fun `only the picture and the mini player are held, and nothing while something waits for an answer`() = playing {
        assertFalse(pull.touch(Offset(200f, 400f), 32f))
        // Um canal que não abre: só se muda de canal, e as páginas ficam como estão.
        pull.free = { false }
        assertTrue(pull.touch(onPicture, 32f))
        assertFalse(pull.loose || pull.near)
        pull.lift()
        pull.zaps = { false }
        assertFalse(finger(300f))
        pull.free = { true }
        assertTrue(pull.touch(onPicture, 32f))
        assertTrue(pull.loose && pull.near)
        pull.lift()
        pull.follow(video = true, small = true)
        wait(1.0)
        assertTrue(pull.touch(Offset(390f, 800f), 32f))
        assertTrue(pull.isBar)
        pull.lift()
        assertFalse(pull.touch(onPicture, 32f))
        pull.follow(video = false, small = true)
        assertFalse(pull.touch(Offset(390f, 800f), 32f))
    }

    @Test
    fun `a finger that pulls nothing leaves the screen as it was`() = playing {
        assertTrue(pull.touch(onPicture, 32f))
        assertFalse(pull.calm())
        pull.lift()
        assertTrue(pull.calm())
        assertFalse(pull.near)
    }

    @Test
    fun `in full screen it only leaves it, but not from the edge that belongs to Android`() = playing(lying) {
        var left = 0
        pull.leave = { left++ }
        assertFalse(pull.touch(Offset(400f, 10f), 32f))
        finger(60f)
        pull.drop(0f)
        assertEquals(0, left)
        wait(1.0)
        finger(120f)
        pull.drop(0f)
        pull.lift()
        assertEquals(1, left)
        // Se não puder sair, a imagem volta para o sítio.
        wait(1.0)
        assertEquals(1f, pull.hud)
        assertTrue(arrived.isEmpty())
    }
}
