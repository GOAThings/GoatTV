package cc.slokker.itv.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

/** As contas do [WallTime] dão o mesmo que as datas do Java, também nos fusos onde a hora muda à meia-noite ou só meia hora. */
class WallTimeJavaTest {
    @Test
    fun theSameAsJava() {
        for (id in listOf("UTC", "Europe/Lisbon", "America/New_York", "America/Havana", "Asia/Beirut", "Africa/Cairo", "Asia/Kathmandu", "Australia/Lord_Howe", "America/St_Johns", "Pacific/Apia")) {
            val java = ZoneId.of(id)
            val zone = zoneNamed(id)!!
            for (day in LocalDate.of(2022, 1, 1).toEpochDay()..LocalDate.of(2030, 1, 1).toEpochDay()) {
                val date = LocalDate.ofEpochDay(day)
                val start = date.atStartOfDay(java).toInstant().toEpochMilli()
                assertEquals(start, WallTime.at(day, 0, 0, zone), "$id $date")
                assertEquals(date.atTime(20, 30).atZone(java).toInstant().toEpochMilli(), WallTime.at(day, 20, 30, zone), "$id $date")
                for (at in listOf(start - 1, start, start + 7_654_321, start + 50_000_000)) {
                    val t = Instant.ofEpochMilli(at).atZone(java)
                    assertEquals(WallTime(t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second), WallTime.of(at, zone), "$id $t")
                    assertEquals(t.toLocalDate().toEpochDay(), WallTime.day(at, zone), "$id $t")
                }
            }
        }
    }
}
