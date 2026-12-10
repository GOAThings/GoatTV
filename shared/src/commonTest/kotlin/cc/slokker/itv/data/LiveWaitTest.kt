package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveWaitTest {
    @Test
    fun statusDecidesWhatComesNext() {
        assertEquals(LiveWait.CHANGED, LiveWait.next(200))
        assertEquals(LiveWait.AGAIN, LiveWait.next(204))
        for (code in listOf(401, 403, 404)) assertEquals(LiveWait.STOP, LiveWait.next(code))
        for (code in listOf(500, 502, 503, 429, 304)) assertEquals(LiveWait.RETRY, LiveWait.next(code))
    }

    @Test
    fun retriesBackOffWithJitter() {
        assertEquals(4_000L, LiveWait.retryDelayMs(1, 0.0))
        assertEquals(6_000L, LiveWait.retryDelayMs(1, 1.0))
        assertEquals(30_000L, LiveWait.retryDelayMs(2, 0.5))
        assertEquals(120_000L, LiveWait.retryDelayMs(3, 0.5))
        assertEquals(120_000L, LiveWait.retryDelayMs(9, 0.5))
        assertTrue(LiveWait.retryDelayMs(3, 2.0) <= 144_000L)
    }
}
