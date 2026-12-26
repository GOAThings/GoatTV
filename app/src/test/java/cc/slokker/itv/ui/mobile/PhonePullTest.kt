package cc.slokker.itv.ui.mobile

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O canal do telemóvel com o dedo: quando é que a app muda, e que páginas estão no ecrã até lá. (Os sítios e os movimentos: PlayerPullTest.) */
class PhonePullTest {
    private val upright = PhonePull.Places(false, Rect(0f, 24f, 412f, 256f), Size(200f, 112f), Size(412f, 892f))
    private val lying = PhonePull.Places(true, Rect(0f, 0f, 915f, 412f), Size.Zero, Size(915f, 412f), away = Rect(183f, 412f, 732f, 659f))
    private val onPicture = Offset(200f, 100f)

    /** Os quatro cantos, com o fim dos de baixo a 798. */
    private fun corner(left: Boolean, top: Boolean, size: Size) = Rect(Offset(if (left) 14f else 398f - size.width, if (top) 80f else 798f - size.height), size)
    private val low = Offset(300f, 740f)
    private val kept = mutableListOf<Pair<Boolean, Boolean>>()

    private val frames = BroadcastFrameClock()
    private val pull = PhonePull()
    private val arrived = mutableListOf<Boolean>()
    private var time = 0L

    /** O canal abre-se em [places], em grande ou no mini-leitor ([small]). */
    private fun playing(places: PhonePull.Places = upright, small: Boolean = false, test: suspend () -> Unit) = runBlocking(frames) {
        pull.corner = ::corner
        pull.start(left = false, top = false) { left, top -> kept += left to top }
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

    private fun finger(by: Float, aside: Float = 0f, on: Offset = onPicture): Boolean {
        if (!pull.touch(on, 32f)) return false
        pull.grab()
        pull.drag(Offset(aside, by))
        return true
    }

    /** Larga-a, a andar a [x] e [y] por segundo. */
    private fun drop(x: Float = 0f, y: Float = 0f) {
        pull.drop(Offset(x, y))
        pull.lift()
    }

    private fun assertAt(left: Boolean, top: Boolean) {
        val want = corner(left, top, upright.mini)
        assertEquals(want.left, pull.picture.left, 0.5f)
        assertEquals(want.top, pull.picture.top, 0.5f)
        assertEquals(want.width, pull.picture.width, 0.5f)
    }

    @Test
    fun `the app only changes when the picture has arrived, and the page it left goes after that`() = playing {
        assertFalse(pull.near)
        assertTrue(finger(300f))
        assertTrue(pull.near)
        drop()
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
            if (!taken) pull.drop(Offset.Zero)
            pull.lift()
            wait(1.0)
            assertEquals(1f, pull.page)
            assertFalse(pull.near)
        }
        assertTrue(arrived.isEmpty())
    }

    @Test
    fun `small, the finger takes it to any of the four corners, and it stays there`() = playing(small = true) {
        assertAt(left = false, top = false)
        for ((by, to) in listOf(Offset(-150f, 0f) to (true to false), Offset(0f, -500f) to (true to true), Offset(160f, 0f) to (false to true), Offset(0f, 500f) to (false to false))) {
            assertTrue(finger(by.y, by.x, on = pull.picture.center))
            // Vai com ele, e as páginas ficam como estão.
            assertFalse(pull.near)
            drop()
            wait(1.5)
            assertAt(to.first, to.second)
            assertEquals(to.second, pull.top)
        }
        assertEquals(listOf(true to false, true to true, false to true, false to false), kept)
        // Atirada, vai para o canto do lado de lá; e se o sistema ficar com o dedo, fica no canto mais perto.
        assertTrue(finger(-20f, -20f, on = low))
        drop(-1_500f, -3_500f)
        wait(1.5)
        assertAt(left = true, top = true)
        assertTrue(finger(30f, 30f, on = pull.picture.center))
        pull.lift()
        wait(1.5)
        assertAt(left = true, top = true)
        assertTrue(arrived.isEmpty())
    }

    @Test
    fun `it can be carried away at once, while it is still on its way`() = playing {
        assertTrue(finger(400f))
        drop()
        wait(0.35)
        assertTrue(arrived.isEmpty())
        assertTrue(finger(-500f, on = pull.picture.center))
        drop()
        wait(1.5)
        assertAt(left = false, top = true)
        assertEquals(listOf(true), arrived)
    }

