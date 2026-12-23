package cc.slokker.itv.data

/** As horas dos lembretes (sem Android, para os testes). */
object ReminderTimes {
    /** O cartão na app aparece 1 min antes; a notificação também. */
    const val AHEAD_MS = 60_000L
    const val GRACE_MS = 10 * 60_000L

    fun id(reminder: Reminder) = "${reminder.playlistId}:${reminder.channelKey}:${reminder.startMs}"

    /** Quando tocar a seguir: 1 min antes do primeiro lembrete que ainda está para vir. null se não há. */
    fun nextAlarm(reminders: List<Reminder>, now: Long): Long? =
        reminders.asSequence().map { it.startMs - AHEAD_MS }.filter { it > now }.minOrNull()

    /** Os que estão à hora agora: começam dentro de 1 min (com folga para o alarme chegar um pouco cedo) ou há pouco. */
    fun dueNow(reminders: List<Reminder>, now: Long): List<Reminder> =
        reminders.filter { it.startMs - AHEAD_MS <= now + 5_000L && it.startMs > now - GRACE_MS }
}
