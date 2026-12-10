package cc.slokker.itv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderTimesTest {
    private val now = 1_000_000_000L
    private fun r(key: String, startsIn: Long) = Reminder("p1", key, key.uppercase(), "Show $key", now + startsIn)

    @Test
    fun `the alarm rings a minute before the next reminder still to come`() {
        val list = listOf(r("b", 30 * 60_000L), r("a", 10 * 60_000L))
        assertEquals(now + 9 * 60_000L, ReminderTimes.nextAlarm(list, now))
        // Um que já está dentro do minuto não volta a pôr o alarme: é o cartão (ou a notificação já dada).
        assertEquals(now + 29 * 60_000L, ReminderTimes.nextAlarm(listOf(r("a", 30_000L), r("b", 30 * 60_000L)), now))
        assertNull(ReminderTimes.nextAlarm(listOf(r("a", 30_000L)), now))
        assertNull(ReminderTimes.nextAlarm(emptyList(), now))
    }

    @Test
    fun `due now means starting within the minute, or started a little ago`() {
        val list = listOf(r("soon", 50_000L), r("early", 64_000L), r("later", 5 * 60_000L), r("started", -9 * 60_000L), r("gone", -11 * 60_000L))
        // O alarme pode chegar uns segundos cedo: 64 s ainda conta.
        assertEquals(listOf("soon", "early", "started"), ReminderTimes.dueNow(list, now).map { it.channelKey })
    }
}