    @Test
    fun `pulled down it lands at the bottom, on the side the finger went to, also when it was at the top`() = playing(small = true) {
        assertTrue(finger(-500f, on = low))
        drop()
        wait(1.5)
        assertTrue(pull.top)
        pull.follow(video = true, small = false)
        wait(1.5)
        assertTrue(finger(300f, aside = -120f))
        drop()
        wait(1.5)
        assertAt(left = true, top = false)
        assertFalse(pull.top)
        assertEquals(true to false, kept.last())
    }

    @Test
    fun `a button takes it to the corner it was in, also one at the top`() = playing(small = true) {
        assertTrue(finger(-500f, on = low))
        drop()
        wait(1.5)
        pull.follow(video = true, small = false)
        wait(1.5)
        assertEquals(upright.big, pull.picture)
        pull.follow(video = true, small = true)
        wait(1.5)
        assertAt(left = false, top = true)
    }

    @Test
    fun `a pull that comes to nothing does not forget the corner`() = playing(small = true) {
        assertTrue(finger(-500f, on = low))
        drop()
        wait(1.5)
        for (taken in listOf(false, true)) {
            pull.follow(video = true, small = false)
            wait(1.5)
            assertTrue(finger(60f, aside = -120f))
            if (taken) pull.lift() else drop()
            wait(1.5)
            assertEquals(1f, pull.page)
            pull.follow(video = true, small = true)
            wait(1.5)
            assertAt(left = false, top = true)
        }
        assertTrue(arrived.isEmpty())
    }

    @Test
    fun `opened lying down and turned upright, it is big`() = playing(small = true) {
        pull.follow(video = true, small = false)
        pull.lay(lying)
        wait(1.0)
        pull.lay(upright)
        wait(0.5)
        assertEquals(upright.big.top, pull.picture.top, 0.01f)
        assertEquals(upright.big.width, pull.picture.width, 0.01f)
        assertEquals(listOf(1f, 0f), listOf(pull.page, pull.bar))
        assertFalse(pull.near)
    }

    @Test
    fun `touched while it is still landing, and the app did not follow, it says again that it is small`() = playing {
        finger(300f)
        drop()
        wait(0.1)
        // O toque: a app muda e volta a mudar antes de a imagem saber.
        pull.settle { arrived += it }
        assertTrue(pull.touch(pull.picture.center, 32f))
        pull.lift()
        assertEquals(listOf(true), arrived)
        wait(1.5)
        assertEquals(listOf(true, true), arrived)
        pull.follow(video = true, small = true)
        wait(0.5)
        assertAt(left = false, top = false)
    }

    @Test
    fun `a finger that rests on the picture while it opens still finds the page behind it`() = playing(small = true) {
        pull.follow(video = true, small = false)
        wait(0.3)
        assertTrue(pull.touch(onPicture, 32f))
        wait(1.5)
        assertTrue(pull.near)
        pull.grab()
        pull.drag(Offset(0f, 200f))
        assertTrue(pull.near)
        pull.lift()
        wait(1.5)
        assertFalse(pull.near)
    }

    @Test
    fun `where letting go is enough the words of the page are gone, before the next page can be read`() = playing {
        assertEquals(1f, pull.words)
        val way = 798f - 56f - 140f
        assertTrue(finger(way * 0.1f))
        assertTrue(pull.words > 0.6f)
        pull.drag(Offset(0f, way * 0.25f))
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
        drop()
        wait(0.1)
        pull.settle { arrived += it }
        assertEquals(listOf(true), arrived)
        pull.follow(video = true, small = true)
        // A imagem acaba o caminho dela.
        assertTrue(pull.near)
        // Tocou-se já nela: volta a crescer. (Com a app ainda "em grande", abri-la não mudava nada.)
        wait(0.3)
        assertTrue(pull.touch(low, 32f))
        pull.lift()
        pull.follow(video = true, small = false)
        wait(1.0)
        assertFalse(pull.near)
        assertEquals(1f, pull.page)
        assertEquals(1, arrived.size)
    }

    @Test
    fun `only the picture is held, big or small, and nothing while something waits for an answer`() = playing {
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
        assertTrue(pull.touch(low, 32f))
        assertTrue(pull.floats)
        assertFalse(pull.near)
        pull.lift()
        assertFalse(pull.touch(onPicture, 32f))
        pull.follow(video = false, small = true)
        assertFalse(pull.touch(low, 32f))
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
        pull.drop(Offset.Zero)
        assertEquals(0, left)
        wait(1.0)
        finger(120f)
        drop()
        assertEquals(1, left)
        // Se não puder sair, a imagem volta para o sítio.
        wait(1.0)
        assertEquals(1f, pull.hud)
        assertTrue(arrived.isEmpty())
    }
}
