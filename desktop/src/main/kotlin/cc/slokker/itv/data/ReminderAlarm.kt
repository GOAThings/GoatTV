package cc.slokker.itv.data

import android.content.Context

/** Os lembretes com a app fechada são do telemóvel; no Windows aparecem com ela aberta, como na TV. */
object ReminderAlarm {
    @Suppress("UNUSED_PARAMETER")
    fun arm(context: Context, reminders: List<Reminder>, now: Long = System.currentTimeMillis()) {}
}
