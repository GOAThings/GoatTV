package cc.slokker.itv.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SleepRulesTest {
    private val minute = 60_000L

    @Test
    fun behindLiveEndsThatMuchLater() {
        assertEquals(100 * minute, SleepRules.live("a", "News", 0, 100 * minute, 0).atMs)
        assertEquals(112 * minute, SleepRules.live("a", "News", 0, 100 * minute, 12 * minute).atMs)
    }

    @Test
    fun archiveCountsWhatIsLeftToWatch() {
        val now = 1_000 * minute
        assertEquals(now + 70 * minute, SleepRules.archive("a", "Film", 0, 100 * minute, 30 * minute, 1.0, now).atMs)
        assertEquals(now + 35 * minute, SleepRules.archive("a", "Film", 0, 100 * minute, 30 * minute, 2.0, now).atMs)
        // Um ficheiro mais comprido do que o guia dizia.
        assertEquals(now, SleepRules.archive("a", "Film", 0, 100 * minute, 130 * minute, 1.0, now).atMs)
        assertEquals(now + 70 * minute, SleepRules.archive("a", "Film", 0, 100 * minute, 30 * minute, 0.0, now).atMs)
    }

    @Test
    fun notOfferedInTheLastMinuteOrWithoutAGuide() {
        val end = SleepRules.live("a", "News", 0, 100 * minute, 0)
        assertTrue(SleepRules.offers(end, 90 * minute))
        assertFalse(SleepRules.offers(end, 99 * minute + 1))
        assertFalse(SleepRules.offers(null, 0))
    }

    @Test
    fun aPauseMovesIt() {
        val at = 100 * minute
        val paused = SleepRules.live("a", "News", 0, at, 10 * minute)
        assertEquals(110 * minute, SleepRules.follow(at, paused.id, paused, 50 * minute))
    }

    @Test
    fun anotherProgrammeOrChannelLeavesIt() {
        val at = 100 * minute
        val id = SleepRules.live("a", "News", 0, at, 0).id
        assertEquals(at, SleepRules.follow(at, id, SleepRules.live("a", "Film", at, 200 * minute, 0), 50 * minute))
        assertEquals(at, SleepRules.follow(at, id, SleepRules.live("b", "News", 0, 130 * minute, 0), 50 * minute))
        assertEquals(at, SleepRules.follow(at, id, null, 50 * minute))
    }

    @Test
    fun smallChangesOnlyCountNearTheEnd() {
        val at = 100 * minute
        val end = SleepRules.live("a", "News", 0, at, 10_000)
        assertEquals(at, SleepRules.follow(at, end.id, end, 50 * minute))
        assertEquals(at + 10_000, SleepRules.follow(at, end.id, end, 99 * minute))
    }
}
