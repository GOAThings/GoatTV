package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WallTimeTest {
    private val hour = 3_600_000L

    /** Uma hora a mais entre os instantes [from] e [to]. */
    private fun summer(from: Long, to: Long, winter: Long) = Zone { if (it in from until to) winter + hour else winter }

    @Test
    fun theCalendarHasTheRightDays() {
        assertEquals(WallTime(1970, 1, 1, 0, 0, 0), WallTime.of(0, Zone.UTC))
        assertEquals(WallTime(1969, 12, 31, 23, 59, 59), WallTime.of(-1, Zone.UTC))
        assertEquals(WallTime(2000, 2, 29, 12, 0, 0), WallTime.of(951_825_600_000, Zone.UTC))
        assertEquals(WallTime(2000, 3, 1, 0, 0, 0), WallTime.of(951_868_800_000, Zone.UTC))
        assertEquals(WallTime(2026, 12, 25, 1, 30, 5), WallTime.of(1_798_162_205_000, Zone.UTC))
        // (2100 não é bissexto.)
        assertEquals(WallTime(2100, 3, 1, 0, 0, 0), WallTime.of(4_107_542_400_000, Zone.UTC))
        assertEquals(WallTime(2026, 12, 24, 20, 30, 5), WallTime.of(1_798_162_205_000) { -5 * hour })
    }

    @Test
    fun aTimeOnADayAndBack() {
        for (offset in listOf(-11 * hour, -3 * hour - 1_800_000, 0L, 5 * hour + 2_700_000, 14 * hour)) {
            val zone = Zone { offset }
            for (day in 20_000L..22_000L step 37) {
                val at = WallTime.at(day, 20, 30, zone)
                assertEquals(day, WallTime.day(at, zone))
                WallTime.of(at, zone).let { assertEquals(listOf(20, 30, 0), listOf(it.hour, it.minute, it.second)) }
            }
        }
    }

    /** A hora muda à meia-noite: não há 00:00 no dia em que salta, e há duas 23:30 no dia em que volta. */
    @Test
    fun theHourThatIsSkippedAndTheOneThatComesTwice() {
        val from = 20_600 * 24 * hour + 3 * hour
        val to = 20_750 * 24 * hour + 2 * hour
        val zone = summer(from, to, winter = -3 * hour)
        assertEquals(from, WallTime.at(20_600, 0, 0, zone))
        assertEquals(WallTime.of(from, zone).hour, 1)
        assertEquals(to - hour / 2, WallTime.at(20_749, 23, 30, zone))
        assertEquals(20_600, WallTime.day(from, zone))
        assertEquals(20_599, WallTime.day(from - 1, zone))
        for (day in 20_590L..20_760L) if (day != 20_600L) assertEquals(0, WallTime.of(WallTime.at(day, 0, 0, zone), zone).hour)
    }

    @Test
    fun zonesByName() {
        val winter = 1_798_162_205_000
        assertEquals(hour, assertNotNull(zoneNamed("Europe/Paris")).offset(winter))
        assertEquals(2 * hour, assertNotNull(zoneNamed("Europe/Paris")).offset(winter - 180 * 24 * hour))
        for (id in listOf("UTC", "GMT", "Etc/GMT")) assertEquals(0, assertNotNull(zoneNamed(id), id).offset(winter))
        for (id in listOf("+03:00", "GMT+3", "UTC+3", "UTC+03:00")) assertEquals(3 * hour, assertNotNull(zoneNamed(id), id).offset(winter), id)
        for (id in listOf("Europe/Atlantis", "", "somewhere")) assertNull(zoneNamed(id), id)
    }
}
