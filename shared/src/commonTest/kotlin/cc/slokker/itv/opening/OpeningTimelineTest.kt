package cc.slokker.itv.opening

import cc.slokker.itv.data.Prefs.Openings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OpeningTimelineTest {
    private val styles = listOf(Openings.DOORS, Openings.THROUGH, Openings.CORNER)

    private fun open(style: String) = OpeningTimeline(style).apply { ready = true; player = true; step(1.1) }

    @Test
    fun aChannelThatIsReadyOpensAsSoonAsTheLogoIsBuilt() {
        val t = OpeningTimeline(Openings.DOORS).apply { ready = true; player = true }
        t.step(0.8)
        assertFalse(t.decided)
        t.step(0.91)
        assertEquals(1.03, t.openAt, 1e-9)
        assertTrue(t.covers(1.3))
        assertFalse(t.covers(1.38))
        assertTrue(t.finished(2.08))
    }

    @Test
    fun aSlowChannelKeepsTheLogoButNotForEver() {
        for (style in styles) {
            val t = OpeningTimeline(style).apply { player = true }
            t.step(3.9)
            assertFalse(t.decided, style)
            t.ready = true
            t.step(4.0)
            assertEquals(4.12, t.openAt, 1e-9)
            val never = OpeningTimeline(style).apply { player = true; step(4.7) }
            assertEquals(-1.0, never.openAt)
            assertEquals(4.82, never.fadeAt, 1e-9)
        }
    }

    @Test
    fun withoutAChannelItOnlyFades() {
        for (style in styles) {
            val t = OpeningTimeline(style).apply { nothing = true; ready = true; step(1.2) }
            assertEquals(-1.0, t.openAt)
            assertTrue(t.covers(1.31))
            assertEquals(1f, t.frame(1.32)[OpeningTimeline.F_ALPHA])
            assertEquals(0f, t.frame(1.8)[OpeningTimeline.F_ALPHA], 1e-6f)
            assertTrue(t.finished(1.8))
            // As listas ainda a carregar: o ecrã de carregamento tem o mesmo logo.
            assertTrue(OpeningTimeline(style).apply { step(3.7) }.fadeAt > 0)
        }
    }

    /** Ao começar a sair, a imagem é ainda a do logo parado: a troca de camada não se vê. */
    @Test
    fun whatIsSeenThroughStartsFromTheStillLogo() {
        for (style in styles) {
            val t = open(style)
            val f = t.frame(t.openAt)
            assertEquals(1f, f[OpeningTimeline.F_BG])
            assertEquals(1f, f[OpeningTimeline.F_ZOOM])
            assertEquals(0f, f[OpeningTimeline.F_INSIDE])
            assertEquals(0f, f[OpeningTimeline.F_DOOR_TOP])
            for (i in 0 until 6) {
                assertEquals(0f, f[OpeningTimeline.F_LETTER + i * 3], 0.05f, "$style $i")
                assertEquals(0f, f[OpeningTimeline.F_LETTER + i * 3 + 1], 0.05f, "$style $i")
                assertEquals(1f, f[OpeningTimeline.F_LETTER + i * 3 + 2], 0.001f, "$style $i")
            }
        }
    }

    @Test
    fun atTheEndNothingIsLeftOverTheChannel() {
        val doors = open(Openings.DOORS)
        assertEquals(411f, doors.frame(doors.openAt + 1.04)[OpeningTimeline.F_DOOR_TOP], 0.01f)
        assertEquals(669f, doors.frame(doors.openAt + 1.04)[OpeningTimeline.F_DOOR_BOTTOM], 0.01f)
        // O pé do T (78 de largo) já é maior do que o ecrã, e está no meio dele.
        val through = open(Openings.THROUGH)
        val f = through.frame(through.openAt + 1.2)
        assertTrue(78 * f[OpeningTimeline.F_ZOOM] > 1920)
        assertEquals(960f, f[OpeningTimeline.F_CAM_X], 0.01f)
        val corner = open(Openings.CORNER)
        val g = corner.frame(corner.openAt + 2.9)
        assertEquals(0f, g[OpeningTimeline.F_BG], 1e-6f)
        assertEquals(0f, g[OpeningTimeline.F_SHADE], 1e-6f)
        for (i in 0 until 6) assertEquals(0f, g[OpeningTimeline.F_LETTER + i * 3 + 2], 1e-6f)
    }

    @Test
    fun theLogoInTheCornerLeavesTheKeysToTheChannelAndStandsStill() {
        val t = open(Openings.CORNER)
        val at = t.openAt
        assertFalse(t.landed(at + 0.7))
        assertTrue(t.landed(at + 0.8))
        assertFalse(t.finished(at + 2.8))
        assertEquals(t.moment(at + 1.3), t.moment(at + 2.3))
        assertTrue(t.frame(at + 1.5).contentEquals(t.frame(t.moment(at + 2.3))))
        t.skip(at + 1.5)
        assertTrue(t.finished(at + 1.75))
    }

    /** Com a fotografia do canal, tapa o ecrã até ao fim (ou até o logo pousar) e acaba igual ao que está por baixo. */
    @Test
    fun withAPhotoItCoversTheScreenUntilItIsOpen() {
        for (style in styles) {
            val t = OpeningTimeline(style).apply { photo = true; ready = true; player = true; step(2.0) }
            assertEquals(2.02, t.openAt, 1e-9)
            val end = t.openAt + when (style) { Openings.THROUGH -> 1.20; Openings.CORNER -> 0.85; else -> 1.04 }
            assertTrue(t.covers(end - 0.01), style)
            assertFalse(t.covers(end + 0.01), style)
            assertEquals(1.0, t.photoZoom(end), 1e-9)
            assertEquals(1.0, t.photoRest(end), 1e-9)
            assertEquals(0.0, t.photoRest(t.openAt + 0.3), 1e-9)
        }
        // Sem canal não há fotografia que valha: desvanece-se como sempre.
        val none = OpeningTimeline(Openings.DOORS).apply { photo = true; nothing = true; step(2.0) }
        assertFalse(none.covers(none.fadeAt + 0.01))
    }

    @Test
    fun aKeyEndsItAtOnce() {
        for (style in styles) {
            val t = OpeningTimeline(style)
            t.skip(0.4)
            assertTrue(t.covers(0.45))
            assertFalse(t.covers(0.47))
            assertTrue(t.finished(0.72))
            assertEquals(0f, t.frame(0.72)[OpeningTimeline.F_ALPHA], 1e-6f)
        }
    }

    @Test
    fun theLightOnlyPassesAgainWhileWaiting() {
        val waiting = OpeningTimeline(Openings.DOORS)
        assertTrue(waiting.frame(2.7)[OpeningTimeline.F_SWEEP] >= 0)
        val opened = open(Openings.DOORS)
        assertEquals(-1f, opened.frame(2.7)[OpeningTimeline.F_SWEEP])
    }
}
