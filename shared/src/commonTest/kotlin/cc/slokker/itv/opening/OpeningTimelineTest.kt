package cc.slokker.itv.opening

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OpeningTimelineTest {
    @Test
    fun aChannelThatIsReadyWaitsForNothing() {
        val t = OpeningTimeline().apply { ready = true; player = true }
        t.step(1.95)
        assertFalse(t.decided)
        t.step(1.96)
        assertEquals(2.20, t.tuneAt, 1e-9)
        assertEquals(0.0, t.channelGain(2.40), 1e-9)
        assertEquals(1.0, t.channelGain(3.0), 1e-9)
        assertTrue(t.finished(3.0))
    }

    @Test
    fun aSlowChannelStaysOnTheStaticButNotForEver() {
        val t = OpeningTimeline().apply { player = true }
        t.step(4.0)
        assertFalse(t.decided)
        assertEquals(0f, t.frame(4.0)[OpeningTimeline.F_TUNE])
        t.step(5.2)
        assertEquals(5.44, t.tuneAt, 1e-9)
    }

    @Test
    fun withoutAChannelTheSetSwitchesOff() {
        val t = OpeningTimeline().apply { nothing = true }
        t.step(2.0)
        assertEquals(2.20, t.offAt, 1e-9)
        assertEquals(-1f, t.frame(2.6)[OpeningTimeline.F_BOX_X])
        assertTrue(t.finished(2.96))
        // Sem nada para mostrar ao fim da espera (as listas ainda a carregar) também.
        assertEquals(5.3, OpeningTimeline().apply { step(5.3) }.offAt, 1e-9)
    }

    @Test
    fun theStaticFillsTheScreenAndClears() {
        val t = OpeningTimeline().apply { ready = true; step(1.96) }
        assertEquals(1f, t.frame(1.0)[OpeningTimeline.F_LOGO])
        assertEquals(0f, t.frame(1.95)[OpeningTimeline.F_LOGO])
        assertEquals(1f, t.frame(2.96)[OpeningTimeline.F_TUNE])
        assertEquals(0f, t.frame(3.05)[OpeningTimeline.F_CRT], 1e-4f)
    }

    @Test
    fun theSoundLoopsOnlyWhileWaitingAndEnds() {
        val t = OpeningTimeline().apply { ready = true }
        val one = ShortArray(9600) { 1000 }
        val m = OpeningMixer(t, one, ShortArray(9600) { 500 }, one, one)
        val block = ShortArray(960)
        var blocks = 0
        while (m.fill(block)) blocks++
        assertTrue(blocks in 200..210, "$blocks")
    }

    @Test
    fun aKeyFadesTheSoundOut() {
        val m = OpeningMixer(OpeningTimeline(), ShortArray(96_000) { 1000 }, ShortArray(960), ShortArray(960), ShortArray(960))
        val block = ShortArray(960)
        repeat(5) { m.fill(block) }
        m.stopping = true
        var n = 0
        while (m.fill(block)) n++
        assertTrue(n <= 6, "$n")
        assertEquals(0, block.last().toInt())
    }
}
