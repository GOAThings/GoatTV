package cc.slokker.itv.data.recording

/**
 * Ver uma gravação outra vez continua onde se ficou (no Android e na Apple). Quase no início ou quase no fim conta
 * como não vista: volta ao princípio.
 */
object RecordingResumeRules {
    const val MIN_MS = 30_000L
    const val END_MARGIN_MS = 60_000L

    /** De onde começar ([savedMs] = onde se ficou, 0 se nunca se viu), numa gravação com [durationMs]. */
    fun startAt(savedMs: Long, durationMs: Long): Long =
        if (savedMs >= MIN_MS && savedMs < durationMs - END_MARGIN_MS) savedMs else 0L
}
