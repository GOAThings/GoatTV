package cc.slokker.itv.data.recording

/**
 * Apagar sozinhas as gravações antigas (definição `record_keep_days`). Os dias contam de quando a gravação acabou, ou de quando este aparelho viu
 * a definição como está ([Schedule.keepSinceMs]), o que for mais tarde: ao ligá-la, ou com menos dias, nada do que já lá está desaparece logo.
 */
object RecordingKeep {
    const val DAY_MS = 86_400_000L

    /** Nos últimos dias diz-se quando vai ser. */
    const val WARN_DAYS = 3

    /** Quando se apaga a gravação [info]; null = nunca (ainda a gravar, ou sem a definição). */
    fun deletesAt(info: RecordingInfo, keepDays: Int, keepSinceMs: Long): Long? =
        if (keepDays <= 0 || info.recording) null else deletesAt(info.savedAtMs ?: info.fileEndMs, keepDays, keepSinceMs)

    fun deletesAt(savedAtMs: Long, keepDays: Int, keepSinceMs: Long): Long = maxOf(savedAtMs, keepSinceMs) + keepDays * DAY_MS

    /** Falta pouco: a lista das gravações diz o dia. */
    fun soon(deletesAtMs: Long, nowMs: Long): Boolean = deletesAtMs - nowMs <= WARN_DAYS * DAY_MS

    /** A definição passou a [days] às [nowMs]: os dias contam a partir de agora. Igual, fica como estava. */
    fun with(schedule: Schedule, days: Int, nowMs: Long): Schedule =
        if (schedule.keepDays == days) schedule else schedule.copy(keepDays = days, keepSinceMs = nowMs)
}
