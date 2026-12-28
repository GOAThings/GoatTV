package cc.slokker.itv.data.recording

/**
 * Apagar sozinhas as gravações antigas (definição `record_keep_days`). Os dias contam de quando a gravação acabou, ou de quando este aparelho viu
 * a definição como está ([Schedule.keepSinceMs]), o que for mais tarde: ao ligá-la, ou com menos dias, nada do que já lá está desaparece logo.
 *
 * E nunca sem a lista o ter dito durante [WARN_DAYS] ([Schedule.told]): um disco que volta a ligar-se com gravações antigas, ou um aparelho que
 * esteve desligado, não as apaga assim que as vê.
 */
object RecordingKeep {
    const val DAY_MS = 86_400_000L

    /** Nos últimos dias diz-se quando vai ser. */
    const val WARN_DAYS = 3

    /** Quando se apaga a gravação [info]; null = nunca (ainda a gravar, ou sem a definição). */
    fun deletesAt(info: RecordingInfo, keepDays: Int, keepSinceMs: Long): Long? =
        if (keepDays <= 0 || info.recording) null else deletesAt(info.savedAtMs ?: info.fileEndMs, keepDays, keepSinceMs)

    fun deletesAt(savedAtMs: Long, keepDays: Int, keepSinceMs: Long): Long = maxOf(savedAtMs, keepSinceMs) + keepDays * DAY_MS

    /** Quando se apaga mesmo: [deletesAtMs], ou uns dias depois de a lista o começar a dizer ([toldMs]; -1 = ainda não o disse, é agora). */
    fun due(deletesAtMs: Long, toldMs: Long, nowMs: Long): Long =
        if (!soon(deletesAtMs, nowMs)) deletesAtMs else maxOf(deletesAtMs, (if (toldMs in 0..nowMs) toldMs else nowMs) + WARN_DAYS * DAY_MS)

    /** O mesmo, para a gravação [info]. */
    fun due(info: RecordingInfo, schedule: Schedule, nowMs: Long): Long? =
        deletesAt(info, schedule.keepDays, schedule.keepSinceMs)?.let { due(it, schedule.told[info.id] ?: -1, nowMs) }

    /** Toma nota das que a lista passa agora a dizer que se vão apagar. */
    fun tell(schedule: Schedule, list: List<RecordingInfo>, nowMs: Long): Schedule {
        val new = list.filter { info ->
            val at = deletesAt(info, schedule.keepDays, schedule.keepSinceMs)
            at != null && soon(at, nowMs) && schedule.told[info.id].let { it == null || it > nowMs }
        }
        return if (new.isEmpty()) schedule else schedule.copy(told = schedule.told + new.associate { it.id to nowMs })
    }

    /** Falta pouco: a lista das gravações diz o dia. */
    fun soon(deletesAtMs: Long, nowMs: Long): Boolean = deletesAtMs - nowMs <= WARN_DAYS * DAY_MS

    /** A definição passou a [days] às [nowMs]: os dias contam a partir de agora. Igual, fica como estava. */
    fun with(schedule: Schedule, days: Int, nowMs: Long): Schedule =
        if (schedule.keepDays == days) schedule else schedule.copy(keepDays = days, keepSinceMs = nowMs, told = emptyMap())
}
