package cc.slokker.itv.opening

import cc.slokker.itv.data.Prefs.AfrMode
import cc.slokker.itv.data.Prefs.Openings
import kotlin.test.Test
import kotlin.test.assertEquals

class OpeningShownTest {
    @Test
    fun withAutoFrameRateOnlyTheOriginalPlays() {
        for (mode in listOf(AfrMode.START, AfrMode.ALWAYS)) {
            for (style in Openings.IDS) assertEquals(if (style == Openings.OFF) Openings.OFF else Openings.ORIGINAL, Openings.shown(style, mode), "$style $mode")
        }
    }

    @Test
    fun withoutItTheChosenOnePlays() {
        for (style in Openings.IDS) assertEquals(style, Openings.shown(style, AfrMode.OFF))
    }
}
