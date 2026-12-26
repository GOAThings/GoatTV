package cc.slokker.itv.ui.morph

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** O canal em pequeno, numa página de 412 por 892. */
class MiniWindowTest {
    private fun corner(left: Boolean, top: Boolean) = Spot(if (left) 14f else 198f, if (top) 56f else 688f, 200f, 110f)
    private fun MiniWindow.home() = corner(left, top)
    private fun MiniWindow.seen(now: Double) = at(home(), now)

    /** O dedo leva-a [dx], [dy] e larga-a a essa velocidade. Devolve onde se via ao largar. */
    private fun MiniWindow.carry(dx: Float, dy: Float, now: Double, speedX: Float = 0f, speedY: Float = 0f): Spot {
        grab(now)
        drag(dx, dy)
        val from = seen(now)
        drop(from, speedX, speedY, 412f, 892f)
        go(from, home(), now, speedX, speedY)
        return from
    }

    private fun near(want: Spot, got: Spot, by: Float = 0.5f) =
        assertTrue(abs(want.left - got.left) < by && abs(want.top - got.top) < by && want.width == got.width && want.height == got.height, "$want != $got")

    @Test
    fun itGoesToEachOfTheFourCorners() {
        val w = MiniWindow()
        near(corner(left = false, top = false), w.seen(0.0))
        var t = 1.0
        for ((dx, dy, to) in listOf(Triple(-150f, 0f, true to false), Triple(10f, -500f, true to true), Triple(140f, 20f, false to true), Triple(0f, 450f, false to false))) {
            w.carry(dx, dy, t)
            assertEquals(to, w.left to w.top)
            t += 3
            assertTrue(w.rests(t))
            near(corner(to.first, to.second), w.seen(t))
        }
    }

    @Test
    fun itFollowsTheFingerAndLeavesFromThereWithoutAJump() {
        val w = MiniWindow()
        w.grab(1.0)
        w.drag(-60f, -90f)
        assertTrue(w.held)
        assertFalse(w.rests(1.0))
        near(Spot(138f, 598f, 200f, 110f), w.seen(1.0))
        val from = w.carry(-60f, -90f, 1.0)
        near(from, w.seen(1.0))
        // Apanhada outra vez a meio do caminho, fica debaixo do dedo.
        val half = w.seen(1.1)
        w.grab(1.1)
        near(half, w.seen(1.1))
        near(half, w.seen(5.0))
    }

    @Test
    fun aFlickSendsItToTheFarCorner() {
        val w = MiniWindow()
        w.carry(-20f, -20f, 1.0, speedX = -1_500f, speedY = -3_000f)
        assertEquals(true to true, w.left to w.top)
        // E pouco, ou devagar, volta ao canto dela.
        w.carry(30f, 40f, 9.0, speedX = 100f)
        assertEquals(true to true, w.left to w.top)
        near(corner(left = true, top = true), w.seen(12.0))
    }

    @Test
    fun theCornerMovesAndItEndsInTheNewOne() {
        val w = MiniWindow()
        w.carry(-150f, 0f, 1.0)
        // O menu encolheu: o canto desceu entretanto.
        near(Spot(14f, 698f, 200f, 110f), w.at(Spot(14f, 698f, 200f, 110f), 5.0))
    }

    @Test
    fun pulledDownItLeansToTheSideOfTheFinger() {
        val w = MiniWindow()
        assertFalse(w.lean(-40f, 412f))
        assertFalse(w.lean(120f, 412f))
        assertTrue(w.lean(-120f, 412f))
        assertTrue(w.left)
        assertFalse(w.lean(-150f, 412f))
        assertTrue(w.lean(100f, 412f))
        assertFalse(w.left)
    }

    @Test
    fun withReducedMotionItIsThereAtOnce() {
        val w = MiniWindow().apply { still = true }
        w.carry(-150f, -500f, 1.0, speedX = -900f)
        assertTrue(w.rests(1.0))
        near(corner(left = true, top = true), w.seen(1.0))
    }

    @Test
    fun theSizes() {
        assertEquals(412f * 0.48f, MiniWindow.width(412f, tall = false), 0.01f)
        assertEquals(240f, MiniWindow.width(900f, tall = false))
        assertEquals(412f * 0.36f, MiniWindow.width(412f, tall = true), 0.01f)
    }
}
