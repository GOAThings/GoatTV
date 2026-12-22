package cc.slokker.itv.opening

import cc.slokker.itv.data.Prefs.Openings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OldTvTest {
    private fun timeline() = OpeningTimeline(Openings.OLD_TV)

    @Test
    fun aChannelThatIsReadyWaitsForNothing() {
        val t = timeline().apply { ready = true; player = true }
        t.step(1.95)
        assertFalse(t.decided)
        t.step(1.96)
        assertEquals(2.20, t.openAt, 1e-9)
        assertEquals(0.0, t.channelGain(2.40), 1e-9)
        assertEquals(1.0, t.channelGain(3.0), 1e-9)
        assertTrue(t.finished(3.0))
    }

    @Test
    fun theChannelIsPhotographedJustBeforeItOpens() {
        val t = timeline()
        t.step(1.7)
        assertFalse(t.wantsPhoto)
        t.step(1.8)
        assertTrue(t.wantsPhoto)
        assertTrue(OpeningTimeline(Openings.DOORS).apply { step(0.1) }.wantsPhoto)
    }

    @Test
    fun aSlowChannelStaysOnTheStaticButNotForEver() {
        val t = timeline().apply { player = true }
        t.step(5.6)
        assertFalse(t.decided)
        assertEquals(0f, t.frame(5.6)[OldTv.F_TUNE])
        t.step(5.7)
        assertEquals(5.94, t.openAt, 1e-9)
    }

    @Test
    fun withoutAChannelTheSetSwitchesOff() {
        val t = timeline().apply { nothing = true; veiled = true }
        t.step(2.0)
        assertEquals(2.24, t.fadeAt, 1e-9)
        assertTrue(t.covers(2.53))
        assertFalse(t.covers(2.55))
        assertEquals(-1f, t.frame(2.6)[OldTv.F_BOX_X])
        assertEquals(1.0, t.veil(2.53), 1e-9)
        assertEquals(0.0, t.veil(3.0), 1e-9)
        assertTrue(t.finished(3.0))
        // As listas ainda a carregar ao fim da espera: também.
        assertTrue(timeline().apply { step(4.8) }.fadeAt > 0)
    }

    @Test
    fun theStaticFillsTheScreenAndClears() {
        val t = timeline().apply { ready = true; step(1.96) }
        assertEquals(1f, t.frame(1.0)[OldTv.F_LOGO])
        assertEquals(0f, t.frame(1.95)[OldTv.F_LOGO])
        assertEquals(1f, t.frame(2.96)[OldTv.F_TUNE])
        assertEquals(0f, t.frame(3.05)[OldTv.F_CRT], 1e-4f)
    }

    /** Quem não vê o canal através dela: com fotografia sai de uma vez; sem ela, fica em preto e o preto desvanece-se. */
    @Test
    fun veiledItCoversTheScreenToTheEnd() {
        val shot = timeline().apply { veiled = true; photo = true; ready = true; step(1.96) }
        assertTrue(shot.covers(2.99))
        assertTrue(shot.finished(3.01))
        assertEquals(1.0, shot.photoZoom(3.0), 1e-9)
        assertEquals(1.0, shot.photoRest(3.0), 1e-9)
        assertEquals(0.0, shot.veil(3.0), 1e-9)
        val dark = timeline().apply { veiled = true; ready = true; step(1.96) }
        assertTrue(dark.covers(2.99))
        assertFalse(dark.finished(3.1))
        assertEquals(1.0, dark.veil(2.99), 1e-9)
        assertEquals(0.0, dark.veil(3.45), 1e-9)
        assertTrue(dark.finished(3.46))
    }

    /** O canal a mexer-se dentro dela: vai para o ecrã um pouco antes do fim, e ela espera por ele, mas não para sempre. */
    @Test
    fun theChannelMovesToTheScreenJustBeforeTheEnd() {
        val t = timeline().apply { veiled = true; photo = true; ready = true; step(1.96) }
        assertFalse(t.lands(2.94))
        assertTrue(t.lands(2.96))
        assertTrue(t.waits(4.4))
        assertFalse(t.waits(4.6))
        assertTrue(timeline().apply { nothing = true; step(2.0) }.lands(2.25))
        val skipped = timeline().apply { veiled = true; skip(1.0) }
        assertTrue(skipped.lands(1.0))
        assertFalse(skipped.waits(1.0))
    }

    /** Nas outras também; o logo no canto já tem de estar na janela quando a camada sai. */
    @Test
    fun theOtherOpeningsHandTheChannelOverToo() {
        for ((style, end) in listOf(Openings.DOORS to 1.04, Openings.THROUGH to 1.20, Openings.CORNER to 0.85)) {
            val t = OpeningTimeline(style).apply { photo = true; ready = true; player = true; step(1.2) }
            assertTrue(t.covers(t.openAt + end - 0.01), style)
            assertFalse(t.covers(t.openAt + end + 0.01), style)
            assertFalse(t.lands(t.openAt + end - 0.06), style)
            assertTrue(t.lands(t.openAt + end - 0.04), style)
            assertEquals(style == Openings.CORNER, t.joins(t.openAt + end - 0.05), style)
        }
    }

    @Test
    fun aKeyEndsItAtOnce() {
        val t = timeline().apply { veiled = true }
        t.skip(1.0)
        assertFalse(t.covers(1.07))
        assertTrue(t.finished(1.32))
        assertEquals(0.0, t.veil(1.32), 1e-9)
    }

    @Test
    fun theSoundLoopsOnlyWhileWaitingAndEnds() {
        val t = timeline().apply { ready = true }
        val one = ShortArray(9600) { 1000 }
        val m = OpeningMixer(t, one, ShortArray(9600) { 500 }, one, one)
        val block = ShortArray(960)
        var blocks = 0
        while (m.fill(block)) blocks++
        assertTrue(blocks in 200..210, "$blocks")
    }

    @Test
    fun aKeyFadesTheSoundOut() {
        val m = OpeningMixer(timeline(), ShortArray(96_000) { 1000 }, ShortArray(960), ShortArray(960), ShortArray(960))
        val block = ShortArray(960)
        repeat(5) { m.fill(block) }
        m.stopping = true
        var n = 0
        while (m.fill(block)) n++
        assertTrue(n <= 6, "$n")
        assertEquals(0, block.last().toInt())
    }
}
